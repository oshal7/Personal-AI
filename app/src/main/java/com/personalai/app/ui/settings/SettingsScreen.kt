package com.personalai.app.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.personalai.app.R
import com.personalai.app.domain.model.Language
import com.personalai.app.domain.model.Languages
import com.personalai.app.domain.model.ModelKind
import com.personalai.app.domain.model.ThemeMode

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(viewModel: SettingsViewModel, onBack: () -> Unit, onOpenMemory: () -> Unit) {
    val models by viewModel.models.collectAsState()
    val isSwitching by viewModel.isSwitching.collectAsState()
    val languages by viewModel.languages.collectAsState()
    val spokenReplies by viewModel.spokenReplies.collectAsState()
    val themeMode by viewModel.themeMode.collectAsState()
    val learnAboutMe by viewModel.learnAboutMe.collectAsState()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = null)
                    }
                },
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        ) {
            if (isSwitching) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 8.dp)) {
                        CircularProgressIndicator(modifier = Modifier.padding(end = 8.dp))
                        Text(stringResource(R.string.settings_model_switching))
                    }
                }
            }
            item { SectionHeader(R.string.settings_language_title, R.string.settings_language_subtitle) }
            item { LanguagePicker(languages, onAdd = viewModel::addLanguage, onRemove = viewModel::removeLanguage) }

            item { SectionHeader(R.string.settings_quick_title, R.string.settings_quick_subtitle) }
            item { QuickAccessOptions() }

            item { SectionHeader(R.string.settings_theme_title, R.string.settings_theme_subtitle) }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for ((mode, label) in themeModes) {
                        FilterChip(selected = mode == themeMode, onClick = { viewModel.setThemeMode(mode) }, label = { Text(stringResource(label)) })
                    }
                }
            }

            item { SectionHeader(R.string.settings_assistant_title, R.string.settings_assistant_subtitle) }
            item {
                SwitchRow(R.string.settings_spoken_replies, R.string.settings_spoken_replies_hint, spokenReplies, viewModel::setSpokenReplies)
                SwitchRow(R.string.settings_learn, R.string.settings_learn_hint, learnAboutMe, viewModel::setLearnAboutMe)
                LinkRow(R.string.memory_title, R.string.settings_memory_hint, onClick = onOpenMemory)
                VoicesRow()
            }

            for ((kind, title, subtitle) in modelSections) {
                item(key = kind) { SectionHeader(title, subtitle) }
                items(models.filter { it.model.kind == kind }, key = { it.model.id }) { item ->
                    ModelRow(
                        item = item,
                        switchDisabled = isSwitching,
                        onDownload = { viewModel.download(item.model) },
                        onDelete = { viewModel.delete(item.model) },
                        onUse = { viewModel.setActive(item.model) },
                    )
                }
            }
        }
    }
}

private val themeModes = listOf(
    ThemeMode.SYSTEM to R.string.settings_theme_system,
    ThemeMode.LIGHT to R.string.settings_theme_light,
    ThemeMode.DARK to R.string.settings_theme_dark,
)

private val modelSections = listOf(
    Triple(ModelKind.SPEECH, R.string.settings_speech_title, R.string.settings_speech_subtitle),
    Triple(ModelKind.CHAT, R.string.settings_models_title, R.string.settings_models_subtitle),
)

@Composable
private fun SectionHeader(titleRes: Int, subtitleRes: Int) {
    Column(modifier = Modifier.padding(top = 16.dp, bottom = 4.dp)) {
        Text(stringResource(titleRes), style = MaterialTheme.typography.titleMedium)
        Text(
            stringResource(subtitleRes),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LanguagePicker(selected: List<Language>, onAdd: (Language) -> Unit, onRemove: (Language) -> Unit) {
    var isAdding by remember { mutableStateOf(false) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        selected.forEach { language ->
            InputChip(
                selected = true,
                onClick = { onRemove(language) },
                enabled = selected.size > 1,
                label = { Text(language.name) },
                trailingIcon = {
                    if (selected.size > 1) {
                        Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.settings_language_remove, language.name), modifier = Modifier.size(18.dp))
                    }
                },
            )
        }
        AssistChip(
            onClick = { isAdding = true },
            label = { Text(stringResource(R.string.settings_language_add)) },
            leadingIcon = { Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp)) },
        )
    }
    if (isAdding) {
        AlertDialog(
            onDismissRequest = { isAdding = false },
            title = { Text(stringResource(R.string.settings_language_add)) },
            text = {
                LazyColumn {
                    items(Languages.all - selected.toSet(), key = { it.code }) { language ->
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable {
                                isAdding = false
                                onAdd(language)
                            }.padding(vertical = 14.dp),
                        ) {
                            Text(language.name, modifier = Modifier.weight(1f))
                            Text(language.nativeName, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { isAdding = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
internal fun LinkRow(titleRes: Int, hintRes: Int, onClick: (() -> Unit)?) {
    Column(modifier = Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(vertical = 10.dp)) {
        Text(stringResource(titleRes), style = MaterialTheme.typography.bodyLarge)
        Text(stringResource(hintRes), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SwitchRow(titleRes: Int, hintRes: Int, isOn: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().toggleable(value = isOn, role = Role.Switch, onValueChange = onChange),
    ) {
        Box(modifier = Modifier.weight(1f)) { LinkRow(titleRes, hintRes, onClick = null) }
        Switch(checked = isOn, onCheckedChange = null, modifier = Modifier.padding(start = 12.dp))
    }
}

/** Reading aloud uses Android's own voices, which can be downloaded there for offline use. */
@Composable
private fun VoicesRow() {
    val context = LocalContext.current
    LinkRow(R.string.settings_voices, R.string.settings_voices_hint) { context.openSettings("com.android.settings.TTS_SETTINGS") }
}

@Composable
private fun ModelRow(
    item: ModelUiItem,
    switchDisabled: Boolean,
    onDownload: () -> Unit,
    onDelete: () -> Unit,
    onUse: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(item.model.displayName, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                if (item.isActive) {
                    Icon(
                        Icons.Filled.CheckCircle,
                        contentDescription = stringResource(R.string.settings_model_active),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            if (item.model.description.isNotEmpty()) Text(item.model.description, style = MaterialTheme.typography.bodyMedium)
            Text(
                stringResource(R.string.settings_model_size, item.model.downloads.sumOf { it.approxSizeBytes } / 1_000_000_000.0),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (item.downloadPercent != null) {
                LinearProgressIndicator(
                    progress = { item.downloadPercent / 100f },
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
                Text(
                    stringResource(R.string.settings_model_downloading, item.downloadPercent),
                    style = MaterialTheme.typography.bodySmall,
                )
            } else if (item.isQueued) {
                Text(stringResource(R.string.settings_model_queued), style = MaterialTheme.typography.bodySmall)
            } else if (item.downloadError != null) {
                Text(
                    stringResource(R.string.settings_model_error, item.downloadError),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                horizontalArrangement = Arrangement.End,
            ) {
                val isWaiting = item.downloadPercent != null || item.isQueued
                if (item.canAddPhotos && !isWaiting) {
                    OutlinedButton(onClick = onDownload) { Text(stringResource(R.string.settings_model_add_photos)) }
                }
                when {
                    item.isActive -> Unit
                    item.isDownloaded -> {
                        IconButton(onClick = onDelete) {
                            Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.settings_model_delete))
                        }
                        Button(onClick = onUse, enabled = !switchDisabled) {
                            Text(stringResource(R.string.settings_model_use))
                        }
                    }
                    isWaiting -> Unit
                    else -> {
                        OutlinedButton(onClick = onDownload) {
                            Text(stringResource(R.string.settings_model_download))
                        }
                    }
                }
            }
        }
    }
}
