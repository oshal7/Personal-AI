package com.personalai.app.ui.recorder

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.personalai.app.R
import com.personalai.app.journal.ActiveRecording
import com.personalai.app.service.RecordingService
import com.personalai.app.ui.common.formatDuration
import com.personalai.app.ui.theme.RecordRed

/** The whole screen while recording: time, sound level, pause and stop, and nothing to distract from talking. */
@Composable
fun RecorderScreen(active: ActiveRecording, onStop: () -> Unit, onMinimize: (() -> Unit)? = null) {
    val context = LocalContext.current
    Surface(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(modifier = Modifier.fillMaxWidth().height(48.dp)) {
                if (onMinimize != null) {
                    IconButton(onClick = onMinimize) {
                        Icon(Icons.Filled.KeyboardArrowDown, contentDescription = stringResource(R.string.recorder_minimize))
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            Text(
                stringResource(if (active.isPaused) R.string.recording_paused else R.string.recorder_listening),
                style = MaterialTheme.typography.titleMedium,
                color = if (active.isPaused) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
            )
            Text(
                formatDuration(active.elapsedMillis),
                style = MaterialTheme.typography.displayLarge,
                modifier = Modifier.padding(vertical = 16.dp),
            )
            LevelMeter(active, modifier = Modifier.fillMaxWidth().height(120.dp))
            Spacer(Modifier.weight(1f))
            Text(
                stringResource(if (active.isPaused) R.string.recording_paused_hint else R.string.recording_active_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(32.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = 32.dp, bottom = 16.dp),
            ) {
                FilledTonalIconButton(
                    onClick = { RecordingService.setPaused(context, !active.isPaused) },
                    modifier = Modifier.size(64.dp),
                ) {
                    Icon(
                        if (active.isPaused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                        contentDescription = stringResource(if (active.isPaused) R.string.recording_resume else R.string.recording_pause),
                    )
                }
                FilledIconButton(
                    onClick = onStop,
                    modifier = Modifier.size(96.dp),
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = RecordRed, contentColor = Color.White),
                ) {
                    Icon(Icons.Filled.Stop, contentDescription = stringResource(R.string.recording_stop), modifier = Modifier.size(44.dp))
                }
                // Keeps the stop button in the middle, under the thumb.
                Spacer(Modifier.size(64.dp))
            }
        }
    }
}

/** Shown above the tabs while recording continues behind them. */
@Composable
fun RecordingStrip(active: ActiveRecording, onOpen: () -> Unit, onStop: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 16.dp)) {
            Icon(Icons.Filled.FiberManualRecord, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(14.dp))
            Text(
                "${stringResource(if (active.isPaused) R.string.recording_paused else R.string.recording_in_progress)}  ${formatDuration(active.elapsedMillis)}",
                color = MaterialTheme.colorScheme.onErrorContainer,
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.weight(1f).padding(start = 8.dp),
            )
            IconButton(onClick = onStop) {
                Icon(Icons.Filled.Stop, contentDescription = stringResource(R.string.recording_stop), tint = MaterialTheme.colorScheme.onErrorContainer)
            }
        }
    }
}

/** Confirms that what was said is safe, for the moment before the quick recorder closes. */
@Composable
fun RecordingSaved() {
    Surface(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxSize().padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(72.dp))
            Text(stringResource(R.string.recorder_saved), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(top = 16.dp))
            Text(
                stringResource(R.string.recorder_saved_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 8.dp),
            )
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
