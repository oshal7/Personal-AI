package com.personalai.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface NoteDao {
    @Query("SELECT * FROM notes ORDER BY createdAtMillis DESC, id ASC")
    fun observeAll(): Flow<List<NoteEntity>>

    @Query("SELECT * FROM notes WHERE sourceRecordingId = :recordingId ORDER BY id ASC")
    fun observeForRecording(recordingId: Long): Flow<List<NoteEntity>>

    @Insert
    suspend fun insert(note: NoteEntity): Long

    @Query("UPDATE notes SET body = :body, updatedAtMillis = :updatedAtMillis WHERE id = :id")
    suspend fun update(id: Long, body: String, updatedAtMillis: Long)

    @Query("DELETE FROM notes WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM notes WHERE sourceRecordingId = :recordingId")
    suspend fun deleteForRecording(recordingId: Long)

    /** Keeps the notes but forgets where they came from, for when the recording itself is deleted. */
    @Query("UPDATE notes SET sourceRecordingId = NULL WHERE sourceRecordingId = :recordingId")
    suspend fun detachFromRecording(recordingId: Long)
}
