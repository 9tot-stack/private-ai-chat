package com.privateai.chat.core

import kotlinx.serialization.Serializable

@Serializable
enum class Role { USER, ASSISTANT }

@Serializable
enum class MessageKind {
    /** Normal offline answer from the model. Used as chat history for the next prompt. */
    NORMAL,
    /** Answer built from web search results. Also used as history. */
    SEARCH_ANSWER,
    /** App-written message (honesty gate, errors). Never sent to the model. */
    NOTICE,
    /** "Remember this?" card. Never sent to the model. */
    MEMORY_PROMPT,
}

@Serializable
enum class ActionType { SEARCH_YES, SEARCH_NO, ANSWER_ANYWAY, LOCATION_YES, LOCATION_NO, REMEMBER_YES, REMEMBER_NO }

@Serializable
data class ChatMessage(
    val id: Long,
    val role: Role,
    val text: String,
    val kind: MessageKind = MessageKind.NORMAL,
    val sources: List<SearchResult> = emptyList(),
    /** Buttons shown under the message. Cleared once one is tapped. */
    val actions: List<ActionType> = emptyList(),
    /** The user question that the buttons refer to. */
    val question: String? = null,
    /** Facts waiting for approval on a MEMORY_PROMPT card. */
    val facts: List<String> = emptyList(),
)

enum class Busy { IDLE, THINKING, SEARCHING, WRITING }

data class ChatState(
    val messages: List<ChatMessage> = emptyList(),
    val busy: Busy = Busy.IDLE,
)

sealed interface ChatEffect {
    data class OpenUrl(val url: String) : ChatEffect
}

/** One message for the prompt. [role] is "system", "user" or "assistant". */
data class PromptMessage(val role: String, val content: String)

/** The local model. Implemented by LlamaCpp in the app, and by fakes in tests. */
interface LlmEngine {
    val isReady: Boolean

    /**
     * Turns messages into the model's prompt text. The real engine uses the chat template stored in the
     * model file (Qwen, Gemma, ...), with thinking switched off. The default is Qwen's format.
     */
    fun formatPrompt(messages: List<PromptMessage>): String = QwenFormat.fromMessages(messages)

    /**
     * Generates a reply for a fully formatted [prompt]. [onPiece] receives text as it is produced and
     * returns false to stop early. Returns the full text.
     */
    suspend fun generate(prompt: String, maxTokens: Int, temperature: Float, onPiece: (String) -> Boolean): String

    /** Stops a running [generate] as soon as possible. Safe to call from any thread. */
    fun stop()
}

/** Gets the location once. Returns null if unavailable or permission was refused. Never stores it. */
fun interface LocationProvider {
    suspend fun currentLocation(): GeoPoint?
}
