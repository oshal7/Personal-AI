package com.personalai.app.data.repository

import com.personalai.app.data.db.MemoryDao
import com.personalai.app.data.db.MemoryEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

/** What the app knows about the user. People repeat themselves, so facts it already has are skipped. */
class MemoryRepository(private val dao: MemoryDao) {

    fun observeAll(): Flow<List<MemoryEntity>> = dao.observeAll()

    /** Returns false when it was already known. */
    suspend fun add(fact: String, sourceRecordingId: Long? = null, now: Long = System.currentTimeMillis()): Boolean {
        val body = fact.trim().trimEnd('.').replaceFirstChar { it.uppercase() }
        if (body.isEmpty() || dao.observeAll().first().any { saysTheSame(it.body, body) }) return false
        dao.insert(MemoryEntity(body = body, sourceRecordingId = sourceRecordingId, createdAtMillis = now))
        return true
    }

    suspend fun delete(id: Long) = dao.delete(id)

    suspend fun deleteAll() = dao.deleteAll()

    private fun saysTheSame(known: String, new: String): Boolean {
        val knownWords = words(known)
        val newWords = words(new)
        if (newWords.isEmpty()) return known.equals(new, ignoreCase = true)
        return newWords.count { it in knownWords } >= newWords.size * 0.8
    }

    private fun words(text: String): Set<String> =
        text.lowercase().split(Regex("""[^\p{L}\p{M}\p{N}]+""")).filter { it.isNotEmpty() && it !in fillers }.toSet()

    private companion object {
        val fillers = setOf("a", "an", "the", "i", "my", "me", "is", "are", "am", "has", "have", "who", "and", "user", "speaker", "called", "named", "s", "m")
    }
}
