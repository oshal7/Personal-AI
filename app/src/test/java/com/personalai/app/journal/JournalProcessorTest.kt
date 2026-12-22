package com.personalai.app.journal

import com.personalai.app.audio.SAMPLE_RATE
import com.personalai.app.audio.SpeechChunk
import com.personalai.app.audio.WavWriter
import com.personalai.app.data.db.NoteDao
import com.personalai.app.data.db.NoteEntity
import com.personalai.app.data.db.RecordingDao
import com.personalai.app.data.db.RecordingEntity
import com.personalai.app.data.db.RecordingStatus
import com.personalai.app.data.repository.RecordingRepository
import com.personalai.app.data.repository.RecordingRepository.Companion.TRANSCRIPT_COMPLETE
import com.personalai.app.reminder.ReminderScheduler
import com.personalai.app.ui.chat.FakeTaskDao
import java.time.ZoneOffset
import java.time.ZonedDateTime
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

internal class FakeRecordingDao : RecordingDao {
    val rows = MutableStateFlow<Map<Long, RecordingEntity>>(emptyMap())
    private var nextId = 1L

    private fun edit(id: Long, change: (RecordingEntity) -> RecordingEntity) {
        rows.value[id]?.let { rows.value += id to change(it) }
    }

    override fun observeAll(): Flow<List<RecordingEntity>> = rows.map { it.values.toList() }
    override fun observe(id: Long): Flow<RecordingEntity?> = rows.map { it[id] }
    override suspend fun getById(id: Long) = rows.value[id]
    override suspend fun getByStatus(statuses: List<RecordingStatus>) = rows.value.values.filter { it.status in statuses }.sortedBy { it.createdAtMillis }
    override suspend fun insert(recording: RecordingEntity): Long = nextId++.also { rows.value += it to recording.copy(id = it) }
    override suspend fun setAudioFile(id: Long, fileName: String?) = edit(id) { it.copy(audioFileName = fileName) }
    override suspend fun setStatus(id: Long, status: RecordingStatus, error: String?) = edit(id) { it.copy(status = status, error = error) }
    override suspend fun finishAudio(id: Long, durationMillis: Long, status: RecordingStatus) = edit(id) { it.copy(durationMillis = durationMillis, status = status) }
    override suspend fun setTranscript(id: Long, transcript: String, transcribedSamples: Long) =
        edit(id) { it.copy(transcript = transcript, transcribedSamples = transcribedSamples) }
    override suspend fun setRefined(id: Long, refined: String, refinedParts: Int) = edit(id) { it.copy(refined = refined, refinedParts = refinedParts) }
    override suspend fun setTitle(id: Long, title: String) = edit(id) { it.copy(title = title) }
    override suspend fun setInsights(id: Long, title: String, summary: String) = edit(id) { it.copy(title = title, summary = summary) }
    override suspend fun deleteById(id: Long) { rows.value -= id }
}

internal class FakeNoteDao : NoteDao {
    val rows = MutableStateFlow<List<NoteEntity>>(emptyList())
    private var nextId = 1L

    override fun observeAll(): Flow<List<NoteEntity>> = rows
    override fun observeForRecording(recordingId: Long) = rows.map { notes -> notes.filter { it.sourceRecordingId == recordingId } }
    override suspend fun insert(note: NoteEntity): Long = nextId++.also { rows.value += note.copy(id = it) }
    override suspend fun update(id: Long, body: String, updatedAtMillis: Long) = Unit
    override suspend fun delete(id: Long) { rows.value = rows.value.filterNot { it.id == id } }
    override suspend fun deleteForRecording(recordingId: Long) { rows.value = rows.value.filterNot { it.sourceRecordingId == recordingId } }
    override suspend fun detachFromRecording(recordingId: Long) {
        rows.value = rows.value.map { if (it.sourceRecordingId == recordingId) it.copy(sourceRecordingId = null) else it }
    }
}

class JournalProcessorTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val recordingDao = FakeRecordingDao()
    private val noteDao = FakeNoteDao()
    private val taskDao = FakeTaskDao()
    private val alarms = mutableMapOf<Long, Long>()

    private val repository by lazy {
        RecordingRepository(
            recordingDao, noteDao, taskDao,
            reminderScheduler = object : ReminderScheduler {
                override fun schedule(taskId: Long, title: String, triggerAtMillis: Long) { alarms[taskId] = triggerAtMillis }
                override fun cancel(taskId: Long) { alarms -= taskId }
            },
            recordingsDir = folder.root,
            zone = { ZoneOffset.UTC },
            inTransaction = { it() },
        )
    }

    private var speechReady = true
    private var chatReady = true
    private val transcribed = mutableListOf<Long>()
    private var transcribeChunk: (SpeechChunk) -> String = { "chunk ${it.startSample / SAMPLE_RATE}" }
    private var reply = "TITLE: Plans\nSUMMARY: I made plans.\nNOTE: Blue is nice\nTODO: Buy milk\nREMINDER: Call mom | tomorrow 5 pm"

    private var refine: (String) -> String = { it }
    private val learned = mutableListOf<String>()

    private val processor by lazy {
        JournalProcessor(
            repository,
            object : SpeechToText {
                override suspend fun isReady() = speechReady
                override suspend fun transcribe(chunk: SpeechChunk): String = transcribeChunk(chunk).also { transcribed += chunk.startSample }
                override suspend fun release() = Unit
            },
            object : TextGenerator {
                override suspend fun isReady() = chatReady
                override suspend fun generate(system: String, user: String, maxTokens: Int) =
                    if (system.startsWith("You clean up")) refine(user.removePrefix("Transcript:\n")) else reply
            },
            learn = { _, facts -> learned += facts },
        )
    }

    /** Tomorrow relative to a recording made now is always in the future, so its reminder is kept. */
    private suspend fun record(seconds: Int, at: Long = System.currentTimeMillis()): Long {
        val (id, file) = repository.startRecording(at)
        WavWriter(file).use { it.write(ShortArray(seconds * SAMPLE_RATE) { i -> if (i % 2 == 0) 3_000 else -3_000 }, seconds * SAMPLE_RATE) }
        repository.finishRecording(id, seconds * 1000L)
        return id
    }

    @Test
    fun `a recording becomes a transcript, a note, a to-do and a scheduled reminder`() = runTest {
        val recordedAt = System.currentTimeMillis()
        val id = record(seconds = 5, at = recordedAt)

        processor.processAll()

        val recording = repository.get(id)!!
        assertEquals(RecordingStatus.DONE, recording.status)
        assertEquals("chunk 0", recording.transcript)
        assertEquals("Plans", recording.title)
        assertEquals(listOf("Blue is nice"), noteDao.rows.value.map { it.body })
        val tasks = taskDao.getForRecording(id)
        assertEquals(listOf("Buy milk", "Call mom"), tasks.map { it.title })
        val expected = ZonedDateTime.ofInstant(java.time.Instant.ofEpochMilli(recordedAt), ZoneOffset.UTC)
            .toLocalDate().plusDays(1).atTime(17, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
        assertEquals(expected, tasks[1].reminderAtMillis)
        assertEquals(mapOf(tasks[1].id to expected), alarms)
    }

    @Test
    fun `an interrupted transcription continues where it stopped`() = runTest {
        val id = record(seconds = 70)
        val normal = transcribeChunk
        transcribeChunk = { if (it.startSample > 0) throw kotlinx.coroutines.CancellationException("app closed") else normal(it) }
        runCatching { processor.processAll() }
        val saved = repository.get(id)!!
        assertEquals(RecordingStatus.TRANSCRIBING, saved.status)
        assertEquals("chunk 0", saved.transcript)

        transcribed.clear()
        transcribeChunk = normal
        processor.processAll()

        assertEquals(saved.transcribedSamples, transcribed.first())
        assertTrue(repository.get(id)!!.transcript.startsWith("chunk 0 chunk "))
        assertEquals(RecordingStatus.DONE, repository.get(id)!!.status)
    }

    @Test
    fun `without models recordings wait instead of failing`() = runTest {
        speechReady = false
        chatReady = false
        val id = record(seconds = 3)
        assertFalse(processor.hasWork())
        processor.processAll()
        assertEquals(RecordingStatus.QUEUED, repository.get(id)!!.status)

        speechReady = true
        processor.processAll()
        assertEquals(RecordingStatus.TRANSCRIBED, repository.get(id)!!.status)

        chatReady = true
        processor.processAll()
        assertEquals(RecordingStatus.DONE, repository.get(id)!!.status)
    }

    @Test
    fun `one failing recording does not hold up the next, and can be retried from the failed step`() = runTest {
        val first = record(seconds = 3, at = System.currentTimeMillis() - 1_000)
        val second = record(seconds = 3)
        val good = reply
        reply = "I cannot help with that"
        processor.processAll()
        assertEquals(RecordingStatus.FAILED, repository.get(first)!!.status)
        assertEquals(RecordingStatus.FAILED, repository.get(second)!!.status)

        reply = good
        transcribed.clear()
        repository.retry(first)
        processor.processAll()

        assertEquals(RecordingStatus.DONE, repository.get(first)!!.status)
        assertNull(repository.get(first)!!.error)
        assertTrue("the transcript should be reused", transcribed.isEmpty())
    }

    @Test
    fun `processing again replaces earlier results but keeps finished tasks`() = runTest {
        val id = record(seconds = 3)
        processor.processAll()
        val milk = taskDao.getForRecording(id).first { it.title == "Buy milk" }
        taskDao.setDone(milk.id, true)

        repository.startOver(id)
        processor.processAll()

        val tasks = taskDao.observeAll().first()
        assertEquals(listOf("Buy milk", "Call mom"), tasks.map { it.title }.sorted())
        assertTrue(tasks.first { it.title == "Buy milk" }.isDone)
        assertEquals(1, noteDao.rows.value.size)
        assertEquals(1, alarms.size)
    }

    @Test
    fun `the transcript is cleaned up after the results are ready`() = runTest {
        reply += "\nABOUT: Lives in Pune."
        transcribeChunk = { "um so I I went to the the market" }
        refine = { "I went to the market." }
        var statusWhenReady: RecordingStatus? = null
        val id = record(seconds = 3)

        processor.processAll { recording, _ -> statusWhenReady = recordingDao.rows.value[recording.id]?.status }

        assertEquals(RecordingStatus.REFINING, statusWhenReady)
        val recording = repository.get(id)!!
        assertEquals("I went to the market.", recording.refined)
        assertEquals("um so I I went to the the market", recording.transcript)
        assertEquals(RecordingStatus.DONE, recording.status)
        assertEquals(listOf("Lives in Pune"), learned)
    }

    @Test
    fun `cleaning up continues after an interruption, and never loses text`() = runTest {
        transcribeChunk = { (1..200).joinToString(" ") { "This is sentence $it of a very long story that goes on." } }
        val id = record(seconds = 3)
        val seen = mutableListOf<String>()
        refine = { if (seen.isNotEmpty()) throw kotlinx.coroutines.CancellationException("app closed") else it.also(seen::add) }
        runCatching { processor.processAll() }
        assertEquals(RecordingStatus.REFINING, repository.get(id)!!.status)
        assertEquals(1, repository.get(id)!!.refinedParts)

        // A summary instead of a rewrite must not replace what was said.
        refine = { seen += it; "A long story." }
        processor.processAll()

        val recording = repository.get(id)!!
        assertEquals(RecordingStatus.DONE, recording.status)
        assertEquals(seen.distinct().size, seen.size)
        assertEquals(recording.transcript.split(Regex("\\s+")), recording.refined.split(Regex("\\s+")))
    }

    @Test
    fun `failing to clean up keeps the results and the original transcript`() = runTest {
        refine = { throw java.io.IOException("out of memory") }
        val id = record(seconds = 3)
        processor.processAll()
        val recording = repository.get(id)!!
        assertEquals(RecordingStatus.DONE, recording.status)
        assertEquals("chunk 0", recording.bestTranscript)
        assertEquals(2, taskDao.getForRecording(id).size)
    }

    @Test
    fun `a silent recording never reaches the chat model`() = runTest {
        transcribeChunk = { "" }
        val id = record(seconds = 3)
        processor.processAll()
        assertEquals(RecordingStatus.DONE, repository.get(id)!!.status)
        assertTrue(taskDao.getForRecording(id).isEmpty())
    }

    @Test
    fun `times that passed or can't be understood become plain to-dos`() = runTest {
        reply = "SUMMARY: x\nREMINDER: Call mom | tomorrow 5 pm\nREMINDER: Fix the tap | when I get time"
        val id = record(seconds = 3, at = System.currentTimeMillis() - 7 * 24 * 3_600_000L)
        processor.processAll()
        val tasks = taskDao.getForRecording(id)
        assertEquals(listOf("Call mom", "Fix the tap (when I get time)"), tasks.map { it.title })
        assertTrue(tasks.all { it.reminderAtMillis == null })
        assertTrue(alarms.isEmpty())
    }

    @Test
    fun `a recording cut off by the app dying is rescued, a current one is left alone`() = runTest {
        val (old, file) = repository.startRecording(now = 1_000)
        WavWriter(file).write(ShortArray(2 * SAMPLE_RATE), 2 * SAMPLE_RATE)
        val (current, _) = repository.startRecording(now = 5_000)

        repository.recoverInterrupted(appStartedAtMillis = 3_000)

        assertEquals(RecordingStatus.QUEUED, repository.get(old)!!.status)
        assertEquals(2_000L, repository.get(old)!!.durationMillis)
        assertEquals(RecordingStatus.RECORDING, repository.get(current)!!.status)
    }

    @Test
    fun `deleting a recording removes its audio and keeps its notes and tasks`() = runTest {
        val id = record(seconds = 3)
        processor.processAll()
        assertEquals(TRANSCRIPT_COMPLETE, repository.get(id)!!.transcribedSamples)

        repository.delete(id)

        assertNull(repository.get(id))
        assertTrue(folder.root.listFiles().orEmpty().isEmpty())
        assertEquals(1, noteDao.rows.value.size)
        assertEquals(2, taskDao.observeAll().first().size)
    }
}
