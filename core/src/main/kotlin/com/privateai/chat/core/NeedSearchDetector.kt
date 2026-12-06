package com.privateai.chat.core

/**
 * Layer 2 of the honesty system: the locked system prompt tells the model to output NEED_SEARCH when
 * it is not sure. This class watches the streamed output and catches the tag, so the user never sees
 * it and never sees a half-written guess before it.
 *
 * Text that might be the start of the tag is held back until it is clear.
 */
class NeedSearchDetector {
    private val raw = StringBuilder()

    var triggered = false
        private set

    /** Text that is safe to show so far. */
    var visible: String = ""
        private set

    /** Feed one streamed piece. Returns false once the tag has been seen (stop generating). */
    fun feed(piece: String): Boolean {
        if (triggered) return false
        raw.append(piece)
        val text = raw.toString()
        if (TAGS.any { text.contains(it, ignoreCase = true) }) {
            triggered = true
            visible = ""
            return false
        }
        visible = cleanThinking(text.dropLast(heldBackLength(text)))
        // While the whole answer so far could still become the tag, show nothing.
        if (couldBecomeTag(text.trimStart())) visible = ""
        return true
    }

    /** Final text once generation ended. */
    fun finish(): String = if (triggered) "" else cleanThinking(raw.toString()).trim()

    private fun heldBackLength(text: String): Int {
        // Longest suffix of text that is a prefix of a tag.
        val upper = text.uppercase()
        var best = 0
        for (tag in TAGS) {
            for (len in minOf(tag.length - 1, upper.length) downTo 1) {
                if (upper.endsWith(tag.substring(0, len))) { best = maxOf(best, len); break }
            }
        }
        return best
    }

    private fun couldBecomeTag(text: String): Boolean {
        if (text.isEmpty()) return true
        val upper = text.uppercase()
        return TAGS.any { it.startsWith(upper) }
    }

    companion object {
        val TAGS = listOf("NEED_SEARCH", "NEED SEARCH", "NEEDSEARCH")

        private val THINK_BLOCK = Regex("<think>[\\s\\S]*?(</think>|$)")
        private val CHANNEL_BLOCK = Regex("<\\|channel>[\\s\\S]*?(<channel\\|>|$)")

        /** Thinking mode is switched off, but strip any stray reasoning (Qwen or Gemma style) just in case. */
        fun cleanThinking(text: String): String =
            text.replace(THINK_BLOCK, "").replace("</think>", "").replace(CHANNEL_BLOCK, "").replace("<channel|>", "").trimStart()
    }
}
