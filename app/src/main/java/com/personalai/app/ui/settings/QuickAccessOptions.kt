package com.personalai.app.ui.settings

import android.app.StatusBarManager
import android.appwidget.AppWidgetManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import com.personalai.app.R
import com.personalai.app.quick.TalkTileService
import com.personalai.app.quick.TalkWidget

/** Ways to start recording without opening the app, each set up with one tap where Android allows it. */
@Composable
fun QuickAccessOptions() {
    val context = LocalContext.current
    val widgets = AppWidgetManager.getInstance(context)
    Column {
        LinkRow(R.string.quick_side_button, R.string.quick_side_button_hint, onClick = null)
        LinkRow(R.string.quick_assistant, R.string.quick_assistant_hint) { context.openSettings(Settings.ACTION_VOICE_INPUT_SETTINGS) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            LinkRow(R.string.quick_tile, R.string.quick_tile_hint) {
                context.getSystemService(StatusBarManager::class.java).requestAddTileService(
                    ComponentName(context, TalkTileService::class.java),
                    context.getString(R.string.quick_talk),
                    Icon.createWithResource(context, R.drawable.ic_mic),
                    context.mainExecutor,
                ) {}
            }
        } else {
            LinkRow(R.string.quick_tile, R.string.quick_tile_manual_hint, onClick = null)
        }
        if (widgets.isRequestPinAppWidgetSupported) {
            LinkRow(R.string.quick_widget, R.string.quick_widget_hint) {
                widgets.requestPinAppWidget(ComponentName(context, TalkWidget::class.java), null, null)
            }
        }
    }
}

/** Not every phone has every settings page, so fall back to the main one. */
internal fun Context.openSettings(action: String) {
    try {
        startActivity(Intent(action))
    } catch (e: ActivityNotFoundException) {
        startActivity(Intent(Settings.ACTION_SETTINGS))
    }
}
