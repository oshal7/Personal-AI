package com.personalai.app.assistant

import com.personalai.app.data.db.RecordingEntity
import com.personalai.app.data.db.RecordingStatus
import com.personalai.app.data.repository.MemoryRepository
import com.personalai.app.data.repository.NoteRepository
import com.personalai.app.data.repository.RecordingRepository
import com.personalai.app.data.repository.TaskRepository
import com.personalai.app.journal.FakeNoteDao
import com.personalai.app.journal.FakeRecordingDao
import com.personalai.app.ui.chat.FakeMemoryDao
import com.personalai.app.ui.chat.FakeReminderScheduler
import com.personalai.app.ui.chat.FakeTaskDao
import com.personalai.app.voice.SpokenLanguage
import java.io.File
import java.time.LocalDateTime
import java.util.Locale
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AssistantTest {

    private val memories = MemoryRepository(FakeMemoryDao())
    private val tasks = TaskRepository(FakeTaskDao())
    private val notes = NoteRepository(FakeNoteDao())
    private val recordingDao = FakeRecordingDao()
    private val recordings = RecordingRepository(recordingDao, FakeNoteDao(), FakeTaskDao(), FakeReminderScheduler(), File("unused"), inTransaction = { it() })
    private val context = AssistantContext(memories, tasks, notes, recordings, now = { LocalDateTime.of(2026, 12, 22, 15, 4) })

    @Test
    fun `the assistant knows the date, the user and their open tasks`() = runTest {
        memories.add("Has a sister, Neha, who is vegetarian")
        val done = tasks.addTask("Buy milk", 0)
        tasks.setDone(done, true)
        tasks.addTask("Book tickets", 0)

        val prompt = context.systemPrompt()

        assertTrue(prompt.contains("Tuesday 22 December 2026, 3:04 PM"))
        assertTrue(prompt.contains("- Has a sister, Neha, who is vegetarian"))
        assertTrue(prompt.contains("- Book tickets"))
        assertFalse(prompt.contains("Buy milk"))
    }

    @Test
    fun `a question brings up the notes and recordings about it`() = runTest {
        notes.addNote("The plumber's number is 98765")
        recordingDao.insert(
            RecordingEntity(
                title = "Weekend", audioFileName = null, createdAtMillis = 0, status = RecordingStatus.DONE, summary = "I met Neha.",
                transcript = "I met Neha today. She loves the ramen place in Indiranagar. It rained a lot.",
            )
        )
        assertEquals(listOf("Note: The plumber's number is 98765"), context.related("What was the plumber's number?"))
        val related = context.related("Which ramen place did she like?").single()
        assertTrue(related, related.contains("She loves the ramen place in Indiranagar.") && !related.contains("rained"))
        assertEquals("Tell me a joke", context.withRelatedNotes("Tell me a joke"))
    }

    @Test
    fun `facts already known are not added again`() = runTest {
        assertTrue(memories.add("Has a sister, Neha, who is vegetarian."))
        assertFalse(memories.add("My sister Neha is vegetarian"))
        assertFalse(memories.add("Has a sister named Neha."))
        assertTrue(memories.add("Has a brother named Arjun"))
        assertTrue(memories.add("ฉันแพ้ถั่วลิสง"))
        assertEquals(3, memories.observeAll().first().size)
    }

    @Test
    fun `recognises requests to save something`() {
        for (message in listOf(
            "Remind me to call Rahul", "don't let me forget the milk", "Remember that I'm allergic to nuts", "add eggs to my shopping list",
            "note down the wifi password is x", "मुझे कल याद दिलाना", "เตือนฉันพรุ่งนี้", "Set a reminder for 5",
        )) assertTrue(message, AssistantSaver.isRequest(message))
        for (message in listOf(
            "What did I say about the budget?", "How do I remember names?", "Do you remember my sister?", "I can't remember that film",
            "Write an email to my landlord", "What's on my list?", "I listed my flat",
        )) assertFalse(message, AssistantSaver.isRequest(message))
    }

    @Test
    fun `each script gets its own voice`() {
        val parts = SpokenLanguage.split("Say: ฉันแพ้ถั่ว (chan phae thua). नमस्ते!", Locale.US)
        assertEquals(listOf("en-US", "th-TH", "en-US", "hi-IN"), parts.map { it.first.toLanguageTag() })
        assertEquals("नमस्ते!", parts.last().second)
    }
}
