package com.personalai.app.ui.chat

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Summarize
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.personalai.app.R
import com.personalai.app.data.db.ChatMessageEntity
import com.personalai.app.data.db.MessageRole
import com.personalai.app.domain.model.Language
import com.personalai.app.domain.model.Languages
import com.personalai.app.ui.recorder.canRecord
import com.personalai.app.ui.theme.userBubble
import com.personalai.app.voice.SpeechInputManager
import com.personalai.app.voice.TtsManager
import com.personalai.llama.LlamaSession
import com.personalai.llama.isBusy
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** An idea for a first message. */
private class Starter(val title: String, val subtitle: String, val icon: ImageVector, val onClick: () -> Unit)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    viewModel: ChatViewModel,
    onOpenDrawer: () -> Unit,
    onNewChat: () -> Unit,
    request: ChatRequest? = null,
    onRequestHandled: () -> Unit = {},
) {
    val messages by viewModel.messages.collectAsState()
    val streamingReply by viewModel.streamingReply.collectAsState()
    val inputText by viewModel.inputText.collectAsState()
    val sessionState by viewModel.sessionState.collectAsState()
    val image by viewModel.image.collectAsState()
    val error by viewModel.error.collectAsState()
    val photoSupport by viewModel.photoSupport.collectAsState()
    val languages by viewModel.languages.collectAsState()
    val voiceState by viewModel.voiceState.collectAsState()
    val ttsState by viewModel.ttsState.collectAsState()
    val activeSpaceName by viewModel.activeSpaceName.collectAsState()
    val modelName by viewModel.modelName.collectAsState()
    val isModelBusyElsewhere by viewModel.isModelBusyElsewhere.collectAsState()
    val listState = rememberLazyListState()
    var speakingMessageId by remember { mutableStateOf<Long?>(null) }

    LaunchedEffect(ttsState) {
        if (ttsState !is TtsManager.State.Speaking) {
            speakingMessageId = null
        }
    }

    val context = LocalContext.current
    val micPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) viewModel.startVoiceInput()
    }

    val startVoiceInput = {
        if (canRecord(context)) viewModel.startVoiceInput() else micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { it?.let(viewModel::attachImage) }
    val pickPhoto = { photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
    val cameraPhoto = remember {
        val file = File(context.cacheDir, "camera/photo.jpg").apply { parentFile?.mkdirs() }
        FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken -> if (taken) viewModel.attachImage(cameraPhoto) }

    LaunchedEffect(request) {
        if (request != null) {
            onRequestHandled()
            viewModel.handle(request.copy(listen = false))
            if (request.listen) startVoiceInput()
        }
    }

    LaunchedEffect(messages.size, streamingReply) {
        if (messages.isNotEmpty() || streamingReply.isNotEmpty()) {
            listState.scrollToItem(messages.size)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(stringResource(R.string.tab_ask))
                        Text(
                            listOfNotNull(activeSpaceName, modelName).joinToString(" · "),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onOpenDrawer) {
                        Icon(Icons.Filled.Menu, contentDescription = stringResource(R.string.chat_open_history))
                    }
                },
                actions = {
                    IconButton(onClick = onNewChat) {
                        Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.chat_new_chat))
                    }
                },
            )
        }
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            if (messages.isEmpty() && streamingReply.isEmpty()) {
                EmptyState(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    starters = starters(languages, onPhoto = pickPhoto, onSend = { viewModel.handle(ChatRequest(it, send = true)) }, onType = viewModel::onInputChange),
                )
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    state = listState,
                    contentPadding = PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(messages, key = { it.id }) { message ->
                        MessageBubble(
                            message,
                            modifier = Modifier.animateItem(),
                            imageFile = message.imageFileName?.let(viewModel::imageFile),
                            onEdit = { viewModel.startEditingMessage(message) },
                            isSpeaking = speakingMessageId == message.id,
                            onToggleSpeak = {
                                if (speakingMessageId == message.id) {
                                    viewModel.stopSpeaking()
                                    speakingMessageId = null
                                } else {
                                    speakingMessageId = message.id
                                    viewModel.speakMessage(message.content)
                                }
                            },
                        )
                    }
                    if (streamingReply.isNotEmpty()) {
                        item(key = "streaming") {
                            MessageBubble(
                                ChatMessageEntity(sessionId = 0, role = MessageRole.ASSISTANT, content = streamingReply, timestampMillis = 0),
                            )
                        }
                    } else if (messages.lastOrNull()?.role == MessageRole.USER && error == null) {
                        item(key = "typing") { TypingIndicator() }
                    }
                }
            }

            if (image != null && photoSupport != PhotoSupport.READY) PhotoSupportCard(photoSupport, onDownload = viewModel::downloadPhotoSupport)
            image?.let { name -> AttachedPhoto(viewModel.imageFile(name), onRemove = viewModel::removeImage) }
            error?.let { message ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 20.dp)) {
                    Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.weight(1f))
                    TextButton(onClick = viewModel::dismissError) { Text(stringResource(R.string.dismiss)) }
                }
            }

            val isLoading = sessionState.isBusy && sessionState !is LlamaSession.State.Generating && sessionState !is LlamaSession.State.ProcessingUserPrompt
            val isTranscribing = voiceState is SpeechInputManager.State.Transcribing
            if (isLoading || isModelBusyElsewhere || isTranscribing) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(modifier = Modifier.padding(end = 8.dp).size(20.dp))
                    Text(
                        stringResource(
                            when {
                                isTranscribing -> R.string.voice_transcribing
                                isModelBusyElsewhere -> R.string.chat_model_busy
                                else -> R.string.model_loading
                            }
                        )
                    )
                }
            }

            (voiceState as? SpeechInputManager.State.Error)?.let { error ->
                Text(
                    error.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 20.dp),
                )
            }

            if (voiceState is SpeechInputManager.State.Listening) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Text(stringResource(R.string.voice_listening), color = MaterialTheme.colorScheme.primary)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AttachButton(onPick = pickPhoto, onCamera = { camera.launch(cameraPhoto) })
                OutlinedTextField(
                    value = inputText,
                    onValueChange = viewModel::onInputChange,
                    modifier = Modifier.weight(1f),
                    placeholder = { Text(stringResource(R.string.chat_input_placeholder)) },
                    shape = MaterialTheme.shapes.large,
                )

                val isGenerating = !isModelBusyElsewhere &&
                    (sessionState is LlamaSession.State.Generating || sessionState is LlamaSession.State.ProcessingUserPrompt)
                if (isGenerating) {
                    IconButton(onClick = viewModel::stopGeneration) {
                        Icon(
                            Icons.Filled.Stop,
                            contentDescription = stringResource(R.string.chat_stop_generating),
                            tint = MaterialTheme.colorScheme.error,
                        )
                    }
                } else {
                    AnimatedContent(targetState = inputText.isNotBlank() || image != null, label = "sendOrMic") { hasText ->
                        if (hasText) {
                            IconButton(
                                onClick = viewModel::sendMessage,
                                enabled = sessionState is LlamaSession.State.ModelReady && (image == null || photoSupport == PhotoSupport.READY),
                            ) {
                                Icon(Icons.Filled.Send, contentDescription = stringResource(R.string.chat_send))
                            }
                        } else {
                            val isListening = voiceState is SpeechInputManager.State.Listening
                            IconButton(
                                enabled = !isTranscribing,
                                onClick = { if (isListening) viewModel.stopVoiceInput() else startVoiceInput() },
                            ) {
                                Icon(
                                    imageVector = if (isListening) Icons.Filled.Stop else Icons.Filled.Mic,
                                    contentDescription = stringResource(if (isListening) R.string.voice_stop else R.string.voice_input),
                                    tint = if (isListening) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun starters(languages: List<Language>, onPhoto: () -> Unit, onSend: (String) -> Unit, onType: (String) -> Unit): List<Starter> {
    val planPrompt = stringResource(R.string.starter_plan_prompt)
    val translations = languages.filter { it != Languages.english }.take(2).map { language ->
        val prompt = stringResource(R.string.starter_translate_prompt, language.name)
        Starter(
            stringResource(R.string.starter_translate_title, language.name),
            stringResource(R.string.starter_translate_subtitle),
            Icons.Filled.Translate,
        ) { onType(prompt) }
    }
    return listOf(
        Starter(stringResource(R.string.starter_photo_title), stringResource(R.string.starter_photo_subtitle), Icons.Filled.PhotoCamera, onPhoto),
        Starter(stringResource(R.string.starter_plan_title), stringResource(R.string.starter_plan_subtitle), Icons.Filled.Checklist) { onSend(planPrompt) },
    ) + translations
}

@Composable
private fun EmptyState(modifier: Modifier = Modifier, starters: List<Starter>) {
    Column(
        modifier = modifier.verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(text = stringResource(R.string.chat_greeting), style = MaterialTheme.typography.headlineSmall)
        Text(
            text = stringResource(R.string.chat_greeting_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 8.dp),
        )
        starters.forEach { StarterCard(it) }
    }
}

@Composable
private fun StarterCard(starter: Starter) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = starter.onClick),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Row(modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(starter.icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Column(modifier = Modifier.padding(start = 16.dp)) {
                Text(starter.title, style = MaterialTheme.typography.titleSmall)
                Text(starter.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun AttachButton(onPick: () -> Unit, onCamera: () -> Unit) {
    var isOpen by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { isOpen = true }) {
            Icon(Icons.Filled.AddPhotoAlternate, contentDescription = stringResource(R.string.photo_add))
        }
        DropdownMenu(expanded = isOpen, onDismissRequest = { isOpen = false }) {
            DropdownMenuItem(text = { Text(stringResource(R.string.photo_take)) }, onClick = { isOpen = false; onCamera() })
            DropdownMenuItem(text = { Text(stringResource(R.string.photo_choose)) }, onClick = { isOpen = false; onPick() })
        }
    }
}

@Composable
private fun AttachedPhoto(file: File, onRemove: () -> Unit) {
    Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
        Photo(file, Modifier.height(110.dp).widthIn(max = 200.dp))
        FilledTonalIconButton(onClick = onRemove, modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).size(28.dp)) {
            Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.photo_remove), modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
private fun Photo(file: File, modifier: Modifier = Modifier) {
    val bitmap by produceState<ImageBitmap?>(null, file) {
        value = withContext(Dispatchers.IO) { BitmapFactory.decodeFile(file.path)?.asImageBitmap() }
    }
    bitmap?.let {
        Image(it, contentDescription = stringResource(R.string.photo), contentScale = ContentScale.Fit, modifier = modifier.clip(MaterialTheme.shapes.medium))
    }
}

@Composable
private fun PhotoSupportCard(support: PhotoSupport, onDownload: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                stringResource(
                    when (support) {
                        PhotoSupport.UNSUPPORTED -> R.string.photo_unsupported
                        PhotoSupport.DOWNLOADING -> R.string.photo_downloading
                        else -> R.string.photo_needs_download
                    }
                ),
                style = MaterialTheme.typography.bodyMedium,
            )
            if (support == PhotoSupport.NEEDS_DOWNLOAD) {
                TextButton(onClick = onDownload, modifier = Modifier.align(Alignment.End)) { Text(stringResource(R.string.settings_model_download)) }
            }
        }
    }
}

@Composable
private fun TypingIndicator(modifier: Modifier = Modifier) {
    Row(modifier = modifier.padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant,
            shape = MaterialTheme.shapes.medium,
        ) {
            Row(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                repeat(3) { index -> TypingDot(delayMillis = index * 150) }
            }
        }
    }
}

@Composable
private fun TypingDot(delayMillis: Int) {
    val transition = rememberInfiniteTransition(label = "typingDot")
    val alpha by transition.animateFloat(
        initialValue = 0.2f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 600, delayMillis = delayMillis),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "alpha",
    )
    Box(
        modifier = Modifier
            .size(7.dp)
            .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = alpha), CircleShape)
    )
}

@Composable
private fun MessageBubble(
    message: ChatMessageEntity,
    modifier: Modifier = Modifier,
    imageFile: File? = null,
    onEdit: () -> Unit = {},
    isSpeaking: Boolean = false,
    onToggleSpeak: () -> Unit = {},
) {
    val isUser = message.role == MessageRole.USER
    var expanded by remember { mutableStateOf(false) }
    val clipboardManager = LocalClipboardManager.current
    val context = LocalContext.current

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = if (isUser) Alignment.End else Alignment.Start,
    ) {
        if (imageFile != null) Photo(imageFile, Modifier.padding(bottom = 4.dp).heightIn(max = 260.dp).widthIn(max = 260.dp))
        Surface(
            color = if (isUser) MaterialTheme.colorScheme.userBubble else MaterialTheme.colorScheme.surfaceVariant,
            shape = MaterialTheme.shapes.large,
            modifier = Modifier.clickable { expanded = !expanded },
        ) {
            Box(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                MarkdownText(
                    text = message.content,
                    color = if (isUser) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        AnimatedVisibility(visible = expanded) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 2.dp)) {
                IconButton(onClick = { clipboardManager.setText(AnnotatedString(message.content)) }, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Filled.ContentCopy, contentDescription = stringResource(R.string.message_copy), modifier = Modifier.size(16.dp))
                }
                IconButton(
                    onClick = {
                        val sendIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, message.content)
                        }
                        context.startActivity(Intent.createChooser(sendIntent, null))
                    },
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(Icons.Filled.Share, contentDescription = stringResource(R.string.message_share), modifier = Modifier.size(16.dp))
                }
                if (isUser) {
                    IconButton(onClick = onEdit, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Filled.Edit, contentDescription = stringResource(R.string.message_edit), modifier = Modifier.size(16.dp))
                    }
                } else {
                    IconButton(onClick = onToggleSpeak, modifier = Modifier.size(32.dp)) {
                        Icon(
                            imageVector = if (isSpeaking) Icons.Filled.VolumeOff else Icons.Filled.VolumeUp,
                            contentDescription = stringResource(if (isSpeaking) R.string.message_stop_speaking else R.string.message_speak),
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }
    }
}
