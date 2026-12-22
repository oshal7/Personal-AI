package com.personalai.app.quick

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.widget.RemoteViews
import com.personalai.app.MainActivity
import com.personalai.app.R

/** Home-screen widget with one button to record and one to ask something. */
class TalkWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, widgetIds: IntArray) {
        val views = RemoteViews(context.packageName, R.layout.widget_talk).apply {
            setOnClickPendingIntent(R.id.widget_talk, PendingIntent.getActivity(context, 0, QuickTalkActivity.intent(context), PendingIntent.FLAG_IMMUTABLE))
            setOnClickPendingIntent(R.id.widget_ask, MainActivity.askIntent(context))
        }
        manager.updateAppWidget(widgetIds, views)
    }
}
