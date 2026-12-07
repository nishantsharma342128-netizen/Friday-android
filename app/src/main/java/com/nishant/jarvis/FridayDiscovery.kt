package com.nishant.jarvis

import org.json.JSONArray
import java.util.Locale

/** Public YouTube autocomplete in the IN region. No API key or user login. */
object FridayDiscovery {
    val seeds = listOf("phone se coding", "python coding hindi", "ai coding tools 2026", "mobile app development hindi")
    /** Blocking network work; call from worker thread only. Partial failures don't hide useful results. */
    fun refresh(): List<TrendClue> {
        val found = mutableListOf<TrendClue>()
        var failures = 0
        for (seed in seeds) {
            try {
                val url = FridayCore.autocompleteUrl(seed)
                val response = Net.get(url)
                found += FridayCore.parseSuggestions(response, seed, System.currentTimeMillis())
            } catch (_: Exception) { failures++ }
        }
        if (failures == seeds.size) throw IllegalStateException("YouTube suggestions unavailable; check your connection and retry")
        // Unique, niche-filtered, without popularity or recency claims about the videos themselves.
        val niche = Regex("coding|python|programming|android|app develop|mobile|ai coding", RegexOption.IGNORE_CASE)
        return found.filter { niche.containsMatchIn(it.topic) }.distinctBy { it.topic.lowercase(Locale.ROOT) }.take(16)
    }
}
