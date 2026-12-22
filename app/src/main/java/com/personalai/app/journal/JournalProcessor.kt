package com.personalai.app.journal

import android.util.Log
import com.personalai.app.audio.SpeechChunker
import com.personalai.app.audio.WavReader
import com.personalai.app.data.db.RecordingEntity
import com.personalai.app.data.db.RecordingStatus
import com.personalai.app.data.repository.RecordingRepository
import com.personalai.app.data.repository.RecordingRepository.Companion.TRANSCRIPT_COMPLETE
import com.personalai.app.data.repository.SavedInsights
import java.io.IOException
import kotlinx.coroutines.CancellationException

/**
 * Takes recordings from audio to transcript to saved notes and tasks. A step whose model isn't
 * downloaded yet is left waiting rather than failed, so recording works before any setup.
 */
class JournalProcessor(
    private val recordings: RecordingRepository,
    private val speechToText: SpeechToText,
    private val textGenerator: TextGenerator,
) {
    private val extractor = InsightExtractor(textGenerator)

    suspend fun hasWork(): Boolean = nextRecording() != null

    /** Processes recordings, oldest first, until nothing is left that can be done now. */
    suspend fun processAll(onReady: (RecordingEntity, SavedInsights) -> Unit = { _, _ -> }) {
        recordings.requeueUnfinished()
        try {
            while (true) {
                val recording = nextRecording() ?: break
                try {
                    if (recording.status == RecordingStatus.QUEUED) {
                        transcribe(recording)
                    } else {
                        // Everything is transcribed by now: make room for the chat model.
                        speechToText.release()
                        extract(recording)?.let { onReady(recording, it) }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e("JournalProcessor", "Couldn't process recording ${recording.id}", e)
                    recordings.setStatus(recording.id, RecordingStatus.FAILED, e.message ?: "Something went wrong")
                }
            }
        } finally {
            speechToText.release()
        }
    }

    private suspend fun nextRecording(): RecordingEntity? {
        if (speechToText.isReady()) {
            recordings.withStatus(RecordingStatus.QUEUED, RecordingStatus.TRANSCRIBING).firstOrNull()?.let { return it }
        }
        if (textGenerator.isReady()) {
            recordings.withStatus(RecordingStatus.TRANSCRIBED, RecordingStatus.EXTRACTING).firstOrNull()?.let { return it }
        }
        return null
    }

    private suspend fun transcribe(recording: RecordingEntity) {
        val audio = recordings.audioFile(recording) ?: throw IOException("The audio file is missing")
        recordings.setStatus(recording.id, RecordingStatus.TRANSCRIBING)
        val transcript = StringBuilder(recording.transcript)
        var position = recording.transcribedSamples
        WavReader(audio).use { source ->
            while (true) {
                val chunk = SpeechChunker.next(source, position) ?: break
                transcript.appendSpoken(speechToText.transcribe(chunk))
                position = chunk.endSample
                recordings.saveTranscript(recording.id, transcript.toString(), position)
            }
        }
        recordings.saveTranscript(recording.id, transcript.toString(), TRANSCRIPT_COMPLETE)
        // With nothing said there's nothing to extract, and a model asked anyway would make something up.
        recordings.setStatus(recording.id, if (transcript.isBlank()) RecordingStatus.DONE else RecordingStatus.TRANSCRIBED)
    }

    private suspend fun extract(recording: RecordingEntity): SavedInsights? {
        recordings.setStatus(recording.id, RecordingStatus.EXTRACTING)
        val insights = extractor.extract(recording.transcript)
        if (insights.summary.isBlank() && insights.notes.isEmpty() && insights.todos.isEmpty()) {
            throw IOException("The chat model's answer couldn't be understood")
        }
        return recordings.saveInsights(recording.id, insights)
    }
}
