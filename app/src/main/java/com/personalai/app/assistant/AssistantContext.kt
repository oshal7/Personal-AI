package com.personalai.app.assistant

import com.personalai.app.data.db.RecordingEntity
import com.personalai.app.data.repository.MemoryRepository
import com.personalai.app.data.repository.NoteRepository
import com.personalai.app.data.repository.RecordingRepository
import com.personalai.app.data.repository.TaskRepository
import com.personalai.app.ui.common.formatDateTime
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.ln
import kotlinx.coroutines.flow.first

/**
 * What the assistant is told about the user, so answers fit them. Facts and open tasks are few
 * enough to always include. Notes and recordings aren't, so only those that share words with the
 * question are added to it.
 */
class AssistantContext(
    private val memories: MemoryRepository,
    private val tasks: TaskRepository,
    private val notes: NoteRepository,
    private val recordings: RecordingRepository,
    private val now: () -> LocalDateTime = LocalDateTime::now,
) {

    suspend fun systemPrompt(): String = buildString {
        append(BASE_PROMPT)
        append("\n\nIt is ").append(now().format(DateTimeFormatter.ofPattern("EEEE d MMMM yyyy, h:mm a", Locale.ENGLISH))).append('.')
        val facts = memories.observeAll().first().take(MAX_FACTS)
        if (facts.isNotEmpty()) {
            append("\n\nWhat you know about the user (\"I\" means the user):")
            facts.forEach { append("\n- ").append(it.body) }
        }
        val open = tasks.observeTasks().first().filterNot { it.isDone }.take(MAX_TASKS)
        if (open.isNotEmpty()) {
            append("\n\nTheir open tasks:")
            open.forEach { task ->
                append("\n- ").append(task.title)
                task.reminderAtMillis?.let { append(" (").append(formatDateTime(it)).append(')') }
            }
        }
    }

    /** [message] with the user's own notes and recordings about the same thing, if there are any. */
    suspend fun withRelatedNotes(message: String): String {
        val related = related(message)
        if (related.isEmpty()) return message
        return "Notes and recordings that may help:\n${related.joinToString("\n") { "- $it" }}\n\nMessage: $message"
    }

    internal suspend fun related(message: String): List<String> {
        val query = words(message)
        if (query.isEmpty()) return emptyList()
        val documents = notes.observeNotes().first().filter { it.sourceRecordingId == null }.map { Document(it.body) { _ -> "Note: ${it.body.take(MAX_SNIPPET)}" } } +
            recordings.observeRecordings().first().filter { it.transcript.isNotBlank() }.map { recording ->
                Document("${recording.title} ${recording.summary} ${recording.bestTranscript}") { snippet(recording, it) }
            }
        // Words found in few places say more about what the question is after than common ones.
        val weights = query.associateWith { word -> ln(1.0 + documents.size.toDouble() / (1 + documents.count { word in it.words })) }
        return documents
            .map { document -> document to query.filter { it in document.words } }
            .filter { (_, found) -> found.isNotEmpty() }
            .sortedByDescending { (_, found) -> found.sumOf(weights::getValue) }
            .take(MAX_RELATED)
            .map { (document, found) -> document.describe(found) }
    }

    private fun snippet(recording: RecordingEntity, found: List<String>): String {
        val best = recording.bestTranscript.split(Regex("""(?<=[.?!।\n])\s+""")).maxByOrNull { sentence -> found.count { it in words(sentence) } }.orEmpty()
        return "Recording \"${recording.title}\" (${formatDateTime(recording.createdAtMillis)}): ${recording.summary} \"${best.take(MAX_SNIPPET)}\""
    }

    private class Document(text: String, val describe: (List<String>) -> String) {
        val words = words(text)
    }

    private companion object {
        const val MAX_FACTS = 40
        const val MAX_TASKS = 20
        const val MAX_RELATED = 3
        const val MAX_SNIPPET = 300

        val BASE_PROMPT = """
            You are the user's personal assistant, running entirely on their phone without internet. Be helpful and brief. Use what you know about the user when it helps, without reciting it.
            When asked to translate or how to say something, write it in that language's own script first, then how to pronounce it in Latin letters.
            You can't look things up online. If you aren't sure, say so.
        """.trimIndent()

        val commonWords = (
            "about after all also and any are ask been before but can could did does for from get give going good had has have help her here him his " +
                "how into its just know let like make many may more much need not now one only our out over please said say should some something " +
                "tell than that the their them then there these they thing think this those time today tomorrow too use very want was way were what " +
                "when where which who why will with would yes you your है हैं का की के को में से और मैं क्या यह वह कि पर था थी थे करना कर"
            ).split(' ').toSet()

        /** Endings are cut roughly, so "meetings" finds "meeting". */
        fun words(text: String): Set<String> = text.lowercase().split(Regex("""[^\p{L}\p{M}\p{N}]+"""))
            .filter { it.length >= 3 && it !in commonWords }
            .map { word -> if (word.length > 4 && word.endsWith("s") && !word.endsWith("ss")) word.dropLast(1) else word }
            .toSet()
    }
}
