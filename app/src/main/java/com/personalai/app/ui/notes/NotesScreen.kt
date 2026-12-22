package com.personalai.app.ui.notes

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.personalai.app.R
import com.personalai.app.data.db.NoteEntity
import com.personalai.app.ui.common.formatDateTime

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotesScreen(viewModel: NotesViewModel, onOpenRecording: (Long) -> Unit) {
    val notes by viewModel.notes.collectAsState()
    var editing by remember { mutableStateOf<NoteEntity?>(null) }
    var isAdding by remember { mutableStateOf(false) }

    Scaffold(
        topBar = { TopAppBar(title = { Text(stringResource(R.string.notes_title)) }) },
        floatingActionButton = {
            FloatingActionButton(onClick = { isAdding = true }) {
                Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.notes_add))
            }
        },
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            if (notes?.isEmpty() == true) {
                Text(
                    stringResource(R.string.notes_empty),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.Center).padding(32.dp),
                )
            }
            LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(notes.orEmpty(), key = { it.id }) { note ->
                    NoteCard(
                        note,
                        onClick = { editing = note },
                        onDelete = { viewModel.delete(note) },
                        onOpenRecording = note.sourceRecordingId?.let { id -> { onOpenRecording(id) } },
                    )
                }
            }
        }
    }

    if (isAdding || editing != null) {
        val close = {
            isAdding = false
            editing = null
        }
        NoteDialog(editing, onDismiss = close, onSave = { body ->
            viewModel.save(editing, body)
            close()
        })
    }
}

@Composable
private fun NoteCard(note: NoteEntity, onClick: () -> Unit, onDelete: () -> Unit, onOpenRecording: (() -> Unit)?) {
    Card(modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 16.dp)) {
            Column(modifier = Modifier.weight(1f).padding(vertical = 12.dp)) {
                Text(note.body, style = MaterialTheme.typography.bodyLarge)
                Text(
                    formatDateTime(note.createdAtMillis),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            if (onOpenRecording != null) {
                IconButton(onClick = onOpenRecording) {
                    Icon(Icons.Filled.GraphicEq, contentDescription = stringResource(R.string.open_source_recording))
                }
            }
            IconButton(onClick = onDelete) { Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.notes_delete)) }
        }
    }
}

@Composable
private fun NoteDialog(note: NoteEntity?, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var body by remember { mutableStateOf(note?.body.orEmpty()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (note == null) R.string.notes_add else R.string.notes_edit)) },
        text = { OutlinedTextField(value = body, onValueChange = { body = it }, minLines = 4, modifier = Modifier.fillMaxWidth()) },
        confirmButton = { TextButton(onClick = { onSave(body) }, enabled = body.isNotBlank()) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
