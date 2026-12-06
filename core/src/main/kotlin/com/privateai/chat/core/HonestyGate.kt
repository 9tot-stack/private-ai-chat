package com.privateai.chat.core

/**
 * Layer 1 of the honesty system: a gate in code that runs BEFORE the model sees the question.
 *
 * If a question needs fresh information (prices, news, weather, scores, "today"...), the model is
 * never asked, because a small offline model would guess. Matching is whole-word and
 * case-insensitive, and a few science phrases are excluded ("electric current" is not news).
 */
object HonestyGate {

    private val FRESH_WORDS = listOf(
        "today", "tonight", "yesterday", "tomorrow",
        "price", "prices", "cost now", "exchange rate", "stock price", "share price",
        "news", "headline", "headlines",
        "weather", "forecast", "temperature outside",
        "score", "scores", "match result", "who won", "winner of",
        "latest", "current", "currently", "right now", "this week", "this month", "this year",
        "recent", "recently", "breaking news", "live score",
    )

    /** Phrases where a fresh-info word means something timeless. */
    private val EXCLUSIONS = listOf(
        "electric current", "electrical current", "alternating current", "direct current",
        "ocean current", "ocean currents", "current density", "current flow", "eddy current", "eddy currents",
        "credit score", "z score", "musical score",
    )

    private val LOCATION_WORDS = listOf(
        "near me", "nearby", "close to me", "around me", "closest", "nearest",
        "where am i", "my location", "around here", "near here",
    )

    private fun normalize(text: String): String =
        " " + text.lowercase().replace(Regex("[^a-z0-9' -]"), " ").replace(Regex("\\s+"), " ").trim() + " "

    private fun containsPhrase(normalized: String, phrase: String): Boolean =
        normalized.contains(" $phrase ")

    /** True if the question asks for information that changes over time. */
    fun needsFreshInfo(question: String): Boolean {
        var n = normalize(question)
        for (ex in EXCLUSIONS) n = n.replace(" $ex ", " ")
        return FRESH_WORDS.any { containsPhrase(n, it) }
    }

    /** True if the question can only be answered with the user's location. */
    fun needsLocation(question: String): Boolean {
        val n = normalize(question)
        return LOCATION_WORDS.any { containsPhrase(n, it) }
    }
}
