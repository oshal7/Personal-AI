package com.personalai.app

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.StickyNote2
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.personalai.app.domain.model.ModelRegistry
import com.personalai.app.service.ProcessingService
import com.personalai.app.ui.chat.ChatRequest
import com.personalai.app.ui.chat.ChatScreen
import com.personalai.app.ui.chat.ChatViewModel
import com.personalai.app.ui.history.HistoryDrawerContent
import com.personalai.app.ui.history.HistoryViewModel
import com.personalai.app.ui.journal.JournalScreen
import com.personalai.app.ui.journal.JournalViewModel
import com.personalai.app.ui.journal.RecordingScreen
import com.personalai.app.ui.journal.RecordingViewModel
import com.personalai.app.ui.memory.MemoryScreen
import com.personalai.app.ui.memory.MemoryViewModel
import com.personalai.app.ui.modeldownload.ModelDownloadScreen
import com.personalai.app.ui.modeldownload.ModelDownloadViewModel
import com.personalai.app.ui.notes.NotesScreen
import com.personalai.app.ui.notes.NotesViewModel
import com.personalai.app.ui.recorder.RecorderScreen
import com.personalai.app.ui.recorder.RecordingStrip
import com.personalai.app.ui.recorder.rememberStartRecording
import com.personalai.app.ui.settings.SettingsScreen
import com.personalai.app.ui.settings.SettingsViewModel
import com.personalai.app.ui.spaces.SpacesScreen
import com.personalai.app.ui.spaces.SpacesViewModel
import com.personalai.app.ui.tasks.TasksScreen
import com.personalai.app.ui.tasks.TasksViewModel
import com.personalai.app.ui.theme.PersonalAITheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private const val ROUTE_JOURNAL = "journal"
private const val ROUTE_NOTES = "notes"
private const val ROUTE_RECORDING_PATTERN = "recording/{recordingId}"
private const val ROUTE_CHAT_PATTERN = "chat/{sessionId}?spaceId={spaceId}&requestId={requestId}"
private const val ROUTE_TASKS = "tasks"
private const val ROUTE_SETTINGS = "settings"
private const val ROUTE_SPACES = "spaces"
private const val ROUTE_MEMORY = "memory"
private const val ARG_SESSION_ID = "sessionId"
private const val ARG_SPACE_ID = "spaceId"
private const val ARG_REQUEST_ID = "requestId"
private const val ARG_RECORDING_ID = "recordingId"
private const val NO_SPACE = -1L

private fun recordingRoute(recordingId: Long) = "recording/$recordingId"

private fun chatRoute(sessionId: Long, spaceId: Long = NO_SPACE, requestId: Long = 0) = "chat/$sessionId?spaceId=$spaceId&requestId=$requestId"

private class Tab(val route: String, val pattern: String, val labelRes: Int, val icon: ImageVector)

/** The record button sits between the first two and the last two. */
private val tabs = listOf(
    Tab(ROUTE_JOURNAL, ROUTE_JOURNAL, R.string.tab_home, Icons.Filled.Home),
    Tab(chatRoute(0L), ROUTE_CHAT_PATTERN, R.string.tab_ask, Icons.Filled.AutoAwesome),
    Tab(ROUTE_TASKS, ROUTE_TASKS, R.string.tab_tasks, Icons.Filled.Checklist),
    Tab(ROUTE_NOTES, ROUTE_NOTES, R.string.tab_notes, Icons.Filled.StickyNote2),
)

/** Where an intent leads: a recording from its notification, or a question from a shortcut or another app. */
private sealed class Destination {
    data class Recording(val id: Long) : Destination()
    data class Ask(val request: ChatRequest) : Destination()
}

class MainActivity : ComponentActivity() {

    /** Cleared once shown. */
    private var destination by mutableStateOf<Destination?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as PersonalAiApplication
        if (savedInstanceState == null) destination = destinationOf(intent)

        setContent {
            PersonalAITheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    PersonalAiNavHost(app, destination, onDestinationShown = { destination = null })
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        (application as PersonalAiApplication).resumePendingWork()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        destinationOf(intent)?.let { destination = it }
    }

    private fun destinationOf(intent: Intent?): Destination? = when (intent?.action) {
        ACTION_ASK -> Destination.Ask(ChatRequest(listen = true))
        Intent.ACTION_SEND -> {
            val image = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
            Destination.Ask(ChatRequest(text = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty(), image = image))
        }
        else -> intent?.getLongExtra(EXTRA_RECORDING_ID, 0L)?.takeIf { it != 0L }?.let { Destination.Recording(it) }
    }

    companion object {
        private const val EXTRA_RECORDING_ID = "recording_id"
        private const val ACTION_ASK = "com.personalai.app.ASK"

        /** Opens a new chat that is already listening. */
        fun askIntent(context: Context): PendingIntent = pendingIntent(context, 0, Intent(context, MainActivity::class.java).setAction(ACTION_ASK))

        fun openAppIntent(context: Context): PendingIntent = pendingIntent(context, 0, Intent(context, MainActivity::class.java))

        fun openRecordingIntent(context: Context, recordingId: Long): PendingIntent = pendingIntent(
            context,
            recordingId.toInt(),
            Intent(context, MainActivity::class.java).putExtra(EXTRA_RECORDING_ID, recordingId),
        )

        private fun pendingIntent(context: Context, requestCode: Int, intent: Intent): PendingIntent = PendingIntent.getActivity(
            context,
            requestCode,
            intent.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}

/** A question waiting for the chat screen with the same [id] in its route. */
private data class PendingRequest(val id: Long, val request: ChatRequest)

@Composable
private fun PersonalAiNavHost(app: PersonalAiApplication, destination: Destination?, onDestinationShown: () -> Unit) {
    val navController = rememberNavController()
    val currentRoute = navController.currentBackStackEntryAsState().value?.destination?.route
    var pendingRequest by remember { mutableStateOf<PendingRequest?>(null) }
    val ask: (ChatRequest) -> Unit = { request ->
        val pending = PendingRequest(System.nanoTime(), request)
        pendingRequest = pending
        navController.navigate(chatRoute(0L, requestId = pending.id)) { popUpTo(ROUTE_JOURNAL) }
    }

    val isReady = currentRoute != null
    LaunchedEffect(destination, isReady) {
        // Opened from a notification or another app, this runs before there are screens to go to.
        if (!isReady) return@LaunchedEffect
        when (destination) {
            null -> return@LaunchedEffect
            is Destination.Recording -> navController.navigate(recordingRoute(destination.id))
            is Destination.Ask -> ask(destination.request)
        }
        onDestinationShown()
    }

    val active by app.recorder.active.collectAsState()
    var isRecorderOpen by rememberSaveable { mutableStateOf(true) }
    val isRecording = active != null
    LaunchedEffect(isRecording) { if (!isRecording) isRecorderOpen = true }
    val startRecording = rememberStartRecording(app.recorder)

    Scaffold(
        // Each screen handles the status bar itself; only the bottom bar is laid out here.
        contentWindowInsets = WindowInsets(0),
        bottomBar = {
            if (tabs.any { it.pattern == currentRoute }) {
                Column {
                    active?.let { RecordingStrip(it, onOpen = { isRecorderOpen = true }, onStop = app.recorder::stop) }
                    BottomBar(
                        currentRoute = currentRoute,
                        onOpenTab = { tab ->
                            navController.navigate(tab.route) {
                                popUpTo(ROUTE_JOURNAL) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        onRecord = { if (isRecording) isRecorderOpen = true else startRecording() },
                    )
                }
            }
        },
    ) { padding ->
        AppScreens(app, navController, Modifier.padding(padding).consumeWindowInsets(padding), pendingRequest, onRequestHandled = { pendingRequest = null }, ask)
    }

    active?.takeIf { isRecorderOpen }?.let {
        BackHandler { isRecorderOpen = false }
        RecorderScreen(it, onStop = app.recorder::stop, onMinimize = { isRecorderOpen = false })
    }
}

/** Recording is what the app is opened for most, so its button is the largest and always in the same place. */
@Composable
private fun BottomBar(currentRoute: String?, onOpenTab: (Tab) -> Unit, onRecord: () -> Unit) {
    NavigationBar {
        tabs.forEachIndexed { index, tab ->
            if (index == tabs.size / 2) {
                FilledIconButton(onClick = onRecord, modifier = Modifier.align(Alignment.CenterVertically).padding(horizontal = 4.dp).size(68.dp)) {
                    Icon(Icons.Filled.Mic, contentDescription = stringResource(R.string.recording_start), modifier = Modifier.size(32.dp))
                }
            }
            NavigationBarItem(
                selected = tab.pattern == currentRoute,
                onClick = { if (tab.pattern != currentRoute) onOpenTab(tab) },
                icon = { Icon(tab.icon, contentDescription = null) },
                label = { Text(stringResource(tab.labelRes)) },
            )
        }
    }
}

@Composable
private fun AppScreens(
    app: PersonalAiApplication,
    navController: NavHostController,
    modifier: Modifier,
    pendingRequest: PendingRequest?,
    onRequestHandled: () -> Unit,
    ask: (ChatRequest) -> Unit,
) {
    val openRecording: (Long) -> Unit = { navController.navigate(recordingRoute(it)) }

    NavHost(navController = navController, startDestination = ROUTE_JOURNAL, modifier = modifier) {
        composable(ROUTE_JOURNAL) {
            val viewModel: JournalViewModel = viewModel(
                factory = viewModelFactory {
                    initializer {
                        JournalViewModel(
                            recordingRepository = app.recordingRepository,
                            modelRepository = app.modelRepository,
                            userPreferences = app.userPreferences,
                            recorder = app.recorder,
                            taskRepository = app.taskRepository,
                            reminderScheduler = app.alarmScheduler,
                            startDownload = app::download,
                        )
                    }
                }
            )
            JournalScreen(
                viewModel,
                onOpenRecording = openRecording,
                onOpenSettings = { navController.navigate(ROUTE_SETTINGS) },
                onAsk = { ask(ChatRequest(it, send = true)) },
            )
        }
        composable(
            route = ROUTE_RECORDING_PATTERN,
            arguments = listOf(navArgument(ARG_RECORDING_ID) { type = NavType.LongType }),
        ) { backStackEntry ->
            val recordingId = backStackEntry.arguments?.getLong(ARG_RECORDING_ID) ?: 0L
            val viewModel: RecordingViewModel = viewModel(
                factory = viewModelFactory {
                    initializer {
                        RecordingViewModel(
                            recordingId = recordingId,
                            recordingRepository = app.recordingRepository,
                            noteRepository = app.noteRepository,
                            taskRepository = app.taskRepository,
                            reminderScheduler = app.alarmScheduler,
                            modelRepository = app.modelRepository,
                            userPreferences = app.userPreferences,
                            startProcessing = { ProcessingService.startIfNeeded(app) },
                        )
                    }
                }
            )
            RecordingScreen(viewModel, app.connectedApps, onBack = { navController.popBackStack() })
        }
        composable(ROUTE_NOTES) {
            val viewModel: NotesViewModel = viewModel(
                factory = viewModelFactory { initializer { NotesViewModel(app.noteRepository) } }
            )
            NotesScreen(viewModel, onOpenRecording = openRecording)
        }
        composable(
            route = ROUTE_CHAT_PATTERN,
            arguments = listOf(
                navArgument(ARG_SESSION_ID) { type = NavType.LongType },
                navArgument(ARG_SPACE_ID) { type = NavType.LongType; defaultValue = NO_SPACE },
                navArgument(ARG_REQUEST_ID) { type = NavType.LongType; defaultValue = 0L },
            ),
        ) { backStackEntry ->
            val sessionId = backStackEntry.arguments?.getLong(ARG_SESSION_ID) ?: 0L
            val spaceId = (backStackEntry.arguments?.getLong(ARG_SPACE_ID) ?: NO_SPACE).takeIf { it != NO_SPACE }
            val request = pendingRequest?.takeIf { it.id == backStackEntry.arguments?.getLong(ARG_REQUEST_ID) }?.request
            ChatModelGate(app) { ChatSessionRoute(app, navController, sessionId, spaceId, request, onRequestHandled) }
        }
        composable(ROUTE_TASKS) {
            val viewModel: TasksViewModel = viewModel(
                factory = viewModelFactory { initializer { TasksViewModel(app.taskRepository, app.alarmScheduler) } }
            )
            TasksScreen(viewModel, onOpenRecording = openRecording)
        }
        composable(ROUTE_SPACES) {
            val viewModel: SpacesViewModel = viewModel(
                factory = viewModelFactory { initializer { SpacesViewModel(app.spaceRepository) } }
            )
            SpacesScreen(
                viewModel = viewModel,
                onBack = { navController.popBackStack() },
                onOpenSpace = { spaceId ->
                    navController.navigate(chatRoute(0L, spaceId)) {
                        popUpTo(ROUTE_CHAT_PATTERN) { inclusive = true }
                    }
                },
            )
        }
        composable(ROUTE_SETTINGS) {
            val viewModel: SettingsViewModel = viewModel(
                factory = viewModelFactory {
                    initializer {
                        SettingsViewModel(app.modelRepository, app.userPreferences, app.llmCoordinator, app::download)
                    }
                }
            )
            SettingsScreen(viewModel, onBack = { navController.popBackStack() }, onOpenMemory = { navController.navigate(ROUTE_MEMORY) })
        }
        composable(ROUTE_MEMORY) {
            val viewModel: MemoryViewModel = viewModel(factory = viewModelFactory { initializer { MemoryViewModel(app.memoryRepository) } })
            MemoryScreen(viewModel, onBack = { navController.popBackStack() }, onOpenRecording = openRecording)
        }
    }
}

/** Chat is the one part of the app that can't do anything without its model, so it offers the download first. */
@Composable
private fun ChatModelGate(app: PersonalAiApplication, chat: @Composable () -> Unit) {
    var isReady by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(Unit) { isReady = app.modelRepository.isDownloaded(app.userPreferences.activeModel.first()) }

    when (isReady) {
        null -> Unit
        true -> chat()
        false -> {
            val viewModel: ModelDownloadViewModel = viewModel(
                factory = viewModelFactory {
                    initializer { ModelDownloadViewModel(app.modelRepository) { app.download(ModelRegistry.default) } }
                }
            )
            ModelDownloadScreen(viewModel) { isReady = true }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChatSessionRoute(
    app: PersonalAiApplication,
    navController: NavHostController,
    sessionId: Long,
    spaceId: Long?,
    request: ChatRequest?,
    onRequestHandled: () -> Unit,
) {
    val chatViewModel: ChatViewModel = viewModel(
        key = "chat-$sessionId-$spaceId",
        factory = viewModelFactory {
            initializer {
                ChatViewModel(
                    chatRepository = app.chatRepository,
                    modelRepository = app.modelRepository,
                    llamaSession = app.llamaSession,
                    speechInputManager = app.speechInputManager,
                    ttsManager = app.ttsManager,
                    userPreferences = app.userPreferences,
                    spaceRepository = app.spaceRepository,
                    initialSessionId = sessionId,
                    initialSpaceId = spaceId,
                    llmCoordinator = app.llmCoordinator,
                    assistantContext = app.assistantContext,
                    saver = app.assistantSaver,
                    images = app.imageStore,
                    startDownload = app::download,
                )
            }
        }
    )
    val historyViewModel: HistoryViewModel = viewModel(
        factory = viewModelFactory { initializer { HistoryViewModel(app.chatRepository) } }
    )
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            HistoryDrawerContent(
                viewModel = historyViewModel,
                activeSessionId = sessionId,
                onNewChat = {
                    scope.launch { drawerState.close() }
                    navController.navigate(chatRoute(0L)) {
                        popUpTo(ROUTE_CHAT_PATTERN) { inclusive = true }
                    }
                },
                onSelectSession = { id ->
                    scope.launch { drawerState.close() }
                    navController.navigate(chatRoute(id)) {
                        popUpTo(ROUTE_CHAT_PATTERN) { inclusive = true }
                        launchSingleTop = true
                    }
                },
                onOpenSpaces = {
                    scope.launch { drawerState.close() }
                    navController.navigate(ROUTE_SPACES)
                },
                onOpenSettings = {
                    scope.launch { drawerState.close() }
                    navController.navigate(ROUTE_SETTINGS)
                },
            )
        }
    ) {
        ChatScreen(
            viewModel = chatViewModel,
            onOpenDrawer = { scope.launch { drawerState.open() } },
            onNewChat = {
                navController.navigate(chatRoute(0L)) {
                    popUpTo(ROUTE_CHAT_PATTERN) { inclusive = true }
                }
            },
            request = request,
            onRequestHandled = onRequestHandled,
        )
    }
}
