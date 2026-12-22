package com.personalai.app.ui.chat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personalai.app.data.db.ChatMessageEntity
import com.personalai.app.data.db.MessageRole
import com.personalai.app.data.prefs.UserPreferences
import com.personalai.app.data.repository.ChatRepository
import com.personalai.app.data.repository.ModelRepository
import com.personalai.app.data.repository.SpaceRepository
import com.personalai.app.data.repository.TaskRepository
import com.personalai.app.domain.model.SYSTEM_PROMPT
import com.personalai.app.domain.tools.TaskSuggestionDetector
import com.personalai.app.journal.LlmCoordinator
import com.personalai.app.journal.TranscriptSplitter
import com.personalai.app.voice.SpeechInputManager
import com.personalai.app.voice.TtsManager
import com.personalai.llama.LlamaSession
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

private const val MAX_HISTORY_TOKENS = 1_500

/** A [sessionId] of 0 means "new, unsaved chat" — no row is created until the first message is sent. */
class ChatViewModel(
    private val chatRepository: ChatRepository,
    modelRepository: ModelRepository,
    private val llamaSession: LlamaSession,
    private val taskRepository: TaskRepository,
    private val speechInputManager: SpeechInputManager,
    private val ttsManager: TtsManager,
    userPreferences: UserPreferences,
    private val spaceRepository: SpaceRepository,
    initialSessionId: Long = 0L,
    initialSpaceId: Long? = null,
    private val llmCoordinator: LlmCoordinator = LlmCoordinator(llamaSession, modelRepository, userPreferences),
) : ViewModel() {

    private val _sessionId = MutableStateFlow(initialSessionId)
    val sessionId: StateFlow<Long> = _sessionId.asStateFlow()

    /** The space this chat belongs to, if any. Resolved once at init: from the existing session row when resuming, or from [initialSpaceId] for a brand-new chat. */
    private var spaceId: Long? = initialSpaceId

    private var basePrompt = SYSTEM_PROMPT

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

    private val _taskSuggestion = MutableStateFlow<String?>(null)
    val taskSuggestion: StateFlow<String?> = _taskSuggestion.asStateFlow()

    val voiceState: StateFlow<SpeechInputManager.State> = speechInputManager.state
    val ttsState: StateFlow<TtsManager.State> = ttsManager.state

    init {
        viewModelScope.launch {
            if (initialSessionId != 0L) {
                spaceId = chatRepository.getSession(initialSessionId)?.spaceId
            }
            val space = spaceId?.let { spaceRepository.getSpace(it) }
            _activeSpaceName.value = space?.name
            if (space != null && space.skillContent.isNotBlank()) {
                basePrompt = "$SYSTEM_PROMPT\n\nAdditional context for this conversation:\n${space.skillContent}"
            }
            // Loads the model if needed, so it's ready by the time the first message is typed.
            llmCoordinator.withConversation(this@ChatViewModel, ::systemPromptWithHistory)
        }

        viewModelScope.launch {
            speechInputManager.state.collect { state ->
                when (state) {
                    is SpeechInputManager.State.PartialResult -> _inputText.value = state.text
                    is SpeechInputManager.State.FinalResult -> {
                        _inputText.value = state.text
                        speechInputManager.resetToIdle()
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
        val id = _sessionId.value
        if (id == 0L) return basePrompt
        val history = chatRepository.observeMessages(id).first()
            .filter { it.id != unansweredMessage }
            .map { "${if (it.role == MessageRole.USER) "User" else "Assistant"}: ${it.content}" }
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

    fun startVoiceInput() = speechInputManager.startListening()

    fun stopVoiceInput() = speechInputManager.finishListening()

    fun dismissTaskSuggestion() {
        _taskSuggestion.value = null
    }

    /** Only ever called after an explicit user tap — tasks are never saved silently. */
    fun confirmTaskSuggestion() {
        val suggestion = _taskSuggestion.value ?: return
        _taskSuggestion.value = null
        viewModelScope.launch {
            taskRepository.addTask(suggestion, _sessionId.value)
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
            _inputText.value = message.content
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
        if (text.isEmpty() || sessionState.value !is LlamaSession.State.ModelReady) return

        _inputText.value = ""
        viewModelScope.launch {
            val id = ensureSessionId()
            unansweredMessage = chatRepository.addMessage(id, MessageRole.USER, text)

            TaskSuggestionDetector.detect(text)?.let { suggestion -> _taskSuggestion.value = suggestion }

            val builder = StringBuilder()
            llmCoordinator.withConversation(this@ChatViewModel, ::systemPromptWithHistory) {
                llamaSession.sendUserPrompt(text).collect { token ->
                    builder.append(token)
                    _streamingReply.value = builder.toString()
                }
            }
            unansweredMessage = null

            val reply = builder.toString()
            _streamingReply.value = ""
            if (reply.isNotBlank()) {
                chatRepository.addMessage(id, MessageRole.ASSISTANT, reply)
            }
        }
    }
}
