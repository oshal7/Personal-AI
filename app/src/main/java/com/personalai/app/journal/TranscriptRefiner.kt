package com.personalai.app.journal

/**
 * Rewrites a transcript as the speaker would have written it: no filler words, repetitions or false
 * starts, but nothing left out. Works on one part at a time so a long recording can be continued.
 */
class TranscriptRefiner(private val generator: TextGenerator) {

    fun parts(transcript: String): List<String> = TranscriptSplitter.split(transcript, MAX_PART_TOKENS)

    suspend fun refine(part: String): String {
        val refined = generator.generate(PROMPT, "Transcript:\n$part", MAX_REPLY_TOKENS)
            .trim().removeSurrounding("```").removePrefix("Transcript:").trim()
        // Far shorter means it summarised, far longer that it made things up. The original is safer.
        val ratio = refined.length.toDouble() / part.length
        return if (ratio in 0.4..2.0) refined else part
    }

    private companion object {
        const val MAX_PART_TOKENS = 1_200
        const val MAX_REPLY_TOKENS = 1_800

        val PROMPT = """
            You clean up transcripts of spoken recordings. Rewrite the transcript as the speaker would have written it.

            Rules:
            - Keep every idea, detail, name, number and date. Do not summarise, explain or add anything.
            - Remove filler words (um, uh, you know, मतलब), repeated words and false starts. When the speaker corrects themselves, keep only the correction.
            - Fix punctuation, grammar and obvious mishearings, and split the text into short paragraphs by topic.
            - Keep the speaker's voice, written as "I", and the languages they used. Do not translate.

            Reply only with the cleaned-up text.
        """.trimIndent()
    }
}
