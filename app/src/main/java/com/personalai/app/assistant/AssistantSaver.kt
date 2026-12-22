package com.personalai.app.assistant

import com.personalai.app.data.repository.MemoryRepository
import com.personalai.app.data.repository.NoteRepository
import com.personalai.app.data.repository.TaskRepository
import com.personalai.app.journal.InsightParser
import com.personalai.app.journal.TextGenerator
import com.personalai.app.journal.TodoDraft
import com.personalai.app.journal.WhenParser
import com.personalai.app.reminder.ReminderScheduler
import com.personalai.app.ui.common.formatDateTime
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Creates tasks, reminders, notes and memories from chat messages that ask for it. The request is
 * recognised by its wording and handled apart from the conversation: told to do both at once, these
 * small models also "save" things nobody asked them to.
 */
class AssistantSaver(
    private val generator: TextGenerator,
    private val tasks: TaskRepository,
    private val notes: NoteRepository,
    private val memories: MemoryRepository,
    private val scheduler: ReminderScheduler,
    private val now: () -> LocalDateTime = LocalDateTime::now,
) {

    /**
     * Saves what [message] asks for and returns one line per item for the user to read, or nothing
     * when it turns out there was nothing to save. [earlier] is the message before it, for
     * requests such as "remind me about that".
     */
    suspend fun save(message: String, earlier: String?): List<String> {
        val reference = earlier?.takeIf { pointsBack.containsMatchIn(message) }
            ?.let { "Earlier in the chat, only to understand the message: ${it.take(MAX_EARLIER)}\n" }.orEmpty()
        val found = InsightParser.parse(generator.generate(PROMPT, "${reference}Message: $message", MAX_REPLY_TOKENS))
        val (facts, plainNotes) = found.notes.partition { aboutUser.containsMatchIn(it) }
        return found.todos.map { saveTask(it) } +
            plainNotes.map { notes.addNote(it); "📝 Note: $it" } +
            (found.facts + facts).map { memories.add(it); "🧠 I'll remember: $it" }
    }

    private suspend fun saveTask(draft: TodoDraft): String {
        val time = (draft.dueAt(now()) ?: draft.title.takeIf(WhenParser::mentionsWhen)?.let { WhenParser.parse(it, now()) })
            ?.takeIf { it.isAfter(now()) }
            ?.atZone(ZoneId.systemDefault())?.toInstant()?.toEpochMilli()
        val id = tasks.addTask(draft.title, sourceSessionId = 0, reminderAtMillis = time)
        if (time == null) return "✅ To-do: ${draft.title}"
        scheduler.schedule(id, draft.title, time)
        return "⏰ Reminder: ${draft.title}, ${formatDateTime(time)}"
    }

    companion object {
        private const val MAX_REPLY_TOKENS = 300
        private const val MAX_EARLIER = 1_500

        private val requests = Regex(
            """\bremind me\b|\bset (?:a |an )?(?:reminder|alarm)|\bdon'?t (?:let me )?forget\b|(?<!you )(?<!i )(?<!to )(?<!can't )(?<!cannot )\bremember (?:that|to|my|i|i'm|we)\b|""" +
                """\bnote (?:this|that|down|to self)\b|\b(?:make|take|add|create|save) (?:a |an |another )?(?:note|task|to-?do|reminder)\b|""" +
                """\b(?:write|save|jot) (?:this|that|it) down\b|\bsave (?:this|that|it)\b|\b(?:to|on|in) my (?:\w+ )?(?:list|to-?dos?|tasks|notes)\b|^to-?do\b|""" +
                """याद दिला|याद रख|याद करा|भूलने मत|मत भूल|भूलना मत|नोट कर|लिख लो|लिस्ट में|\byaad (?:dila|rakh|kara)|\bnote kar|\bbhoolna mat|""" +
                """เตือน|อย่าลืม|จดไว้|จำไว้|บันทึก""",
            RegexOption.IGNORE_CASE,
        )
        private val question = Regex("""^(?:what|which|when|where|who|how|did|do|does|is|are|show|list)\b""", RegexOption.IGNORE_CASE)
        private val pointsBack = Regex("""\b(?:that|this|it|them|those|these)\b|इसे|उसे|यह|ये|นี้|นั้น""", RegexOption.IGNORE_CASE)
        private val aboutUser = Regex("""^(?:i|i'm|my|the user|user|has|is|likes|lives|works)\b""", RegexOption.IGNORE_CASE)

        /** Whether [message] asks to save something, rather than being conversation or a question about it. */
        fun isRequest(message: String): Boolean = requests.containsMatchIn(message) && !question.containsMatchIn(message.trim())

        private val PROMPT = """
            The user asks their assistant to save things. Turn the message into lines. The user may write in any language. Write in simple English.

            Reply only with lines that start with one of these labels:
            TODO: one thing to do | the day and time for it exactly as the user said it, even in Hindi or Thai, or none
            NOTE: something to write down
            ABOUT: a lasting fact about the user

            Use only what the user said, and nothing they didn't ask to save. If there is nothing to save, reply NONE.

            Examples:
            Message: don't forget the laundry, और कल शाम 6 बजे dentist जाना है याद दिलाना
            TODO: Do the laundry | none
            TODO: Go to the dentist | कल शाम 6 बजे
            Message: remember that my brother Arjun is vegan
            ABOUT: Has a brother, Arjun, who is vegan
            Message: note down that the wifi password is tiger22
            NOTE: The wifi password is tiger22
            Message: how do I remember people's names better?
            NONE
        """.trimIndent()
    }
}
