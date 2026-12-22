package com.personalai.app.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "tasks")
data class TaskEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val sourceSessionId: Long,
    val isDone: Boolean = false,
    val createdAtMillis: Long,
    val reminderAtMillis: Long? = null,
    /** The recording this task came from, or null when it was typed or suggested in a chat. */
    val sourceRecordingId: Long? = null,
)
