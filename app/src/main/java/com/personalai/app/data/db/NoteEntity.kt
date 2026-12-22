package com.personalai.app.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "notes")
data class NoteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val body: String,
    /** The recording this note came from, or null when it was typed. */
    val sourceRecordingId: Long? = null,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
)
