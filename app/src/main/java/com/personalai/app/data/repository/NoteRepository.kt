package com.personalai.app.data.repository

import com.personalai.app.data.db.NoteDao
import com.personalai.app.data.db.NoteEntity
import kotlinx.coroutines.flow.Flow

class NoteRepository(private val dao: NoteDao) {

    fun observeNotes(): Flow<List<NoteEntity>> = dao.observeAll()

    fun observeForRecording(recordingId: Long): Flow<List<NoteEntity>> = dao.observeForRecording(recordingId)

    suspend fun addNote(body: String, now: Long = System.currentTimeMillis()): Long =
        dao.insert(NoteEntity(body = body, createdAtMillis = now, updatedAtMillis = now))

    suspend fun updateNote(id: Long, body: String) = dao.update(id, body, System.currentTimeMillis())

    suspend fun delete(id: Long) = dao.delete(id)
}
