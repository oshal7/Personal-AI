package com.personalai.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface TaskDao {
    @Query("SELECT * FROM tasks ORDER BY isDone ASC, createdAtMillis DESC")
    fun observeAll(): Flow<List<TaskEntity>>

    @Query("SELECT * FROM tasks WHERE sourceRecordingId = :recordingId ORDER BY id ASC")
    fun observeForRecording(recordingId: Long): Flow<List<TaskEntity>>

    @Query("SELECT * FROM tasks WHERE sourceRecordingId = :recordingId")
    suspend fun getForRecording(recordingId: Long): List<TaskEntity>

    /** Keeps the tasks but forgets where they came from, for when the recording itself is deleted. */
    @Query("UPDATE tasks SET sourceRecordingId = NULL WHERE sourceRecordingId = :recordingId")
    suspend fun detachFromRecording(recordingId: Long)

    @Insert
    suspend fun insert(task: TaskEntity): Long

    @Query("UPDATE tasks SET isDone = :isDone WHERE id = :id")
    suspend fun setDone(id: Long, isDone: Boolean)

    @Query("DELETE FROM tasks WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("SELECT * FROM tasks WHERE isDone = 0 AND reminderAtMillis IS NOT NULL")
    suspend fun getPendingReminders(): List<TaskEntity>
}
