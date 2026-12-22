package com.personalai.app.voice

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Wraps the system [TextToSpeech] engine for on-device speech output; never touches the network itself. */
class TtsManager(context: Context) {

    sealed class State {
        data object Idle : State()
        data object Speaking : State()
        data class Error(val message: String) : State()
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()

    @Volatile
    private var ready = false

    private val tts: TextToSpeech = TextToSpeech(context.applicationContext) { status ->
        ready = status == TextToSpeech.SUCCESS
        if (!ready) _state.value = State.Error("Text-to-speech isn't available on this device")
    }

    /** Sentences handed to the engine that it hasn't finished yet. */
    private val pending = AtomicInteger()

    init {
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                _state.value = State.Speaking
            }

            override fun onDone(utteranceId: String?) {
                if (pending.decrementAndGet() <= 0) _state.value = State.Idle
            }

            @Deprecated("Required override of the deprecated single-arg onError")
            override fun onError(utteranceId: String?) {
                pending.set(0)
                _state.value = State.Error("Speech playback failed")
            }
        })
    }

    /** Reads [text] aloud, in a voice for the language it's written in. */
    fun speak(text: String) {
        stop()
        add(text)
    }

    /** Like [speak], but waits for what's being read now, so a reply can be read while it's being written. */
    fun add(text: String) {
        val plain = text.replace(Regex("""[*_`#>|~]"""), "").trim()
        if (!ready || plain.none { it.isLetterOrDigit() }) return
        for ((locale, part) in SpokenLanguage.split(plain)) {
            // Falls back to the phone's own voice when this language's voice isn't installed.
            if (tts.setLanguage(locale) < TextToSpeech.LANG_AVAILABLE) tts.setLanguage(Locale.getDefault())
            pending.incrementAndGet()
            tts.speak(part, TextToSpeech.QUEUE_ADD, null, UUID.randomUUID().toString())
        }
    }

    fun stop() {
        pending.set(0)
        tts.stop()
        _state.value = State.Idle
    }

    fun shutdown() {
        tts.stop()
        tts.shutdown()
    }
}
