package com.personalai.app.data.db

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/** One lasting fact about the user, such as "Has a sister, Neha, who is vegetarian". */
@Entity(tableName = "memories")
data class MemoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val body: String,
    /** The recording it was learned from, or null when it was typed or said in a chat. */
    val sourceRecordingId: Long? = null,
    val createdAtMillis: Long,
)

@Dao
interface MemoryDao {
    /** A deleted recording no longer counts as the source. */
    @Query("SELECT id, body, (SELECT id FROM recordings WHERE id = memories.sourceRecordingId) AS sourceRecordingId, createdAtMillis FROM memories ORDER BY createdAtMillis DESC, id DESC")
    fun observeAll(): Flow<List<MemoryEntity>>

    @Insert
    suspend fun insert(memory: MemoryEntity): Long

    @Query("DELETE FROM memories WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM memories")
    suspend fun deleteAll()
}
