package com.personalai.app.data.repository

import com.personalai.app.audio.repairHeader
import com.personalai.app.data.db.NoteDao
import com.personalai.app.data.db.NoteEntity
import com.personalai.app.data.db.RecordingDao
import com.personalai.app.data.db.RecordingEntity
import com.personalai.app.data.db.RecordingStatus
import com.personalai.app.data.db.TaskDao
import com.personalai.app.data.db.TaskEntity
import com.personalai.app.journal.Insights
import com.personalai.app.reminder.ReminderScheduler
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.flow.Flow

/** Recordings shorter than this are accidental taps. */
private const val MIN_DURATION_MILLIS = 700L

/** What one recording turned into, for the "ready" notification. */
data class SavedInsights(val title: String, val notes: Int, val todos: Int, val reminders: Int)

/**
 * Owns recordings, their audio files, and the notes and tasks created from them.
 *
 * @param inTransaction runs its block as one database transaction, so a crash can't leave half of a
 * recording's notes and tasks saved (which processing it again would then duplicate).
 */
class RecordingRepository(
    private val recordingDao: RecordingDao,
    private val noteDao: NoteDao,
    private val taskDao: TaskDao,
    private val reminderScheduler: ReminderScheduler,
    private val recordingsDir: File,
    private val zone: () -> ZoneId = { ZoneId.systemDefault() },
    private val inTransaction: suspend (suspend () -> Unit) -> Unit,
) {

    fun observeRecordings(): Flow<List<RecordingEntity>> = recordingDao.observeAll()

    fun observeRecording(id: Long): Flow<RecordingEntity?> = recordingDao.observe(id)

    suspend fun get(id: Long): RecordingEntity? = recordingDao.getById(id)

    suspend fun withStatus(vararg statuses: RecordingStatus): List<RecordingEntity> = recordingDao.getByStatus(statuses.toList())

    /** The audio on disk, or null when it was deleted or never finished being created. */
    fun audioFile(recording: RecordingEntity): File? =
        recording.audioFileName?.let { File(recordingsDir, it) }?.takeIf { it.exists() }

    /** Creates the row first so the audio is findable even if the app dies a second into recording. */
    suspend fun startRecording(now: Long = System.currentTimeMillis()): Pair<Long, File> {
        val id = recordingDao.insert(
            RecordingEntity(title = defaultTitle(now), audioFileName = null, createdAtMillis = now, status = RecordingStatus.RECORDING)
        )
        recordingsDir.mkdirs()
        val file = File(recordingsDir, "recording-$id.wav")
        recordingDao.setAudioFile(id, file.name)
        return id to file
    }

    /** Returns false if the recording was too short to keep. */
    suspend fun finishRecording(id: Long, durationMillis: Long): Boolean {
        if (durationMillis < MIN_DURATION_MILLIS) {
            delete(id)
            return false
        }
        recordingDao.finishAudio(id, durationMillis, RecordingStatus.QUEUED)
        return true
    }

    /**
     * Rescues recordings that were cut off by the app being killed or the phone restarting. Only
     * those begun before [appStartedAtMillis] qualify; a later one is still being recorded.
     */
    suspend fun recoverInterrupted(appStartedAtMillis: Long) {
        for (recording in withStatus(RecordingStatus.RECORDING)) {
            if (recording.createdAtMillis >= appStartedAtMillis) continue
            finishRecording(recording.id, audioFile(recording)?.let(::repairHeader) ?: 0)
        }
    }

    /** Call only when nothing is being processed. */
    suspend fun requeueUnfinished() {
        for (recording in withStatus(RecordingStatus.TRANSCRIBING)) recordingDao.setStatus(recording.id, RecordingStatus.QUEUED)
        for (recording in withStatus(RecordingStatus.EXTRACTING)) recordingDao.setStatus(recording.id, RecordingStatus.TRANSCRIBED)
    }

    suspend fun setStatus(id: Long, status: RecordingStatus, error: String? = null) = recordingDao.setStatus(id, status, error)

    suspend fun saveTranscript(id: Long, transcript: String, transcribedSamples: Long) =
        recordingDao.setTranscript(id, transcript, transcribedSamples)

    suspend fun saveRefined(id: Long, refined: String, parts: Int) = recordingDao.setRefined(id, refined, parts)

    suspend fun rename(id: Long, title: String) = recordingDao.setTitle(id, title)

    /** Continues a failed recording from the step that failed. */
    suspend fun retry(id: Long) {
        val recording = get(id) ?: return
        if (recording.status != RecordingStatus.FAILED) return
        val hasFullTranscript = recording.transcribedSamples == TRANSCRIPT_COMPLETE
        recordingDao.setStatus(id, if (hasFullTranscript) RecordingStatus.TRANSCRIBED else RecordingStatus.QUEUED)
    }

    /** Transcribes and extracts again from scratch, e.g. after switching to a better model. */
    suspend fun startOver(id: Long) {
        val recording = get(id) ?: return
        recordingDao.setRefined(id, "", 0)
        if (audioFile(recording) != null) {
            recordingDao.setTranscript(id, "", 0)
            recordingDao.setStatus(id, RecordingStatus.QUEUED)
        } else {
            recordingDao.setStatus(id, RecordingStatus.TRANSCRIBED)
        }
    }

    /**
     * Saves everything the model found, replacing whatever an earlier run saved for the same
     * recording. Finished tasks are kept. Times are relative to when the recording was made; a time
     * that already passed becomes a plain to-do instead of a reminder that could never fire.
     */
    suspend fun saveInsights(id: Long, insights: Insights, now: Long = System.currentTimeMillis()): SavedInsights? {
        val recording = get(id) ?: return null
        val recordedAt = Instant.ofEpochMilli(recording.createdAtMillis).atZone(zone()).toLocalDateTime()
        val title = insights.title.ifBlank { recording.title }
        val previous = taskDao.getForRecording(id)
        val finishedTitles = previous.filter { it.isDone }.map { it.title.lowercase() }.toSet()
        val tasks = insights.todos.filter { it.title.lowercase() !in finishedTitles }.map { draft ->
            val time = draft.dueAt(recordedAt)
            TaskEntity(
                // Keep a time that couldn't be understood visible rather than dropping it.
                title = if (draft.whenPhrase != null && draft.whenPhrase != draft.title && time == null) "${draft.title} (${draft.whenPhrase})" else draft.title,
                sourceSessionId = 0,
                createdAtMillis = now,
                reminderAtMillis = time?.atZone(zone())?.toInstant()?.toEpochMilli()?.takeIf { it > now },
                sourceRecordingId = id,
            )
        }

        val saved = mutableListOf<TaskEntity>()
        inTransaction {
            saved.clear()
            noteDao.deleteForRecording(id)
            previous.filterNot { it.isDone }.forEach { taskDao.delete(it.id) }
            insights.notes.forEach {
                noteDao.insert(NoteEntity(body = it, sourceRecordingId = id, createdAtMillis = now, updatedAtMillis = now))
            }
            tasks.forEach { saved += it.copy(id = taskDao.insert(it)) }
            recordingDao.setInsights(id, title, insights.summary)
            recordingDao.setRefined(id, "", 0)
            recordingDao.setStatus(id, RecordingStatus.REFINING)
        }
        previous.forEach { reminderScheduler.cancel(it.id) }
        saved.forEach { task -> task.reminderAtMillis?.let { reminderScheduler.schedule(task.id, task.title, it) } }

        val reminders = saved.count { it.reminderAtMillis != null }
        return SavedInsights(title, notes = insights.notes.size, todos = saved.size - reminders, reminders = reminders)
    }

    /** Frees the space the audio takes and keeps the transcript and everything made from it. */
    suspend fun deleteAudio(id: Long) {
        get(id)?.let { audioFile(it)?.delete() }
        recordingDao.setAudioFile(id, null)
    }

    /** Deletes the recording. Its notes and tasks stay: they're the user's own items by now. */
    suspend fun delete(id: Long) {
        get(id)?.let { audioFile(it)?.delete() }
        inTransaction {
            noteDao.detachFromRecording(id)
            taskDao.detachFromRecording(id)
            recordingDao.deleteById(id)
        }
    }

    private fun defaultTitle(millis: Long): String =
        Instant.ofEpochMilli(millis).atZone(zone()).format(DateTimeFormatter.ofPattern("EEEE, h:mm a", Locale.ENGLISH))

    companion object {
        /** Stored as the transcribed position once the whole recording has been transcribed. */
        const val TRANSCRIPT_COMPLETE = Long.MAX_VALUE
    }
}
