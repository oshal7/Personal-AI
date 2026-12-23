package com.personalai.app.journal

import android.util.Log
import com.personalai.app.data.prefs.UserPreferences
import com.personalai.app.data.repository.ModelRepository
import com.personalai.app.domain.model.ModelInfo
import com.personalai.llama.LlamaSession
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Shares the single loaded chat model between open chats and background work on recordings. The
 * model remembers one conversation at a time, so whoever used it last "owns" that memory; anyone
 * else has to set it up again from their own system prompt before continuing.
 */
class LlmCoordinator(
    private val session: LlamaSession,
    private val modelRepository: ModelRepository,
    private val userPreferences: UserPreferences,
) : TextGenerator {

    private val mutex = Mutex()
    private var owner: Any? = null

    private val _isWorkingInBackground = MutableStateFlow(false)

    /** True while a recording is being organised, so chats can explain why they have to wait. */
    val isWorkingInBackground: StateFlow<Boolean> = _isWorkingInBackground.asStateFlow()

    /**
     * Waits for the model, makes sure it holds [newOwner]'s conversation, then runs [block].
     * [systemPrompt] is only evaluated when the conversation has to be set up again. Returns false
     * without running [block] when no model could be loaded.
     */
    suspend fun withConversation(newOwner: Any, systemPrompt: suspend () -> String, block: suspend () -> Unit = {}): Boolean =
        mutex.withLock {
            if (!ensureLoaded()) return false
            if (owner !== newOwner) {
                session.setSystemPrompt(systemPrompt())
                owner = newOwner
            }
            block()
            true
        }

    /** Lets the active model look at photos. Only call inside [withConversation]'s block. */
    suspend fun preparePhotos() {
        val vision = userPreferences.activeModel.first().vision?.takeIf(modelRepository::isDownloaded)
            ?: throw IOException("Photo support isn't downloaded")
        session.loadVision(modelRepository.localFile(vision).absolutePath)
    }

    /** Makes [conversation] be set up from scratch next time, e.g. after its messages were edited. */
    suspend fun forget(conversation: Any) = mutex.withLock {
        if (owner === conversation) owner = null
    }

    /** Replaces the loaded model with [model]. */
    suspend fun switchTo(model: ModelInfo) = mutex.withLock {
        owner = null
        session.cleanUp()
        loadChatModel(model)
        userPreferences.setActiveModel(model)
    }

    override suspend fun isReady(): Boolean = modelRepository.isAvailable(userPreferences.activeModel.first())

    /**
     * Loads [model] from this app's download, or straight from another app's copy (e.g. Wander's)
     * when only that one exists, so the same model is never downloaded twice.
     */
    private suspend fun loadChatModel(model: ModelInfo) {
        val copy = modelRepository.sharedCopy(model)
        val fd = copy?.let { modelRepository.shared.open(it) }
        if (copy != null && fd != null) {
            session.loadModelFromFd(fd, "${model.displayName} from ${copy.appName}")
        } else {
            // This app's own download (the session reports a missing file as a load error).
            session.loadModel(modelRepository.localFile(model).absolutePath)
        }
    }

    override suspend fun generate(system: String, user: String, maxTokens: Int): String = mutex.withLock {
        _isWorkingInBackground.value = true
        try {
            // A failed load leaves the session in an error state that only cleanUp() clears.
            if (session.state.value is LlamaSession.State.Error) session.cleanUp()
            if (!ensureLoaded()) throw IOException("Couldn't load the chat model")
            owner = null
            session.setSystemPrompt(system)
            val reply = StringBuilder()
            session.sendUserPrompt(user, maxTokens, temperature = PRECISE).collect { reply.append(it) }
            if (reply.isBlank()) throw IOException("The chat model gave no answer")
            reply.toString()
        } finally {
            _isWorkingInBackground.value = false
        }
    }

    private companion object {
        /** Little randomness, so extracting and rewriting stick to what was said. */
        const val PRECISE = 0.2f
    }

    private suspend fun ensureLoaded(): Boolean {
        // The native backend initialises asynchronously, so wait for it to leave
        // Uninitialized/Initializing instead of checking once at a potentially too early instant.
        val state = session.state.first {
            it !is LlamaSession.State.Uninitialized && it !is LlamaSession.State.Initializing
        }
        return when (state) {
            is LlamaSession.State.ModelReady -> true
            is LlamaSession.State.Initialized -> try {
                owner = null
                loadChatModel(userPreferences.activeModel.first())
                true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // session.state already carries the failure for the UI.
                Log.e("LlmCoordinator", "Couldn't load the chat model", e)
                false
            }
            else -> false
        }
    }
}
