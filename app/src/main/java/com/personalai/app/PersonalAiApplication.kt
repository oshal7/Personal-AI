package com.personalai.app

import android.app.Application
import androidx.room.withTransaction
import com.personalai.app.assistant.AssistantContext
import com.personalai.app.assistant.AssistantSaver
import com.personalai.app.assistant.ImageStore
import com.personalai.app.assistant.SuggestionMaker
import com.personalai.app.data.db.AppDatabase
import com.personalai.app.data.prefs.UserPreferencesImpl
import com.personalai.app.data.repository.ChatRepository
import com.personalai.app.data.repository.MemoryRepository
import com.personalai.app.data.repository.ModelRepository
import com.personalai.app.data.repository.NoteRepository
import com.personalai.app.data.repository.RecordingRepository
import com.personalai.app.data.repository.SpaceRepository
import com.personalai.app.data.repository.TaskRepository
import com.personalai.app.domain.model.ModelInfo
import com.personalai.app.integration.ConnectedApps
import com.personalai.app.journal.JournalProcessor
import com.personalai.app.journal.LlmCoordinator
import com.personalai.app.journal.Recorder
import com.personalai.app.journal.WhisperSpeechToText
import com.personalai.app.reminder.AlarmScheduler
import com.personalai.app.service.ModelDownloadService
import com.personalai.app.service.ProcessingService
import com.personalai.app.voice.SpeechInputManager
import com.personalai.app.voice.TtsManager
import com.personalai.llama.LlamaBridge
import com.personalai.whisper.WhisperEngine
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class PersonalAiApplication : Application() {

    val database by lazy { AppDatabase.create(this) }
    val chatRepository by lazy { ChatRepository(database.chatMessageDao(), database.chatSessionDao(), imageStore::delete) }
    val taskRepository by lazy { TaskRepository(database.taskDao()) }
    val spaceRepository by lazy { SpaceRepository(database.spaceDao()) }
    val modelRepository by lazy { ModelRepository(applicationContext) }
    val llamaSession by lazy { LlamaBridge.getSession(applicationContext) }
    val speechToText by lazy { WhisperSpeechToText(WhisperEngine(), modelRepository, userPreferences) }
    val speechInputManager by lazy { SpeechInputManager(applicationContext, speechToText) }
    val ttsManager by lazy { TtsManager(applicationContext) }
    val userPreferences by lazy { UserPreferencesImpl(applicationContext, modelRepository::isDownloaded) }
    val alarmScheduler by lazy { AlarmScheduler(applicationContext) }
    val noteRepository by lazy { NoteRepository(database.noteDao()) }
    val recordingRepository by lazy {
        RecordingRepository(
            recordingDao = database.recordingDao(),
            noteDao = database.noteDao(),
            taskDao = database.taskDao(),
            reminderScheduler = alarmScheduler,
            recordingsDir = File(filesDir, "recordings"),
            inTransaction = { block -> database.withTransaction { block() } },
        )
    }
    val llmCoordinator by lazy { LlmCoordinator(llamaSession, modelRepository, userPreferences) }
    val journalProcessor by lazy {
        JournalProcessor(recordingRepository, speechToText, llmCoordinator) { recordingId, facts ->
            if (userPreferences.learnAboutMe.first()) facts.forEach { memoryRepository.add(it, recordingId) }
        }
    }
    val memoryRepository by lazy { MemoryRepository(database.memoryDao()) }
    val imageStore by lazy { ImageStore(contentResolver, File(filesDir, "images")) }
    val assistantContext by lazy { AssistantContext(memoryRepository, taskRepository, noteRepository, recordingRepository) }
    val assistantSaver by lazy { AssistantSaver(llmCoordinator, taskRepository, noteRepository, memoryRepository, alarmScheduler) }
    val suggestionMaker by lazy { SuggestionMaker(llmCoordinator, memoryRepository, taskRepository, recordingRepository, userPreferences) }
    val recorder = Recorder()
    val connectedApps by lazy { ConnectedApps(applicationContext) }

    private val startedAtMillis = System.currentTimeMillis()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Downloads [model] and whatever goes with it, in the background. */
    fun download(model: ModelInfo) = model.downloads.filterNot(modelRepository::isDownloaded).forEach { ModelDownloadService.start(this, it) }

    /** Picks up recordings that were cut off or still need work. Called whenever the app is opened. */
    fun resumePendingWork() {
        scope.launch {
            recordingRepository.recoverInterrupted(startedAtMillis)
            ProcessingService.startIfNeeded(this@PersonalAiApplication)
        }
    }
}
