package com.personalai.llama

import com.personalai.llama.LlamaSession.State
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/**
 * Public API for running a local GGUF model via llama.cpp. A single instance manages
 * the lifecycle of one loaded model at a time (load -> chat -> unload).
 */
interface LlamaSession {

    val state: StateFlow<State>

    /** Loads a GGUF model from [pathToModel]. Throws [UnsupportedModelException] on failure. */
    suspend fun loadModel(pathToModel: String)

    /**
     * Loads a GGUF model from an open file, e.g. one another app shares (so a model downloaded by
     * one app is used by the others without a second copy). Takes ownership of [file].
     */
    suspend fun loadModelFromFd(file: android.os.ParcelFileDescriptor, label: String)

    /** Sets the system prompt. Must be called once, immediately after [loadModel]. */
    suspend fun setSystemPrompt(systemPrompt: String)

    /**
     * Lets the loaded model look at images, using the projector file made for it. Does nothing if
     * that was done already; unloading the model undoes it.
     */
    suspend fun loadVision(pathToProjector: String)

    /**
     * Sends a user message and streams the assistant's reply token by token.
     *
     * @param imagePath a JPEG or PNG the message is about. Needs [loadVision].
     * @param temperature low for precise work such as extracting tasks, higher for conversation.
     */
    fun sendUserPrompt(
        message: String,
        maxTokens: Int = DEFAULT_MAX_TOKENS,
        imagePath: String? = null,
        temperature: Float = DEFAULT_TEMPERATURE,
    ): Flow<String>

    /**
     * Cancels an in-flight [sendUserPrompt] generation after the current token finishes.
     * The model stays loaded and ready for the next prompt. No-op if nothing is generating.
     */
    fun stopGeneration()

    /** Unloads the current model and frees native resources, or clears an [State.Error]. */
    fun cleanUp()

    /** Releases the native backend entirely. Call when the session is no longer needed. */
    fun destroy()

    sealed class State {
        data object Uninitialized : State()
        data object Initializing : State()
        data object Initialized : State()
        data object LoadingModel : State()
        data object UnloadingModel : State()
        data object ModelReady : State()
        data object ProcessingSystemPrompt : State()
        data object ProcessingUserPrompt : State()
        data object Generating : State()
        data class Error(val exception: Exception) : State()
    }

    companion object {
        const val DEFAULT_MAX_TOKENS = 1024
        const val DEFAULT_TEMPERATURE = 0.7f
    }
}

val State.isBusy: Boolean
    get() = this is State.Initializing ||
        this is State.LoadingModel ||
        this is State.UnloadingModel ||
        this is State.ProcessingSystemPrompt ||
        this is State.ProcessingUserPrompt ||
        this is State.Generating

class UnsupportedModelException : Exception()

/** One message couldn't be processed, for example because it was too long. The model stays usable. */
class PromptException(message: String) : IOException(message)
