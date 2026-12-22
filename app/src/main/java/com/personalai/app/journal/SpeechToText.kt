package com.personalai.app.journal

import com.personalai.app.audio.PcmSource
import com.personalai.app.audio.SpeechChunk
import com.personalai.app.audio.SpeechChunker
import com.personalai.app.data.prefs.UserPreferences
import com.personalai.app.data.repository.ModelRepository
import com.personalai.whisper.WhisperEngine
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

interface SpeechToText {
    /** Whether a speech model is downloaded. */
    suspend fun isReady(): Boolean
    suspend fun transcribe(chunk: SpeechChunk): String

    /** Frees the model's memory once there's nothing left to transcribe. */
    suspend fun release()
}

class WhisperSpeechToText(
    private val engine: WhisperEngine,
    private val modelRepository: ModelRepository,
    private val userPreferences: UserPreferences,
) : SpeechToText {

    override suspend fun isReady(): Boolean = modelRepository.isDownloaded(userPreferences.speechModel.first())

    /** Chat dictation and background work share the engine; one mustn't unload it halfway through the other. */
    private val mutex = Mutex()

    override suspend fun transcribe(chunk: SpeechChunk): String {
        if (chunk.isSilent) return ""
        val model = modelRepository.localFile(userPreferences.speechModel.first())
        val languages = userPreferences.languages.first().map { it.code }
        return mutex.withLock {
            engine.load(model)
            engine.transcribe(chunk.toFloats(), languages, HINDI_PROMPT)
        }
    }

    override suspend fun release() = withContext(NonCancellable) { mutex.withLock { engine.unload() } }

    private companion object {
        /** Shows Whisper the wanted style for mixed speech: Hindi in Devanagari, English words in English. */
        const val HINDI_PROMPT = "आज मैं office गया था, वहाँ client के साथ meeting थी। Weekend पर family के साथ time spend करूँगा।"
    }
}

/** Transcribes all of [source] in one go, for short dictation. */
suspend fun SpeechToText.transcribeAll(source: PcmSource): String {
    val text = StringBuilder()
    var position = 0L
    while (true) {
        val chunk = SpeechChunker.next(source, position) ?: break
        text.appendSpoken(transcribe(chunk))
        position = chunk.endSample
    }
    return text.toString()
}

fun StringBuilder.appendSpoken(text: String) {
    if (text.isBlank()) return
    if (isNotEmpty()) append(' ')
    append(text.trim())
}
