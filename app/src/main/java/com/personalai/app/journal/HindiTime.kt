package com.personalai.app.journal

import java.text.Normalizer

/**
 * Rewrites Hindi time words as English ones, in Devanagari or Latin letters: "परसों शाम 6 बजे" and
 * "parso shaam 6 baje" both become "day after tomorrow evening 6 o'clock". कल and परसों can also mean
 * yesterday and the day before, but this is only used for things still to be done.
 */
internal object HindiTime {
    private val words: Map<String, String> = buildMap {
        fun add(english: String, vararg hindi: String) = hindi.forEach { put(plain(it), english) }
        add("today", "आज", "aaj")
        add("tomorrow", "कल", "kal")
        add("day after tomorrow", "परसों", "परसो", "parso", "parson")
        add("morning", "सुबह", "सवेरे", "subah")
        add("afternoon", "दोपहर", "dopahar", "dopeher")
        add("evening", "शाम", "shaam", "sham")
        add("night", "रात", "raat")
        add("o'clock", "बजे", "baje")
        add("next", "अगले", "अगली", "अगला", "agle", "agli")
        add("minutes", "मिनट", "minat")
        add("hours", "घंटे", "घंटा", "घण्टे", "घन्टे", "ghante", "ghanta")
        add("days", "दिन", "दिनों", "din")
        add("week", "हफ्ते", "हफ्ता", "सप्ताह", "hafte", "week")
        add("month", "महीने", "महीना", "mahine")
        add("later", "बाद", "baad")
        add("monday", "सोमवार", "मंडे", "somvar", "somwar")
        add("tuesday", "मंगलवार", "ट्यूजडे", "mangalvar", "mangalwar")
        add("wednesday", "बुधवार", "वेडनेसडे", "budhvar", "budhwar")
        add("thursday", "गुरुवार", "बृहस्पतिवार", "वीरवार", "थर्सडे", "guruvar", "guruwar")
        add("friday", "शुक्रवार", "फ्राइडे", "shukravar", "shukrawar")
        add("saturday", "शनिवार", "सैटरडे", "shanivar", "shaniwar")
        add("sunday", "रविवार", "इतवार", "संडे", "ravivar", "raviwar", "itvar")
        add("january", "जनवरी")
        add("february", "फरवरी")
        add("march", "मार्च")
        add("april", "अप्रैल")
        add("may", "मई")
        add("june", "जून")
        add("july", "जुलाई")
        add("august", "अगस्त")
        add("september", "सितंबर", "सितम्बर")
        add("october", "अक्टूबर", "अक्तूबर")
        add("november", "नवंबर", "नवम्बर")
        add("december", "दिसंबर", "दिसम्बर")
        add("1", "एक", "ek")
        add("2", "दो", "do")
        add("3", "तीन", "teen")
        add("4", "चार", "char", "chaar")
        add("5", "पांच", "पाँच", "paanch", "panch")
        add("6", "छह", "छः", "छे", "cheh", "chhe")
        add("7", "सात", "saat")
        add("8", "आठ", "aath")
        add("9", "नौ", "nau")
        add("10", "दस", "das")
        add("11", "ग्यारह", "gyarah")
        add("12", "बारह", "barah")
        add("half-past", "साढ़े", "saadhe", "sadhe")
        add("quarter-past", "सवा", "sava", "sawa")
        add("quarter-to", "पौने", "paune")
        add("one-and-half", "डेढ़", "dedh")
        add("two-and-half", "ढाई", "dhai")
    }

    private val halfPast = Regex("""half-past (\d{1,2})""")
    private val quarterPast = Regex("""quarter-past (\d{1,2})""")
    private val quarterTo = Regex("""quarter-to (\d{1,2})""")

    fun toEnglish(text: String): String =
        plain(text).split(Regex("""\s+""")).joinToString(" ") { token ->
            val word = token.trim(',', '.', '।')
            words[word]?.let { token.replace(word, it) } ?: token
        }
            .replace("one-and-half hours", "90 minutes")
            .replace("two-and-half hours", "150 minutes")
            .replace("one-and-half", "1:30")
            .replace("two-and-half", "2:30")
            .replace(halfPast) { "${it.groupValues[1]}:30" }
            .replace(quarterPast) { "${it.groupValues[1]}:15" }
            .replace(quarterTo) { m -> m.groupValues[1].toInt().let { "${if (it == 1) 12 else it - 1}:45" } }

    /** Lower case, Latin digits, and without the dot under letters, which can be written in two ways. */
    private fun plain(text: String): String =
        Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD)
            .filter { it != '\u093C' }
            .map { if (it in '०'..'९') '0' + (it - '०') else it }
            .joinToString("")
}
