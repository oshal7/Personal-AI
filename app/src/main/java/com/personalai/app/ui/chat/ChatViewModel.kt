package com.personalai.app.ui.chat

import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personalai.app.assistant.AssistantContext
import com.personalai.app.assistant.AssistantSaver
import com.personalai.app.assistant.ImageStore
import com.personalai.app.data.db.ChatMessageEntity
import com.personalai.app.data.db.MessageRole
import com.personalai.app.data.prefs.UserPreferences
import com.personalai.app.data.repository.ChatRepository
import com.personalai.app.data.repository.ModelRepository
import com.personalai.app.data.repository.SpaceRepository
import com.personalai.app.domain.model.Language
import com.personalai.app.domain.model.ModelInfo
import com.personalai.app.journal.LlmCoordinator
import com.personalai.app.journal.TranscriptSplitter
import com.personalai.app.voice.SpeechInputManager
import com.personalai.app.voice.TtsManager
import com.personalai.llama.LlamaSession
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

private const val MAX_HISTORY_TOKENS = 3_000
private val sentenceEnd = Regex("""[.!?।]\s|\n""")

/** Something to do as soon as a chat opens, e.g. from a suggestion, a shortcut or another app. */
data class ChatRequest(val text: String = "", val image: Uri? = null, val send: Boolean = false, val listen: Boolean = false)

/** Whether photos can be used: the model must support them and have its extra part downloaded. */
enum class PhotoSupport { READY, NEEDS_DOWNLOAD, DOWNLOADING, UNSUPPORTED }

/** A [sessionId] of 0 means "new, unsaved chat" — no row is created until the first message is sent. */
class ChatViewModel(
    private val chatRepository: ChatRepository,
    private val modelRepository: ModelRepository,
    private val llamaSession: LlamaSession,
    private val speechInputManager: SpeechInputManager,
    private val ttsManager: TtsManager,
    private val userPreferences: UserPreferences,
    private val spaceRepository: SpaceRepository,
    initialSessionId: Long = 0L,
    initialSpaceId: Long? = null,
    private val llmCoordinator: LlmCoordinator = LlmCoordinator(llamaSession, modelRepository, userPreferences),
    private val assistantContext: AssistantContext,
    private val saver: AssistantSaver,
    private val images: ImageStore,
    private val startDownload: (ModelInfo) -> Unit = {},
) : ViewModel() {

    private val _sessionId = MutableStateFlow(initialSessionId)
    val sessionId: StateFlow<Long> = _sessionId.asStateFlow()

    /** The space this chat belongs to, if any. Resolved once at init: from the existing session row when resuming, or from [initialSpaceId] for a brand-new chat. */
    private var spaceId: Long? = initialSpaceId

    private var spaceInstructions = ""

    /** The message being sent right now, which isn't part of the history yet. */
    private var unansweredMessage: Long? = null

    private val _activeSpaceName = MutableStateFlow<String?>(null)
    val activeSpaceName: StateFlow<String?> = _activeSpaceName.asStateFlow()

    val messages: StateFlow<List<ChatMessageEntity>> = _sessionId
        .flatMapLatest { id -> chatRepository.observeMessages(id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val sessionState: StateFlow<LlamaSession.State> = llamaSession.state

    /** True while the model is busy organising a recording and can't chat. */
    val isModelBusyElsewhere: StateFlow<Boolean> = llmCoordinator.isWorkingInBackground

    private val _streamingReply = MutableStateFlow("")
    val streamingReply: StateFlow<String> = _streamingReply.asStateFlow()

    private val _inputText = MutableStateFlow("")
    val inputText: StateFlow<String> = _inputText.asStateFlow()

    val voiceState: StateFlow<SpeechInputManager.State> = speechInputManager.state
    val ttsState: StateFlow<TtsManager.State> = ttsManager.state

    init {
        viewModelScope.launch {
            if (initialSessionId != 0L) {
                spaceId = chatRepository.getSession(initialSessionId)?.spaceId
            }
            val space = spaceId?.let { spaceRepository.getSpace(it) }
            _activeSpaceName.value = space?.name
            spaceInstructions = space?.skillContent.orEmpty()
            // Loads the model if needed, so it's ready by the time the first message is typed.
            llmCoordinator.withConversation(this@ChatViewModel, ::systemPromptWithHistory)
        }

        viewModelScope.launch {
            speechInputManager.state.collect { state ->
                when (state) {
                    is SpeechInputManager.State.PartialResult -> if (isDictating) _inputText.value = state.text
                    is SpeechInputManager.State.FinalResult -> if (isDictating) {
                        isDictating = false
                        speechInputManager.resetToIdle()
                        if (state.endedByUser && state.text.isNotBlank()) send(state.text, isSpoken = true) else _inputText.value = state.text
                    }
                    else -> Unit
                }
            }
        }
    }

    /**
     * The model only remembers one conversation, so when this chat is reopened, or a recording was
     * processed in between, its recent messages are handed back as part of the system prompt.
     */
    private suspend fun systemPromptWithHistory(): String {
        val basePrompt = assistantContext.systemPrompt() +
            if (spaceInstructions.isBlank()) "" else "\n\nAdditional context for this conversation:\n$spaceInstructions"
        val id = _sessionId.value
        if (id == 0L) return basePrompt
        val history = chatRepository.observeMessages(id).first()
            .filter { it.id != unansweredMessage }
            .map { "${if (it.role == MessageRole.USER) "User" else "Assistant"}: ${if (it.imageFileName != null) "[photo] " else ""}${it.content}" }
        var tokens = 0
        val recent = history.takeLastWhile { line ->
            tokens += TranscriptSplitter.estimateTokens(line)
            tokens <= MAX_HISTORY_TOKENS
        }
        if (recent.isEmpty()) return basePrompt
        return "$basePrompt\n\nThe conversation so far:\n${recent.joinToString("\n")}"
    }

    fun onInputChange(text: String) {
        _inputText.value = text
    }

    /** The microphone is shared, so other open chats must ignore what was said to this one. */
    private var isDictating = false

    fun startVoiceInput() {
        ttsManager.stop()
        isDictating = true
        speechInputManager.startListening()
    }

    fun stopVoiceInput() = speechInputManager.finishListening()

    val languages: StateFlow<List<Language>> = userPreferences.languages
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _image = MutableStateFlow<String?>(null)

    /** File name of the photo that goes with the next message. */
    val image: StateFlow<String?> = _image.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    val photoSupport: StateFlow<PhotoSupport> = combine(
        userPreferences.activeModel, modelRepository.currentDownload, modelRepository.queuedDownloads,
    ) { model, current, queued ->
        val vision = model.vision
        when {
            vision == null -> PhotoSupport.UNSUPPORTED
            modelRepository.isDownloaded(vision) -> PhotoSupport.READY
            (listOfNotNull(current) + queued).any { it.id == vision.id } -> PhotoSupport.DOWNLOADING
            else -> PhotoSupport.NEEDS_DOWNLOAD
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PhotoSupport.READY)

    val modelName: StateFlow<String> = userPreferences.activeModel.map { it.displayName }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "")

    fun imageFile(name: String): File = images.file(name)

    fun attachImage(source: Uri) {
        viewModelScope.launch { importImage(source) }
    }

    private suspend fun importImage(source: Uri) {
        try {
            val name = images.import(source)
            removeImage()
            _image.value = name
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("ChatViewModel", "Couldn't import a photo", e)
            _error.value = "That photo couldn't be opened"
        }
    }

    fun removeImage() {
        _image.value?.let { images.delete(listOf(it)) }
        _image.value = null
    }

    fun downloadPhotoSupport() {
        viewModelScope.launch { userPreferences.activeModel.first().vision?.let(startDownload) }
    }

    fun dismissError() {
        _error.value = null
    }

    fun handle(request: ChatRequest) {
        viewModelScope.launch {
            request.image?.let { importImage(it) }
            if (request.send) send(request.text) else if (request.text.isNotEmpty()) _inputText.value = request.text
            if (request.listen) startVoiceInput()
        }
    }

    fun stopGeneration() = llamaSession.stopGeneration()

    fun speakMessage(text: String) = ttsManager.speak(text)

    fun stopSpeaking() = ttsManager.stop()

    /** Loads [message]'s text back into the input box and drops it (and everything after it) so the edit can be resent. */
    fun startEditingMessage(message: ChatMessageEntity) {
        viewModelScope.launch {
            chatRepository.deleteFromMessage(message)
            llmCoordinator.forget(this@ChatViewModel)
            _inputText.value = message.content.takeIf { it != DEFAULT_PHOTO_QUESTION }.orEmpty()
        }
    }

    private suspend fun ensureSessionId(): Long {
        if (_sessionId.value == 0L) {
            _sessionId.value = chatRepository.createSession(spaceId)
        }
        return _sessionId.value
    }

    fun sendMessage() {
        val text = _inputText.value.trim()
        if ((text.isEmpty() && _image.value == null) || sessionState.value !is LlamaSession.State.ModelReady) return
        _inputText.value = ""
        send(text)
    }

    /** Unlike [sendMessage] this works while the model is still loading; the answer then just takes longer. */
    private fun send(message: String, isSpoken: Boolean = false) {
        val image = _image.value
        val text = message.trim().ifEmpty { if (image != null) DEFAULT_PHOTO_QUESTION else return }
        _image.value = null
        _error.value = null
        viewModelScope.launch {
            val id = ensureSessionId()
            val earlier = chatRepository.observeMessages(id).first().lastOrNull()?.content
            val messageId = chatRepository.addMessage(id, MessageRole.USER, text, image)
            unansweredMessage = messageId
            val readAloud = isSpoken && userPreferences.spokenReplies.first()
            try {
                val saved = if (image == null && AssistantSaver.isRequest(text)) saver.save(text, earlier) else emptyList()
                val reply = if (saved.isNotEmpty()) {
                    saved.joinToString("\n").also { if (readAloud) ttsManager.speak(it) }
                } else {
                    answer(text, image, readAloud)
                }
                if (reply.isNotBlank()) chatRepository.addMessage(id, MessageRole.ASSISTANT, reply)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("ChatViewModel", "Couldn't answer", e)
                llmCoordinator.forget(this@ChatViewModel)
                _error.value = e.message ?: "Something went wrong"
            } finally {
                if (unansweredMessage == messageId) unansweredMessage = null
                _streamingReply.value = ""
            }
        }
    }

    private suspend fun answer(text: String, image: String?, readAloud: Boolean): String {
        val prompt = if (image == null) assistantContext.withRelatedNotes(text) else text
        val reply = StringBuilder()
        var spokenUpTo = 0
        if (readAloud) ttsManager.stop()
        val hasModel = llmCoordinator.withConversation(this, ::systemPromptWithHistory) {
            if (image != null) llmCoordinator.preparePhotos()
            llamaSession.sendUserPrompt(prompt, imagePath = image?.let { images.file(it).absolutePath }).collect { token ->
                reply.append(token)
                _streamingReply.value = reply.toString()
                if (readAloud) {
                    // Read each sentence as soon as it's complete instead of waiting for the whole reply.
                    sentenceEnd.findAll(reply, spokenUpTo).lastOrNull()?.let { end ->
                        ttsManager.add(reply.substring(spokenUpTo, end.range.last + 1))
                        spokenUpTo = end.range.last + 1
                    }
                }
            }
        }
        if (!hasModel) throw IOException("The model couldn't be loaded. Close other apps and try again, or choose a smaller model in Settings.")
        if (readAloud) ttsManager.add(reply.substring(spokenUpTo))
        return reply.toString()
    }

    override fun onCleared() {
        removeImage()
        ttsManager.stop()
        if (isDictating) speechInputManager.finishListening()
    }

    private companion object {
        const val DEFAULT_PHOTO_QUESTION = "What's in this photo?"
    }
}
