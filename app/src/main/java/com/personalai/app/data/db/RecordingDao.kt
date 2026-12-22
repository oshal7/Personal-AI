package com.personalai.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface RecordingDao {
    @Query("SELECT * FROM recordings ORDER BY createdAtMillis DESC")
    fun observeAll(): Flow<List<RecordingEntity>>

    @Query("SELECT * FROM recordings WHERE id = :id")
    fun observe(id: Long): Flow<RecordingEntity?>

    @Query("SELECT * FROM recordings WHERE id = :id")
    suspend fun getById(id: Long): RecordingEntity?

    @Query("SELECT * FROM recordings WHERE status IN (:statuses) ORDER BY createdAtMillis ASC")
    suspend fun getByStatus(statuses: List<RecordingStatus>): List<RecordingEntity>

    @Insert
    suspend fun insert(recording: RecordingEntity): Long

    @Query("UPDATE recordings SET audioFileName = :fileName WHERE id = :id")
    suspend fun setAudioFile(id: Long, fileName: String?)

    @Query("UPDATE recordings SET status = :status, error = :error WHERE id = :id")
    suspend fun setStatus(id: Long, status: RecordingStatus, error: String? = null)

    @Query("UPDATE recordings SET durationMillis = :durationMillis, status = :status WHERE id = :id")
    suspend fun finishAudio(id: Long, durationMillis: Long, status: RecordingStatus)

    @Query("UPDATE recordings SET transcript = :transcript, transcribedSamples = :transcribedSamples WHERE id = :id")
    suspend fun setTranscript(id: Long, transcript: String, transcribedSamples: Long)

    @Query("UPDATE recordings SET refined = :refined, refinedParts = :refinedParts WHERE id = :id")
    suspend fun setRefined(id: Long, refined: String, refinedParts: Int)

    @Query("UPDATE recordings SET title = :title WHERE id = :id")
    suspend fun setTitle(id: Long, title: String)

    @Query("UPDATE recordings SET title = :title, summary = :summary WHERE id = :id")
    suspend fun setInsights(id: Long, title: String, summary: String)

    @Query("DELETE FROM recordings WHERE id = :id")
    suspend fun deleteById(id: Long)
}
