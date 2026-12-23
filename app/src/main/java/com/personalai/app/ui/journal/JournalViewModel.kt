package com.personalai.app.ui.journal

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personalai.app.data.db.RecordingEntity
import com.personalai.app.data.db.RecordingStatus
import com.personalai.app.data.db.TaskEntity
import com.personalai.app.data.prefs.UserPreferences
import com.personalai.app.data.repository.ModelRepository
import com.personalai.app.data.repository.RecordingRepository
import com.personalai.app.data.repository.TaskRepository
import com.personalai.app.domain.model.ModelInfo
import com.personalai.app.domain.model.ModelRegistry
import com.personalai.app.journal.Recorder
import com.personalai.app.reminder.ReminderScheduler
import com.personalai.whisper.WhisperEngine
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Which models still have to be downloaded before recordings can be fully processed. */
data class MissingModels(val speech: ModelInfo? = null, val chat: ModelInfo? = null, val isDownloading: Boolean = false, val error: String? = null) {
    val downloadBytes: Long get() = listOfNotNull(speech, chat).flatMap { it.downloads }.sumOf { it.approxSizeBytes }
}

/** Shared by the journal list and the recording page, which both explain what processing is waiting for. */
fun observeMissingModels(modelRepository: ModelRepository, userPreferences: UserPreferences): Flow<MissingModels> = combine(
    userPreferences.speechModel,
    userPreferences.activeModel,
    // Files only appear or disappear around a change of the current download.
    combine(modelRepository.currentDownload, modelRepository.queuedDownloads) { current, queued -> listOfNotNull(current) + queued },
    modelRepository.downloadErrors,
) { speech, chat, downloading, errors ->
    // A chat model shared by another app (e.g. Wander) counts; speech models must be local.
    val missing = listOf(speech, chat).filterNot { if (it.kind == com.personalai.app.domain.model.ModelKind.CHAT) modelRepository.isAvailable(it) else modelRepository.isDownloaded(it) }
    MissingModels(
        speech = speech.takeIf { it in missing },
        chat = chat.takeIf { it in missing },
        isDownloading = missing.isNotEmpty() && missing.all { model -> downloading.any { it.id == model.id } },
        error = missing.firstNotNullOfOrNull { errors[it.id] },
    )
}

class JournalViewModel(
    recordingRepository: RecordingRepository,
    modelRepository: ModelRepository,
    userPreferences: UserPreferences,
    private val recorder: Recorder,
    private val taskRepository: TaskRepository,
    private val reminderScheduler: ReminderScheduler,
    private val startDownload: (ModelInfo) -> Unit,
) : ViewModel() {

    /** Null until loaded, so the empty state doesn't flash on opening. */
    val recordings: StateFlow<List<RecordingEntity>?> = recordingRepository.observeRecordings()
        .map { list -> list.filter { it.status != RecordingStatus.RECORDING } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Reminders due by the end of today, earliest first, including missed ones. */
    val dueToday: StateFlow<List<TaskEntity>> = taskRepository.observeTasks()
        .map { tasks ->
            val endOfDay = LocalDate.now().plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
            tasks.filter { !it.isDone && it.reminderAtMillis != null && it.reminderAtMillis < endOfDay }.sortedBy { it.reminderAtMillis }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val suggestions: StateFlow<List<String>> = userPreferences.suggestions
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** The recommended chat model, when an older one is in use. */
    val betterModel: StateFlow<ModelInfo?> = userPreferences.activeModel
        .map { active -> ModelRegistry.default.takeIf { modelRepository.isDownloaded(active) && active == ModelRegistry.llama3b } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val recorderError: StateFlow<String?> = recorder.error

    val missingModels: StateFlow<MissingModels> = observeMissingModels(modelRepository, userPreferences)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MissingModels())

    val isSpeechSupported: Boolean = WhisperEngine.isSupported()

    fun downloadMissingModels() {
        missingModels.value.let { listOfNotNull(it.speech, it.chat) }.forEach(startDownload)
    }

    fun complete(task: TaskEntity) {
        viewModelScope.launch {
            taskRepository.setDone(task.id, true)
            reminderScheduler.cancel(task.id)
        }
    }

    fun dismissError() = recorder.clearError()
}
