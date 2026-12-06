package com.privateai.chat.core

/** Locked prompts. Nothing here can be changed by the user. */
object Prompt {
    /** The locked system prompt, exactly as specified. */
    const val SYSTEM_PROMPT =
        "You are a helpful assistant. If you don't know, say I don't know. " +
            "Do not guess dates, prices, news, or names. " +
            "If the question needs new information, output NEED_SEARCH."

    /** Who the assistant is. Added after the locked prompt so "who are you?" gets a real answer. */
    const val IDENTITY =
        "\n\nYou are Private AI Chat, a friendly assistant that runs fully offline on the user's phone. " +
            "Chats stay on the phone and are never sent anywhere. Reply in English. Keep replies clear and short."

    /**
     * Used for small talk and when the user taps "Answer anyway". Same honesty rules, but without the
     * NEED_SEARCH instruction, which small models otherwise output for almost anything.
     */
    const val ANSWER_SYSTEM =
        "You are a helpful assistant. If you don't know, say I don't know. " +
            "Do not guess dates, prices, news, or names."

    /** Short yes/no pre-check. Small models answer YES/NO more reliably than they remember a tag. */
    const val CHECK_SYSTEM = "You classify questions. Answer with only YES or NO."

    fun checkQuestion(question: String) =
        "Is this question about recent events, prices or people? Answer YES or NO.\nQuestion: $question"

    const val SEARCH_SYSTEM =
        "You are a helpful assistant. Answer the question using only the search results below. " +
            "If the results do not contain the answer, say I don't know. Keep the answer short. " +
            "Do not invent facts, dates, prices or names."

    /** Rough token estimate for budgeting history (about 3.5 characters per token for English). */
    fun estimateTokens(text: String): Int = text.length / 3 + 4
}

data class Turn(val user: String, val assistant: String)

/**
 * Formats prompts in Qwen3's ChatML format with thinking switched off.
 * Thinking is disabled the same way Qwen's own template does it (enable_thinking=false):
 * the assistant turn starts with an empty think block.
 */
object QwenFormat {
    private const val START = "<|im_start|>"
    private const val END = "<|im_end|>"
    const val NO_THINK_PREFIX = "<think>\n\n</think>\n\n"

    fun fromMessages(messages: List<PromptMessage>): String = buildString {
        for (m in messages) append(START).append(m.role).append('\n').append(m.content).append(END).append('\n')
        append(START).append("assistant\n").append(NO_THINK_PREFIX)
    }

    /** system + history + question as role messages, for any model's chat template. */
    fun messages(system: String, history: List<Turn>, question: String): List<PromptMessage> = buildList {
        add(PromptMessage("system", system))
        for (t in history) { add(PromptMessage("user", t.user)); add(PromptMessage("assistant", t.assistant)) }
        add(PromptMessage("user", question))
    }

    fun build(system: String, history: List<Turn>, question: String): String = buildString {
        append(START).append("system\n").append(system).append(END).append('\n')
        for (t in history) {
            append(START).append("user\n").append(t.user).append(END).append('\n')
            append(START).append("assistant\n").append(t.assistant).append(END).append('\n')
        }
        append(START).append("user\n").append(question).append(END).append('\n')
        append(START).append("assistant\n").append(NO_THINK_PREFIX)
    }

    /**
     * Keeps the newest turns that fit in [tokenBudget]. Older turns are dropped first.
     */
    fun fitHistory(history: List<Turn>, tokenBudget: Int): List<Turn> {
        var used = 0
        val kept = ArrayDeque<Turn>()
        for (t in history.asReversed()) {
            val cost = Prompt.estimateTokens(t.user) + Prompt.estimateTokens(t.assistant) + 10
            if (used + cost > tokenBudget) break
            used += cost
            kept.addFirst(t)
        }
        return kept.toList()
    }
}
