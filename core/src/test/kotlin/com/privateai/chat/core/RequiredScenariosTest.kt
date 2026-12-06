package com.privateai.chat.core

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The six test cases from the product spec, run against the real chat logic with a fake model. */
@OptIn(ExperimentalCoroutinesApi::class)
class RequiredScenariosTest {

    private class Env(scope: TestScope, var settings: AppSettings = AppSettings()) {
        val store = InMemorySecureStore()
        val clock = MutableClock()
        val llm = FakeLlm()
        val http = FakeHttp()
        val memory = MemoryManager(store, clock)
        var locationCalls = 0
        val chat = ChatController(
            scope = scope,
            llm = llm,
            memory = memory,
            search = SearchManager({ settings }, http),
            location = { locationCalls++; GeoPoint(3.1, 101.7) },
            settings = { settings },
            store = store,
        )
        val messages get() = chat.state.value.messages
        val last get() = messages.last { it.kind != MessageKind.MEMORY_PROMPT }
    }

    @Test
    fun `1 - price of Bitcoin today - says I don't know and offers search, model never asked`() = runTest {
        val env = Env(this)
        env.chat.send("price of Bitcoin today")
        advanceUntilIdle()

        val reply = env.last
        assertEquals(Texts.GATE_UNKNOWN, reply.text)
        assertTrue(reply.text.startsWith("I don't know"))
        assertTrue(ActionType.SEARCH_YES in reply.actions && ActionType.SEARCH_NO in reply.actions)
        assertTrue("model must not be asked", env.llm.prompts.isEmpty())
        assertTrue("no search without permission", env.http.calls.isEmpty())
        assertFalse("no price may appear", Regex("""\$\s?\d""").containsMatchIn(env.messages.joinToString { it.text }))
    }

    @Test
    fun `2 - explain photosynthesis - answered offline with no search`() = runTest {
        val env = Env(this)
        env.llm.answer = { "Photosynthesis is how plants turn light, water and CO2 into sugar and oxygen." }
        env.chat.send("explain photosynthesis")
        advanceUntilIdle()

        val reply = env.last
        assertEquals(MessageKind.NORMAL, reply.kind)
        assertTrue(reply.text.startsWith("Photosynthesis is"))
        assertTrue(env.http.calls.isEmpty())
        assertTrue(env.messages.none { it.actions.contains(ActionType.SEARCH_YES) })
        // Thinking mode is off and the locked system prompt is used.
        val prompt = env.llm.mainPrompts.single()
        assertTrue(prompt.contains(Prompt.SYSTEM_PROMPT))
        assertTrue(prompt.endsWith(QwenFormat.NO_THINK_PREFIX))
    }

    @Test
    fun `3 - mcd near me with Location Never - says it does not know the location`() = runTest {
        val env = Env(this, AppSettings(locationPermission = LocationPermission.NEVER, searchPermission = SearchPermission.AUTO_SEARCH))
        env.chat.send("mcd near me")
        advanceUntilIdle()

        assertEquals(Texts.LOCATION_UNKNOWN, env.last.text)
        assertTrue(env.last.text.contains("don't know your location"))
        assertEquals(0, env.locationCalls)
        assertTrue(env.http.calls.isEmpty())
        assertTrue(env.llm.prompts.isEmpty())
    }

    @Test
    fun `4 - pukul 3_50pm I want to eat - memory does not save the time`() = runTest {
        val env = Env(this)
        env.chat.send("pukul 3.50pm I want to eat")
        advanceUntilIdle()

        // Approve anything that was offered, to be sure nothing with the time gets in.
        env.messages.filter { it.kind == MessageKind.MEMORY_PROMPT }.forEach { env.chat.onAction(it.id, ActionType.REMEMBER_YES) }
        val notes = env.memory.notes().joinToString { it.text }.lowercase()
        assertFalse(notes.contains("pukul"))
        assertFalse(notes.contains("3.50"))
        assertFalse(notes.contains("pm"))
        assertTrue(env.messages.none { it.kind == MessageKind.MEMORY_PROMPT })
        assertTrue(env.memory.notes().isEmpty())
    }

    @Test
    fun `5 - Android chatbot project and privacy - memory saves the fact after approval`() = runTest {
        val env = Env(this)
        env.chat.send("I have Android chatbot project, privacy is number 1")
        advanceUntilIdle()

        val card = env.messages.single { it.kind == MessageKind.MEMORY_PROMPT }
        assertTrue(card.text.startsWith(Texts.REMEMBER_THIS))
        assertTrue(env.memory.notes().isEmpty()) // nothing saved before the tick

        env.chat.onAction(card.id, ActionType.REMEMBER_YES)
        val notes = env.memory.notes().map { it.text }
        assertTrue(notes.toString(), notes.contains("Has Android chatbot project"))
        assertTrue(notes.toString(), notes.contains("Privacy is number 1"))
        // Only the facts are stored, not the chat text.
        assertTrue(notes.none { it.contains("I have") })

        // And the model sees them on the next question.
        env.chat.send("what should I name my app?")
        advanceUntilIdle()
        assertTrue(env.llm.mainPrompts.last().contains("User: Has Android chatbot project"))
    }

    @Test
    fun `6 - Clear Chat deletes all chat and memory`() = runTest {
        val env = Env(this)
        env.chat.send("I have Android chatbot project, privacy is number 1")
        advanceUntilIdle()
        env.chat.onAction(env.messages.single { it.kind == MessageKind.MEMORY_PROMPT }.id, ActionType.REMEMBER_YES)
        env.chat.send("explain photosynthesis")
        advanceUntilIdle()
        assertTrue(env.messages.isNotEmpty())
        assertTrue(env.memory.notes().isNotEmpty())
        assertTrue(env.store.files.isNotEmpty())

        env.chat.clearChat()

        assertTrue(env.messages.isEmpty())
        assertTrue(env.memory.notes().isEmpty())
        assertNull(env.store.read(ChatController.CHAT_FILE))
        assertNull(env.store.read(MemoryManager.FILE))
        assertTrue(env.store.files.isEmpty())
        // A new manager reading the same storage also finds nothing.
        assertTrue(MemoryManager(env.store).notes().isEmpty())
    }
}
