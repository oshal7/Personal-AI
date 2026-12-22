package com.personalai.app.journal

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InsightsTest {

    @Test
    fun `parses a well-formed reply`() {
        val insights = InsightParser.parse(
            """
            TITLE: Office and family
            SUMMARY: I had a long meeting. I want to rest this weekend.
            NOTE: The client wants the design in blue
            TODO: Send the invoice.
            REMINDER: call mom | tomorrow 5 pm
            """.trimIndent()
        )
        assertEquals("Office and family", insights.title)
        assertEquals("I had a long meeting. I want to rest this weekend.", insights.summary)
        assertEquals(listOf("The client wants the design in blue"), insights.notes)
        assertEquals(listOf(TodoDraft("Send the invoice"), TodoDraft("Call mom", "tomorrow 5 pm")), insights.todos)
    }

    @Test
    fun `tolerates the formatting small models add`() {
        val insights = InsightParser.parse(
            """
            Here are the lines:
            **TITLE:** "Morning walk"
            - **SUMMARY**: I went for a walk.
            It was cold.
            1. TODO: Buy milk
            * TASK: buy milk
            NOTE: None
            REMINDER: none | none
            REMINDER: Pay rent | None
            """.trimIndent()
        )
        assertEquals("Morning walk", insights.title)
        assertEquals("I went for a walk. It was cold.", insights.summary)
        assertTrue(insights.notes.isEmpty())
        assertEquals(listOf(TodoDraft("Buy milk"), TodoDraft("Pay rent")), insights.todos)
    }

    @Test
    fun `finds the time when the model leaves it in the sentence`() {
        val insights = InsightParser.parse(
            """
            REMINDER: call Rahul tomorrow
            TODO: Pay rent on 1 January at 9 am | none
            TODO: Prepare for Friday's meeting | none
            """.trimIndent()
        )
        assertEquals(
            listOf(
                TodoDraft("Call Rahul tomorrow", "Call Rahul tomorrow"),
                TodoDraft("Pay rent on 1 January at 9 am", "Pay rent on 1 January at 9 am"),
                TodoDraft("Prepare for Friday's meeting"),
            ),
            insights.todos,
        )
    }

    @Test
    fun `long transcripts are split without losing words, even without punctuation`() {
        val words = List(6_000) { "word$it" }
        val parts = TranscriptSplitter.split(words.joinToString(" "))
        assertTrue(parts.size > 1)
        assertTrue(parts.all { TranscriptSplitter.estimateTokens(it) <= 2_300 })
        assertEquals(words, parts.flatMap { it.split(' ') })
    }

    @Test
    fun `parts are merged and get one overall title and summary`() = runTest {
        val replies = ArrayDeque<String>()
        val generator = object : TextGenerator {
            override suspend fun isReady() = true
            override suspend fun generate(system: String, user: String, maxTokens: Int) = replies.removeFirst()
        }
        val transcript = List(200) { "यह एक लंबा वाक्य है जो बार बार आता है।" }.joinToString(" ")
        val parts = TranscriptSplitter.split(transcript).size
        repeat(parts) { replies += "TITLE: Part $it\nSUMMARY: Summary $it\nTODO: Same task\nNOTE: Note $it" }
        replies += "TITLE: Everything\nSUMMARY: All of it"

        val insights = InsightExtractor(generator).extract(transcript)

        assertTrue(parts > 1)
        assertEquals("Everything", insights.title)
        assertEquals("All of it", insights.summary)
        assertEquals(parts, insights.notes.size)
        assertEquals(1, insights.todos.size)
    }
}
