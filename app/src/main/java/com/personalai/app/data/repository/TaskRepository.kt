package com.personalai.app.data.repository

import com.personalai.app.data.db.TaskDao
import com.personalai.app.data.db.TaskEntity
import kotlinx.coroutines.flow.Flow

class TaskRepository(private val dao: TaskDao) {

    fun observeTasks(): Flow<List<TaskEntity>> = dao.observeAll()

    fun observeForRecording(recordingId: Long): Flow<List<TaskEntity>> = dao.observeForRecording(recordingId)

    suspend fun addTask(title: String, sourceSessionId: Long, reminderAtMillis: Long? = null): Long =
        dao.insert(
            TaskEntity(
                title = title,
                sourceSessionId = sourceSessionId,
                createdAtMillis = System.currentTimeMillis(),
                reminderAtMillis = reminderAtMillis,
            )
        )

    suspend fun setDone(id: Long, isDone: Boolean) = dao.setDone(id, isDone)

    suspend fun delete(id: Long) = dao.delete(id)

    suspend fun pendingReminders(): List<TaskEntity> = dao.getPendingReminders()
}
