package com.example.ml

import android.content.Context
import android.graphics.Bitmap
import org.tensorflow.lite.Interpreter
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel

/**
 * Fine-grained 965-species iNaturalist Bird Classifier (MobileNetV2 Quantized TFLite).
 * Runs 100% offline on-device in ~40ms with zero API key or cloud cost.
 */
object BirdSpeciesTfliteClassifier {

    private const val MODEL_FILE = "inat_bird_quant.tflite"
    private const val LABELS_FILE = "inat_bird_labels.txt"
    private const val INPUT_SIZE = 224
    private const val MIN_CONFIDENCE = 0.15f

    @Volatile
    private var interpreter: Interpreter? = null

    @Volatile
    private var labels: List<String>? = null

    data class BirdPrediction(
        val commonName: String,
        val scientificName: String,
        val confidence: Float
    )

    private fun loadModelFile(context: Context): MappedByteBuffer {
        val assetFd = context.assets.openFd(MODEL_FILE)
        FileInputStream(assetFd.fileDescriptor).use { inputStream ->
            val fileChannel = inputStream.channel
            return fileChannel.map(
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
                    val options = Interpreter.Options().apply {
                        setNumThreads(4)
                    }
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

    /**
     * Classifies a cropped bird bitmap against 965 real iNaturalist bird species.
     */
    fun classify(context: Context, bitmap: Bitmap): BirdPrediction? {
        return try {
            ensureInitialized(context)
            val tflite = interpreter ?: return null
            val labelList = labels ?: return null
            if (labelList.isEmpty()) return null

            val resized = Bitmap.createScaledBitmap(bitmap, INPUT_SIZE, INPUT_SIZE, true)
            val inputBuffer = ByteBuffer.allocateDirect(INPUT_SIZE * INPUT_SIZE * 3).apply {
                order(ByteOrder.nativeOrder())
            }

            val pixels = IntArray(INPUT_SIZE * INPUT_SIZE)
            resized.getPixels(pixels, 0, INPUT_SIZE, 0, 0, INPUT_SIZE, INPUT_SIZE)
            for (pixel in pixels) {
                inputBuffer.put(((pixel shr 16) and 0xFF).toByte())
                inputBuffer.put(((pixel shr 8) and 0xFF).toByte())
                inputBuffer.put((pixel and 0xFF).toByte())
            }
            inputBuffer.rewind()

            val outputCount = labelList.size
            val outputBuffer = Array(1) { ByteArray(outputCount) }
            tflite.run(inputBuffer, outputBuffer)

            val scores = outputBuffer[0]
            var bestIdx = -1
            var bestScore = 0f
            for (i in scores.indices) {
                val prob = (scores[i].toInt() and 0xFF) / 255.0f
                if (prob > bestScore) {
                    val rawLabel = labelList.getOrNull(i) ?: continue
                    if (!rawLabel.equals("background", ignoreCase = true)) {
                        bestScore = prob
                        bestIdx = i
                    }
                }
            }

            if (bestIdx == -1 || bestScore < MIN_CONFIDENCE) return null
            val rawLabel = labelList[bestIdx]
            val (scientificName, commonName) = parseInatLabel(rawLabel) ?: return null
            BirdPrediction(
                commonName = commonName,
                scientificName = scientificName,
                confidence = bestScore
            )
        } catch (e: Exception) {
            android.util.Log.e("NatureDex", "BirdSpeciesTfliteClassifier failed", e)
            null
        }
    }

    /**
     * Parses iNaturalist label format "Cyanocitta cristata (Blue Jay)" into
     * Pair(scientificName, commonName).
     */
    fun parseInatLabel(rawLabel: String): Pair<String, String>? {
        val trimmed = rawLabel.trim()
        if (trimmed.isEmpty() || trimmed.equals("background", ignoreCase = true)) return null
        val openIdx = trimmed.indexOf('(')
        val closeIdx = trimmed.lastIndexOf(')')
        return if (openIdx > 0 && closeIdx > openIdx) {
            val scientific = trimmed.substring(0, openIdx).trim()
            val common = trimmed.substring(openIdx + 1, closeIdx).trim()
            scientific to common.ifEmpty { scientific }
        } else {
            trimmed to trimmed
        }
    }
}
