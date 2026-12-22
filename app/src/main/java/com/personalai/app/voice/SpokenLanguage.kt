package com.personalai.app.voice

import java.util.Locale

/** Finds the voice for each stretch of a text, as an English voice can't read Thai or Hindi letters. */
object SpokenLanguage {
    private val locales = mapOf(
        Character.UnicodeScript.THAI to "th-TH",
        Character.UnicodeScript.DEVANAGARI to "hi-IN",
        Character.UnicodeScript.BENGALI to "bn-IN",
        Character.UnicodeScript.GUJARATI to "gu-IN",
        Character.UnicodeScript.GURMUKHI to "pa-IN",
        Character.UnicodeScript.KANNADA to "kn-IN",
        Character.UnicodeScript.MALAYALAM to "ml-IN",
        Character.UnicodeScript.TAMIL to "ta-IN",
        Character.UnicodeScript.TELUGU to "te-IN",
        Character.UnicodeScript.ARABIC to "ar",
        Character.UnicodeScript.CYRILLIC to "ru-RU",
        Character.UnicodeScript.HANGUL to "ko-KR",
        Character.UnicodeScript.HIRAGANA to "ja-JP",
        Character.UnicodeScript.KATAKANA to "ja-JP",
        Character.UnicodeScript.HAN to "zh-CN",
    )

    /** Spaces, digits and punctuation go with the text before them. Latin letters use the phone's language. */
    fun split(text: String, default: Locale = Locale.getDefault()): List<Pair<Locale, String>> {
        val parts = mutableListOf<Pair<Locale, StringBuilder>>()
        for (char in text) {
            val script = Character.UnicodeScript.of(char.code)
            val isLetter = script != Character.UnicodeScript.COMMON && script != Character.UnicodeScript.INHERITED
            val locale = locales[script]?.let(Locale::forLanguageTag) ?: default
            when {
                parts.isEmpty() -> parts += locale to StringBuilder().append(char)
                !isLetter || parts.last().first == locale -> parts.last().second.append(char)
                else -> parts += locale to StringBuilder().append(char)
            }
        }
        return parts.map { (locale, part) -> locale to part.toString().trim() }.filter { (_, part) -> part.isNotEmpty() }
    }
}
