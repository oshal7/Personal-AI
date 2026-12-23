package com.personalai.app.ui.chat

import android.content.Context
import com.personalai.app.assistant.AssistantContext
import com.personalai.app.assistant.AssistantSaver
import com.personalai.app.data.db.ChatMessageDao
import com.personalai.app.data.db.ChatMessageEntity
import com.personalai.app.data.db.ChatSessionDao
import com.personalai.app.data.db.ChatSessionEntity
import com.personalai.app.data.db.MemoryDao
import com.personalai.app.data.db.MemoryEntity
import com.personalai.app.data.db.MessageRole
import com.personalai.app.data.db.SpaceDao
import com.personalai.app.data.db.SpaceEntity
import com.personalai.app.data.db.TaskDao
import com.personalai.app.data.db.TaskEntity
import com.personalai.app.data.prefs.UserPreferences
import com.personalai.app.data.repository.ChatRepository
import com.personalai.app.data.repository.MemoryRepository
import com.personalai.app.data.repository.ModelRepository
import com.personalai.app.data.repository.NoteRepository
import com.personalai.app.data.repository.RecordingRepository
import com.personalai.app.data.repository.SpaceRepository
import com.personalai.app.data.repository.TaskRepository
import com.personalai.app.domain.model.Language
import com.personalai.app.domain.model.Languages
import com.personalai.app.domain.model.ModelInfo
import com.personalai.app.domain.model.ModelRegistry
import com.personalai.app.domain.model.ThemeMode
import com.personalai.app.journal.FakeNoteDao
import com.personalai.app.journal.FakeRecordingDao
import com.personalai.app.journal.LlmCoordinator
import com.personalai.app.reminder.ReminderScheduler
import com.personalai.app.voice.SpeechInputManager
import com.personalai.app.voice.TtsManager
import com.personalai.llama.LlamaSession
import io.mockk.every
import io.mockk.mockk
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

internal class FakeChatMessageDao : ChatMessageDao {
    private val nextId = AtomicLong(1)
    private val state = MutableStateFlow<List<ChatMessageEntity>>(emptyList())

    override fun observeForSession(sessionId: Long): Flow<List<ChatMessageEntity>> =
        state.map { messages -> messages.filter { it.sessionId == sessionId } }

    override suspend fun insert(message: ChatMessageEntity): Long {
        val id = nextId.getAndIncrement()
        state.value = (state.value + message.copy(id = id)).sortedBy { it.timestampMillis }
        return id
    }

    override suspend fun getImages(sessionId: Long, fromMessageId: Long): List<String> =
        state.value.filter { it.sessionId == sessionId && it.id >= fromMessageId }.mapNotNull { it.imageFileName }

    override suspend fun deleteForSession(sessionId: Long) {
        state.value = state.value.filterNot { it.sessionId == sessionId }
    }

    override suspend fun deleteFromMessage(sessionId: Long, fromMessageId: Long) {
        state.value = state.value.filterNot { it.sessionId == sessionId && it.id >= fromMessageId }
    }
}

private class FakeChatSessionDao : ChatSessionDao {
    private val nextId = AtomicLong(1)
    private val state = MutableStateFlow<List<ChatSessionEntity>>(emptyList())

    override fun observeAll(): Flow<List<ChatSessionEntity>> = state.map { it.sortedByDescending { s -> s.updatedAtMillis } }

    override suspend fun getById(id: Long): ChatSessionEntity? = state.value.firstOrNull { it.id == id }

    override suspend fun insert(session: ChatSessionEntity): Long {
        val id = nextId.getAndIncrement()
        state.value = state.value + session.copy(id = id)
        return id
    }

    override suspend fun touch(id: Long, title: String, preview: String, updatedAtMillis: Long) {
        state.value = state.value.map {
            if (it.id == id) it.copy(title = title, lastMessagePreview = preview, updatedAtMillis = updatedAtMillis) else it
        }
    }

    override suspend fun delete(session: ChatSessionEntity) {
        state.value = state.value.filterNot { it.id == session.id }
    }

    override suspend fun deleteById(id: Long) {
        state.value = state.value.filterNot { it.id == id }
    }
}

internal class FakeTaskDao : TaskDao {
    private val nextId = AtomicLong(1)
    private val state = MutableStateFlow<List<TaskEntity>>(emptyList())

    override fun observeAll(): Flow<List<TaskEntity>> = state

    override fun observeForRecording(recordingId: Long): Flow<List<TaskEntity>> =
        state.map { tasks -> tasks.filter { it.sourceRecordingId == recordingId } }

    override suspend fun getForRecording(recordingId: Long): List<TaskEntity> =
        state.value.filter { it.sourceRecordingId == recordingId }

    override suspend fun detachFromRecording(recordingId: Long) {
        state.value = state.value.map { if (it.sourceRecordingId == recordingId) it.copy(sourceRecordingId = null) else it }
    }

    override suspend fun insert(task: TaskEntity): Long {
        val id = nextId.getAndIncrement()
        state.value = state.value + task.copy(id = id)
        return id
    }

    override suspend fun setDone(id: Long, isDone: Boolean) {
        state.value = state.value.map { if (it.id == id) it.copy(isDone = isDone) else it }
    }

    override suspend fun getPendingReminders(): List<TaskEntity> =
        state.value.filter { !it.isDone && it.reminderAtMillis != null }

    override suspend fun delete(id: Long) {
        state.value = state.value.filterNot { it.id == id }
    }
}

private class FakeSpaceDao : SpaceDao {
    private val nextId = AtomicLong(1)
    private val state = MutableStateFlow<List<SpaceEntity>>(emptyList())

    override fun observeAll(): Flow<List<SpaceEntity>> = state

    override suspend fun getById(id: Long): SpaceEntity? = state.value.firstOrNull { it.id == id }

    override suspend fun insert(space: SpaceEntity): Long {
        val id = nextId.getAndIncrement()
        state.value = state.value + space.copy(id = id)
        return id
    }

    override suspend fun deleteById(id: Long) {
        state.value = state.value.filterNot { it.id == id }
    }
}

internal class FakeMemoryDao : MemoryDao {
    private val rows = MutableStateFlow<List<MemoryEntity>>(emptyList())
    override fun observeAll(): Flow<List<MemoryEntity>> = rows
    override suspend fun insert(memory: MemoryEntity): Long = (rows.value.size + 1L).also { rows.value += memory.copy(id = it) }
    override suspend fun delete(id: Long) { rows.value = rows.value.filterNot { it.id == id } }
    override suspend fun deleteAll() { rows.value = emptyList() }
}

internal class FakeReminderScheduler : ReminderScheduler {
    val alarms = mutableMapOf<Long, Long>()
    override fun schedule(taskId: Long, title: String, triggerAtMillis: Long) { alarms[taskId] = triggerAtMillis }
    override fun cancel(taskId: Long) { alarms -= taskId }
}

internal class FakeUserPreferences : UserPreferences {
    private val state = MutableStateFlow(ModelRegistry.default)
    override val activeModel: Flow<ModelInfo> = state

    override val speechModel: Flow<ModelInfo> = MutableStateFlow(ModelRegistry.defaultSpeech)
    override val languages: Flow<List<Language>> = MutableStateFlow(listOf(Languages.english))
    override val spokenReplies: Flow<Boolean> = MutableStateFlow(true)
    override val learnAboutMe: Flow<Boolean> = MutableStateFlow(true)
    override val themeMode: Flow<ThemeMode> = MutableStateFlow(ThemeMode.SYSTEM)
    override val suggestions = MutableStateFlow<List<String>>(emptyList())

    override suspend fun setActiveModel(model: ModelInfo) {
        state.value = model
    }

    override suspend fun setSpeechModel(model: ModelInfo) = Unit

    override suspend fun setLanguages(languages: List<Language>) = Unit
    override suspend fun setSpokenReplies(enabled: Boolean) = Unit
    override suspend fun setLearnAboutMe(enabled: Boolean) = Unit
    override suspend fun setThemeMode(mode: ThemeMode) = Unit
    override suspend fun setSuggestions(suggestions: List<String>) {
        this.suggestions.value = suggestions
    }
}

/** Stands in for the JNI-backed session so the ViewModel's state-machine handling can be tested without native code. */
internal class FakeLlamaSession : LlamaSession {
    private val _state = MutableStateFlow<LlamaSession.State>(LlamaSession.State.Uninitialized)
    override val state: StateFlow<LlamaSession.State> = _state.asStateFlow()

    var loadModelCalls = 0
    var systemPromptCalls = 0

    fun moveTo(newState: LlamaSession.State) {
        _state.value = newState
    }

    override suspend fun loadModel(pathToModel: String) {
        loadModelCalls++
        _state.value = LlamaSession.State.ModelReady
    }

    val systemPrompts = mutableListOf<String>()

    override suspend fun setSystemPrompt(systemPrompt: String) {
        systemPromptCalls++
        systemPrompts += systemPrompt
    }

    override suspend fun loadVision(pathToProjector: String) = Unit

    val prompts = mutableListOf<String>()
    var reply: (String) -> String = { "ok" }

    override fun sendUserPrompt(message: String, maxTokens: Int, imagePath: String?, temperature: Float): Flow<String> =
        kotlinx.coroutines.flow.flow {
            prompts += message
            emit(reply(message))
        }

    override fun stopGeneration() {}

    override fun cleanUp() {}

    override fun destroy() {}
}

class ChatViewModelTest {

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun fakeModelRepository(): ModelRepository {
        val context: Context = mockk(relaxed = true)
        every { context.filesDir } returns java.io.File(System.getProperty("java.io.tmpdir"), "chatvm-test-${System.nanoTime()}").apply { mkdirs() }
        return ModelRepository(context)
    }

    private fun fakeChatRepository() = ChatRepository(FakeChatMessageDao(), FakeChatSessionDao())

    private fun fakeTaskRepository() = TaskRepository(FakeTaskDao())

    private fun fakeSpeechInputManager() = SpeechInputManager(mockk(relaxed = true))

    private fun fakeTtsManager() = mockk<TtsManager>(relaxed = true).also {
        every { it.state } returns MutableStateFlow<TtsManager.State>(TtsManager.State.Idle).asStateFlow()
    }

    private fun fakeUserPreferences(): UserPreferences = FakeUserPreferences()

    private val memoryRepository = MemoryRepository(FakeMemoryDao())
    private val noteRepository = NoteRepository(FakeNoteDao())
    private val scheduler = FakeReminderScheduler()

    private fun fakeSpaceRepository() = SpaceRepository(FakeSpaceDao())

    private fun viewModel(
        chatRepository: ChatRepository = fakeChatRepository(),
        llamaSession: LlamaSession = FakeLlamaSession(),
        taskRepository: TaskRepository = fakeTaskRepository(),
        initialSessionId: Long = 0L,
        llmCoordinator: LlmCoordinator = LlmCoordinator(llamaSession, fakeModelRepository(), fakeUserPreferences()),
    ) = ChatViewModel(
        chatRepository,
        fakeModelRepository(),
        llamaSession,
        fakeSpeechInputManager(),
        fakeTtsManager(),
        fakeUserPreferences(),
        fakeSpaceRepository(),
        initialSessionId,
        llmCoordinator = llmCoordinator,
        assistantContext = AssistantContext(
            memoryRepository, taskRepository, noteRepository,
            RecordingRepository(FakeRecordingDao(), FakeNoteDao(), FakeTaskDao(), scheduler, java.io.File("unused"), inTransaction = { it() }),
        ),
        saver = AssistantSaver(llmCoordinator, taskRepository, noteRepository, memoryRepository, scheduler),
        images = mockk(relaxed = true),
    )

    @Test
    fun `model load is not skipped when native backend is still initializing at ViewModel creation`() = runTest {
        val llamaSession = FakeLlamaSession()
        val viewModel = viewModel(llamaSession = llamaSession)

        // Simulates the real race: the native backend's async init hasn't completed yet
        // when the ViewModel is constructed.
        assertTrue(llamaSession.state.value is LlamaSession.State.Uninitialized)
        llamaSession.moveTo(LlamaSession.State.Initializing)
        llamaSession.moveTo(LlamaSession.State.Initialized)

        assertEquals(1, llamaSession.loadModelCalls)
        assertEquals(1, llamaSession.systemPromptCalls)
        assertTrue(viewModel.sessionState.value is LlamaSession.State.ModelReady)
    }

    @Test
    fun `model load is skipped when backend reports an error instead of Initialized`() = runTest {
        val llamaSession = FakeLlamaSession()
        viewModel(llamaSession = llamaSession)

        llamaSession.moveTo(LlamaSession.State.Error(RuntimeException("native init failed")))

        assertEquals(0, llamaSession.loadModelCalls)
    }

    @Test
    fun `send button stays disabled until the model finishes loading`() = runTest {
        val llamaSession = FakeLlamaSession()
        val chatRepository = fakeChatRepository()
        val viewModel = viewModel(chatRepository = chatRepository, llamaSession = llamaSession)
        viewModel.onInputChange("hello")

        viewModel.sendMessage()
        assertEquals(0L, viewModel.sessionId.value)

        llamaSession.moveTo(LlamaSession.State.Initialized)
        viewModel.onInputChange("hello")
        viewModel.sendMessage()

        val messages = viewModel.messages.first()
        assertEquals(listOf("hello" to MessageRole.USER, "ok" to MessageRole.ASSISTANT), messages.map { it.content to it.role })
    }

    @Test
    fun `sending the first message lazily creates a session instead of reusing the sentinel`() = runTest {
        val llamaSession = FakeLlamaSession()
        val viewModel = viewModel(llamaSession = llamaSession, initialSessionId = 0L)
        llamaSession.moveTo(LlamaSession.State.Initialized)

        assertEquals(0L, viewModel.sessionId.value)
        viewModel.onInputChange("first message")
        viewModel.sendMessage()

        assertTrue(viewModel.sessionId.value != 0L)
    }

    @Test
    fun `asking for a reminder creates it and says so`() = runTest {
        val llamaSession = FakeLlamaSession()
        val taskRepository = fakeTaskRepository()
        val viewModel = viewModel(llamaSession = llamaSession, taskRepository = taskRepository)
        llamaSession.moveTo(LlamaSession.State.Initialized)
        llamaSession.reply = { "TODO: Call the dentist | tomorrow at 10 am\nTODO: Buy milk | none" }

        viewModel.onInputChange("remind me to call the dentist tomorrow at 10 am and add milk to my list")
        viewModel.sendMessage()

        val tasks = taskRepository.observeTasks().first()
        assertEquals(listOf("Call the dentist", "Buy milk"), tasks.map { it.title })
        assertEquals(mapOf(tasks[0].id to tasks[0].reminderAtMillis), scheduler.alarms)
        val answer = viewModel.messages.first { it.size == 2 }.last().content
        assertTrue(answer, answer.startsWith("⏰ Reminder: Call the dentist, ") && answer.endsWith("✅ To-do: Buy milk"))
    }

    @Test
    fun `things to remember are kept for later chats`() = runTest {
        val llamaSession = FakeLlamaSession()
        val viewModel = viewModel(llamaSession = llamaSession)
        llamaSession.moveTo(LlamaSession.State.Initialized)
        llamaSession.reply = { "NOTE: I am allergic to peanuts" }
        viewModel.onInputChange("remember that I'm allergic to peanuts")
        viewModel.sendMessage()

        llamaSession.reply = { "ok" }
        viewModel.onInputChange("what can I eat?")
        viewModel.sendMessage()

        assertTrue(llamaSession.systemPrompts.last().contains("- I am allergic to peanuts"))
        assertTrue(noteRepository.observeNotes().first().isEmpty())
    }

    @Test
    fun `a request with nothing to save is answered like any other message`() = runTest {
        val llamaSession = FakeLlamaSession()
        val taskRepository = fakeTaskRepository()
        val viewModel = viewModel(llamaSession = llamaSession, taskRepository = taskRepository)
        llamaSession.moveTo(LlamaSession.State.Initialized)
        llamaSession.reply = { if (it.startsWith("Message: ")) "NONE" else "Sure" }

        viewModel.onInputChange("I always forget names, save it for a bad day")
        viewModel.sendMessage()

        assertEquals("Sure", viewModel.messages.first { it.size == 2 }.last().content)
        assertTrue(taskRepository.observeTasks().first().isEmpty())
    }

    @Test
    fun `a failed answer is explained and the next message still works`() = runTest {
        val llamaSession = FakeLlamaSession()
        val viewModel = viewModel(llamaSession = llamaSession)
        llamaSession.moveTo(LlamaSession.State.Initialized)
        llamaSession.reply = { throw java.io.IOException("Too long") }
        viewModel.onInputChange("hello")
        viewModel.sendMessage()
        assertEquals("Too long", viewModel.error.value)

        llamaSession.reply = { "ok" }
        viewModel.onInputChange("hello again")
        viewModel.sendMessage()
        assertNull(viewModel.error.value)
        assertEquals("ok", viewModel.messages.first { it.size == 3 }.last().content)
    }

    @Test
    fun `a chat gets its history back after the model was used for a recording`() = runTest {
        val llamaSession = FakeLlamaSession()
        val coordinator = LlmCoordinator(llamaSession, fakeModelRepository(), fakeUserPreferences())
        val viewModel = viewModel(llamaSession = llamaSession, llmCoordinator = coordinator)
        llamaSession.moveTo(LlamaSession.State.Initialized)
        viewModel.onInputChange("my dog is called Bruno")
        viewModel.sendMessage()

        coordinator.generate("organise this", "a recording", maxTokens = 10)
        viewModel.onInputChange("what is he called?")
        viewModel.sendMessage()

        val prompt = llamaSession.systemPrompts.last()
        assertTrue(prompt.contains("User: my dog is called Bruno"))
        assertTrue(prompt.contains("Assistant: ok"))
        // The new question is sent as the actual message, so repeating it here would ask it twice.
        assertTrue(!prompt.contains("what is he called?"))
    }

    @Test
    fun `continuing the same chat does not rebuild its context`() = runTest {
        val llamaSession = FakeLlamaSession()
        val viewModel = viewModel(llamaSession = llamaSession)
        llamaSession.moveTo(LlamaSession.State.Initialized)

        repeat(3) {
            viewModel.onInputChange("message $it")
            viewModel.sendMessage()
        }

        assertEquals(1, llamaSession.systemPromptCalls)
    }
}
