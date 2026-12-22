package com.personalai.app

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.StickyNote2
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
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
import com.personalai.app.service.ModelDownloadService
import com.personalai.app.service.ProcessingService
import com.personalai.app.ui.chat.ChatScreen
import com.personalai.app.ui.chat.ChatViewModel
import com.personalai.app.ui.history.HistoryDrawerContent
import com.personalai.app.ui.history.HistoryViewModel
import com.personalai.app.ui.journal.JournalScreen
import com.personalai.app.ui.journal.JournalViewModel
import com.personalai.app.ui.journal.RecordingScreen
import com.personalai.app.ui.journal.RecordingViewModel
import com.personalai.app.ui.modeldownload.ModelDownloadScreen
import com.personalai.app.ui.modeldownload.ModelDownloadViewModel
import com.personalai.app.ui.notes.NotesScreen
import com.personalai.app.ui.notes.NotesViewModel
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
private const val ROUTE_CHAT_PATTERN = "chat/{sessionId}?spaceId={spaceId}"
private const val ROUTE_TASKS = "tasks"
private const val ROUTE_SETTINGS = "settings"
private const val ROUTE_SPACES = "spaces"
private const val ARG_SESSION_ID = "sessionId"
private const val ARG_SPACE_ID = "spaceId"
private const val ARG_RECORDING_ID = "recordingId"
private const val NO_SPACE = -1L

private fun recordingRoute(recordingId: Long) = "recording/$recordingId"

private fun chatRoute(sessionId: Long, spaceId: Long = NO_SPACE) = "chat/$sessionId?spaceId=$spaceId"

private class Tab(val route: String, val pattern: String, val labelRes: Int, val icon: ImageVector)

private val tabs = listOf(
    Tab(ROUTE_JOURNAL, ROUTE_JOURNAL, R.string.tab_journal, Icons.Filled.Mic),
    Tab(chatRoute(0L), ROUTE_CHAT_PATTERN, R.string.tab_chat, Icons.Filled.Forum),
    Tab(ROUTE_NOTES, ROUTE_NOTES, R.string.tab_notes, Icons.Filled.StickyNote2),
    Tab(ROUTE_TASKS, ROUTE_TASKS, R.string.tab_tasks, Icons.Filled.Checklist),
)

class MainActivity : ComponentActivity() {

    /** A recording to show, from tapping its "ready" notification. Cleared once shown. */
    private var recordingToOpen by mutableStateOf<Long?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as PersonalAiApplication
        if (savedInstanceState == null) readRecordingToOpen(intent)

        setContent {
            PersonalAITheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    PersonalAiNavHost(app, recordingToOpen, onRecordingOpened = { recordingToOpen = null })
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
        readRecordingToOpen(intent)
    }

    private fun readRecordingToOpen(intent: Intent?) {
        recordingToOpen = intent?.getLongExtra(EXTRA_RECORDING_ID, 0L)?.takeIf { it != 0L }
    }

    companion object {
        private const val EXTRA_RECORDING_ID = "recording_id"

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

@Composable
private fun PersonalAiNavHost(app: PersonalAiApplication, recordingToOpen: Long?, onRecordingOpened: () -> Unit) {
    val navController = rememberNavController()
    val currentRoute = navController.currentBackStackEntryAsState().value?.destination?.route

    LaunchedEffect(recordingToOpen) {
        if (recordingToOpen != null) {
            navController.navigate(recordingRoute(recordingToOpen))
            onRecordingOpened()
        }
    }

    Scaffold(
        // Each screen handles the status bar itself; only the bottom bar is laid out here.
        contentWindowInsets = WindowInsets(0),
        bottomBar = {
            if (tabs.any { it.pattern == currentRoute }) {
                NavigationBar {
                    tabs.forEach { tab ->
                        NavigationBarItem(
                            selected = tab.pattern == currentRoute,
                            onClick = {
                                if (tab.pattern != currentRoute) {
                                    navController.navigate(tab.route) {
                                        popUpTo(ROUTE_JOURNAL) { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                }
                            },
                            icon = { Icon(tab.icon, contentDescription = null) },
                            label = { Text(stringResource(tab.labelRes)) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        AppScreens(app, navController, Modifier.padding(padding).consumeWindowInsets(padding))
    }
}

@Composable
private fun AppScreens(app: PersonalAiApplication, navController: NavHostController, modifier: Modifier) {
    val openRecording: (Long) -> Unit = { navController.navigate(recordingRoute(it)) }

    NavHost(navController = navController, startDestination = ROUTE_JOURNAL, modifier = modifier) {
        composable(ROUTE_JOURNAL) {
            val viewModel: JournalViewModel = viewModel(
                factory = viewModelFactory {
                    initializer {
                        JournalViewModel(app.recordingRepository, app.modelRepository, app.userPreferences, app.recorder) { model ->
                            ModelDownloadService.start(app.applicationContext, model)
                        }
                    }
                }
            )
            JournalScreen(viewModel, onOpenRecording = openRecording, onOpenSettings = { navController.navigate(ROUTE_SETTINGS) })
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
            ),
        ) { backStackEntry ->
            val sessionId = backStackEntry.arguments?.getLong(ARG_SESSION_ID) ?: 0L
            val spaceId = (backStackEntry.arguments?.getLong(ARG_SPACE_ID) ?: NO_SPACE).takeIf { it != NO_SPACE }
            ChatModelGate(app) { ChatSessionRoute(app, navController, sessionId, spaceId) }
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
                        SettingsViewModel(app.modelRepository, app.userPreferences, app.llmCoordinator) { model ->
                            ModelDownloadService.start(app.applicationContext, model)
                        }
                    }
                }
            )
            SettingsScreen(viewModel, onBack = { navController.popBackStack() })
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
                    initializer { ModelDownloadViewModel(app.modelRepository) { ModelDownloadService.start(app.applicationContext) } }
                }
            )
            ModelDownloadScreen(viewModel) { isReady = true }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChatSessionRoute(app: PersonalAiApplication, navController: NavHostController, sessionId: Long, spaceId: Long?) {
    val chatViewModel: ChatViewModel = viewModel(
        key = "chat-$sessionId-$spaceId",
        factory = viewModelFactory {
            initializer {
                ChatViewModel(
                    chatRepository = app.chatRepository,
                    modelRepository = app.modelRepository,
                    llamaSession = app.llamaSession,
                    taskRepository = app.taskRepository,
                    speechInputManager = app.speechInputManager,
                    ttsManager = app.ttsManager,
                    userPreferences = app.userPreferences,
                    spaceRepository = app.spaceRepository,
                    initialSessionId = sessionId,
                    initialSpaceId = spaceId,
                    llmCoordinator = app.llmCoordinator,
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
        )
    }
}
