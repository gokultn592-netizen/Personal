package com.example

import com.example.data.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class Phase1AlgorithmTest {

    // --- 1. Haversine Distance & Spatial Threshold Algorithm Test ---
    @Test
    fun testSpatialMovementDistanceGatekeeper() {
        val startLat = 13.0827
        val startLng = 80.2707

        // Point 1: ~45 meters away (should NOT trigger network call, distance < 100m)
        val nearLat = 13.0830
        val nearLng = 80.2709
        val distNear = calculateHaversineDistanceMeters(startLat, startLng, nearLat, nearLng)
        assertTrue("Distance should be around 40-50m", distNear in 35.0..55.0)
        assertFalse("Player moved < 100m, should NOT trigger network query", shouldTriggerNetworkQuery(distNear))

        // Point 2: ~1.5 km away (MUST trigger network query, distance >= 100m)
        val farLat = 13.0950
        val farLng = 80.2800
        val distFar = calculateHaversineDistanceMeters(startLat, startLng, farLat, farLng)
        assertTrue("Distance should be > 1000m", distFar > 1000.0)
        assertTrue("Player moved >= 100m, MUST trigger network query", shouldTriggerNetworkQuery(distFar))
    }

    // --- 2. Encounter Range Algorithm (Pokémon GO 60m radius) ---
    @Test
    fun testEncounterRangeCalculation() {
        val playerLat = 13.0827
        val playerLng = 80.2707

        // Case A: Creature 35 meters away -> IN RANGE
        val creatureNearLat = 13.0829
        val creatureNearLng = 80.2708
        val distNear = calculateHaversineDistanceMeters(playerLat, playerLng, creatureNearLat, creatureNearLng)
        assertTrue("Creature at ~35m must be within encounter range (<= 60m)", distNear <= 60.0)

        // Case B: Creature 120 meters away -> OUT OF RANGE
        val creatureFarLat = 13.0837
        val creatureFarLng = 80.2713
        val distFar = calculateHaversineDistanceMeters(playerLat, playerLng, creatureFarLat, creatureFarLng)
        assertFalse("Creature at ~120m must be out of encounter range (> 60m)", distFar <= 60.0)
    }

    // --- 3. Observation GeoJSON / Location Parsing Algorithm ---
    @Test
    fun testObservationCoordinatesExtraction() {
        // Case A: GeoJSON coordinates [longitude, latitude]
        val geoJson = ObservationGeoJson(coordinates = listOf(80.2707, 13.0827))
        val obsA = ObservationItem(
            id = 101L,
            speciesGuess = "Common Kingfisher",
            taxon = null,
            geojson = geoJson,
            location = null,
            photos = null
        )
        val latA = obsA.geojson?.coordinates?.getOrNull(1)
        val lngA = obsA.geojson?.coordinates?.getOrNull(0)
        assertEquals(13.0827, latA!!, 0.0001)
        assertEquals(80.2707, lngA!!, 0.0001)

        // Case B: Fallback string location "latitude,longitude"
        val obsB = ObservationItem(
            id = 102L,
            speciesGuess = "Peacock",
            taxon = null,
            geojson = null,
            location = "13.0827,80.2707",
            photos = null
        )
        val parts = obsB.location?.split(",")
        val latB = parts?.getOrNull(0)?.toDoubleOrNull()
        val lngB = parts?.getOrNull(1)?.toDoubleOrNull()
        assertEquals(13.0827, latB!!, 0.0001)
        assertEquals(80.2707, lngB!!, 0.0001)
    }

    // --- 4. Category Mapping Algorithm ---
    @Test
    fun testIconicTaxonCategoryMapping() {
        val testCases = mapOf(
            "Aves" to "Birds",
            "Mammalia" to "Animals",
            "Actinopterygii" to "Fish",
            "Insecta" to "Insects",
            "Arachnida" to "Insects",
            "Reptilia" to "Reptiles",
            "Amphibia" to "Reptiles",
            "Plantae" to "Plants",
            "Unknown" to "Animals"
        )

        testCases.forEach { (iconic, expected) ->
            val mapped = mapCategory(iconic)
            assertEquals("Taxon $iconic should map to $expected", expected, mapped)
        }
    }

    // --- 5. Deterministic Rarity Distribution Algorithm ---
    @Test
    fun testRarityDistribution() {
        val idLegendary = 110L // divisible by 11
        val idRare = 105L      // divisible by 5 (not 11)
        val idUncommon = 102L  // divisible by 3 (not 11, 5)
        val idCommon = 101L    // not divisible by 11, 5, 3

        assertEquals("Legendary", calculateRarity(idLegendary))
        assertEquals("Rare", calculateRarity(idRare))
        assertEquals("Uncommon", calculateRarity(idUncommon))
        assertEquals("Common", calculateRarity(idCommon))
    }

    // --- 6. TTL Cache Expiration Algorithm ---
    @Test
    fun testTtlExpirationLogic() {
        val now = 1000000L
        val ttlMs = 2 * 60 * 60 * 1000L // 2 hours
        val sighting = CachedWildlifeSighting(
            id = 1L,
            speciesName = "Crow",
            scientificName = "Corvus splendens",
            category = "Birds",
            imageUrl = "",
            rarity = "Common",
            latitude = 13.0,
            longitude = 80.0,
            observedAt = now,
            expiresAt = now + ttlMs
        )

        // 1 hour later (should NOT be expired)
        val oneHourLater = now + (1 * 60 * 60 * 1000L)
        assertFalse("Sighting at 1hr should be active", isExpired(sighting.expiresAt, oneHourLater))

        // 2.5 hours later (MUST be expired)
        val twoAndHalfHoursLater = now + (2.5 * 60 * 60 * 1000L).toLong()
        assertTrue("Sighting at 2.5hr must be expired", isExpired(sighting.expiresAt, twoAndHalfHoursLater))
    }

    // --- Helper Functions Mirroring NatureDexRepository & MapScreen ---
    private fun shouldTriggerNetworkQuery(distanceMovedMeters: Double): Boolean {
        return distanceMovedMeters >= 100.0
    }

    private fun isExpired(expiresAt: Long, currentTime: Long): Boolean {
        return expiresAt <= currentTime
    }

    private fun calculateRarity(obsId: Long): String {
        return when {
            obsId % 11L == 0L -> "Legendary"
            obsId % 5L == 0L -> "Rare"
            obsId % 3L == 0L -> "Uncommon"
            else -> "Common"
        }
    }

    private fun mapCategory(iconicName: String?): String {
        return when (iconicName) {
            "Aves" -> "Birds"
            "Mammalia" -> "Animals"
            "Actinopterygii" -> "Fish"
            "Insecta", "Arachnida" -> "Insects"
            "Reptilia", "Amphibia" -> "Reptiles"
            "Plantae" -> "Plants"
            else -> "Animals"
        }
    }

    private fun calculateHaversineDistanceMeters(
        lat1: Double, lon1: Double,
        lat2: Double, lon2: Double
    ): Double {
        val r = 6371000.0 // Earth radius in meters
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2).pow(2) +
                cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
                sin(dLon / 2).pow(2)
        val c = 2 * atan2(sqrt(a), sqrt(1 - a))
        return r * c
    }
}
