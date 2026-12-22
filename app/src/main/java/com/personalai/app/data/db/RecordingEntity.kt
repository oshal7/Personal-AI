package com.personalai.app.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

enum class RecordingStatus {
    /** Being recorded right now. */
    RECORDING,

    /** Audio saved, transcript not finished. */
    QUEUED,
    TRANSCRIBING,

    /** Transcript finished, notes and tasks not extracted yet. */
    TRANSCRIBED,
    EXTRACTING,
    DONE,

    /** The last step failed; see [RecordingEntity.error]. */
    FAILED,
}

/**
 * A voice recording and everything worked out from it. Each step saves its result here before the
 * next one starts, so work interrupted by the app closing picks up where it stopped.
 */
@Entity(tableName = "recordings")
data class RecordingEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    /** File name inside the recordings folder, or null once the audio has been deleted to save space. */
    val audioFileName: String?,
    val createdAtMillis: Long,
    val durationMillis: Long = 0,
    val status: RecordingStatus,
    val transcript: String = "",
    /** How much of the audio [transcript] covers, in samples. */
    val transcribedSamples: Long = 0,
    val summary: String = "",
    val error: String? = null,
)
