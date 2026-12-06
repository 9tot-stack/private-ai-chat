package com.privateai.chat.core

import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression tests for the first phone test: every message got "I don't know".
 * The fake model here is deliberately "paranoid": it answers YES to every pre-check and adds
 * NEED_SEARCH whenever its prompt asks for it, like a small model can.
 */
class NormalChatTest {

    private fun TestScope.paranoid(settings: AppSettings = AppSettings()): Pair<ChatController, FakeLlm> {
        val llm = FakeLlm(checkAnswer = "YES") { prompt ->
            if (prompt.contains("output NEED_SEARCH")) "NEED_SEARCH" else "Hi! I'm Private AI Chat, an assistant that runs offline on your phone."
        }
        val c = ChatController(
            this, llm, MemoryManager(InMemorySecureStore()), SearchManager({ settings }, FakeHttp()),
            { null }, { settings }, InMemorySecureStore(),
        )
        return c to llm
    }

    @Test
    fun greetingsAndQuestionsAboutTheAssistantAreAnswered() = runTest {
        for (msg in listOf("hello", "Hi!", "who are you?", "tell me about your self", "Tell me about yourself",
            "what is your name", "how are you today", "thanks", "what can you do?", "good morning")) {
            val (c, llm) = paranoid()
            c.send(msg)
            testScheduler.advanceUntilIdle()
            val reply = c.state.value.messages.last()
            assertEquals(msg, MessageKind.NORMAL, reply.kind)
            assertFalse(msg, reply.text.contains("don't know"))
            assertTrue(msg, reply.text.startsWith("Hi! I'm Private AI Chat"))
            assertTrue("$msg: no pre-check", llm.prompts.none { it.contains(Prompt.CHECK_SYSTEM) })
            assertTrue("$msg: identity in prompt", llm.prompts.single().contains("You are Private AI Chat"))
        }
    }

    @Test
    fun generalQuestionsSkipThePrecheck() {
        assertFalse(PrecheckFilter.shouldCheck("explain photosynthesis"))
        assertFalse(PrecheckFilter.shouldCheck("write a short poem about rain"))
        assertFalse(PrecheckFilter.shouldCheck("how do I cook rice"))
        assertTrue(PrecheckFilter.shouldCheck("who is the CEO of Tesla"))
        assertTrue(PrecheckFilter.shouldCheck("what did Apple announce in 2026"))
    }

    @Test
    fun smallTalkDoesNotSwallowRealQuestions() {
        assertFalse(SmallTalk.matches("hello, what is the bitcoin price"))
        assertFalse(SmallTalk.matches("who is the president of France"))
        assertFalse(SmallTalk.matches("explain photosynthesis"))
        assertTrue(SmallTalk.matches("Who are you?"))
    }

    @Test
    fun theGateStillWorksAfterTheFix() = runTest {
        val (c, llm) = paranoid()
        c.send("price of Bitcoin today")
        testScheduler.advanceUntilIdle()
        assertEquals(Texts.GATE_UNKNOWN, c.state.value.messages.last().text)
        assertTrue(llm.prompts.isEmpty())
    }

    @Test
    fun modelUnknownOffersAnswerAnywayWhichUsesNoTagPrompt() = runTest {
        val (c, llm) = paranoid()
        c.send("who is the CEO of Tesla")
        testScheduler.advanceUntilIdle()
        val offer = c.state.value.messages.last()
        assertEquals(Texts.MODEL_UNKNOWN, offer.text)
        assertTrue(ActionType.ANSWER_ANYWAY in offer.actions)

        c.onAction(offer.id, ActionType.ANSWER_ANYWAY)
        testScheduler.advanceUntilIdle()
        val answer = c.state.value.messages.last()
        assertEquals(MessageKind.NORMAL, answer.kind)
        assertFalse(llm.prompts.last().contains("NEED_SEARCH"))
        assertTrue(llm.prompts.last().contains(Prompt.ANSWER_SYSTEM))
    }

    @Test
    fun needSearchOnAGeneralQuestionIsIgnoredAndAnswered() = runTest {
        val (c, llm) = paranoid()
        c.send("explain photosynthesis")
        testScheduler.advanceUntilIdle()
        val reply = c.state.value.messages.last()
        assertEquals(MessageKind.NORMAL, reply.kind)
        assertFalse(reply.text.contains("NEED"))
        assertFalse(reply.text.contains("don't know"))
        assertEquals(2, llm.prompts.size) // first try said NEED_SEARCH, retry without the tag
    }

    @Test
    fun answerThatMentionsNotKnowingLaterIsKept() = runTest {
        val llm = FakeLlm { "Rice needs about 2 cups of water per cup. If you don't know the rice type, start with less." }
        val s = AppSettings()
        val c = ChatController(this, llm, MemoryManager(InMemorySecureStore()), SearchManager({ s }, FakeHttp()), { null }, { s }, InMemorySecureStore())
        c.send("how do I cook rice")
        testScheduler.advanceUntilIdle()
        assertTrue(c.state.value.messages.last().text.startsWith("Rice needs"))
    }

    @Test
    fun modelNotLoadedSaysSoInsteadOfIDontKnow() = runTest {
        val (c, llm) = paranoid()
        llm.isReady = false
        c.send("hello")
        testScheduler.advanceUntilIdle()
        assertEquals(Texts.MODEL_NOT_READY, c.state.value.messages.last().text)
    }
}
