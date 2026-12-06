package com.privateai.chat.core

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchSourcesTest {

    private val wikiJson = """{"batchcomplete":true,"query":{"pages":[{"pageid":20408,"ns":0,"title":"Marie Curie",
        "extract":"Marie Curie was a Polish and naturalised-French physicist and chemist who conducted pioneering research on radioactivity.",
        "fullurl":"https://en.wikipedia.org/wiki/Marie_Curie"}]}}"""

    @Test
    fun browserEngineIsUsedForTheLink() = runTest {
        for (engine in BrowserEngine.entries) {
            val m = SearchManager({ AppSettings(browserEngine = engine, useWikipedia = false) }, FakeHttp())
            val out = m.search("bitcoin price today", null) as SearchOutcome.OpenInBrowser
            assertTrue(out.url, out.url.startsWith(engine.baseUrl))
            assertTrue(out.url, out.url.endsWith("bitcoin+price+today"))
        }
    }

    @Test
    fun wikipediaAnswersGeneralQuestionsInTheApp() = runTest {
        val http = FakeHttp(200 to wikiJson)
        val m = SearchManager({ AppSettings() }, http)
        val out = m.search("Who is Marie Curie?", null) as SearchOutcome.Results
        val r = out.results.single()
        assertEquals("https://en.wikipedia.org/wiki/Marie_Curie", r.url)
        assertTrue(r.snippet.startsWith("Marie Curie was"))
        val (url, headers) = http.calls.single()
        assertTrue(url, url.startsWith("https://en.wikipedia.org/w/api.php"))
        assertTrue(url, url.contains("gsrsearch=Marie+Curie&"))
        assertTrue(headers["User-Agent"]!!.startsWith("PrivateAIChat"))
    }

    @Test
    fun pricesNewsAndNearbyNeverGoToWikipedia() {
        assertTrue(WikipediaProvider.isEncyclopedic("what is photosynthesis"))
        assertTrue(WikipediaProvider.isEncyclopedic("tell me about the Roman Empire"))
        assertFalse(WikipediaProvider.isEncyclopedic("what is the price of bitcoin today"))
        assertFalse(WikipediaProvider.isEncyclopedic("what is the latest news"))
        assertFalse(WikipediaProvider.isEncyclopedic("what is the nearest mcd"))
        assertFalse(WikipediaProvider.isEncyclopedic("bitcoin price"))
        assertEquals("Marie Curie", WikipediaProvider.topicOf("who was Marie Curie?"))
        assertEquals("photosynthesis", WikipediaProvider.topicOf("What is photosynthesis"))
    }

    @Test
    fun wikipediaMissFallsBackToTheBrowser() = runTest {
        val http = FakeHttp(200 to """{"batchcomplete":true}""")
        val m = SearchManager({ AppSettings(browserEngine = BrowserEngine.DUCKDUCKGO) }, http)
        val out = m.search("who is zzqx unknown person", null)
        assertTrue(out is SearchOutcome.OpenInBrowser)
        assertTrue((out as SearchOutcome.OpenInBrowser).url.startsWith("https://duckduckgo.com/"))
    }

    @Test
    fun disambiguationPageIsIgnored() {
        val body = """{"query":{"pages":[{"title":"Mercury","extract":"Mercury may refer to:","fullurl":"https://en.wikipedia.org/wiki/Mercury"}]}}"""
        assertTrue(WikipediaProvider().parse(body).isEmpty())
    }

    @Test
    fun wikipediaCanBeTurnedOff() = runTest {
        val http = FakeHttp(200 to wikiJson)
        val m = SearchManager({ AppSettings(useWikipedia = false) }, http)
        assertTrue(m.search("who is Marie Curie", null) is SearchOutcome.OpenInBrowser)
        assertTrue(http.calls.isEmpty())
    }

    @Test
    fun neverSearchSendsNothingEvenForWikipediaQuestions() = runTest {
        val http = FakeHttp(200 to wikiJson)
        val settings = AppSettings(searchPermission = SearchPermission.NEVER_SEARCH)
        val c = ChatController(
            this, FakeLlm(answer = { "NEED_SEARCH" }), MemoryManager(InMemorySecureStore()), SearchManager({ settings }, http),
            { null }, { settings }, InMemorySecureStore(),
        )
        c.send("who is Marie Curie")
        testScheduler.advanceUntilIdle()
        assertTrue(http.calls.isEmpty())
        assertEquals(Texts.OFFLINE_UNKNOWN, c.state.value.messages.last().text)
    }

    @Test
    fun wikipediaAnswerShowsInChatWithSourceLink() = runTest {
        val http = FakeHttp(200 to wikiJson)
        val settings = AppSettings(searchPermission = SearchPermission.AUTO_SEARCH)
        val llm = FakeLlm(answer = { p -> if (p.contains("Search results")) "Marie Curie was a physicist and chemist known for radioactivity research." else "NEED_SEARCH" })
        val c = ChatController(this, llm, MemoryManager(InMemorySecureStore()), SearchManager({ settings }, http), { null }, { settings }, InMemorySecureStore())
        c.send("who is Marie Curie")
        testScheduler.advanceUntilIdle()
        val reply = c.state.value.messages.last()
        assertEquals(MessageKind.SEARCH_ANSWER, reply.kind)
        assertTrue(reply.text.startsWith("Marie Curie was"))
        assertEquals("https://en.wikipedia.org/wiki/Marie_Curie", reply.sources.single().url)
    }
}
