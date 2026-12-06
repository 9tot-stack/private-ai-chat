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

/**
 * Greetings, thanks and questions about the assistant itself. These go straight to the model:
 * no pre-check, no NEED_SEARCH, no search offer. "hello" must never get "I don't know".
 */
object SmallTalk {
    private val WHOLE = listOf(
        Regex("""^(?:hi|hello|hey|heya|hiya|yo|hai|helo|hallo|salam|assalamualaikum|greetings|good (?:morning|afternoon|evening|night|day))(?: there| bot| ai| friend| buddy)?$"""),
        Regex("""^(?:thanks|thank you|thank u|thx|ty|tq|ok|okay|ok thanks|nice|cool|great|awesome|lol|haha|hahaha|bye|goodbye|see you|see ya|good job|well done)(?: so much| a lot| very much)?$"""),
        Regex("""^(?:how are you|how are u|how r u|how do you do|how is it going|how's it going|hows it going|what's up|whats up|sup)(?: doing)?(?: today)?$"""),
        Regex("""^(?:help|help me|what can you do|what can u do)$"""),
    )
    private val ABOUT_YOU = listOf(
        Regex("""\b(?:who|what) (?:are|r) (?:you|u)\b"""),
        Regex("""\byour name\b"""),
        Regex("""\babout (?:yourself|your self|urself|you)$"""),
        Regex("""\bintroduce yourself\b"""),
        Regex("""\bwhat can you do\b"""),
        Regex("""\bare you (?:a |an )?(?:bot|ai|robot|human|real|person|chatgpt|offline|private)\b"""),
        Regex("""\bwho (?:made|created|built|developed|trained) you\b"""),
        Regex("""\bhow do you work\b"""),
    )

    private fun normalize(text: String) =
        text.lowercase().replace('’', '\'').replace(Regex("[^a-z0-9' ]"), " ").replace(Regex("\\s+"), " ").trim()

    fun matches(text: String): Boolean {
        val n = normalize(text)
        if (n.isEmpty()) return false
        if (n.split(' ').size > 12) return false
        return WHOLE.any { it.matches(n) } || ABOUT_YOU.any { it.containsMatchIn(n) }
    }
}

/** Decides whether the YES/NO pre-check is worth running. It only helps for questions about specific facts. */
object PrecheckFilter {
    private val TRIGGER_WORDS = Regex(
        """\b(?:who|when|which|whose|president|prime minister|minister|ceo|king|queen|leader|champion|election|elected|released|release date|version|population|rate|ranking|record|died|born|married|age of|how old)\b""",
    )

    fun shouldCheck(question: String): Boolean {
        val words = question.trim().split(Regex("\\s+"))
        val namedThing = words.drop(1).any { w -> w.firstOrNull()?.isUpperCase() == true && w.length > 1 }
        val hasNumber = question.any { it.isDigit() }
        return namedThing || hasNumber || TRIGGER_WORDS.containsMatchIn(question.lowercase())
    }
}
