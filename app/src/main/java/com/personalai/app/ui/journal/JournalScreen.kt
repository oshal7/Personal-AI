package com.personalai.app.ui.journal

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.personalai.app.R
import com.personalai.app.audio.SAMPLE_RATE
import com.personalai.app.data.db.RecordingEntity
import com.personalai.app.data.db.RecordingStatus
import com.personalai.app.journal.ActiveRecording
import com.personalai.app.service.RecordingService
import com.personalai.app.ui.common.formatDateTime
import com.personalai.app.ui.common.formatDuration

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JournalScreen(viewModel: JournalViewModel, onOpenRecording: (Long) -> Unit, onOpenSettings: () -> Unit) {
    val recordings by viewModel.recordings.collectAsState()
    val active by viewModel.activeRecording.collectAsState()
    val missing by viewModel.missingModels.collectAsState()
    val recorderError by viewModel.recorderError.collectAsState()
    val context = LocalContext.current
    var micDenied by remember { mutableStateOf(false) }
    val error = recorderError ?: if (micDenied) stringResource(R.string.recording_mic_denied) else null

    // Notifications are asked for at the same time: reminders found in a recording need them.
    val permissions = buildList {
        add(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
    }
    fun canRecord() = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        micDenied = !canRecord()
        if (canRecord()) RecordingService.start(context)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.journal_title)) },
                actions = {
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Filled.Settings, contentDescription = stringResource(R.string.settings_open))
                    }
                },
            )
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (!viewModel.isSpeechSupported) {
                    item { MessageCard(stringResource(R.string.journal_unsupported)) }
                } else if (missing.speech != null || missing.chat != null) {
                    item { MissingModelsCard(missing, onDownload = viewModel::downloadMissingModels) }
                }
                if (error != null) {
                    item {
                        MessageCard(error, onDismiss = {
                            micDenied = false
                            viewModel.dismissError()
                        })
                    }
                }
                if (recordings?.isEmpty() == true) {
                    item {
                        Text(
                            stringResource(R.string.journal_empty),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 48.dp),
                        )
                    }
                }
                items(recordings.orEmpty(), key = { it.id }) { recording ->
                    RecordingRow(recording, missing, onClick = { onOpenRecording(recording.id) })
                }
            }

            RecorderPanel(
                active = active,
                onStart = { if (canRecord()) RecordingService.start(context) else permissionLauncher.launch(permissions.toTypedArray()) },
                onPauseToggle = { active?.let { RecordingService.setPaused(context, !it.isPaused) } },
                onStop = viewModel::stopRecording,
            )
        }
    }
}

@Composable
private fun RecorderPanel(active: ActiveRecording?, onStart: () -> Unit, onPauseToggle: () -> Unit, onStop: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth()) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(16.dp),
        ) {
            if (active == null) {
                FilledIconButton(onClick = onStart, modifier = Modifier.size(72.dp)) {
                    Icon(Icons.Filled.Mic, contentDescription = stringResource(R.string.recording_start), modifier = Modifier.size(32.dp))
                }
                Text(stringResource(R.string.recording_hint), style = MaterialTheme.typography.bodySmall)
            } else {
                Text(formatDuration(active.elapsedMillis), style = MaterialTheme.typography.displaySmall)
                LevelMeter(active, modifier = Modifier.fillMaxWidth().height(40.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
                    FilledTonalIconButton(onClick = onPauseToggle, modifier = Modifier.size(56.dp)) {
                        Icon(
                            if (active.isPaused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                            contentDescription = stringResource(if (active.isPaused) R.string.recording_resume else R.string.recording_pause),
                        )
                    }
                    FilledIconButton(
                        onClick = onStop,
                        modifier = Modifier.size(72.dp),
                        colors = IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.error),
                    ) {
                        Icon(Icons.Filled.Stop, contentDescription = stringResource(R.string.recording_stop), modifier = Modifier.size(32.dp))
                    }
                }
                Text(
                    stringResource(if (active.isPaused) R.string.recording_paused_hint else R.string.recording_active_hint),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

/** Scrolling bars of recent loudness, so it's obvious the phone is hearing something. */
@Composable
private fun LevelMeter(active: ActiveRecording, modifier: Modifier = Modifier) {
    val levels = remember(active.recordingId) { mutableStateListOf<Float>() }
    LaunchedEffect(active.elapsedMillis) {
        levels += active.level
        if (levels.size > METER_BARS) levels.removeAt(0)
    }
    val color = MaterialTheme.colorScheme.primary
    Canvas(modifier) {
        val step = size.width / METER_BARS
        levels.forEachIndexed { index, level ->
            val height = (size.height * level).coerceAtLeast(step / 2)
            drawRoundRect(
                color = color,
                topLeft = Offset(step * (METER_BARS - levels.size + index), (size.height - height) / 2),
                size = Size(step * 0.6f, height),
                cornerRadius = CornerRadius(step),
            )
        }
    }
}

private const val METER_BARS = 48

@Composable
private fun MissingModelsCard(missing: MissingModels, onDownload: () -> Unit) {
    val megabytes = listOfNotNull(missing.speech, missing.chat).sumOf { it.approxSizeBytes } / 1_000_000
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            Text(stringResource(R.string.journal_models_title), style = MaterialTheme.typography.titleSmall)
            Text(
                stringResource(
                    when {
                        missing.speech != null && missing.chat != null -> R.string.journal_models_both
                        missing.speech != null -> R.string.journal_models_speech
                        else -> R.string.journal_models_chat
                    }
                ),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(vertical = 8.dp),
            )
            missing.error?.let {
                Text(
                    stringResource(R.string.model_download_error, it),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            if (missing.isDownloading) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp))
                Text(stringResource(R.string.journal_models_downloading), style = MaterialTheme.typography.bodySmall)
            } else {
                Button(onClick = onDownload) { Text(stringResource(R.string.journal_models_download, megabytes)) }
            }
        }
    }
}

@Composable
private fun MessageCard(message: String, onDismiss: (() -> Unit)? = null) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
        Row(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(message, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            if (onDismiss != null) TextButton(onClick = onDismiss) { Text(stringResource(R.string.dismiss)) }
        }
    }
}

@Composable
private fun RecordingRow(recording: RecordingEntity, missing: MissingModels, onClick: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(recording.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "${formatDateTime(recording.createdAtMillis)} · ${formatDuration(recording.durationMillis)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val preview = recording.summary.ifBlank { recording.transcript }
            if (preview.isNotBlank()) {
                Text(
                    preview,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
            RecordingProgress(recording, missing, modifier = Modifier.padding(top = 8.dp))
        }
    }
}

/** What's happening to a recording that isn't finished yet; nothing once it is. */
@Composable
fun RecordingProgress(recording: RecordingEntity, missing: MissingModels, modifier: Modifier = Modifier) {
    val text = when (recording.status) {
        RecordingStatus.DONE -> if (recording.transcript.isBlank()) stringResource(R.string.status_no_speech) else return
        RecordingStatus.RECORDING -> stringResource(R.string.recording_in_progress)
        RecordingStatus.QUEUED -> stringResource(if (missing.speech != null) R.string.status_needs_speech_model else R.string.status_queued)
        RecordingStatus.TRANSCRIBING -> stringResource(R.string.status_transcribing)
        RecordingStatus.TRANSCRIBED -> stringResource(if (missing.chat != null) R.string.status_needs_chat_model else R.string.status_queued)
        RecordingStatus.EXTRACTING -> stringResource(R.string.status_extracting)
        RecordingStatus.FAILED -> stringResource(R.string.status_failed, recording.error.orEmpty())
    }
    val isFailed = recording.status == RecordingStatus.FAILED
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            color = if (isFailed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
        )
        if (recording.status == RecordingStatus.TRANSCRIBING) {
            val total = (recording.durationMillis * SAMPLE_RATE / 1000).coerceAtLeast(1)
            LinearProgressIndicator(
                progress = { (recording.transcribedSamples.toFloat() / total).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
            )
        } else if (recording.status == RecordingStatus.EXTRACTING) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
        }
    }
}
