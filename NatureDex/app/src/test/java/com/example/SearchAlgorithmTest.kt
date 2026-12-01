package com.example

import com.example.data.DefaultSpecies
import com.example.data.SpeciesSearchEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Search Engine Algorithm Slice Tests:
 * 1. Exact & Prefix matches rank above word/substring matches.
 * 2. Typo tolerance (Levenshtein distance) matches misspelled queries.
 * 3. Category filtering combines cleanly with ranked scoring.
 */
class SearchAlgorithmTest {

    private fun fakeSpecies(id: Int, name: String, sci: String, cat: String = "Animals") =
        DefaultSpecies(
            id = id,
            name = name,
            scientificName = sci,
            category = cat,
            rarity = "Common",
            threatLevel = "None",
            imageUrl = "",
            habitat = "Forest",
            diet = "Omnivore",
            distribution = "Global",
            iucnStatus = "Least Concern",
            funFacts = emptyList()
        )

    @Test
    fun testRankedOrderingExactPrefixBeforeSubstring() {
        val list = listOf(
            fakeSpecies(1, "Flying Fox", "Pteropus"),
            fakeSpecies(2, "Fox", "Vulpes"),
            fakeSpecies(3, "Fox Sparrow", "Passerella iliaca", "Birds"),
            fakeSpecies(4, "Red Fox", "Vulpes vulpes")
        )

        val ranked = SpeciesSearchEngine.rankAndFilter(list, "fox", "All")
        assertEquals(4, ranked.size)
        // Exact match "Fox" must be #1, prefix "Fox Sparrow" #2
        assertEquals("Fox", ranked[0].name)
        assertEquals("Fox Sparrow", ranked[1].name)
    }

    @Test
    fun testTypoToleranceMatching() {
        val list = listOf(
            fakeSpecies(1, "Bengal Tiger", "Panthera tigris"),
            fakeSpecies(2, "Blue Jay", "Cyanocitta cristata", "Birds")
        )

        // Misspelled "tigr" -> matches "Tiger"
        val ranked = SpeciesSearchEngine.rankAndFilter(list, "tigr", "All")
        assertTrue(ranked.any { it.name == "Bengal Tiger" })
    }

    @Test
    fun testCategoryFilterWithSearch() {
        val list = listOf(
            fakeSpecies(1, "Red Fox", "Vulpes vulpes", "Animals"),
            fakeSpecies(2, "Fox Sparrow", "Passerella iliaca", "Birds")
        )

        val birdsOnly = SpeciesSearchEngine.rankAndFilter(list, "fox", "Birds")
        assertEquals(1, birdsOnly.size)
        assertEquals("Fox Sparrow", birdsOnly[0].name)
    }
}
