package com.personalai.whisper

import java.io.File
import java.io.IOException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Runs a local Whisper model via whisper.cpp. Holds one model at a time; every native call is
 * confined to a single thread because a whisper context isn't safe for concurrent use.
 */
class WhisperEngine {

    private external fun nativeLoad(modelPath: String): Long
    private external fun nativeTranscribe(handle: Long, samples: FloatArray, languages: String, hindiPrompt: String, threads: Int): ByteArray?
    private external fun nativeAbort(handle: Long)
    private external fun nativeFree(handle: Long)

    @OptIn(ExperimentalCoroutinesApi::class)
    private val dispatcher = Dispatchers.IO.limitedParallelism(1)

    @Volatile
    private var handle = 0L
    private var loadedPath: String? = null

    /** Loads [model], replacing whichever model was loaded before. No-op if it's already loaded. */
    suspend fun load(model: File) = withContext(dispatcher) {
        if (loadedPath == model.absolutePath) return@withContext
        if (!isSupported()) throw IOException("This phone's processor can't run the speech model")
        System.loadLibrary("personalai_whisper")
        free()
        handle = nativeLoad(model.absolutePath)
        if (handle == 0L) throw IOException("Couldn't load the speech model")
        loadedPath = model.absolutePath
    }

    /**
     * Transcribes up to 30 seconds of 16 kHz mono audio in the range -1..1.
     *
     * @param languages codes such as "en" or "th" of the languages that may be spoken. With more than
     * one, the language is decided from the audio.
     * @param hindiPrompt example text that steers spelling and script when the audio is Hindi.
     */
    suspend fun transcribe(samples: FloatArray, languages: List<String>, hindiPrompt: String = ""): String = coroutineScope {
        // A chunk takes seconds of native work, so cancellation has to reach into whisper.cpp.
        val abortOnCancel = launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                awaitCancellation()
            } finally {
                if (handle != 0L) nativeAbort(handle)
            }
        }
        val text = withContext(dispatcher) {
            check(handle != 0L) { "No speech model loaded" }
            val bytes = nativeTranscribe(handle, samples, languages.joinToString(","), hindiPrompt, threadCount())
            ensureActive()
            bytes?.toString(Charsets.UTF_8)?.trim() ?: throw IOException("Transcription failed")
        }
        abortOnCancel.cancel()
        text
    }

    /** Frees the model's memory. The next [load] brings it back. */
    suspend fun unload() = withContext(NonCancellable + dispatcher) { free() }

    private fun free() {
        if (handle != 0L) nativeFree(handle)
        handle = 0L
        loadedPath = null
    }

    /** Leaves two cores free so the UI (and an active recording) stays smooth. */
    private fun threadCount(): Int = (Runtime.getRuntime().availableProcessors() - 2).coerceIn(2, 6)

    companion object {
        /**
         * The native library is compiled for ARMv8.2 with dot-product and half-float
         * instructions (nearly every phone since 2018); running it without them would crash.
         */
        fun isSupported(): Boolean = supported

        private val supported by lazy {
            val features = runCatching {
                File("/proc/cpuinfo").useLines { lines -> lines.firstOrNull { it.startsWith("Features") }.orEmpty() }
            }.getOrDefault("").split(' ', '\t')
            features.containsAll(listOf("asimddp", "asimdhp", "fphp"))
        }
    }
}
