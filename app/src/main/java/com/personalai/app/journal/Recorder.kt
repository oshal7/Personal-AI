package com.personalai.app.journal

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** The journal recording in progress. [level] is how loud the microphone input is, 0 to 1. */
data class ActiveRecording(val recordingId: Long, val elapsedMillis: Long = 0, val isPaused: Boolean = false, val level: Float = 0f)

/** Connects the recording service, which owns the microphone, with whichever screen is showing it. */
class Recorder {
    private val _active = MutableStateFlow<ActiveRecording?>(null)
    val active: StateFlow<ActiveRecording?> = _active.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    @Volatile
    var stopRequested = false
        private set

    fun setPaused(paused: Boolean) = _active.update { it?.copy(isPaused = paused, level = 0f) }

    fun stop() {
        stopRequested = true
    }

    fun clearError() {
        _error.value = null
    }

    /** Shows [message] wherever recording was asked for, e.g. when microphone access is missing. */
    fun failed(message: String) {
        _error.value = message
    }

    internal fun started(recordingId: Long) {
        stopRequested = false
        _error.value = null
        _active.value = ActiveRecording(recordingId)
    }

    internal fun progress(elapsedMillis: Long, level: Float) = _active.update { it?.copy(elapsedMillis = elapsedMillis, level = level) }

    internal fun finished(error: String? = null) {
        _active.value = null
        _error.value = error
    }
}
