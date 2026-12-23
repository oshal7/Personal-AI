package com.personalai.app.ui.settings

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personalai.app.data.prefs.UserPreferences
import com.personalai.app.data.repository.DownloadProgress
import com.personalai.app.data.repository.ModelRepository
import com.personalai.app.domain.model.Language
import com.personalai.app.domain.model.ModelInfo
import com.personalai.app.domain.model.ModelKind
import com.personalai.app.domain.model.ModelRegistry
import com.personalai.app.domain.model.ThemeMode
import com.personalai.app.journal.LlmCoordinator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class ModelUiItem(
    val model: ModelInfo,
    val isActive: Boolean,
    val isDownloaded: Boolean,
    val isQueued: Boolean,
    val downloadPercent: Int?,
    val downloadError: String?,
    /** Set when the model is there but the part that lets it see photos isn't. */
    val canAddPhotos: Boolean,
)

/**
 * Drives the model lists in Settings. The active models live in [UserPreferences] and the actual
 * download in [ModelRepository]/`ModelDownloadService`; this just combines both into lists the
 * UI can render, plus the "use this model" action.
 */
class SettingsViewModel(
    private val modelRepository: ModelRepository,
    private val userPreferences: UserPreferences,
    private val llmCoordinator: LlmCoordinator,
    private val startDownload: (ModelInfo) -> Unit,
) : ViewModel() {

    private val refreshTrigger = MutableStateFlow(0)

    private val _isSwitching = MutableStateFlow(false)
    val isSwitching: StateFlow<Boolean> = _isSwitching.asStateFlow()

    private val downloads: Flow<Any?> = combine(
        modelRepository.currentDownload,
        modelRepository.downloadState,
        modelRepository.queuedDownloads,
        modelRepository.downloadErrors,
        refreshTrigger,
    ) { values -> values.toList() }

    val models: StateFlow<List<ModelUiItem>> =
        combine(userPreferences.activeModel, userPreferences.speechModel, downloads) { chat, speech, _ ->
            ModelRegistry.all.map { model -> uiItem(model, activeIds = setOf(chat.id, speech.id)) }
                // Earlier models only take up room in the list, unless they're on the phone.
                .filter { it.model in ModelRegistry.offered || it.isDownloaded || it.isQueued || it.downloadPercent != null }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val languages: StateFlow<List<Language>> = userPreferences.languages
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val spokenReplies: StateFlow<Boolean> = userPreferences.spokenReplies
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)
    val learnAboutMe: StateFlow<Boolean> = userPreferences.learnAboutMe
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    val themeMode: StateFlow<ThemeMode?> = userPreferences.themeMode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private fun uiItem(model: ModelInfo, activeIds: Set<String>): ModelUiItem {
        val progress = (modelRepository.downloadState.value as? DownloadProgress.InProgress)
            ?.takeIf { model.downloads.any { it.id == modelRepository.currentDownload.value?.id } }
        val isDownloaded = modelRepository.isDownloaded(model)
        return ModelUiItem(
            model = model,
            isActive = isDownloaded && model.id in activeIds,
            isDownloaded = isDownloaded,
            isQueued = modelRepository.queuedDownloads.value.any { queued -> model.downloads.any { it.id == queued.id } },
            downloadPercent = progress?.let {
                if (it.totalBytes > 0) (it.bytesRead * 100 / it.totalBytes).toInt().coerceIn(0, 100) else 0
            },
            downloadError = model.downloads.firstNotNullOfOrNull { modelRepository.downloadErrors.value[it.id] },
            canAddPhotos = isDownloaded && model.vision?.let(modelRepository::isDownloaded) == false,
        )
    }

    fun download(model: ModelInfo) {
        viewModelScope.launch {
            // Whichever speech model is chosen first should simply work once it has downloaded.
            if (model.kind == ModelKind.SPEECH && !modelRepository.isDownloaded(userPreferences.speechModel.first())) {
                userPreferences.setSpeechModel(model)
            }
            if (model.kind == ModelKind.CHAT && !modelRepository.isDownloaded(userPreferences.activeModel.first())) {
                userPreferences.setActiveModel(model)
            }
            startDownload(model)
        }
    }

    fun delete(model: ModelInfo) {
        viewModelScope.launch {
            val active = if (model.kind == ModelKind.SPEECH) userPreferences.speechModel else userPreferences.activeModel
            if (active.first().id == model.id) return@launch
            modelRepository.delete(model)
            refreshTrigger.value++
        }
    }

    fun addLanguage(language: Language) = changeLanguages { it + language }

    fun removeLanguage(language: Language) = changeLanguages { it - language }

    private fun changeLanguages(change: (List<Language>) -> List<Language>) {
        viewModelScope.launch {
            val changed = change(userPreferences.languages.first()).distinct()
            if (changed.isNotEmpty()) userPreferences.setLanguages(changed)
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { userPreferences.setThemeMode(mode) }
    }

    fun setSpokenReplies(enabled: Boolean) {
        viewModelScope.launch { userPreferences.setSpokenReplies(enabled) }
    }

    fun setLearnAboutMe(enabled: Boolean) {
        viewModelScope.launch { userPreferences.setLearnAboutMe(enabled) }
    }

    /** Makes [model] the one in use. A chat model is loaded right away in place of the current one. */
    fun setActive(model: ModelInfo) {
        if (!modelRepository.isDownloaded(model) || _isSwitching.value) return
        viewModelScope.launch(Dispatchers.IO) {
            _isSwitching.value = true
            try {
                if (model.kind == ModelKind.SPEECH) userPreferences.setSpeechModel(model) else llmCoordinator.switchTo(model)
            } catch (e: Exception) {
                // The chat session's state already reflects the failure for the UI.
                Log.e("SettingsViewModel", "Couldn't switch to ${model.id}", e)
            } finally {
                _isSwitching.value = false
            }
        }
    }
}
