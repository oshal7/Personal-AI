package com.personalai.app.assistant

import com.personalai.app.data.prefs.UserPreferences
import com.personalai.app.data.repository.MemoryRepository
import com.personalai.app.data.repository.RecordingRepository
import com.personalai.app.data.repository.TaskRepository
import com.personalai.app.journal.TextGenerator
import kotlinx.coroutines.flow.first

/** Thinks up things the user could ask next, from what they've been talking about. */
class SuggestionMaker(
    private val generator: TextGenerator,
    private val memories: MemoryRepository,
    private val tasks: TaskRepository,
    private val recordings: RecordingRepository,
    private val userPreferences: UserPreferences,
) {

    suspend fun refresh() {
        if (!generator.isReady()) return
        val facts = memories.observeAll().first().take(20).map { it.body }
        val open = tasks.observeTasks().first().filterNot { it.isDone }.take(10).map { it.title }
        val recent = recordings.observeRecordings().first().map { it.summary }.filter { it.isNotBlank() }.take(4)
        if (open.isEmpty() && recent.isEmpty()) return
        val sections = listOf("About the user" to facts, "Open tasks" to open, "Recent voice notes" to recent)
            .filter { (_, lines) -> lines.isNotEmpty() }
            .joinToString("\n\n") { (title, lines) -> "$title:\n${lines.joinToString("\n") { "- $it" }}" }
        userPreferences.setSuggestions(parse(generator.generate(PROMPT, "$sections\n\nRequests:", MAX_REPLY_TOKENS)))
    }

    internal fun parse(reply: String): List<String> = reply.lines()
        .map { it.trim().replace(Regex("""^(?:[-*•]|\d+[.)])\s*"""), "").trim('"', '*', ' ') }
        .filter { it.length in 8..90 && !it.endsWith(':') }
        .distinctBy { it.lowercase() }
        .take(3)

    private companion object {
        const val MAX_REPLY_TOKENS = 120

        val PROMPT = """
            You help a personal assistant app suggest what its user could ask it next. You get facts about the user, their open tasks and summaries of their recent voice notes.

            Reply with exactly 3 lines and nothing else. Each line is a short request the user could send to the assistant, at most 10 words, about something specific in the text. The assistant can write drafts, plan, list, explain, translate and give ideas. It has no internet and can't book, buy, call or pay.
        """.trimIndent()
    }
}
