package com.personalai.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.personalai.app.MainActivity
import com.personalai.app.PersonalAiApplication
import com.personalai.app.R
import com.personalai.app.data.repository.SavedInsights
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Transcribes and organises recordings in the background. Being stopped at any point is fine: progress is saved as it goes. */
class ProcessingService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, progressNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } catch (e: Exception) {
            Log.w(TAG, "Can't process in the background right now", e)
            stopSelf()
            return START_NOT_STICKY
        }
        if (job?.isActive != true) job = scope.launch { process() }
        return START_NOT_STICKY
    }

    private suspend fun process() {
        val app = application as PersonalAiApplication
        val wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "personalai:processing")
        wakeLock.acquire(TimeUnit.HOURS.toMillis(6))
        try {
            // Checked again at the end in case a recording finished just as the last pass was ending.
            do {
                app.journalProcessor.processAll { recording, saved -> notifyReady(recording.id, saved) }
            } while (app.journalProcessor.hasWork())
            try {
                app.suggestionMaker.refresh()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "No new suggestions", e)
            }
        } finally {
            if (wakeLock.isHeld) wakeLock.release()
            withContext(kotlinx.coroutines.NonCancellable) {
                ServiceCompat.stopForeground(this@ProcessingService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
    }

    /** Android 15+ limits this kind of service to six hours a day; the rest continues next time the app opens. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        scope.cancel()
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun progressNotification(): Notification {
        createChannel(PROGRESS_CHANNEL_ID, R.string.processing_channel, NotificationManager.IMPORTANCE_LOW)
        return NotificationCompat.Builder(this, PROGRESS_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(getString(R.string.processing_title))
            .setContentText(getString(R.string.processing_text))
            .setContentIntent(MainActivity.openAppIntent(this))
            .setOngoing(true)
            .setProgress(0, 0, true)
            .build()
    }

    /** Tasks are saved without asking, so always say what was added and link to it. */
    private fun notifyReady(recordingId: Long, saved: SavedInsights) {
        createChannel(READY_CHANNEL_ID, R.string.processing_ready_channel, NotificationManager.IMPORTANCE_DEFAULT)
        val counts = listOf(
            R.plurals.count_reminders to saved.reminders,
            R.plurals.count_todos to saved.todos,
            R.plurals.count_notes to saved.notes,
        ).filter { it.second > 0 }.joinToString(", ") { (plural, count) -> resources.getQuantityString(plural, count, count) }
        val notification = NotificationCompat.Builder(this, READY_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(saved.title)
            .setContentText(if (counts.isEmpty()) getString(R.string.processing_ready_summary) else getString(R.string.processing_ready_counts, counts))
            .setContentIntent(MainActivity.openRecordingIntent(this, recordingId))
            .setAutoCancel(true)
            .build()
        getSystemService(NotificationManager::class.java).notify(READY_TAG, recordingId.toInt(), notification)
    }

    private fun createChannel(id: String, nameRes: Int, importance: Int) {
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(id, getString(nameRes), importance))
    }

    companion object {
        private const val TAG = "ProcessingService"
        private const val PROGRESS_CHANNEL_ID = "processing"
        private const val READY_CHANNEL_ID = "recording_ready"
        private const val READY_TAG = "recording_ready"
        private const val NOTIFICATION_ID = 1102

        /** Starts work if any recording can be moved forward with the models that are downloaded. */
        suspend fun startIfNeeded(app: PersonalAiApplication) {
            if (!app.journalProcessor.hasWork()) return
            try {
                ContextCompat.startForegroundService(app, Intent(app as Context, ProcessingService::class.java))
            } catch (e: IllegalStateException) {
                // Not allowed from the background; the work is picked up when the app is next opened.
                Log.w(TAG, "Processing postponed until the app is opened", e)
            }
        }
    }
}
