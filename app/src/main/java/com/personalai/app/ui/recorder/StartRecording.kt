package com.personalai.app.ui.recorder

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.personalai.app.R
import com.personalai.app.journal.Recorder
import com.personalai.app.service.RecordingService

/** Notifications are asked for at the same time: reminders found in a recording need them. */
val recordingPermissions: Array<String> = buildList {
    add(Manifest.permission.RECORD_AUDIO)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
}.toTypedArray()

fun canRecord(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

/** Returns a function that starts recording, asking for microphone access first if needed. */
@Composable
fun rememberStartRecording(recorder: Recorder): () -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (canRecord(context)) RecordingService.start(context) else recorder.failed(context.getString(R.string.recording_mic_denied))
    }
    return { if (canRecord(context)) RecordingService.start(context) else launcher.launch(recordingPermissions) }
}
