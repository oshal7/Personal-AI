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
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SuggestionChip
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
import com.personalai.app.data.db.TaskEntity
import com.personalai.app.journal.ActiveRecording
import com.personalai.app.service.RecordingService
import com.personalai.app.ui.common.formatDateTime
import com.personalai.app.ui.common.formatDuration
import java.time.LocalTime

/** Home: what needs attention today, ideas for what to ask, and everything recorded. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JournalScreen(
    viewModel: JournalViewModel,
    onOpenRecording: (Long) -> Unit,
    onOpenSettings: () -> Unit,
    onAsk: (String) -> Unit,
) {
    val recordings by viewModel.recordings.collectAsState()
    val missing by viewModel.missingModels.collectAsState()
    val error by viewModel.recorderError.collectAsState()
    val dueToday by viewModel.dueToday.collectAsState()
    val suggestions by viewModel.suggestions.collectAsState()
    val betterModel by viewModel.betterModel.collectAsState()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(greeting(LocalTime.now().hour))) },
                actions = {
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Filled.Settings, contentDescription = stringResource(R.string.settings_open))
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (!viewModel.isSpeechSupported) {
                item { MessageCard(stringResource(R.string.journal_unsupported)) }
            } else if (missing.speech != null || missing.chat != null) {
                item { MissingModelsCard(missing, onDownload = viewModel::downloadMissingModels) }
            }
            error?.let { message -> item { MessageCard(message, onDismiss = viewModel::dismissError) } }
            betterModel?.let { model ->
                item {
                    Card(modifier = Modifier.fillMaxWidth().clickable(onClick = onOpenSettings)) {
                        Text(
                            stringResource(R.string.home_better_model, model.displayName),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }
            }
            if (dueToday.isNotEmpty()) {
                item { SectionTitle(R.string.home_today) }
                items(dueToday, key = { "task-${it.id}" }) { task -> DueRow(task, onDone = { viewModel.complete(task) }) }
            }
            if (suggestions.isNotEmpty() && missing.chat == null) {
                item { SectionTitle(R.string.home_suggestions) }
                items(suggestions, key = { "suggestion-$it" }) { suggestion ->
                    SuggestionChip(
                        onClick = { onAsk(suggestion) },
                        icon = { Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        label = { Text(suggestion, modifier = Modifier.padding(vertical = 10.dp)) },
                    )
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
            } else if (recordings != null) {
                item { SectionTitle(R.string.home_recordings) }
            }
            items(recordings.orEmpty(), key = { it.id }) { recording ->
                RecordingRow(recording, missing, onClick = { onOpenRecording(recording.id) })
            }
        }
    }
}

private fun greeting(hour: Int): Int = when (hour) {
    in 4..11 -> R.string.home_good_morning
    in 12..16 -> R.string.home_good_afternoon
    else -> R.string.home_good_evening
}

@Composable
private fun DueRow(task: TaskEntity, onDone: () -> Unit) {
    val isMissed = (task.reminderAtMillis ?: 0) < System.currentTimeMillis()
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(end = 16.dp)) {
            Checkbox(checked = false, onCheckedChange = { onDone() })
            Text(task.title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f).padding(vertical = 12.dp))
            Text(
                task.reminderAtMillis?.let(::formatDateTime).orEmpty(),
                style = MaterialTheme.typography.labelMedium,
                color = if (isMissed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
    }
}

@Composable
internal fun SectionTitle(titleRes: Int) {
    Text(
        stringResource(titleRes),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
    )
}

@Composable
private fun MissingModelsCard(missing: MissingModels, onDownload: () -> Unit) {
    val megabytes = missing.downloadBytes / 1_000_000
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
            val preview = recording.summary.ifBlank { recording.bestTranscript }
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
        RecordingStatus.REFINING -> stringResource(R.string.status_refining)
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
        } else if (recording.status == RecordingStatus.EXTRACTING || recording.status == RecordingStatus.REFINING) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
        }
    }
}
