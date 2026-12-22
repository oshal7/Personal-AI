package com.personalai.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.personalai.app.PersonalAiApplication
import com.personalai.app.R
import com.personalai.app.data.repository.DownloadProgress
import com.personalai.app.domain.model.ModelInfo
import com.personalai.app.domain.model.ModelRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * Runs the (multi-GB, multi-minute) model download as a foreground service so it keeps going
 * when the screen turns off or the user switches to another app — both of which would cancel a
 * coroutine scoped to the ViewModel/Activity instead. `stopWithTask="false"` in the manifest also
 * keeps it alive if the app is swiped away from Recents.
 */
class ModelDownloadService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val notificationManager by lazy { getSystemService(NotificationManager::class.java) }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    private var watcher: Job? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as PersonalAiApplication
        val model = ModelRegistry.byId(intent?.getStringExtra(EXTRA_MODEL_ID) ?: ModelRegistry.default.id)

        startForeground(NOTIFICATION_ID, buildProgressNotification(model, percent = null))

        // Started before watching, so the watcher never sees a previous download's final state.
        val download = app.modelRepository.ensureBackgroundDownload(model, serviceScope)
        if (watcher?.isActive != true) watcher = serviceScope.launch { watch(app, download) }

        return START_REDELIVER_INTENT
    }

    /** Mirrors progress into the notification until every queued model is done, then stops the service. */
    private suspend fun watch(app: PersonalAiApplication, download: Job) {
        val progress = serviceScope.launch {
            combine(app.modelRepository.currentDownload, app.modelRepository.downloadState) { model, state ->
                val percent = (state as? DownloadProgress.InProgress)?.takeIf { it.totalBytes > 0 }
                    ?.let { (it.bytesRead * 100 / it.totalBytes).toInt().coerceIn(0, 100) }
                model to percent
            }.distinctUntilChanged().collect { (model, percent) ->
                if (model != null) notificationManager.notify(NOTIFICATION_ID, buildProgressNotification(model, percent))
            }
        }
        download.join()
        progress.cancelAndJoin()

        val error = app.modelRepository.downloadErrors.value.values.lastOrNull()
        postFinalNotification(
            if (error == null) getString(R.string.model_download_notification_complete) else getString(R.string.model_download_error, error)
        )
        // Recordings may have been waiting for exactly this model.
        ProcessingService.startIfNeeded(app)
        stopSelf()
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.model_download_notification_channel),
            NotificationManager.IMPORTANCE_LOW,
        )
        notificationManager.createNotificationChannel(channel)
    }

    private fun buildProgressNotification(model: ModelInfo, percent: Int?): Notification {
        val text = if (percent != null) {
            getString(R.string.model_download_progress, percent)
        } else {
            getString(R.string.model_download_notification_starting)
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(model.displayName)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, percent ?: 0, percent == null)
            .build()
    }

    private fun postFinalNotification(text: String) {
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(getString(R.string.model_download_notification_title))
            .setContentText(text)
            .setAutoCancel(true)
            .build()
        stopForeground(STOP_FOREGROUND_DETACH)
        notificationManager.notify(NOTIFICATION_ID, notification)
    }

    companion object {
        private const val CHANNEL_ID = "model_download"
        private const val NOTIFICATION_ID = 1001
        private const val EXTRA_MODEL_ID = "model_id"

        fun start(context: Context, model: ModelInfo = ModelRegistry.default) {
            val intent = Intent(context, ModelDownloadService::class.java)
                .putExtra(EXTRA_MODEL_ID, model.id)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }
}
