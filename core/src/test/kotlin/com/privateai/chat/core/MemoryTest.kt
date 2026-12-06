package com.privateai.chat.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryTest {
    @Test
    fun trashIsIgnored() {
        for (m in listOf("hi", "ok", "haha", "hahaha", "thanks", "thank you", "bye", "ok thanks bye", "lol", "pukul 3.50pm", "3pm"))
            assertTrue(m, FactExtractor.extract(m).isEmpty())
    }

    @Test
    fun importantFactsAreExtracted() {
        assertEquals(listOf("Name is Amin"), FactExtractor.extract("hi, my name is amin"))
        assertEquals(listOf("Works as software engineer"), FactExtractor.extract("I work as a software engineer"))
        assertEquals(listOf("Likes coding"), FactExtractor.extract("I like coding"))
        assertEquals(listOf("Dislikes spicy food"), FactExtractor.extract("I hate spicy food"))
        assertEquals(listOf("Goal: learn Kotlin"), FactExtractor.extract("I want to learn Kotlin"))
        assertEquals(listOf("Plans to open a cafe next year"), FactExtractor.extract("I plan to open a cafe next year"))
        assertEquals(listOf("Is building a budget app"), FactExtractor.extract("I'm building a budget app"))
        assertEquals(listOf("Prefers short answers"), FactExtractor.extract("I prefer short answers."))
    }

    @Test
    fun vagueOrPassingThingsAreIgnored() {
        assertTrue(FactExtractor.extract("I like it").isEmpty())
        assertTrue(FactExtractor.extract("I want to eat").isEmpty())
        assertTrue(FactExtractor.extract("I want to sleep now").isEmpty())
        assertTrue(FactExtractor.extract("explain photosynthesis").isEmpty())
    }

    @Test
    fun timestampsAreStrippedFromFacts() {
        val facts = FactExtractor.extract("at 9:30am I want to learn guitar")
        assertEquals(listOf("Goal: learn guitar"), facts)
    }

    @Test
    fun notesExpireAfter30Days() {
        val clock = MutableClock()
        val store = InMemorySecureStore()
        val mem = MemoryManager(store, clock)
        mem.save(listOf("Likes coding"))
        clock.time += 29L * 24 * 3600 * 1000
        assertEquals(1, mem.notes().size)
        clock.time += 2L * 24 * 3600 * 1000
        assertTrue(mem.notes().isEmpty())
        assertTrue(store.read(MemoryManager.FILE) == null)
    }

    @Test
    fun duplicatesAreNotSavedOrAskedAgain() {
        val mem = MemoryManager(InMemorySecureStore(), MutableClock())
        mem.save(listOf("Likes coding"))
        mem.save(listOf("likes coding"))
        assertEquals(1, mem.notes().size)
        assertTrue(mem.candidates("I like coding").isEmpty())
    }

    @Test
    fun singleNoteCanBeDeleted() {
        val mem = MemoryManager(InMemorySecureStore(), MutableClock())
        mem.save(listOf("Likes coding", "Name is Sam"))
        mem.delete(mem.notes().first().id)
        assertEquals(listOf("Name is Sam"), mem.notes().map { it.text })
    }
}

class ManualNoteTest {
    @Test
    fun manualNoteFollowsTheSameRules() {
        val clock = MutableClock()
        val store = InMemorySecureStore()
        val mem = MemoryManager(store, clock)

        assertEquals(MemoryManager.AddResult.ADDED, mem.addManual("  I prefer   short answers  "))
        assertEquals(listOf("I prefer short answers"), mem.notes().map { it.text })
        assertTrue(store.read(MemoryManager.FILE) != null) // saved through the encrypted store
        assertEquals(MemoryManager.AddResult.EMPTY, mem.addManual("   "))
        assertEquals(MemoryManager.AddResult.DUPLICATE, mem.addManual("i prefer short answers"))
        assertEquals(MemoryManager.MAX_NOTE_LENGTH, run { mem.addManual("x".repeat(500)); mem.notes().last().text.length })

        // Used as context for the AI.
        assertTrue(mem.promptContext().contains("User: I prefer short answers"))

        // Deletable on its own, ids stay unique.
        assertEquals(2, mem.notes().map { it.id }.distinct().size)
        mem.delete(mem.notes().first().id)
        assertEquals(1, mem.notes().size)

        // Expires after 30 days.
        clock.time += 31L * 24 * 3600 * 1000
        assertTrue(mem.notes().isEmpty())
    }

    @Test
    fun clearAllRemovesManualNotes() {
        val mem = MemoryManager(InMemorySecureStore(), MutableClock())
        mem.addManual("My cat is called Milo")
        mem.clearAll()
        assertTrue(mem.notes().isEmpty())
    }
}
