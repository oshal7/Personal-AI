package com.personalai.app.ui.settings

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personalai.app.data.prefs.SpeechLanguage
import com.personalai.app.data.prefs.UserPreferences
import com.personalai.app.data.repository.DownloadProgress
import com.personalai.app.data.repository.ModelRepository
import com.personalai.app.domain.model.ModelInfo
import com.personalai.app.domain.model.ModelKind
import com.personalai.app.domain.model.ModelRegistry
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
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val speechLanguage: StateFlow<SpeechLanguage> = userPreferences.speechLanguage
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SpeechLanguage.MIXED)

    private fun uiItem(model: ModelInfo, activeIds: Set<String>): ModelUiItem {
        val progress = (modelRepository.downloadState.value as? DownloadProgress.InProgress)
            ?.takeIf { modelRepository.currentDownload.value?.id == model.id }
        val isDownloaded = modelRepository.isDownloaded(model)
        return ModelUiItem(
            model = model,
            isActive = isDownloaded && model.id in activeIds,
            isDownloaded = isDownloaded,
            isQueued = modelRepository.queuedDownloads.value.any { it.id == model.id },
            downloadPercent = progress?.let {
                if (it.totalBytes > 0) (it.bytesRead * 100 / it.totalBytes).toInt().coerceIn(0, 100) else 0
            },
            downloadError = modelRepository.downloadErrors.value[model.id],
        )
    }

    fun download(model: ModelInfo) {
        viewModelScope.launch {
            // Whichever speech model is chosen first should simply work once it has downloaded.
            if (model.kind == ModelKind.SPEECH && !modelRepository.isDownloaded(userPreferences.speechModel.first())) {
                userPreferences.setSpeechModel(model)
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

    fun setSpeechLanguage(language: SpeechLanguage) {
        viewModelScope.launch { userPreferences.setSpeechLanguage(language) }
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
