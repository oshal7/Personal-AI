package com.personalai.app.quick

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.personalai.app.PersonalAiApplication
import com.personalai.app.R

/** Quick Settings tile: starts recording, and stops it when tapped again. */
class TalkTileService : TileService() {

    private val recorder get() = (application as PersonalAiApplication).recorder

    override fun onStartListening() = show(isRecording = recorder.active.value != null)

    @SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        if (recorder.active.value != null) {
            recorder.stop()
            show(isRecording = false)
            return
        }
        // Android only lets an app use the microphone from a visible screen, so open one.
        val intent = QuickTalkActivity.intent(this)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    private fun show(isRecording: Boolean) {
        val tile = qsTile ?: return
        tile.state = if (isRecording) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = getString(if (isRecording) R.string.recording_stop else R.string.quick_talk)
        tile.updateTile()
    }

    companion object {
        /** Makes Android ask the tile to redraw itself. */
        fun refresh(context: Context) = requestListeningState(context, ComponentName(context, TalkTileService::class.java))
    }
}
