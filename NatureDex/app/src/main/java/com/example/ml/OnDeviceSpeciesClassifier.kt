package com.example.ml

import android.content.Context
import android.graphics.Bitmap
import com.example.data.ScannedCreatureResponse
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.math.roundToInt

/**
 * Pure Kotlin biological taxonomy descriptor for on-device Edge AI classification.
 */
data class BiologicalTaxonProfile(
    val commonName: String,
    val scientificName: String,
    val category: String,
    val rarity: String,
    val threatLevel: String,
    val habitat: String,
    val diet: String,
    val distribution: String,
    val iucnStatus: String,
    val funFacts: List<String>,
    val isBiologicalMatch: Boolean = true
)

/**
 * Phase 3: On-Device Edge AI Species Classifier.
 * Uses ML Kit's bundled TFLite MobileNet model (~40-50ms inference, 100% offline, ₹0 cost)
 * combined with ROI target cropping and biological taxonomy mapping.
 */
object OnDeviceSpeciesClassifier {

    // Warm in-memory labeler instance to eliminate cold-start latency
    private val labeler by lazy {
        val options = ImageLabelerOptions.Builder()
            .setConfidenceThreshold(0.45f)
            .build()
        ImageLabeling.getClient(options)
    }

    /**
     * Crops the captured bitmap to the locked-on target's bounding box (with 10% padding)
     * so background clutter does not confuse the classifier.
     */
    fun cropToTarget(bitmap: Bitmap, target: LiveOrganismTarget?): Bitmap {
        if (target == null) return bitmap
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0) return bitmap

        val boxW = (target.rightNorm - target.leftNorm).coerceAtLeast(0.05f)
        val boxH = (target.bottomNorm - target.topNorm).coerceAtLeast(0.05f)
        val padX = boxW * 0.10f
        val padY = boxH * 0.10f

        val left = ((target.leftNorm - padX).coerceIn(0f, 0.95f) * w).toInt()
        val top = ((target.topNorm - padY).coerceIn(0f, 0.95f) * h).toInt()
        val right = ((target.rightNorm + padX).coerceIn(0.05f, 1f) * w).toInt()
        val bottom = ((target.bottomNorm + padY).coerceIn(0.05f, 1f) * h).toInt()

        val cropW = (right - left).coerceAtLeast(1)
        val cropH = (bottom - top).coerceAtLeast(1)

        if (cropW < 32 || cropH < 32 || left + cropW > w || top + cropH > h) {
            return bitmap
        }
        return Bitmap.createBitmap(bitmap, left, top, cropW, cropH)
    }

    /**
     * Two-stage Edge AI classification:
     * 1) Runs 1,000-class EfficientNet-Lite0 TFLite on the cropped target (detects Killer Whale/Orca,
     *    Monarch Butterfly, Tiger, Reptiles, Fish, Birds, Plants, etc.).
     * 2) Only if Stage 1 (or ML Kit fallback) identifies a Bird, runs the 965-species
     *    iNaturalist Bird TFLite model to refine exact bird species (e.g. Blue Jay).
     */
    suspend fun classify(
        context: Context,
        bitmap: Bitmap,
        primaryTarget: LiveOrganismTarget? = null
    ): ScannedCreatureResponse = suspendCancellableCoroutine { cont ->
        val cropped = cropToTarget(bitmap, primaryTarget)

        // Stage 1: Fine-grained 1,000-class EfficientNet-Lite0
        val generalPred = GeneralSpeciesTfliteClassifier.classify(context, cropped)
        if (generalPred != null) {
            val generalCategory = GeneralSpeciesTfliteClassifier.inferCategory(
                generalPred.classIndex,
                generalPred.rawLabel
            )
            if (generalCategory == "Birds") {
                val birdPred = BirdSpeciesTfliteClassifier.classify(context, cropped)
                if (birdPred != null) {
                    if (cont.isActive) cont.resume(buildBirdSpeciesResponse(birdPred))
                    return@suspendCancellableCoroutine
                }
            }
            if (cont.isActive) cont.resume(GeneralSpeciesTfliteClassifier.toScannedCreatureResponse(generalPred))
            return@suspendCancellableCoroutine
        }

        // Stage 2 Fallback: ML Kit Image Labeling if EfficientNet confidence was below threshold
        val inputImage = InputImage.fromBitmap(cropped, 0)
        labeler.process(inputImage)
            .addOnSuccessListener { labels ->
                val scoredLabels = labels.map { it.text to it.confidence }
                val birdPrediction = if (isAvianDetected(scoredLabels)) {
                    BirdSpeciesTfliteClassifier.classify(context, cropped)
                } else {
                    null
                }

                val response = if (birdPrediction != null) {
                    buildBirdSpeciesResponse(birdPrediction)
                } else {
                    buildSpeciesResponse(scoredLabels, primaryTarget)
                }
                if (cont.isActive) cont.resume(response)
            }
            .addOnFailureListener {
                val fallbackLabel = primaryTarget?.label ?: "Wild Organism"
                val fallbackConf = primaryTarget?.confidence ?: 0.65f
                val response = buildSpeciesResponse(listOf(fallbackLabel to fallbackConf), primaryTarget)
                if (cont.isActive) cont.resume(response)
            }
    }

    fun isAvianDetected(scoredLabels: List<Pair<String, Float>>): Boolean {
        val avianKeywords = setOf(
            "bird", "beak", "feather", "wing", "sparrow", "pigeon", "crow",
            "owl", "eagle", "hawk", "duck", "parrot", "peacock", "swan",
            "flamingo", "penguin", "seagull", "jay", "songbird", "finch"
        )
        return scoredLabels.any { (label, _) ->
            label.trim().lowercase() in avianKeywords
        }
    }

    fun buildBirdSpeciesResponse(prediction: BirdSpeciesTfliteClassifier.BirdPrediction): ScannedCreatureResponse {
        val rarity = when {
            prediction.confidence >= 0.75f && prediction.commonName.contains("Eagle", ignoreCase = true) -> "Legendary"
            prediction.commonName.contains("Owl", ignoreCase = true) ||
                prediction.commonName.contains("Hawk", ignoreCase = true) ||
                prediction.commonName.contains("Peafowl", ignoreCase = true) -> "Rare"
            prediction.commonName.contains("Jay", ignoreCase = true) ||
                prediction.commonName.contains("Kingfisher", ignoreCase = true) ||
                prediction.commonName.contains("Woodpecker", ignoreCase = true) -> "Uncommon"
            else -> "Common"
        }
        return ScannedCreatureResponse(
            name = prediction.commonName,
            scientificName = prediction.scientificName,
            category = "Birds",
            rarity = rarity,
            threatLevel = "None",
            confidence = (prediction.confidence * 100f).roundToInt().coerceIn(50, 99),
            habitat = "Woodlands, Parks & Canopy",
            diet = "Seeds, Insects, Berries & Nuts",
            distribution = "Wild Avian Range",
            iucnStatus = "Least Concern",
            funFacts = listOf(
                "Identified offline via NatureDex 965-species iNaturalist Bird TFLite model.",
                "Scientific classification: ${prediction.scientificName}."
            )
        )
    }

    /**
     * Pure Kotlin algorithm slice: selects the best biological label from Edge AI predictions
     * and maps it to a structured ScannedCreatureResponse.
     */
    fun buildSpeciesResponse(
        scoredLabels: List<Pair<String, Float>>,
        primaryTarget: LiveOrganismTarget? = null
    ): ScannedCreatureResponse {
        val genericLabels = setOf("animal", "wildlife", "mammal", "pet", "organism")
        val sorted = scoredLabels.sortedByDescending { it.second }
        val specificMatch = sorted.firstNotNullOfOrNull { (label, conf) ->
            if (label.trim().lowercase() in genericLabels) null
            else mapBiologicalLabel(label)?.let { profile -> profile to conf }
        }
        val biologicalMatch = specificMatch ?: sorted.firstNotNullOfOrNull { (label, conf) ->
            mapBiologicalLabel(label)?.let { profile -> profile to conf }
        }

        if (biologicalMatch != null) {
            val (profile, conf) = biologicalMatch
            return ScannedCreatureResponse(
                name = profile.commonName,
                scientificName = profile.scientificName,
                category = profile.category,
                rarity = profile.rarity,
                threatLevel = profile.threatLevel,
                confidence = (conf * 100f).roundToInt().coerceIn(50, 99),
                habitat = profile.habitat,
                diet = profile.diet,
                distribution = profile.distribution,
                iucnStatus = profile.iucnStatus,
                funFacts = profile.funFacts
            )
        }

        // Fallback if no known wildlife label matched (e.g. indoor test object)
        val topPair = scoredLabels.maxByOrNull { it.second }
        val topLabel = topPair?.first ?: primaryTarget?.label ?: "Unidentified Specimen"
        val topConf = ((topPair?.second ?: primaryTarget?.confidence ?: 0.60f) * 100f)
            .roundToInt()
            .coerceIn(40, 95)

        return ScannedCreatureResponse(
            name = topLabel,
            scientificName = "Specimen ($topLabel)",
            category = "Animals",
            rarity = "Common",
            threatLevel = "None",
            confidence = topConf,
            habitat = "Local Field Environment",
            diet = "Omnivorous / Varied",
            distribution = "Regional Observation",
            iucnStatus = "Least Concern",
            funFacts = listOf(
                "Classified 100% on-device via NatureDex Edge AI.",
                "Point camera at birds, insects, mammals, or plants for exact biological taxonomy."
            )
        )
    }

    /**
     * Maps raw ML Kit / TFLite labels to structured biological taxonomy profiles.
     */
    fun mapBiologicalLabel(rawLabel: String): BiologicalTaxonProfile? {
        val key = rawLabel.trim().lowercase()
        return when {
            key in setOf("bird", "sparrow", "pigeon", "crow", "owl", "eagle", "hawk", "duck", "parrot", "peacock", "swan", "flamingo", "penguin", "seagull") ->
                BiologicalTaxonProfile(
                    commonName = rawLabel.replaceFirstChar { it.uppercase() },
                    scientificName = when (key) {
                        "owl" -> "Strigiformes"
                        "eagle" -> "Aquila"
                        "duck" -> "Anatidae"
                        "parrot" -> "Psittaciformes"
                        "peacock" -> "Pavo cristatus"
                        "pigeon" -> "Columba livia"
                        "crow" -> "Corvus"
                        else -> "Aves"
                    },
                    category = "Birds",
                    rarity = if (key in setOf("owl", "eagle", "peacock", "hawk")) "Rare" else "Common",
                    threatLevel = if (key in setOf("eagle", "hawk")) "Low" else "None",
                    habitat = "Trees, Parks & Wetlands",
                    diet = "Seeds, Insects & Nectar",
                    distribution = "Widespread",
                    iucnStatus = "Least Concern",
                    funFacts = listOf(
                        "Classified offline via on-device Edge AI.",
                        "Birds possess hollow bones that make flight energy-efficient."
                    )
                )

            key in setOf("butterfly", "moth", "insect", "bee", "wasp", "dragonfly", "beetle", "ant", "grasshopper", "cricket", "ladybug", "spider", "arachnid") ->
                BiologicalTaxonProfile(
                    commonName = rawLabel.replaceFirstChar { it.uppercase() },
                    scientificName = when (key) {
                        "butterfly" -> "Papilionoidea"
                        "moth" -> "Lepidoptera"
                        "bee" -> "Anthophila"
                        "dragonfly" -> "Anisoptera"
                        "beetle" -> "Coleoptera"
                        "spider", "arachnid" -> "Araneae"
                        "ant" -> "Formicidae"
                        else -> "Insecta"
                    },
                    category = "Insects",
                    rarity = if (key in setOf("butterfly", "dragonfly")) "Uncommon" else "Common",
                    threatLevel = if (key in setOf("wasp", "bee", "spider")) "Low" else "None",
                    habitat = "Gardens, Meadows & Foliage",
                    diet = "Nectar, Pollen or Small Prey",
                    distribution = "Global Terrestrial",
                    iucnStatus = "Least Concern",
                    funFacts = listOf(
                        "Classified offline via on-device Edge AI.",
                        "Insects make up over 75% of all known animal species on Earth."
                    )
                )

            key in setOf("fish", "goldfish", "shark", "salmon", "koi", "aquatic") ->
                BiologicalTaxonProfile(
                    commonName = rawLabel.replaceFirstChar { it.uppercase() },
                    scientificName = "Actinopterygii",
                    category = "Fish",
                    rarity = "Uncommon",
                    threatLevel = if (key == "shark") "High" else "None",
                    habitat = "Freshwater & Marine Ecosystems",
                    diet = "Plankton, Algae & Aquatic Prey",
                    distribution = "Aquatic Habitats",
                    iucnStatus = "Least Concern",
                    funFacts = listOf(
                        "Classified offline via on-device Edge AI.",
                        "Most fish breathe dissolved oxygen through specialized gill filaments."
                    )
                )

            key in setOf("reptile", "snake", "lizard", "gecko", "turtle", "tortoise", "crocodile", "frog", "amphibian", "iguana", "chameleon") ->
                BiologicalTaxonProfile(
                    commonName = rawLabel.replaceFirstChar { it.uppercase() },
                    scientificName = when (key) {
                        "snake" -> "Serpentes"
                        "turtle", "tortoise" -> "Testudines"
                        "frog" -> "Anura"
                        "gecko" -> "Gekkota"
                        "chameleon" -> "Chamaeleonidae"
                        else -> "Reptilia"
                    },
                    category = "Reptiles",
                    rarity = if (key in setOf("chameleon", "turtle", "snake")) "Rare" else "Uncommon",
                    threatLevel = if (key in setOf("snake", "crocodile")) "Medium" else "None",
                    habitat = "Warm Rocks, Shrubs & Wetlands",
                    diet = "Insects, Small Prey or Vegetation",
                    distribution = "Temperate & Tropical Regions",
                    iucnStatus = "Least Concern",
                    funFacts = listOf(
                        "Classified offline via on-device Edge AI.",
                        "Reptiles are ectothermic and regulate body temperature using sunlight."
                    )
                )

            key in setOf("flower", "plant", "tree", "leaf", "rose", "lotus", "sunflower", "fern", "cactus", "orchid", "mushroom", "fungus", "herb", "moss") ->
                BiologicalTaxonProfile(
                    commonName = rawLabel.replaceFirstChar { it.uppercase() },
                    scientificName = when (key) {
                        "flower", "rose", "orchid", "sunflower" -> "Angiospermae"
                        "mushroom", "fungus" -> "Fungi"
                        "cactus" -> "Cactaceae"
                        "fern" -> "Polypodiopsida"
                        else -> "Plantae"
                    },
                    category = "Plants",
                    rarity = if (key in setOf("orchid", "lotus")) "Rare" else "Common",
                    threatLevel = "None",
                    habitat = "Forests, Gardens & Soil",
                    diet = "Photosynthesis (Autotroph)",
                    distribution = "Widespread Flora",
                    iucnStatus = "Least Concern",
                    funFacts = listOf(
                        "Classified offline via on-device Edge AI.",
                        "Flowering plants produce oxygen and support pollinators worldwide."
                    )
                )

            key in setOf("dog", "cat", "mammal", "animal", "wildlife", "cow", "goat", "sheep", "horse", "monkey", "squirrel", "rabbit", "deer", "fox", "bear", "elephant", "tiger", "lion", "pet") ->
                BiologicalTaxonProfile(
                    commonName = rawLabel.replaceFirstChar { it.uppercase() },
                    scientificName = when (key) {
                        "dog" -> "Canis lupus familiaris"
                        "cat" -> "Felis catus"
                        "elephant" -> "Elephas maximus"
                        "tiger" -> "Panthera tigris"
                        "lion" -> "Panthera leo"
                        "squirrel" -> "Sciuridae"
                        "monkey" -> "Primates"
                        "deer" -> "Cervidae"
                        else -> "Mammalia"
                    },
                    category = "Animals",
                    rarity = when (key) {
                        "tiger", "lion", "elephant" -> "Legendary"
                        "deer", "fox", "monkey" -> "Rare"
                        "squirrel", "rabbit" -> "Uncommon"
                        else -> "Common"
                    },
                    threatLevel = if (key in setOf("tiger", "lion", "bear")) "Deadly" else "None",
                    habitat = "Terrestrial & Urban Ecosystems",
                    diet = "Omnivorous / Herbivorous",
                    distribution = "Regional Fauna",
                    iucnStatus = if (key in setOf("tiger", "elephant")) "Endangered" else "Least Concern",
                    funFacts = listOf(
                        "Classified offline via on-device Edge AI.",
                        "Mammals are warm-blooded vertebrates that nourish their young."
                    )
                )

            else -> null
        }
    }
}
