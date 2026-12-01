package com.example.data

/**
 * Relevance-ranked & typo-tolerant search engine for NatureDex species.
 */
object SpeciesSearchEngine {

    /**
     * Filters by category & query, then sorts by relevance score descending.
     */
    fun rankAndFilter(
        speciesList: List<DefaultSpecies>,
        query: String,
        category: String
    ): List<DefaultSpecies> {
        val trimmed = query.trim()
        val categoryFiltered = if (category == "All") {
            speciesList
        } else {
            speciesList.filter { it.category.equals(category, ignoreCase = true) }
        }

        if (trimmed.isEmpty()) {
            return categoryFiltered
        }

        return categoryFiltered
            .mapNotNull { species ->
                val score = scoreMatch(species, trimmed)
                if (score > 0) species to score else null
            }
            .sortedWith(
                compareByDescending<Pair<DefaultSpecies, Int>> { it.second }
                    .thenBy { it.first.name.lowercase() }
            )
            .map { it.first }
    }

    /**
     * Computes relevance score (>0 means match, 0 means no match):
     * - 1000: Exact common or scientific name match
     * - 500:  Prefix match on common or scientific name
     * - 250:  Word-prefix match (e.g., "fox" matches "Red Fox" or "Flying Fox")
     * - 120:  Substring match in common or scientific name
     * - 70:   All query tokens match across name/scientificName/category/habitat
     * - 30:   Fuzzy typo match (Levenshtein distance <= 2 for query >= 4 chars)
     */
    fun scoreMatch(species: DefaultSpecies, query: String): Int {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return 1

        val name = species.name.lowercase()
        val sci = species.scientificName.lowercase()

        if (name == q || sci == q) return 1000
        if (name.startsWith(q)) return 520
        if (sci.startsWith(q)) return 500

        val nameWords = name.split(Regex("\\s+"))
        val sciWords = sci.split(Regex("\\s+"))
        if (nameWords.any { it.startsWith(q) }) return 260
        if (sciWords.any { it.startsWith(q) }) return 240

        if (name.contains(q) || sci.contains(q)) return 120

        // Multi-token match (e.g., "indian tiger" or "marine mammal")
        val tokens = q.split(Regex("\\s+")).filter { it.isNotEmpty() }
        val searchable = "$name $sci ${species.category.lowercase()} ${species.habitat.lowercase()}"
        if (tokens.size > 1 && tokens.all { searchable.contains(it) }) {
            return 70
        }

        // Typo tolerance for queries >= 4 chars
        if (q.length >= 4) {
            val maxEdits = if (q.length >= 7) 2 else 1
            val allWords = nameWords + sciWords
            if (allWords.any { word ->
                    word.length >= 3 &&
                        kotlin.math.abs(word.length - q.length) <= maxEdits &&
                        levenshteinDistance(word, q) <= maxEdits
                }
            ) {
                return 30
            }
        }

        return 0
    }

    fun levenshteinDistance(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length

        var prev = IntArray(b.length + 1) { it }
        var curr = IntArray(b.length + 1)

        for (i in 1..a.length) {
            curr[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                curr[j] = minOf(
                    curr[j - 1] + 1,
                    prev[j] + 1,
                    prev[j - 1] + cost
                )
            }
            val tmp = prev
            prev = curr
            curr = tmp
        }
        return prev[b.length]
    }
}
