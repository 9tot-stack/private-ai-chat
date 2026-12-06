package com.privateai.chat.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * The whole chat logic for the single chat, free of Android code so it can be unit tested.
 *
 * Honesty is narrow on purpose: only certain topics get "I don't know".
 *  1. Code gate ([HonestyGate]) - prices, news, weather, scores, today/latest, who won and "near me"
 *     never reach the model.
 *  2. NEED_SEARCH backup - if the model outputs the tag for a question about specific people, dates or
 *     facts, the user is offered a search. For general questions the tag is ignored and answered normally.
 *  Greetings and questions about the assistant ([SmallTalk]) always go straight to the model.
 * Each "don't know" then follows the Web Search Permission setting.
 */
class ChatController(
    private val scope: CoroutineScope,
    private val llm: LlmEngine,
    private val memory: MemoryManager,
    private val search: SearchManager,
    private val location: LocationProvider,
    private val settings: () -> AppSettings,
    private val store: SecureStore,
    private val contextSize: () -> Int = { 4096 },
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val listSerializer = ListSerializer(ChatMessage.serializer())

    private val _state = MutableStateFlow(ChatState(messages = loadMessages()))
    val state: StateFlow<ChatState> = _state.asStateFlow()

    private val _effects = MutableSharedFlow<ChatEffect>(extraBufferCapacity = 8)
    val effects: SharedFlow<ChatEffect> = _effects

    private var job: Job? = null
    private var nextId = (_state.value.messages.maxOfOrNull { it.id } ?: 0L) + 1

    // ---------------------------------------------------------------- public API

    fun send(text: String) {
        val question = text.trim()
        if (question.isEmpty() || _state.value.busy != Busy.IDLE) return
        add(ChatMessage(newId(), Role.USER, question))
        val facts = memory.candidates(question)
        launchTurn {
            route(question)
            if (facts.isNotEmpty()) {
                add(
                    ChatMessage(
                        newId(), Role.ASSISTANT,
                        Texts.REMEMBER_THIS + "\n" + facts.joinToString("\n") { "- $it" },
                        kind = MessageKind.MEMORY_PROMPT,
                        actions = listOf(ActionType.REMEMBER_YES, ActionType.REMEMBER_NO),
                        facts = facts,
                    ),
                )
            }
        }
    }

    fun onAction(messageId: Long, action: ActionType) {
        val msg = _state.value.messages.firstOrNull { it.id == messageId } ?: return
        if (action !in msg.actions) return
        if (_state.value.busy != Busy.IDLE && action !in MEMORY_ACTIONS) return
        val q = msg.question
        when (action) {
            ActionType.REMEMBER_YES -> {
                memory.save(msg.facts)
                replace(msg.copy(text = Texts.REMEMBERED + "\n" + msg.facts.joinToString("\n") { "- $it" }, actions = emptyList(), facts = emptyList()))
                return
            }
            ActionType.REMEMBER_NO -> {
                replace(msg.copy(text = Texts.NOT_REMEMBERED, actions = emptyList(), facts = emptyList()))
                return
            }
            else -> replace(msg.copy(actions = emptyList()))
        }
        if (q == null) return
        launchTurn {
            when (action) {
                ActionType.SEARCH_YES -> doSearch(q, LocationDecision.UNDECIDED)
                ActionType.SEARCH_NO -> notice(Texts.SEARCH_DECLINED)
                ActionType.ANSWER_ANYWAY -> answerOffline(q, Mode.ANYWAY)
                ActionType.LOCATION_YES -> doSearch(q, LocationDecision.SHARE)
                ActionType.LOCATION_NO -> doSearch(q, LocationDecision.DONT_SHARE)
                else -> Unit
            }
        }
    }

    /** Stop button: stops the model while it is typing. */
    fun stop() {
        llm.stop()
        job?.cancel()
    }

    /** Clear Chat: deletes the chat and all memory immediately. */
    fun clearChat() {
        stop()
        _state.value = ChatState()
        store.delete(CHAT_FILE)
        memory.clearAll()
    }

    // ---------------------------------------------------------------- flow

    private fun launchTurn(block: suspend () -> Unit) {
        job = scope.launch {
            try {
                block()
            } finally {
                setBusy(Busy.IDLE)
            }
        }
    }

    private suspend fun route(question: String) {
        // Greetings and questions about the assistant go straight to the model.
        if (SmallTalk.matches(question) && (!HonestyGate.needsFreshInfo(question) || question.split(' ').size <= 5)) {
            answerOffline(question, Mode.CHAT)
            return
        }
        val needsLocation = HonestyGate.needsLocation(question)
        if (needsLocation && settings().locationPermission == LocationPermission.NEVER) {
            notice(Texts.LOCATION_UNKNOWN)
            return
        }
        if (needsLocation || HonestyGate.needsFreshInfo(question)) {
            unknown(question, Origin.GATE)
            return
        }
        answerOffline(question, Mode.NORMAL)
    }

    /**
     * NORMAL: full honesty checks. CHAT: small talk, no checks. ANYWAY: the user tapped "Answer anyway".
     */
    private enum class Mode { NORMAL, CHAT, ANYWAY }

    private enum class Origin { GATE, MODEL }

    private suspend fun unknown(question: String, origin: Origin) {
        when (settings().searchPermission) {
            SearchPermission.NEVER_SEARCH -> notice(
                Texts.OFFLINE_UNKNOWN,
                actions = listOf(ActionType.ANSWER_ANYWAY),
                question = question,
            )
            SearchPermission.ALWAYS_ASK -> notice(
                if (origin == Origin.GATE) Texts.GATE_UNKNOWN else Texts.MODEL_UNKNOWN,
                actions = listOf(ActionType.SEARCH_YES, ActionType.SEARCH_NO, ActionType.ANSWER_ANYWAY),
                question = question,
            )
            SearchPermission.AUTO_SEARCH -> doSearch(question, LocationDecision.UNDECIDED)
        }
    }

    private suspend fun answerOffline(question: String, mode: Mode) {
        if (!llm.isReady) { notice(Texts.MODEL_NOT_READY); return }
        setBusy(Busy.THINKING)

        if (mode == Mode.NORMAL && ENABLE_YES_NO_CHECK && PrecheckFilter.shouldCheck(question)) {
            val check = llm.formatPrompt(QwenFormat.messages(Prompt.CHECK_SYSTEM, emptyList(), Prompt.checkQuestion(question)))
            val verdict = runCatching { llm.generate(check, maxTokens = 3, temperature = 0f) { true } }.getOrDefault("")
            // Only a clear YES counts. Anything else (NO, empty, an error) means: answer.
            if (NeedSearchDetector.cleanThinking(verdict).trim().trimStart('*', '"', '\'').uppercase().startsWith("YES")) {
                unknown(question, Origin.MODEL)
                return
            }
        }

        val base = if (mode == Mode.NORMAL) Prompt.SYSTEM_PROMPT else Prompt.ANSWER_SYSTEM
        val system = base + Prompt.IDENTITY + memory.promptContext()
        val budget = contextSize() - MAX_NEW_TOKENS - Prompt.estimateTokens(system) - Prompt.estimateTokens(question) - 32
        val history = QwenFormat.fitHistory(historyTurns(), budget.coerceAtLeast(0))
        val prompt = llm.formatPrompt(QwenFormat.messages(system, history, question))

        val detector = NeedSearchDetector()
        val msgId = newId()
        var shown = false
        val result = runCatching {
            llm.generate(prompt, MAX_NEW_TOKENS, TEMPERATURE) { piece ->
                val keepGoing = detector.feed(piece)
                if (detector.visible.isNotEmpty()) {
                    if (!shown) {
                        shown = true
                        setBusy(Busy.WRITING)
                        add(ChatMessage(msgId, Role.ASSISTANT, detector.visible))
                    } else {
                        update(msgId) { it.copy(text = detector.visible) }
                    }
                }
                keepGoing
            }
        }
        var answer = detector.finish()

        if (mode == Mode.NORMAL && detector.triggered) {
            remove(msgId)
            if (PrecheckFilter.shouldCheck(question)) {
                // Backup layer: a question about specific people, dates or facts, and the model is unsure.
                unknown(question, Origin.MODEL)
            } else {
                // General question: small models output NEED_SEARCH too eagerly. Answer it normally.
                answerOffline(question, Mode.ANYWAY)
            }
            return
        }
        if (detector.triggered) answer = "I don't know."
        if (result.isFailure && result.exceptionOrNull() !is kotlinx.coroutines.CancellationException && answer.isEmpty()) {
            remove(msgId)
            notice(Texts.GENERATION_FAILED)
            return
        }
        val finalText = answer.ifEmpty { Texts.STOPPED }
        if (shown) update(msgId) { it.copy(text = finalText) } else add(ChatMessage(msgId, Role.ASSISTANT, finalText))
        persist()
    }

    private enum class LocationDecision { UNDECIDED, SHARE, DONT_SHARE }

    private suspend fun doSearch(question: String, decision: LocationDecision) {
        val s = settings()
        if (s.searchPermission == SearchPermission.NEVER_SEARCH) { notice(Texts.OFFLINE_UNKNOWN); return }

        var point: GeoPoint? = null
        if (HonestyGate.needsLocation(question)) {
            when (s.locationPermission) {
                LocationPermission.NEVER -> { notice(Texts.LOCATION_UNKNOWN); return }
                LocationPermission.ASK_EVERY_TIME -> when (decision) {
                    LocationDecision.UNDECIDED -> {
                        notice(Texts.SHARE_LOCATION, listOf(ActionType.LOCATION_YES, ActionType.LOCATION_NO), question)
                        return
                    }
                    LocationDecision.SHARE -> point = location.currentLocation()
                    LocationDecision.DONT_SHARE -> Unit
                }
                LocationPermission.WHILE_USING_APP -> point = location.currentLocation()
            }
        }

        setBusy(Busy.SEARCHING)
        val outcome = search.search(question, point)
        @Suppress("UNUSED_VALUE")
        point = null // used once for this search, then dropped

        when (outcome) {
            is SearchOutcome.OpenInBrowser -> {
                _effects.tryEmit(ChatEffect.OpenUrl(outcome.url))
                add(
                    ChatMessage(
                        newId(), Role.ASSISTANT, Texts.OPENED_IN_BROWSER, kind = MessageKind.NOTICE,
                        sources = listOf(SearchResult("Search results", outcome.url, "")),
                    ),
                )
            }
            is SearchOutcome.Failed -> notice(Texts.SEARCH_FAILED)
            is SearchOutcome.Results ->
                if (outcome.results.isEmpty()) notice(Texts.SEARCH_NO_RESULTS) else answerFromResults(question, outcome.results)
        }
        persist()
    }

    private suspend fun answerFromResults(question: String, results: List<SearchResult>) {
        val msgId = newId()
        if (!llm.isReady) {
            val text = results.joinToString("\n\n") { "${it.title}\n${it.snippet}" }
            add(ChatMessage(msgId, Role.ASSISTANT, text, MessageKind.SEARCH_ANSWER, sources = results))
            return
        }
        setBusy(Busy.WRITING)
        val context = results.mapIndexed { i, r -> "[${i + 1}] ${r.title}\n${r.snippet}" }.joinToString("\n\n")
        val prompt = llm.formatPrompt(QwenFormat.messages(Prompt.SEARCH_SYSTEM + "\n\nSearch results:\n" + context, emptyList(), question))
        add(ChatMessage(msgId, Role.ASSISTANT, "", MessageKind.SEARCH_ANSWER, sources = results))
        val sb = StringBuilder()
        runCatching {
            llm.generate(prompt, MAX_NEW_TOKENS, 0.3f) { piece ->
                sb.append(piece)
                update(msgId) { it.copy(text = NeedSearchDetector.cleanThinking(sb.toString())) }
                true
            }
        }
        val text = NeedSearchDetector.cleanThinking(sb.toString()).trim()
            .replace(Regex("NEED[_ ]?SEARCH", RegexOption.IGNORE_CASE), "").trim()
        update(msgId) { it.copy(text = text.ifEmpty { Texts.SEARCH_NO_RESULTS }) }
    }

    // ---------------------------------------------------------------- helpers

    private fun historyTurns(): List<Turn> {
        val turns = mutableListOf<Turn>()
        var lastUser: String? = null
        for (m in _state.value.messages) {
            when {
                m.role == Role.USER -> lastUser = m.text
                (m.kind == MessageKind.NORMAL || m.kind == MessageKind.SEARCH_ANSWER) && lastUser != null && m.text.isNotBlank() -> {
                    turns += Turn(lastUser, m.text)
                    lastUser = null
                }
                m.kind == MessageKind.NOTICE -> lastUser = null
            }
        }
        // The current question is the last user message and is added separately.
        return turns
    }

    private fun notice(text: String, actions: List<ActionType> = emptyList(), question: String? = null) {
        add(ChatMessage(newId(), Role.ASSISTANT, text, MessageKind.NOTICE, actions = actions, question = question))
    }

    private fun newId() = nextId++

    private fun setBusy(b: Busy) = _state.update { it.copy(busy = b) }

    private fun add(m: ChatMessage) { _state.update { it.copy(messages = it.messages + m) }; persist() }

    private fun replace(m: ChatMessage) { update(m.id) { m }; persist() }

    private fun update(id: Long, f: (ChatMessage) -> ChatMessage) =
        _state.update { s -> s.copy(messages = s.messages.map { if (it.id == id) f(it) else it }) }

    private fun remove(id: Long) = _state.update { s -> s.copy(messages = s.messages.filterNot { it.id == id }) }

    private fun loadMessages(): List<ChatMessage> =
        store.read(CHAT_FILE)?.let { runCatching { json.decodeFromString(listSerializer, it) }.getOrNull() }
            ?.map { it.copy(actions = it.actions.filter { a -> a in MEMORY_ACTIONS }) } // stale buttons after restart
            ?: emptyList()

    private fun persist() {
        val msgs = _state.value.messages
        if (msgs.isEmpty()) store.delete(CHAT_FILE) else store.write(CHAT_FILE, json.encodeToString(listSerializer, msgs))
    }

    companion object {
        const val CHAT_FILE = "chat.json"
        const val MAX_NEW_TOKENS = 768
        const val TEMPERATURE = 0.7f
        /**
         * The YES/NO pre-check is off: on a real phone the small model said YES to almost everything.
         * The honesty rules now apply only to fresh-info topics (code gate) plus the NEED_SEARCH backup.
         */
        const val ENABLE_YES_NO_CHECK = false
        private val MEMORY_ACTIONS = setOf(ActionType.REMEMBER_YES, ActionType.REMEMBER_NO)
    }
}
