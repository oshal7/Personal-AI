package com.personalai.app.ui.modeldownload

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personalai.app.data.repository.DownloadProgress
import com.personalai.app.data.repository.ModelRepository
import com.personalai.app.domain.model.ModelInfo
import com.personalai.app.domain.model.ModelRegistry
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

sealed class DownloadUiState {
    data object Idle : DownloadUiState()
    data class Downloading(val percent: Int) : DownloadUiState()
    data object Done : DownloadUiState()
    data class Error(val message: String) : DownloadUiState()
}

/**
 * The download itself runs in `ModelDownloadService` so it survives the screen turning off or
 * this ViewModel/Activity being torn down; [startBackgroundDownload] just starts that service,
 * and [uiState] mirrors its progress from [ModelRepository]. Other models may be downloading at
 * the same time, so only what concerns [model] counts.
 */
class ModelDownloadViewModel(
    private val modelRepository: ModelRepository,
    private val startBackgroundDownload: () -> Unit,
) : ViewModel() {

    val model: ModelInfo = ModelRegistry.default

    val uiState: StateFlow<DownloadUiState> = combine(
        modelRepository.currentDownload,
        modelRepository.queuedDownloads,
        modelRepository.downloadState,
        modelRepository.downloadErrors,
    ) { _, _, _, _ -> currentUiState() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), currentUiState())

    fun startDownload() {
        if (uiState.value is DownloadUiState.Downloading) return
        startBackgroundDownload()
    }

    private fun currentUiState(): DownloadUiState {
        if (modelRepository.isDownloaded(model)) return DownloadUiState.Done
        modelRepository.downloadErrors.value[model.id]?.let { return DownloadUiState.Error(it) }
        if (modelRepository.currentDownload.value?.id == model.id) {
            val progress = modelRepository.downloadState.value as? DownloadProgress.InProgress
            val percent = progress?.takeIf { it.totalBytes > 0 }?.let { (it.bytesRead * 100 / it.totalBytes).toInt().coerceIn(0, 100) }
            return DownloadUiState.Downloading(percent ?: 0)
        }
        if (modelRepository.queuedDownloads.value.any { it.id == model.id }) return DownloadUiState.Downloading(0)
        return DownloadUiState.Idle
    }
}
