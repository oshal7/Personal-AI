package com.personalai.app.quick

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.personalai.app.PersonalAiApplication
import com.personalai.app.R
import com.personalai.app.service.RecordingService
import com.personalai.app.ui.recorder.RecorderScreen
import com.personalai.app.ui.recorder.RecordingSaved
import com.personalai.app.ui.recorder.canRecord
import com.personalai.app.ui.recorder.recordingPermissions
import com.personalai.app.ui.theme.PersonalAITheme
import kotlinx.coroutines.delay

/**
 * Starts recording the moment it opens. Every shortcut leads here: the side button, the Quick
 * Settings tile, the widget, the assistant gesture and a headset button. It also opens over the
 * lock screen, so it shows only the recorder and nothing personal. Opening it while already
 * recording just shows that recording; only the stop button ends it.
 */
class QuickTalkActivity : ComponentActivity() {

    private val app get() = application as PersonalAiApplication

    private var shouldStart = false

    private val permissionLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (canRecord(this)) RecordingService.start(this) else close(getString(R.string.recording_mic_denied))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        shouldStart = savedInstanceState == null

        setContent {
            val active by app.recorder.active.collectAsState()
            val error by app.recorder.error.collectAsState()
            var hasRecorded by remember { mutableStateOf(false) }

            LaunchedEffect(active == null, error) {
                if (active != null) hasRecorded = true
                else if (error != null) close(error)
                else if (hasRecorded) {
                    delay(SAVED_MESSAGE_MILLIS)
                    finishAndRemoveTask()
                }
            }
            PersonalAITheme {
                val recording = active
                if (recording != null) RecorderScreen(recording, onStop = app.recorder::stop) else if (hasRecorded) RecordingSaved()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        shouldStart = true
    }

    /** Android only lets a visible screen turn on the microphone, so not any earlier than this. */
    override fun onResume() {
        super.onResume()
        if (!shouldStart) return
        shouldStart = false
        startIfIdle()
    }

    private fun startIfIdle() {
        if (app.recorder.active.value != null) return
        app.recorder.clearError()
        if (canRecord(this)) RecordingService.start(this) else permissionLauncher.launch(recordingPermissions)
    }

    private fun close(message: String?) {
        if (message != null) Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        finishAndRemoveTask()
    }

    companion object {
        private const val SAVED_MESSAGE_MILLIS = 1_400L

        fun intent(context: Context): Intent = Intent(context, QuickTalkActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
