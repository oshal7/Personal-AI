package com.personalai.app.ui.journal

import android.media.MediaPlayer
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personalai.app.data.db.NoteEntity
import com.personalai.app.data.db.RecordingEntity
import com.personalai.app.data.db.RecordingStatus
import com.personalai.app.data.db.TaskEntity
import com.personalai.app.data.prefs.UserPreferences
import com.personalai.app.data.repository.ModelRepository
import com.personalai.app.data.repository.NoteRepository
import com.personalai.app.data.repository.RecordingRepository
import com.personalai.app.data.repository.TaskRepository
import com.personalai.app.reminder.ReminderScheduler
import java.io.IOException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class Playback(val isPlaying: Boolean = false, val positionMillis: Int = 0)

class RecordingViewModel(
    private val recordingId: Long,
    private val recordingRepository: RecordingRepository,
    private val noteRepository: NoteRepository,
    private val taskRepository: TaskRepository,
    private val reminderScheduler: ReminderScheduler,
    modelRepository: ModelRepository,
    userPreferences: UserPreferences,
    private val startProcessing: suspend () -> Unit,
) : ViewModel() {

    val recording: StateFlow<RecordingEntity?> = recordingRepository.observeRecording(recordingId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val notes: StateFlow<List<NoteEntity>> = noteRepository.observeForRecording(recordingId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val tasks: StateFlow<List<TaskEntity>> = taskRepository.observeForRecording(recordingId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val missingModels: StateFlow<MissingModels> = observeMissingModels(modelRepository, userPreferences)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MissingModels())

    private var player: MediaPlayer? = null
    private var positionUpdates: Job? = null
    private val _playback = MutableStateFlow(Playback())
    val playback: StateFlow<Playback> = _playback.asStateFlow()

    fun togglePlayback() {
        val current = player ?: openPlayer() ?: return
        if (current.isPlaying) {
            current.pause()
            positionUpdates?.cancel()
            _playback.value = Playback(isPlaying = false, positionMillis = current.currentPosition)
        } else {
            current.start()
            positionUpdates = viewModelScope.launch {
                while (current.isPlaying) {
                    _playback.value = Playback(isPlaying = true, positionMillis = current.currentPosition)
                    delay(200)
                }
            }
        }
    }

    fun seekTo(positionMillis: Int) {
        val current = player ?: openPlayer() ?: return
        current.seekTo(positionMillis)
        _playback.value = _playback.value.copy(positionMillis = positionMillis)
    }

    private fun openPlayer(): MediaPlayer? {
        val file = recording.value?.let(recordingRepository::audioFile) ?: return null
        val created = MediaPlayer()
        return try {
            created.setDataSource(file.absolutePath)
            created.prepare()
            created.setOnCompletionListener {
                positionUpdates?.cancel()
                _playback.value = Playback()
            }
            created.also { player = it }
        } catch (e: IOException) {
            created.release()
            null
        }
    }

    private fun closePlayer() {
        positionUpdates?.cancel()
        player?.release()
        player = null
        _playback.value = Playback()
    }

    fun rename(title: String) {
        if (title.isBlank()) return
        viewModelScope.launch { recordingRepository.rename(recordingId, title.trim()) }
    }

    fun retry() = process { recordingRepository.retry(recordingId) }

    fun startOver() = process { recordingRepository.startOver(recordingId) }

    private fun process(prepare: suspend () -> Unit) {
        viewModelScope.launch {
            prepare()
            startProcessing()
        }
    }

    fun setTaskDone(task: TaskEntity, isDone: Boolean) {
        viewModelScope.launch {
            taskRepository.setDone(task.id, isDone)
            if (isDone) reminderScheduler.cancel(task.id)
        }
    }

    fun deleteTask(task: TaskEntity) {
        viewModelScope.launch {
            reminderScheduler.cancel(task.id)
            taskRepository.delete(task.id)
        }
    }

    fun deleteNote(note: NoteEntity) {
        viewModelScope.launch { noteRepository.delete(note.id) }
    }

    fun deleteAudio() {
        closePlayer()
        viewModelScope.launch { recordingRepository.deleteAudio(recordingId) }
    }

    fun delete(onDeleted: () -> Unit) {
        closePlayer()
        viewModelScope.launch {
            recordingRepository.delete(recordingId)
            onDeleted()
        }
    }

    override fun onCleared() = closePlayer()
}

/** Plain text for sharing. The first line is the title, which receiving apps use as a note's name. */
fun shareText(recording: RecordingEntity, notes: List<NoteEntity>, tasks: List<TaskEntity>): String = buildString {
    appendLine(recording.title)
    if (recording.summary.isNotBlank()) appendLine().appendLine(recording.summary)
    if (notes.isNotEmpty()) {
        appendLine()
        notes.forEach { appendLine("• ${it.body}") }
    }
    if (tasks.isNotEmpty()) {
        appendLine()
        tasks.forEach { appendLine("${if (it.isDone) "☑" else "☐"} ${it.title}") }
    }
    val text = if (recording.status == RecordingStatus.REFINING) recording.transcript else recording.bestTranscript
    if (text.isNotBlank()) appendLine().appendLine(text)
}.trim()
