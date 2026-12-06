package com.privateai.chat.core

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HonestyTest {

    private fun TestScope.controller(llm: FakeLlm, http: FakeHttp, settings: AppSettings, location: LocationProvider = LocationProvider { null }) =
        ChatController(this, llm, MemoryManager(InMemorySecureStore()), SearchManager({ settings }, http), location, { settings }, InMemorySecureStore())

    @Test
    fun gateMatchesWholeWordsOnly() {
        assertTrue(HonestyGate.needsFreshInfo("What's the weather like?"))
        assertTrue(HonestyGate.needsFreshInfo("who won the match"))
        assertTrue(HonestyGate.needsFreshInfo("Latest iPhone"))
        assertTrue(HonestyGate.needsFreshInfo("what is the price of gold"))
        assertTrue(HonestyGate.needsFreshInfo("what happened yesterday?"))
        assertFalse(HonestyGate.needsFreshInfo("explain electric current"))
        assertFalse(HonestyGate.needsFreshInfo("explain photosynthesis"))
        assertFalse(HonestyGate.needsFreshInfo("what is a priceless painting")) // not "price"
        assertFalse(HonestyGate.needsFreshInfo("write a poem about the newsroom"))
        assertTrue(HonestyGate.needsLocation("mcd near me"))
        assertTrue(HonestyGate.needsLocation("nearest hospital"))
        assertFalse(HonestyGate.needsLocation("how far is the moon"))
    }

    @Test
    fun needSearchTagIsCaughtAndNeverShown() = runTest {
        val llm = FakeLlm(answer = { "NEED_SEARCH" })
        val c = controller(llm, FakeHttp(), AppSettings())
        c.send("who is the president of some club")
        advanceUntilIdle()
        val texts = c.state.value.messages.map { it.text }
        assertTrue(texts.none { it.contains("NEED") })
        assertEquals(Texts.MODEL_UNKNOWN, c.state.value.messages.last().text)
        assertTrue(ActionType.SEARCH_YES in c.state.value.messages.last().actions)
    }

    @Test
    fun detectorHoldsBackPartialTag() {
        val d = NeedSearchDetector()
        d.feed("NEE"); assertEquals("", d.visible)
        d.feed("D_SE"); assertEquals("", d.visible)
        assertFalse(d.feed("ARCH"))
        assertTrue(d.triggered)

        val d2 = NeedSearchDetector()
        d2.feed("Plants use light. N")
        assertEquals("Plants use light. ", d2.visible)
        d2.feed("ight is dark.")
        assertEquals("Plants use light. Night is dark.", d2.finish())
    }

    @Test
    fun precheckIsOffSoGeneralQuestionsAreAnswered() = runTest {
        val llm = FakeLlm(checkAnswer = "YES", answer = { "Photosynthesis turns light into sugar." })
        val c = controller(llm, FakeHttp(), AppSettings())
        c.send("explain photosynthesis")
        advanceUntilIdle()
        assertEquals("Photosynthesis turns light into sugar.", c.state.value.messages.last().text)
        assertTrue(llm.prompts.none { it.contains(Prompt.CHECK_SYSTEM) })
    }

    @Test
    fun answerSayingIDontKnowIsShownAsIs() = runTest {
        val llm = FakeLlm(answer = { "I don't know what your neighbour's cat is called." })
        val c = controller(llm, FakeHttp(), AppSettings())
        c.send("what is my neighbour's cat called")
        advanceUntilIdle()
        assertEquals(MessageKind.NORMAL, c.state.value.messages.last().kind)
    }

    @Test
    fun neverSearchStaysOffline() = runTest {
        val http = FakeHttp()
        val c = controller(FakeLlm(), http, AppSettings(searchPermission = SearchPermission.NEVER_SEARCH))
        c.send("bitcoin price today")
        advanceUntilIdle()
        assertEquals(Texts.OFFLINE_UNKNOWN, c.state.value.messages.last().text)
        assertTrue(http.calls.isEmpty())
    }

    @Test
    fun autoSearchSendsOnlyTheQueryAndShowsSources() = runTest {
        val http = FakeHttp()
        val llm = FakeLlm(answer = { "Bitcoin is trading at a price [1]." })
        val settings = AppSettings(searchPermission = SearchPermission.AUTO_SEARCH, searchSource = SearchSource.BRAVE_API, braveApiKey = "k")
        val c = controller(llm, http, settings)
        c.send("hello there, my name is Sam")
        advanceUntilIdle()
        c.send("bitcoin price today")
        advanceUntilIdle()

        val (url, headers) = http.calls.single()
        assertTrue(url.contains("q=bitcoin+price+today"))
        assertFalse("chat history must not be sent", url.contains("Sam"))
        assertFalse(headers.containsKey("X-Loc-Lat"))
        val reply = c.state.value.messages.last { it.kind == MessageKind.SEARCH_ANSWER }
        assertEquals(listOf("https://example.com/btc", "https://example.org/2"), reply.sources.map { it.url })
        assertEquals("BTC is trading at a price.", reply.sources.first().snippet)
    }

    @Test
    fun askEveryTimeLocationAsksThenUsesItOnce() = runTest {
        val http = FakeHttp()
        var calls = 0
        val settings = AppSettings(
            searchPermission = SearchPermission.AUTO_SEARCH, locationPermission = LocationPermission.ASK_EVERY_TIME,
            searchSource = SearchSource.BRAVE_API, braveApiKey = "k",
        )
        val c = controller(FakeLlm(), http, settings) { calls++; GeoPoint(3.139, 101.687) }
        c.send("mcd near me")
        advanceUntilIdle()
        val ask = c.state.value.messages.last()
        assertEquals(Texts.SHARE_LOCATION, ask.text)
        assertEquals(0, calls)

        c.onAction(ask.id, ActionType.LOCATION_YES)
        advanceUntilIdle()
        assertEquals(1, calls)
        assertEquals("3.139", http.calls.single().second["X-Loc-Lat"])
        // Location is never written into the chat.
        assertTrue(c.state.value.messages.none { it.text.contains("3.139") || it.text.contains("101.687") })
    }

    @Test
    fun browserProviderOpensBrowser() = runTest {
        val c = controller(FakeLlm(), FakeHttp(), AppSettings(searchPermission = SearchPermission.AUTO_SEARCH))
        val effects = mutableListOf<ChatEffect>()
        val collector = launch { c.effects.collect { effects += it } }
        c.send("news today")
        advanceUntilIdle()
        collector.cancel()
        assertEquals(Texts.OPENED_IN_BROWSER, c.state.value.messages.last().text)
        assertTrue((effects.single() as ChatEffect.OpenUrl).url.endsWith("q=news+today"))
    }

    @Test
    fun answerAnywaySkipsGate() = runTest {
        val llm = FakeLlm(answer = { "Ohm's law relates voltage and current." })
        val c = controller(llm, FakeHttp(), AppSettings())
        c.send("what is the latest theory of current")
        advanceUntilIdle()
        val gate = c.state.value.messages.last()
        c.onAction(gate.id, ActionType.ANSWER_ANYWAY)
        advanceUntilIdle()
        assertEquals("Ohm's law relates voltage and current.", c.state.value.messages.last().text)
    }

    @Test
    fun modelPickedByRam() {
        val gb = 1024L * 1024 * 1024
        assertEquals(ModelSpec.GEMMA4_E2B, ModelCatalog.pick(5_600L * 1024 * 1024)) // a "6 GB" phone
        assertEquals(ModelSpec.GEMMA4_E2B, ModelCatalog.pick(8 * gb)) // Smart is never automatic
        assertEquals(ModelSpec.QWEN3_0_6B, ModelCatalog.pick(3_700L * 1024 * 1024)) // a "4 GB" phone
        assertEquals(ModelSpec.QWEN3_0_6B, ModelCatalog.pick(8 * gb, ModelChoice.QWEN3_0_6B))
    }

    @Test
    fun promptHasNoThinkingAndKeepsNewestHistory() {
        val p = QwenFormat.build("sys", listOf(Turn("a", "b")), "q")
        assertTrue(p.startsWith("<|im_start|>system\nsys<|im_end|>"))
        assertTrue(p.endsWith("<|im_start|>assistant\n<think>\n\n</think>\n\n"))
        val many = (1..100).map { Turn("question $it " + "x".repeat(100), "answer $it " + "y".repeat(100)) }
        val kept = QwenFormat.fitHistory(many, 500)
        assertTrue(kept.isNotEmpty() && kept.size < 100)
        assertEquals(many.last(), kept.last())
    }
}
