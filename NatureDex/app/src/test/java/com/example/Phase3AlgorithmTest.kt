package com.example

import com.example.ml.BirdSpeciesTfliteClassifier
import com.example.ml.GeneralSpeciesTfliteClassifier
import com.example.ml.LiveOrganismTarget
import com.example.ml.OnDeviceSpeciesClassifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase 3 Algorithm Slices & Unit Tests:
 * 1. Biological Taxonomy Mapping (Birds, Insects, Reptiles, Fish, Plants, Animals).
 * 2. Priority Selection of Biological Labels over Generic Scene Labels.
 * 3. Non-biological Fallback Safety (No Scanning Error / No Crash).
 * 4. Confidence Clamping (40%..99%).
 */
class Phase3AlgorithmTest {

    @Test
    fun testBiologicalTaxonomyMapping() {
        val butterfly = OnDeviceSpeciesClassifier.mapBiologicalLabel("Butterfly")
        assertNotNull(butterfly)
        assertEquals("Insects", butterfly!!.category)
        assertEquals("Papilionoidea", butterfly.scientificName)
        assertEquals("Uncommon", butterfly.rarity)

        val tiger = OnDeviceSpeciesClassifier.mapBiologicalLabel("tiger")
        assertNotNull(tiger)
        assertEquals("Animals", tiger!!.category)
        assertEquals("Panthera tigris", tiger.scientificName)
        assertEquals("Legendary", tiger.rarity)
        assertEquals("Endangered", tiger.iucnStatus)

        val unknown = OnDeviceSpeciesClassifier.mapBiologicalLabel("Keyboard")
        assertNull(unknown)
    }

    @Test
    fun testPrioritizesBiologicalLabelOverGenericLabel() {
        // Even if "Sky" or "Grass" has slightly higher or competing score, biological match wins
        val labels = listOf(
            "Sky" to 0.91f,
            "Branch" to 0.85f,
            "Bird" to 0.83f
        )
        val result = OnDeviceSpeciesClassifier.buildSpeciesResponse(labels)

        assertEquals("Bird", result.name)
        assertEquals("Birds", result.category)
        assertEquals("Aves", result.scientificName)
        assertEquals(83, result.confidence)
    }

    @Test
    fun testNonBiologicalFallbackDoesNotError() {
        val labels = listOf("Desk" to 0.78f, "Indoor" to 0.62f)
        val target = LiveOrganismTarget(
            trackingId = 9,
            leftNorm = 0.2f,
            topNorm = 0.2f,
            rightNorm = 0.8f,
            bottomNorm = 0.8f,
            label = "Desk",
            confidence = 0.78f
        )

        val result = OnDeviceSpeciesClassifier.buildSpeciesResponse(labels, target)

        assertEquals("Desk", result.name)
        assertEquals("Common", result.rarity)
        assertEquals(78, result.confidence)
        assertTrue(result.funFacts.isNotEmpty())
    }

    @Test
    fun testConfidenceClampingBounds() {
        val high = OnDeviceSpeciesClassifier.buildSpeciesResponse(listOf("Eagle" to 1.0f))
        assertEquals(99, high.confidence)

        val low = OnDeviceSpeciesClassifier.buildSpeciesResponse(listOf("Chair" to 0.1f))
        assertEquals(40, low.confidence)
    }

    @Test
    fun testInatBirdLabelParsingAndResponse() {
        val parsed = BirdSpeciesTfliteClassifier.parseInatLabel("Cyanocitta cristata (Blue Jay)")
        assertNotNull(parsed)
        assertEquals("Cyanocitta cristata", parsed!!.first)
        assertEquals("Blue Jay", parsed.second)

        assertNull(BirdSpeciesTfliteClassifier.parseInatLabel("background"))

        assertTrue(OnDeviceSpeciesClassifier.isAvianDetected(listOf("Bird" to 0.85f)))
        assertFalse(OnDeviceSpeciesClassifier.isAvianDetected(listOf("Flower" to 0.90f)))

        val birdResponse = OnDeviceSpeciesClassifier.buildBirdSpeciesResponse(
            BirdSpeciesTfliteClassifier.BirdPrediction(
                commonName = "Blue Jay",
                scientificName = "Cyanocitta cristata",
                confidence = 0.88f
            )
        )
        assertEquals("Blue Jay", birdResponse.name)
        assertEquals("Cyanocitta cristata", birdResponse.scientificName)
        assertEquals("Birds", birdResponse.category)
        assertEquals("Uncommon", birdResponse.rarity)
        assertEquals(88, birdResponse.confidence)
    }

    @Test
    fun testGeneralImagenetOrcaParsingAndResponse() {
        val raw = "killer whale, killer, orca, grampus, sea wolf, Orcinus orca"
        val (common, scientific) = GeneralSpeciesTfliteClassifier.parseImagenetLabel(raw)
        assertEquals("Killer Whale", common)
        assertEquals("Orcinus orca", scientific)

        val pred = GeneralSpeciesTfliteClassifier.GeneralPrediction(
            rawLabel = raw,
            commonName = common,
            scientificName = scientific,
            classIndex = 150,
            confidence = 0.89f
        )
        val response = GeneralSpeciesTfliteClassifier.toScannedCreatureResponse(pred)
        assertEquals("Killer Whale", response.name)
        assertEquals("Orcinus orca", response.scientificName)
        assertEquals("Animals", response.category)
        assertEquals("Legendary", response.rarity)
        assertEquals(89, response.confidence)
    }

    @Test
    fun testTigerAndElephantNotMisclassifiedAsInsects() {
        // "Panthera" contains "ant" and "Elephant" contains "ant" — must classify as Animals, NOT Insects
        assertEquals("Animals", GeneralSpeciesTfliteClassifier.inferCategory(294, "tiger, Panthera tigris"))
        assertEquals("Animals", GeneralSpeciesTfliteClassifier.inferCategory(386, "Indian elephant, Elephas maximus"))
        assertEquals("Insects", GeneralSpeciesTfliteClassifier.inferCategory(311, "ant, emmet, pismire"))
    }
}
