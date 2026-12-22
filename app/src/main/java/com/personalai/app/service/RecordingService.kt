package com.personalai.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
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
import com.personalai.app.audio.Microphone
import com.personalai.app.audio.WavWriter
import com.personalai.app.audio.rms
import com.personalai.app.audio.samplesToMillis
import com.personalai.app.journal.Recorder
import com.personalai.app.quick.TalkTileService
import kotlin.math.sqrt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Records a journal entry. It's a foreground service so recording carries on with the screen off or
 * another app open, and only ends when the user stops it.
 */
class RecordingService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val app get() = application as PersonalAiApplication
    private val recorder: Recorder get() = app.recorder
    private var job: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> start()
            ACTION_PAUSE -> setPaused(true)
            ACTION_RESUME -> setPaused(false)
            ACTION_STOP -> recorder.stop()
        }
        return START_NOT_STICKY
    }

    private fun start() {
        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } catch (e: Exception) {
            // Thrown when the microphone permission was revoked or the app is no longer visible.
            Log.e(TAG, "Couldn't start recording", e)
            recorder.finished(getString(R.string.recording_start_failed))
            stopSelf()
            return
        }
        if (job?.isActive == true) return
        job = scope.launch {
            val wakeLock = getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "personalai:recording")
            @Suppress("WakelockTimeout") // A journal entry may be hours long; released in finally.
            wakeLock.acquire()
            try {
                record()
            } finally {
                wakeLock.release()
                // Started while this service is still in the foreground, which Android requires.
                ProcessingService.startIfNeeded(app)
                ServiceCompat.stopForeground(this@RecordingService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
    }

    private suspend fun record() {
        val (id, file) = app.recordingRepository.startRecording()
        recorder.started(id)
        TalkTileService.refresh(this)
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification())
        var samples = 0L
        var error: String? = null
        try {
            WavWriter(file).use { writer ->
                Microphone.record(
                    shouldStop = { recorder.stopRequested },
                    isPaused = { recorder.active.value?.isPaused == true },
                ) { buffer, count ->
                    writer.write(buffer, count)
                    samples = writer.samplesWritten
                    // The square root makes quiet speech visible on the level meter.
                    val level = sqrt(rms(buffer, 0, count) / LOUD_SPEECH_RMS).coerceIn(0.0, 1.0).toFloat()
                    recorder.progress(samplesToMillis(samples), level)
                }
            }
        } catch (e: Exception) {
            // Microphone lost or storage full: keep what was recorded up to here.
            Log.e(TAG, "Recording stopped early", e)
            error = getString(R.string.recording_stopped_early, e.message.orEmpty())
        }
        app.recordingRepository.finishRecording(id, samplesToMillis(samples))
        recorder.finished(error)
        TalkTileService.refresh(this)
    }

    private fun setPaused(paused: Boolean) {
        if (recorder.active.value == null) return
        recorder.setPaused(paused)
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification())
    }

    private fun notification(): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL_ID, getString(R.string.recording_channel), NotificationManager.IMPORTANCE_LOW)
        )
        val active = recorder.active.value
        val isPaused = active?.isPaused == true
        val pauseOrResume = if (isPaused) {
            NotificationCompat.Action(0, getString(R.string.recording_resume), actionIntent(ACTION_RESUME))
        } else {
            NotificationCompat.Action(0, getString(R.string.recording_pause), actionIntent(ACTION_PAUSE))
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(getString(if (isPaused) R.string.recording_paused else R.string.recording_in_progress))
            .setContentIntent(MainActivity.openAppIntent(this))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setUsesChronometer(!isPaused)
            .setShowWhen(!isPaused)
            .setWhen(System.currentTimeMillis() - (active?.elapsedMillis ?: 0))
            .addAction(pauseOrResume)
            .addAction(NotificationCompat.Action(0, getString(R.string.recording_stop), actionIntent(ACTION_STOP)))
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    private fun actionIntent(action: String): PendingIntent = PendingIntent.getService(
        this,
        action.hashCode(),
        Intent(this, RecordingService::class.java).setAction(action),
        PendingIntent.FLAG_IMMUTABLE,
    )

    override fun onDestroy() {
        // Ends the loop so the file is closed properly; the scope isn't cancelled mid-save.
        recorder.stop()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "RecordingService"
        private const val CHANNEL_ID = "recording"
        private const val NOTIFICATION_ID = 1101
        private const val LOUD_SPEECH_RMS = 6_000.0
        private const val ACTION_START = "com.personalai.app.recording.START"
        private const val ACTION_PAUSE = "com.personalai.app.recording.PAUSE"
        private const val ACTION_RESUME = "com.personalai.app.recording.RESUME"
        private const val ACTION_STOP = "com.personalai.app.recording.STOP"

        /** Call from a visible screen, with RECORD_AUDIO granted. */
        fun start(context: Context) =
            ContextCompat.startForegroundService(context, Intent(context, RecordingService::class.java).setAction(ACTION_START))

        fun setPaused(context: Context, paused: Boolean) {
            context.startService(Intent(context, RecordingService::class.java).setAction(if (paused) ACTION_PAUSE else ACTION_RESUME))
        }
    }
}
