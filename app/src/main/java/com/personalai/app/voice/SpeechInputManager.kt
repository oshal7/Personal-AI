package com.personalai.app.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.personalai.app.audio.MemoryRecording
import com.personalai.app.audio.Microphone
import com.personalai.app.journal.SpeechToText
import com.personalai.app.journal.transcribeAll
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Voice input for chat. With a speech model downloaded, it records until the user taps stop and
 * transcribes with that model. Until then it falls back to Android's [SpeechRecognizer], which
 * ends by itself at the first pause.
 */
class SpeechInputManager(private val context: Context, private val speechToText: SpeechToText? = null) {

    sealed class State {
        data object Idle : State()
        data object Listening : State()
        data object Transcribing : State()
        data class PartialResult(val text: String) : State()
        /** [endedByUser] is false when Android's recogniser stopped by itself, possibly mid-thought. */
        data class FinalResult(val text: String, val endedByUser: Boolean) : State()
        data class Error(val message: String) : State()
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()

    private var recognizer: SpeechRecognizer? = null

    private val scope by lazy { CoroutineScope(SupervisorJob() + Dispatchers.Main) }
    private var dictation: Job? = null

    @Volatile
    private var finishRequested = false

    fun isAvailable(): Boolean = SpeechRecognizer.isRecognitionAvailable(context)

    fun startListening() {
        if (dictation?.isActive == true) return
        dictation = scope.launch {
            if (speechToText?.isReady() == true) dictate(speechToText) else startSystemRecognizer()
        }
    }

    private suspend fun dictate(speechToText: SpeechToText) {
        finishRequested = false
        try {
            val recording = MemoryRecording()
            _state.value = State.Listening
            Microphone.record(shouldStop = { finishRequested || recording.isFull }, onSamples = recording::append)
            _state.value = State.Transcribing
            _state.value = State.FinalResult(speechToText.transcribeAll(recording), endedByUser = true)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _state.value = State.Error(e.message ?: "Voice input failed")
        } finally {
            speechToText.release()
        }
    }

    private fun startSystemRecognizer() {
        if (!isAvailable()) {
            _state.value = State.Error("Voice input isn't available on this device")
            return
        }
        releaseRecognizer()
        finishRequested = false

        val newRecognizer = SpeechRecognizer.createSpeechRecognizer(context)
        recognizer = newRecognizer
        newRecognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                _state.value = State.Listening
            }

            override fun onBeginningOfSpeech() = Unit
            override fun onRmsChanged(rmsdB: Float) = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() = Unit
            override fun onEvent(eventType: Int, params: Bundle?) = Unit

            override fun onError(error: Int) {
                _state.value = State.Error(describeError(error))
            }

            override fun onResults(results: Bundle?) {
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                _state.value = State.FinalResult(text, endedByUser = finishRequested)
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val text = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                if (text.isNotBlank()) {
                    _state.value = State.PartialResult(text)
                }
            }
        })

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        }
        newRecognizer.startListening(intent)
    }

    /** Ends voice input and keeps what was said: the text arrives as [State.FinalResult]. */
    fun finishListening() {
        finishRequested = true
        recognizer?.stopListening()
    }

    private fun releaseRecognizer() {
        recognizer?.cancel()
        recognizer?.destroy()
        recognizer = null
    }

    fun resetToIdle() {
        _state.value = State.Idle
    }

    private fun describeError(error: Int): String = when (error) {
        SpeechRecognizer.ERROR_NO_MATCH -> "Didn't catch that — try again"
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No speech detected"
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Network error"
        SpeechRecognizer.ERROR_AUDIO -> "Audio recording error"
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission is required"
        else -> "Voice input failed"
    }
}
