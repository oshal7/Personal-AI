package com.personalai.app.journal

import kotlin.math.ceil

/** What the chat model found in a transcript. */
data class Insights(
    val title: String = "",
    val summary: String = "",
    val notes: List<String> = emptyList(),
    val todos: List<TodoDraft> = emptyList(),
)

/**
 * [whenPhrase] is the time as spoken ("tomorrow 5 pm"), or null for a plain to-do. It equals the
 * title when the model left the time inside the sentence.
 */
data class TodoDraft(val title: String, val whenPhrase: String? = null)

/** Generates text with the active chat model, with no memory of earlier calls. */
interface TextGenerator {
    suspend fun isReady(): Boolean
    suspend fun generate(system: String, user: String, maxTokens: Int): String
}

/**
 * Asks the chat model for a title, summary, notes and tasks. The answer is one item per line
 * rather than JSON: a small model that slips up then costs one line instead of the whole reply.
 */
class InsightExtractor(private val generator: TextGenerator) {

    suspend fun extract(transcript: String): Insights {
        val parts = TranscriptSplitter.split(transcript).map { part ->
            val reply = generator.generate(EXTRACT_PROMPT, "Transcript:\n$part\n\nReply:", MAX_REPLY_TOKENS)
            InsightParser.parse(reply)
        }
        val merged = merge(parts)
        if (parts.size < 2) return merged

        val overall = InsightParser.parse(
            generator.generate(MERGE_PROMPT, parts.joinToString("\n") { it.summary }.take(MAX_MERGE_CHARS), MAX_REPLY_TOKENS)
        )
        return merged.copy(
            title = overall.title.ifBlank { merged.title },
            summary = overall.summary.ifBlank { merged.summary },
        )
    }

    private fun merge(parts: List<Insights>) = Insights(
        title = parts.firstOrNull { it.title.isNotBlank() }?.title.orEmpty(),
        summary = parts.map { it.summary }.filter { it.isNotBlank() }.joinToString(" "),
        notes = parts.flatMap { it.notes }.distinctBy { it.lowercase() },
        todos = parts.flatMap { it.todos }.distinctBy { it.title.lowercase() },
    )

    private companion object {
        const val MAX_REPLY_TOKENS = 600
        const val MAX_MERGE_CHARS = 6_000

        val EXTRACT_PROMPT = """
            You turn the transcript of a personal voice journal into organised lines. The speaker uses English, Hindi, or a mix of both. Always write in simple English.

            Reply only with lines that start with one of these labels:
            TITLE: a short title for the recording, at most 6 words (one line)
            SUMMARY: what the speaker said, in 1 to 4 sentences, written as "I" (one line)
            TODO: one thing the speaker still has to do | the day and time for it in the speaker's own words, or none
            NOTE: one idea, decision or detail worth keeping

            Rules:
            - Write a separate TODO line for every single thing the speaker still has to do. Do not skip any.
            - Use only what the speaker said. Never invent tasks, names or times.
            - Things that already happened are not TODO.
            - After the | copy the day and time exactly as spoken, even in Hindi. Do not translate or calculate it.
            - Leave out NOTE and TODO lines when there is nothing for them.

            Example transcript:
            Gym गया था आज, मज़ा आया। Laundry करनी है और passport renew करना है. कल शाम 6 बजे dentist जाना है, and submit the form by 12 March. The blue sofa was the nicest one.
            Example reply:
            TITLE: Gym and errands
            SUMMARY: I went to the gym and enjoyed it. I have laundry, a passport renewal, a dentist visit and a form to take care of.
            TODO: Do the laundry | none
            TODO: Renew passport | none
            TODO: Go to the dentist | कल शाम 6 बजे
            TODO: Submit the form | 12 March
            NOTE: The blue sofa was the nicest one
        """.trimIndent()

        val MERGE_PROMPT = """
            The user gives you summaries of consecutive parts of one personal voice journal. Combine them. Reply only with these two lines, in simple English:
            TITLE: a short title for the whole recording, at most 6 words
            SUMMARY: the whole recording in 2 to 5 sentences, written as "I"
        """.trimIndent()
    }
}

object InsightParser {
    private const val MAX_ITEMS = 25
    private val line = Regex("""^[\s*\-•#\d.)]*(TITLE|SUMMARY|NOTE|TODO|TO-DO|TASK|REMINDER)S?\**\s*:\s*\**\s*(.*)$""", RegexOption.IGNORE_CASE)
    private val emptyValues = setOf("", "none", "n/a", "na", "nothing", "no", "null", "-")

    fun parse(reply: String): Insights {
        var title = ""
        val summary = mutableListOf<String>()
        val notes = mutableListOf<String>()
        val todos = mutableListOf<TodoDraft>()
        var inSummary = false

        for (raw in reply.lines()) {
            val match = line.find(raw)
            if (match == null) {
                // A summary sometimes wraps onto lines without a label.
                if (inSummary && raw.isNotBlank()) summary += clean(raw)
                continue
            }
            val label = match.groupValues[1].uppercase()
            val value = clean(match.groupValues[2])
            inSummary = label == "SUMMARY"
            if (value.lowercase().trimEnd('.') in emptyValues) continue
            when (label) {
                "TITLE" -> if (title.isEmpty()) title = value.trim('"', '.').take(80)
                "SUMMARY" -> summary += value
                "NOTE" -> notes += value
                else -> {
                    val task = clean(value.substringBefore('|')).trimEnd('.').replaceFirstChar { it.uppercase() }
                    val time = clean(value.substringAfter('|', "")).trimEnd('.').takeIf { it.lowercase() !in emptyValues }
                    // Models sometimes leave the time in the sentence instead of putting it after the separator.
                    val timeIsInTask = ('|' !in value && label == "REMINDER") || WhenParser.hasClockTime(task)
                    if (task.lowercase() !in emptyValues) {
                        todos += TodoDraft(
                            title = task,
                            whenPhrase = time ?: task.takeIf { timeIsInTask },
                        )
                    }
                }
            }
        }
        return Insights(
            title = title,
            summary = summary.joinToString(" "),
            notes = notes.distinctBy { it.lowercase() }.take(MAX_ITEMS),
            todos = todos.distinctBy { it.title.lowercase() }.take(MAX_ITEMS),
        )
    }

    private fun clean(text: String): String = text.trim().trim('*').trim()
}

/** Splits long transcripts so each piece, its prompt and the reply fit in the model's 4096-token context. */
object TranscriptSplitter {
    private const val MAX_TOKENS = 2_200

    fun split(transcript: String): List<String> {
        val parts = mutableListOf<String>()
        val current = StringBuilder()
        var tokens = 0
        for (piece in transcript.split(Regex("""(?<=[.?!।\n])\s+""")).flatMap(::breakUpLongPiece)) {
            val cost = estimateTokens(piece)
            if (tokens + cost > MAX_TOKENS && current.isNotEmpty()) {
                parts += current.toString().trim()
                current.clear()
                tokens = 0
            }
            current.append(piece).append(' ')
            tokens += cost
        }
        if (current.isNotBlank()) parts += current.toString().trim()
        return parts
    }

    /** Transcripts sometimes come without punctuation, leaving one "sentence" that's far too long. */
    private fun breakUpLongPiece(piece: String): List<String> =
        if (estimateTokens(piece) <= MAX_TOKENS / 4) listOf(piece)
        else piece.split(' ').chunked(60).map { it.joinToString(" ") }

    /** Deliberately high: Devanagari costs these models around a token per character, English about a quarter. */
    fun estimateTokens(text: String): Int {
        val latin = text.count { it.code < 0x250 }
        return ceil(latin / 3.5 + (text.length - latin) * 1.0).toInt()
    }
}
