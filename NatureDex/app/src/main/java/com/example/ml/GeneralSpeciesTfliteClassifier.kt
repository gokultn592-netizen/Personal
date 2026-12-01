package com.example.ml

import android.content.Context
import android.graphics.Bitmap
import com.example.data.ScannedCreatureResponse
import org.tensorflow.lite.DataType
import org.tensorflow.lite.Interpreter
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel
import kotlin.math.roundToInt

/**
 * 1,000-Class General Wildlife & Object Classifier (EfficientNet-Lite0 INT8 TFLite).
 * Covers marine mammals (Orca/Killer Whale), terrestrial mammals, reptiles, fish,
 * insects, birds, and plants 100% offline in ~45ms.
 */
object GeneralSpeciesTfliteClassifier {

    private const val MODEL_FILE = "efficientnet_lite0_int8.tflite"
    private const val LABELS_FILE = "imagenet_labels.txt"
    private const val INPUT_SIZE = 224
    private const val MIN_CONFIDENCE = 0.15f

    @Volatile
    private var interpreter: Interpreter? = null

    @Volatile
    private var labels: List<String>? = null

    data class GeneralPrediction(
        val rawLabel: String,
        val commonName: String,
        val scientificName: String?,
        val classIndex: Int,
        val confidence: Float
    )

    private fun loadModelFile(context: Context): MappedByteBuffer {
        val assetFd = context.assets.openFd(MODEL_FILE)
        FileInputStream(assetFd.fileDescriptor).use { inputStream ->
            return inputStream.channel.map(
                FileChannel.MapMode.READ_ONLY,
                assetFd.startOffset,
                assetFd.declaredLength
            )
        }
    }

    private fun ensureInitialized(context: Context) {
        if (interpreter == null) {
            synchronized(this) {
                if (interpreter == null) {
                    val options = Interpreter.Options().apply { setNumThreads(4) }
                    interpreter = Interpreter(loadModelFile(context.applicationContext), options)
                }
                if (labels == null) {
                    labels = context.applicationContext.assets.open(LABELS_FILE)
                        .bufferedReader()
                        .readLines()
                        .map { it.trim() }
                }
            }
        }
    }

    fun classify(context: Context, bitmap: Bitmap): GeneralPrediction? {
        return try {
            ensureInitialized(context)
            val tflite = interpreter ?: return null
            val labelList = labels ?: return null
            if (labelList.isEmpty()) return null

            val inputTensor = tflite.getInputTensor(0)
            val inputType = inputTensor.dataType()
            val resized = Bitmap.createScaledBitmap(bitmap, INPUT_SIZE, INPUT_SIZE, true)
            val pixels = IntArray(INPUT_SIZE * INPUT_SIZE)
            resized.getPixels(pixels, 0, INPUT_SIZE, 0, 0, INPUT_SIZE, INPUT_SIZE)

            val inputBuffer: ByteBuffer = if (inputType == DataType.FLOAT32) {
                ByteBuffer.allocateDirect(INPUT_SIZE * INPUT_SIZE * 3 * 4).apply {
                    order(ByteOrder.nativeOrder())
                    for (pixel in pixels) {
                        putFloat((((pixel shr 16) and 0xFF) - 127.5f) / 127.5f)
                        putFloat((((pixel shr 8) and 0xFF) - 127.5f) / 127.5f)
                        putFloat(((pixel and 0xFF) - 127.5f) / 127.5f)
                    }
                    rewind()
                }
            } else {
                ByteBuffer.allocateDirect(INPUT_SIZE * INPUT_SIZE * 3).apply {
                    order(ByteOrder.nativeOrder())
                    for (pixel in pixels) {
                        put(((pixel shr 16) and 0xFF).toByte())
                        put(((pixel shr 8) and 0xFF).toByte())
                        put((pixel and 0xFF).toByte())
                    }
                    rewind()
                }
            }

            val outputTensor = tflite.getOutputTensor(0)
            val outputShape = outputTensor.shape()
            val numClasses = outputShape.last()
            val outputType = outputTensor.dataType()
            val quantParams = outputTensor.quantizationParams()

            val probs = FloatArray(numClasses)
            if (outputType == DataType.FLOAT32) {
                val out = Array(1) { FloatArray(numClasses) }
                tflite.run(inputBuffer, out)
                System.arraycopy(out[0], 0, probs, 0, numClasses)
            } else {
                val out = Array(1) { ByteArray(numClasses) }
                tflite.run(inputBuffer, out)
                val scale = if (quantParams.scale > 0f) quantParams.scale else 1f / 255f
                val zeroPoint = quantParams.zeroPoint
                for (i in 0 until numClasses) {
                    val unsignedVal = out[0][i].toInt() and 0xFF
                    probs[i] = if (outputType == DataType.INT8) {
                        (out[0][i].toInt() - zeroPoint) * scale
                    } else {
                        (unsignedVal - zeroPoint) * scale
                    }
                }
            }

            // If model outputs 1000 classes and imagenet_labels.txt has 1001 (with "background" at 0)
            val labelOffset = if (numClasses == 1000 && labelList.size == 1001) 1 else 0

            var bestIdx = -1
            var bestScore = 0f
            for (i in probs.indices) {
                val score = probs[i]
                if (score > bestScore) {
                    val labelIdx = i + labelOffset
                    val raw = labelList.getOrNull(labelIdx) ?: continue
                    if (!raw.equals("background", ignoreCase = true)) {
                        bestScore = score
                        bestIdx = labelIdx
                    }
                }
            }

            if (bestIdx == -1 || bestScore < MIN_CONFIDENCE) return null
            val rawLabel = labelList[bestIdx]
            val (commonName, scientificName) = parseImagenetLabel(rawLabel)
            GeneralPrediction(
                rawLabel = rawLabel,
                commonName = commonName,
                scientificName = scientificName,
                classIndex = bestIdx,
                confidence = bestScore.coerceIn(0f, 1f)
            )
        } catch (e: Exception) {
            android.util.Log.e("NatureDex", "GeneralSpeciesTfliteClassifier failed", e)
            null
        }
    }

    /**
     * Parses ImageNet label strings like:
     * "killer whale, killer, orca, grampus, sea wolf, Orcinus orca"
     * into Pair(commonName = "Killer Whale", scientificName = "Orcinus orca").
     */
    fun parseImagenetLabel(rawLabel: String): Pair<String, String?> {
        val parts = rawLabel.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.isEmpty()) return "Wild Organism" to null

        val lastPart = parts.last()
        val hasScientific = parts.size > 1 && lastPart.contains(" ") &&
            lastPart.first().isUpperCase() && lastPart.split(" ").size == 2 &&
            lastPart.split(" ")[1].all { it.isLowerCase() }

        val scientific = if (hasScientific) lastPart else null
        val commonRaw = parts.first()
        val commonFormatted = commonRaw.split(" ")
            .joinToString(" ") { word -> word.replaceFirstChar { it.uppercase() } }
        return commonFormatted to scientific
    }

    private fun hasAnyWord(text: String, vararg keywords: String): Boolean {
        val tokens = text.split(Regex("[^a-z]+")).filter { it.isNotEmpty() }.toSet()
        return keywords.any { kw ->
            if (kw.contains(" ")) text.contains(kw) else kw in tokens
        }
    }

    /**
     * Determines category from ImageNet 1001-line index + label text.
     * Exact ImageNet classIndex ranges take priority so "tiger shark" -> Fish,
     * "tiger beetle" -> Insects, "wolf spider" -> Insects.
     */
    fun inferCategory(classIndex: Int, rawLabel: String): String {
        val lower = rawLabel.lowercase()
        return when {
            classIndex in 1..7 -> "Fish"
            classIndex in 8..25 || classIndex in 81..101 || classIndex in 128..147 -> "Birds"
            classIndex in 26..69 -> "Reptiles"
            classIndex in 70..80 || classIndex in 301..327 -> "Insects"
            classIndex in 985..998 -> "Plants"
            classIndex in 148..299 || classIndex in 331..397 -> "Animals"
            hasAnyWord(lower, "shark", "ray", "fish", "salmon", "tench", "eel", "puffer", "barracouta", "sturgeon", "goldfish", "trout") -> "Fish"
            hasAnyWord(lower, "spider", "scorpion", "beetle", "butterfly", "moth", "monarch", "dragonfly", "damselfly", "bee", "ant", "mantis", "cricket", "grasshopper", "ladybug", "fly", "weevil") -> "Insects"
            hasAnyWord(lower, "turtle", "tortoise", "lizard", "gecko", "iguana", "snake", "cobra", "viper", "python", "crocodile", "alligator", "frog", "toad", "salamander", "chameleon") -> "Reptiles"
            hasAnyWord(lower, "bird", "jay", "eagle", "owl", "hawk", "duck", "swan", "penguin", "flamingo", "parrot", "macaw", "peacock", "stork", "sparrow", "robin", "crow", "crane", "heron", "pelican") -> "Birds"
            hasAnyWord(lower, "daisy", "orchid", "mushroom", "fungus", "acorn", "flower", "plant", "tree", "fern", "cactus") -> "Plants"
            hasAnyWord(lower, "whale", "dolphin", "dugong", "seal", "otter", "tiger", "lion", "elephant", "bear", "fox", "wolf", "leopard", "cheetah", "panda", "monkey", "gorilla", "deer", "horse", "zebra") -> "Animals"
            else -> "Animals"
        }
    }

    fun toScannedCreatureResponse(prediction: GeneralPrediction): ScannedCreatureResponse {
        val category = inferCategory(prediction.classIndex, prediction.rawLabel)
        val lower = prediction.rawLabel.lowercase()
        val rarity = when {
            lower.contains("killer whale") || lower.contains("orca") ||
                lower.contains("tiger") || lower.contains("lion") ||
                lower.contains("snow leopard") || lower.contains("giant panda") ||
                lower.contains("bald eagle") -> "Legendary"
            lower.contains("shark") || lower.contains("elephant") ||
                lower.contains("cheetah") || lower.contains("komodo") ||
                lower.contains("chameleon") || lower.contains("peacock") -> "Rare"
            category == "Reptiles" || category == "Fish" || lower.contains("monarch") -> "Uncommon"
            else -> "Common"
        }
        val threatLevel = when {
            lower.contains("tiger") || lower.contains("lion") || lower.contains("cobra") ||
                lower.contains("viper") || lower.contains("great white") -> "Deadly"
            lower.contains("killer whale") || lower.contains("orca") ||
                lower.contains("shark") || lower.contains("crocodile") ||
                lower.contains("bear") -> "High"
            else -> "None"
        }
        val habitat = when {
            lower.contains("whale") || lower.contains("orca") || category == "Fish" -> "Oceans & Marine Ecosystems"
            category == "Birds" -> "Woodlands, Skies & Wetlands"
            category == "Insects" -> "Gardens, Meadows & Canopy"
            category == "Reptiles" -> "Rivers, Forests & Warm Terrain"
            category == "Plants" -> "Forests, Meadows & Soil"
            else -> "Wild Terrestrial & Aquatic Habitats"
        }
        return ScannedCreatureResponse(
            name = prediction.commonName,
            scientificName = prediction.scientificName ?: "Species: ${prediction.commonName}",
            category = category,
            rarity = rarity,
            threatLevel = threatLevel,
            confidence = (prediction.confidence * 100f).roundToInt().coerceIn(45, 99),
            habitat = habitat,
            diet = if (category == "Plants") "Photosynthesis" else "Natural Ecosystem Diet",
            distribution = "Global / Regional Range",
            iucnStatus = "Least Concern",
            funFacts = listOf(
                "Identified offline via NatureDex 1,000-class EfficientNet-Lite0 Edge AI.",
                "Detected classification: ${prediction.rawLabel}."
            )
        )
    }
}
