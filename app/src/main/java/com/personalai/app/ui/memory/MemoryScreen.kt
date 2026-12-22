package com.personalai.app.ui.memory

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personalai.app.R
import com.personalai.app.data.db.MemoryEntity
import com.personalai.app.data.repository.MemoryRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class MemoryViewModel(private val memoryRepository: MemoryRepository) : ViewModel() {
    val memories: StateFlow<List<MemoryEntity>> = memoryRepository.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun add(fact: String) {
        viewModelScope.launch { memoryRepository.add(fact) }
    }

    fun delete(memory: MemoryEntity) {
        viewModelScope.launch { memoryRepository.delete(memory.id) }
    }

    fun deleteAll() {
        viewModelScope.launch { memoryRepository.deleteAll() }
    }
}

/** Everything the assistant believes about the user, open to correction. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MemoryScreen(viewModel: MemoryViewModel, onBack: () -> Unit, onOpenRecording: (Long) -> Unit) {
    val memories by viewModel.memories.collectAsState()
    var newFact by rememberSaveable { mutableStateOf("") }
    var isForgettingAll by rememberSaveable { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.memory_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.Filled.ArrowBack, contentDescription = stringResource(R.string.back)) }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Text(
                    stringResource(R.string.memory_explanation),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = newFact,
                    onValueChange = { newFact = it },
                    placeholder = { Text(stringResource(R.string.memory_add_hint)) },
                    trailingIcon = {
                        IconButton(
                            enabled = newFact.isNotBlank(),
                            onClick = {
                                viewModel.add(newFact)
                                newFact = ""
                            },
                        ) { Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.memory_add)) }
                    },
                    modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                )
            }
            items(memories, key = { it.id }) { memory ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Row(modifier = Modifier.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(memory.body, modifier = Modifier.weight(1f).padding(vertical = 12.dp))
                        memory.sourceRecordingId?.let { id ->
                            IconButton(onClick = { onOpenRecording(id) }) {
                                Icon(Icons.Filled.GraphicEq, contentDescription = stringResource(R.string.open_source_recording))
                            }
                        }
                        IconButton(onClick = { viewModel.delete(memory) }) {
                            Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.memory_forget))
                        }
                    }
                }
            }
            if (memories.size > 1) {
                item {
                    TextButton(onClick = {
                        if (isForgettingAll) viewModel.deleteAll()
                        isForgettingAll = !isForgettingAll
                    }) {
                        Text(
                            stringResource(if (isForgettingAll) R.string.memory_forget_all_confirm else R.string.memory_forget_all),
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        }
    }
}
