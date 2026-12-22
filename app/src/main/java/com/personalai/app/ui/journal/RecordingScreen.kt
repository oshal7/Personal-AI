package com.personalai.app.ui.journal

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.personalai.app.R
import com.personalai.app.data.db.NoteEntity
import com.personalai.app.data.db.RecordingEntity
import com.personalai.app.data.db.RecordingStatus
import com.personalai.app.integration.ConnectedApps
import com.personalai.app.ui.common.formatDateTime
import com.personalai.app.ui.common.formatDuration
import com.personalai.app.ui.tasks.TaskRow

private enum class RecordingDialog { RENAME, START_OVER, DELETE_AUDIO, DELETE }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecordingScreen(viewModel: RecordingViewModel, connectedApps: ConnectedApps, onBack: () -> Unit) {
    val loaded by viewModel.recording.collectAsState()
    val notes by viewModel.notes.collectAsState()
    val tasks by viewModel.tasks.collectAsState()
    val missing by viewModel.missingModels.collectAsState()
    val playback by viewModel.playback.collectAsState()
    val context = LocalContext.current
    val installedApps = remember { connectedApps.installed() }
    var showOriginal by rememberSaveable { mutableStateOf(false) }
    var isMenuOpen by remember { mutableStateOf(false) }
    var dialog by remember { mutableStateOf<RecordingDialog?>(null) }
    val recording = loaded ?: return
    val isSettled = recording.status in setOf(RecordingStatus.DONE, RecordingStatus.REFINING, RecordingStatus.TRANSCRIBED, RecordingStatus.FAILED)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(recording.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.Filled.ArrowBack, contentDescription = stringResource(R.string.back)) }
                },
                actions = {
                    IconButton(onClick = {
                        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, shareText(recording, notes, tasks))
                        context.startActivity(Intent.createChooser(send, null))
                    }) { Icon(Icons.Filled.Share, contentDescription = stringResource(R.string.message_share)) }
                    IconButton(onClick = { isMenuOpen = true }) {
                        Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.more_actions))
                    }
                    DropdownMenu(expanded = isMenuOpen, onDismissRequest = { isMenuOpen = false }) {
                        @Composable
                        fun Item(labelRes: Int, opens: RecordingDialog) = DropdownMenuItem(
                            text = { Text(stringResource(labelRes)) },
                            onClick = {
                                isMenuOpen = false
                                dialog = opens
                            },
                        )
                        Item(R.string.recording_rename, RecordingDialog.RENAME)
                        if (isSettled) Item(R.string.recording_start_over, RecordingDialog.START_OVER)
                        if (recording.status == RecordingStatus.DONE && recording.audioFileName != null) {
                            Item(R.string.recording_delete_audio, RecordingDialog.DELETE_AUDIO)
                        }
                        Item(R.string.recording_delete, RecordingDialog.DELETE)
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
            item {
                Text(
                    formatDateTime(recording.createdAtMillis),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (recording.audioFileName != null) {
                    Player(recording, playback, onToggle = viewModel::togglePlayback, onSeek = viewModel::seekTo)
                }
                RecordingProgress(recording, missing)
                if (recording.status == RecordingStatus.FAILED) {
                    Button(onClick = viewModel::retry, modifier = Modifier.padding(top = 8.dp)) {
                        Text(stringResource(R.string.model_download_retry))
                    }
                }
            }
            if (recording.transcript.isNotBlank()) {
                items(installedApps, key = { it.packageName }) { app ->
                    OutlinedButton(
                        onClick = { context.startActivity(connectedApps.shareIntent(app, shareText(recording, notes, tasks))) },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(R.string.send_to_app, app.name)) }
                }
            }
            if (recording.summary.isNotBlank()) {
                item {
                    SectionTitle(R.string.section_summary)
                    Text(recording.summary, style = MaterialTheme.typography.bodyLarge)
                }
            }
            if (tasks.isNotEmpty()) {
                item { SectionTitle(R.string.section_tasks) }
                items(tasks, key = { "task-${it.id}" }) { task ->
                    TaskRow(task, onToggle = { viewModel.setTaskDone(task, !task.isDone) }, onDelete = { viewModel.deleteTask(task) })
                }
            }
            if (notes.isNotEmpty()) {
                item { SectionTitle(R.string.section_notes) }
                items(notes, key = { "note-${it.id}" }) { note -> NoteLine(note, onDelete = { viewModel.deleteNote(note) }) }
            }
            if (recording.transcript.isNotBlank()) {
                item {
                    // While it's still being written, the original is the only complete version.
                    val hasRefined = recording.refined.isNotBlank() && recording.status != RecordingStatus.REFINING
                    SectionTitle(R.string.section_transcript)
                    if (hasRefined) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(selected = !showOriginal, onClick = { showOriginal = false }, label = { Text(stringResource(R.string.transcript_refined)) })
                            FilterChip(selected = showOriginal, onClick = { showOriginal = true }, label = { Text(stringResource(R.string.transcript_original)) })
                        }
                    }
                    SelectionContainer {
                        Text(
                            if (hasRefined && !showOriginal) recording.refined else recording.transcript,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
            }
        }
    }

    val dismiss = { dialog = null }
    when (dialog) {
        null -> Unit
        RecordingDialog.RENAME -> RenameDialog(recording.title, onDismiss = dismiss, onConfirm = {
            dismiss()
            viewModel.rename(it)
        })
        RecordingDialog.START_OVER -> ConfirmDialog(R.string.recording_start_over, R.string.recording_start_over_message, dismiss) {
            dismiss()
            viewModel.startOver()
        }
        RecordingDialog.DELETE_AUDIO -> ConfirmDialog(R.string.recording_delete_audio, R.string.recording_delete_audio_message, dismiss) {
            dismiss()
            viewModel.deleteAudio()
        }
        RecordingDialog.DELETE -> ConfirmDialog(R.string.recording_delete, R.string.recording_delete_message, dismiss) {
            dismiss()
            viewModel.delete(onDeleted = onBack)
        }
    }
}

@Composable
private fun Player(recording: RecordingEntity, playback: Playback, onToggle: () -> Unit, onSeek: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        FilledTonalIconButton(onClick = onToggle) {
            Icon(
                if (playback.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                contentDescription = stringResource(if (playback.isPlaying) R.string.playback_pause else R.string.playback_play),
            )
        }
        Slider(
            value = playback.positionMillis.toFloat().coerceAtMost(recording.durationMillis.toFloat()),
            onValueChange = { onSeek(it.toInt()) },
            valueRange = 0f..recording.durationMillis.toFloat().coerceAtLeast(1f),
            modifier = Modifier.weight(1f),
        )
        Text(
            "${formatDuration(playback.positionMillis.toLong())} / ${formatDuration(recording.durationMillis)}",
            style = MaterialTheme.typography.labelSmall,
        )
    }
}

@Composable
private fun NoteLine(note: NoteEntity, onDelete: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(note.body, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f).padding(vertical = 12.dp))
            IconButton(onClick = onDelete) { Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.notes_delete)) }
        }
    }
}

@Composable
private fun RenameDialog(title: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var text by remember { mutableStateOf(title) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.recording_rename)) },
        text = { OutlinedTextField(value = text, onValueChange = { text = it }, singleLine = true) },
        confirmButton = {
            TextButton(onClick = { onConfirm(text) }, enabled = text.isNotBlank()) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun ConfirmDialog(titleRes: Int, messageRes: Int, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(titleRes)) },
        text = { Column { Text(stringResource(messageRes)) } },
        confirmButton = { TextButton(onClick = onConfirm) { Text(stringResource(titleRes)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
