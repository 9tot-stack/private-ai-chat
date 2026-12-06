package com.privateai.chat.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

@Serializable
data class MemoryNote(val id: Long, val text: String, val createdAt: Long)

/**
 * Removes small talk and noise before facts are extracted.
 * Trash: greetings, "ok", "haha", "thanks", "bye", times like "pukul 3.50pm", dates, repeats.
 */
object TrashFilter {
    private val TRASH = setOf(
        "hi", "hello", "hey", "yo", "ok", "okay", "k", "kk", "okey", "haha", "hehe", "lol", "lmao",
        "thanks", "thank you", "thx", "ty", "tq", "bye", "goodbye", "see you", "good night", "good morning",
        "good afternoon", "good evening", "yes", "no", "yeah", "yep", "yup", "nope", "hmm", "hm", "wow",
        "nice", "cool", "sure", "great", "alright", "fine", "noted",
    )

    private val TIME_PATTERNS = listOf(
        // "pukul 3.50pm", "jam 3", "at 3:50 pm"
        Regex("""\b(?:pukul|jam|at|around)\s*\d{1,2}(?:[.:]\d{2})?\s*(?:am|pm|a\.m\.|p\.m\.)?(?=\W|$)""", RegexOption.IGNORE_CASE),
        Regex("""\b\d{1,2}[.:]\d{2}\s*(?:am|pm|a\.m\.|p\.m\.)?(?=\W|$)""", RegexOption.IGNORE_CASE),
        Regex("""\b\d{1,2}\s*(?:am|pm|a\.m\.|p\.m\.)(?=\W|$)""", RegexOption.IGNORE_CASE),
        Regex("""\b\d{1,2}[/-]\d{1,2}(?:[/-]\d{2,4})?\b"""),
        Regex("""\b(?:today|tonight|yesterday|tomorrow|now|just now|this morning)\b""", RegexOption.IGNORE_CASE),
    )

    fun stripTimestamps(text: String): String {
        var t = text
        for (r in TIME_PATTERNS) t = t.replace(r, " ")
        return t.replace(Regex("\\s+"), " ").trim()
    }

    fun isTrash(text: String): Boolean {
        val t = text.lowercase().replace(Regex("[^a-z ]"), " ").replace(Regex("\\s+"), " ").trim()
        if (t.length < 3) return true
        if (t in TRASH) return true
        if (Regex("^(ha|he|hi|lo|l)+$").matches(t.replace(" ", ""))) return true
        // Messages made only of trash words, e.g. "ok thanks bye".
        return t.split(' ').all { it in TRASH }
    }
}

/**
 * Rule-based extraction of important facts. Rules are used instead of the AI model because they are
 * predictable, cost no battery, and never invent facts.
 */
object FactExtractor {
    private val IGNORE = RegexOption.IGNORE_CASE
    private val VAGUE_OBJECTS = setOf("it", "that", "this", "them", "you", "him", "her", "so", "too", "very much")

    /** "I want to ..." only counts as a goal for long-term verbs, not "I want to eat". */
    private val GOAL_VERBS = setOf(
        "learn", "become", "build", "start", "create", "launch", "finish", "make", "improve", "save",
        "buy", "move", "study", "open", "write", "publish", "sell", "grow", "get", "be", "travel",
    )

    private data class Rule(val regex: Regex, val format: (MatchResult) -> String?)

    private val RULES = listOf(
        Rule(Regex("""^(?:my name is|call me|i am called|i'm called)\s+([a-z][a-z' -]{0,30})$""", IGNORE)) {
            "Name is " + it.groupValues[1].trim().split(' ').joinToString(" ") { w -> w.replaceFirstChar(Char::uppercase) }
        },
        Rule(Regex("""^(?:i work as|i am working as|i'm working as|my job is)\s+(?:an?\s+)?(.+)$""", IGNORE)) {
            "Works as " + it.groupValues[1]
        },
        Rule(Regex("""^i work (?:at|for)\s+(.+)$""", IGNORE)) { "Works at " + it.groupValues[1] },
        Rule(Regex("""^(?:i am|i'm|im)\s+(?:an?\s+)((?:[a-z]+\s+)?(?:developer|engineer|programmer|designer|teacher|student|doctor|nurse|lawyer|accountant|manager|writer|artist|driver|chef|farmer|founder|freelancer|entrepreneur|scientist|researcher|lecturer|photographer|consultant|analyst|technician|mechanic|seller|trader))$""", IGNORE)) {
            "Works as " + it.groupValues[1]
        },
        Rule(Regex("""^i (?:have|got|own)\s+(?:an?\s+|my\s+)?(.+?\bproject\b.*)$""", IGNORE)) { "Has " + it.groupValues[1] },
        Rule(Regex("""^my project is\s+(.+)$""", IGNORE)) { "Project: " + it.groupValues[1] },
        Rule(Regex("""^(?:i am|i'm|im)\s+(?:building|making|developing|creating|working on)\s+(.+)$""", IGNORE)) {
            "Is building " + it.groupValues[1]
        },
        Rule(Regex("""^(.{2,40}?)\s+is\s+(?:my\s+)?(?:number|no\.?|#)\s*(?:1|one)$""", IGNORE)) {
            it.groupValues[1].replaceFirstChar(Char::uppercase) + " is number 1"
        },
        Rule(Regex("""^(.{2,40}?)\s+is\s+my\s+(?:top\s+|main\s+|first\s+)?priority$""", IGNORE)) {
            it.groupValues[1].replaceFirstChar(Char::uppercase) + " is a top priority"
        },
        Rule(Regex("""^i prefer\s+(.+)$""", IGNORE)) { "Prefers " + it.groupValues[1] },
        Rule(Regex("""^i (?:really\s+)?(?:don't like|do not like|dislike|hate|can't stand|cannot stand)\s+(.+)$""", IGNORE)) {
            "Dislikes " + it.groupValues[1]
        },
        Rule(Regex("""^i (?:really\s+)?(?:like|love|enjoy)\s+(.+)$""", IGNORE)) { "Likes " + it.groupValues[1] },
        Rule(Regex("""^my (?:goal|dream|target) is\s+(?:to\s+)?(.+)$""", IGNORE)) { "Goal: " + it.groupValues[1] },
        Rule(Regex("""^i (?:want|wanna|would like|hope)\s+to\s+([a-z]+)\b(.*)$""", IGNORE)) {
            val verb = it.groupValues[1].lowercase()
            if (verb in GOAL_VERBS) "Goal: $verb${it.groupValues[2]}" else null
        },
        Rule(Regex("""^(?:i am|i'm|im|i)\s+(?:planning|plan|going)\s+to\s+(.+)$""", IGNORE)) {
            val rest = it.groupValues[1]
            val verb = rest.substringBefore(' ').lowercase()
            if (verb in GOAL_VERBS || rest.split(' ').size >= 3) "Plans to $rest" else null
        },
    )

    private val CLAUSE_SPLIT = Regex("""[.!?;\n]+|,\s*|\s+but\s+|\s+and\s+(?=(?:i|i'm|my|im)\b)""", IGNORE)

    fun extract(message: String): List<String> {
        val cleaned = TrashFilter.stripTimestamps(message)
        if (TrashFilter.isTrash(cleaned)) return emptyList()
        val facts = mutableListOf<String>()
        for (raw in cleaned.split(CLAUSE_SPLIT)) {
            val clause = raw.trim().trimEnd('.', '!', '?', ',').replace(Regex("\\s+"), " ")
            if (clause.length < 4 || TrashFilter.isTrash(clause)) continue
            for (rule in RULES) {
                val m = rule.regex.matchEntire(clause) ?: continue
                val obj = m.groupValues.getOrNull(1)?.trim()?.lowercase().orEmpty()
                if (obj in VAGUE_OBJECTS) break
                val fact = rule.format(m)?.trim()?.take(100)
                if (!fact.isNullOrBlank()) facts += fact
                break
            }
        }
        return facts.distinctBy { it.lowercase() }
    }
}

/**
 * Important-only memory for the single chat.
 * - Only short facts are stored, never full chat text.
 * - Each fact needs the user's approval ("Remember this?") before it is saved.
 * - Notes expire 30 days after they were saved.
 * - Stored encrypted through [SecureStore].
 */
class MemoryManager(
    private val store: SecureStore,
    private val clock: Clock = Clock { System.currentTimeMillis() },
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val serializer = ListSerializer(MemoryNote.serializer())
    private var notes: MutableList<MemoryNote> = load()

    private fun load(): MutableList<MemoryNote> =
        store.read(FILE)?.let { runCatching { json.decodeFromString(serializer, it) }.getOrNull() }?.toMutableList()
            ?: mutableListOf()

    private fun persist() {
        if (notes.isEmpty()) store.delete(FILE) else store.write(FILE, json.encodeToString(serializer, notes))
    }

    /** Deletes notes older than 30 days. Called before every read. */
    fun purgeExpired() {
        val cutoff = clock.now() - RETENTION_MS
        if (notes.removeAll { it.createdAt < cutoff }) persist()
    }

    fun notes(): List<MemoryNote> { purgeExpired(); return notes.toList() }

    /** Facts in [message] that are worth asking about (new, important, not trash). */
    fun candidates(message: String): List<String> {
        val known = notes().map { it.text.lowercase() }.toSet()
        return FactExtractor.extract(message).filter { it.lowercase() !in known }
    }

    /** Saves approved facts. */
    fun save(facts: List<String>) {
        purgeExpired()
        val now = clock.now()
        for (f in facts) {
            if (notes.any { it.text.equals(f, ignoreCase = true) }) continue
            val id = maxOf(now, (notes.maxOfOrNull { it.id } ?: 0L) + 1)
            notes += MemoryNote(id = id, text = f, createdAt = now)
        }
        persist()
    }

    enum class AddResult { ADDED, EMPTY, DUPLICATE }

    /**
     * A note typed in by the user on the Memory page. Same rules as approved facts: encrypted,
     * expires after 30 days, can be deleted on its own, wiped by Clear Chat.
     */
    fun addManual(text: String): AddResult {
        val clean = text.replace(Regex("\\s+"), " ").trim().take(MAX_NOTE_LENGTH)
        if (clean.isEmpty()) return AddResult.EMPTY
        purgeExpired()
        if (notes.any { it.text.equals(clean, ignoreCase = true) }) return AddResult.DUPLICATE
        val now = clock.now()
        val id = maxOf(now, (notes.maxOfOrNull { it.id } ?: 0L) + 1)
        notes += MemoryNote(id = id, text = clean, createdAt = now)
        persist()
        return AddResult.ADDED
    }

    fun delete(id: Long) { if (notes.removeAll { it.id == id }) persist() }

    fun clearAll() { notes.clear(); store.delete(FILE) }

    /** Memory block added after the locked system prompt. Empty if there is nothing to remember. */
    fun promptContext(): String {
        val active = notes()
        if (active.isEmpty()) return ""
        return "\n\nNotes about the user from the last 30 days (use only if relevant):\n" +
            active.joinToString("\n") { "- User: " + it.text }
    }

    companion object {
        const val FILE = "memory.json"
        const val MAX_NOTE_LENGTH = 200
        const val RETENTION_MS = 30L * 24 * 60 * 60 * 1000
    }
}
