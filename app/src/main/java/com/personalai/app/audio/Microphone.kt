package com.personalai.app.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * Records raw audio until told to stop. Unlike Android's speech recogniser, nothing here listens
 * for pauses, so thinking for a minute mid-sentence doesn't end the recording.
 */
object Microphone {
    private const val READ_SAMPLES = SAMPLE_RATE / 10

    /**
     * Calls [onSamples] about ten times a second. The caller must hold RECORD_AUDIO. The array is
     * reused between calls. Returns once [shouldStop] is true; throws if the microphone fails.
     */
    @SuppressLint("MissingPermission")
    suspend fun record(
        shouldStop: () -> Boolean,
        isPaused: () -> Boolean = { false },
        onSamples: (samples: ShortArray, count: Int) -> Unit,
    ) = withContext(Dispatchers.IO) {
        val minimum = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minimum <= 0) throw IOException("This phone can't record 16 kHz audio")
        // Two seconds of buffer, so a brief stall elsewhere never drops speech.
        val recorder = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            maxOf(minimum, SAMPLE_RATE * 2 * 2),
        )
        try {
            if (recorder.state != AudioRecord.STATE_INITIALIZED) throw IOException("The microphone isn't available")
            val buffer = ShortArray(READ_SAMPLES)
            while (!shouldStop()) {
                ensureActive()
                if (isPaused()) {
                    if (recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) recorder.stop()
                    delay(50)
                    continue
                }
                if (recorder.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                    recorder.startRecording()
                    if (recorder.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                        throw IOException("Another app is using the microphone")
                    }
                }
                val read = recorder.read(buffer, 0, buffer.size)
                if (read < 0) throw IOException("The microphone stopped responding ($read)")
                if (read > 0) onSamples(buffer, read)
            }
        } finally {
            recorder.release()
        }
    }
}
