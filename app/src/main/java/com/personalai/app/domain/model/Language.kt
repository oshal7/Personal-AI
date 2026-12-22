package com.personalai.app.domain.model

import java.util.Locale

/** [code] is both the ISO 639-1 code and what Whisper calls the language. */
data class Language(val code: String, val name: String, val nativeName: String) {
    val locale: Locale get() = Locale.forLanguageTag(code)
}

/** Languages that can be added. All of them are inside the same speech and chat models, so adding one downloads nothing. */
object Languages {
    val english = Language("en", "English", "English")

    val all = listOf(
        english,
        Language("hi", "Hindi", "हिन्दी"),
        Language("th", "Thai", "ไทย"),
        Language("ar", "Arabic", "العربية"),
        Language("bn", "Bengali", "বাংলা"),
        Language("zh", "Chinese", "中文"),
        Language("nl", "Dutch", "Nederlands"),
        Language("fr", "French", "Français"),
        Language("de", "German", "Deutsch"),
        Language("gu", "Gujarati", "ગુજરાતી"),
        Language("id", "Indonesian", "Bahasa Indonesia"),
        Language("it", "Italian", "Italiano"),
        Language("ja", "Japanese", "日本語"),
        Language("kn", "Kannada", "ಕನ್ನಡ"),
        Language("ko", "Korean", "한국어"),
        Language("ms", "Malay", "Bahasa Melayu"),
        Language("ml", "Malayalam", "മലയാളം"),
        Language("mr", "Marathi", "मराठी"),
        Language("pt", "Portuguese", "Português"),
        Language("pa", "Punjabi", "ਪੰਜਾਬੀ"),
        Language("ru", "Russian", "Русский"),
        Language("es", "Spanish", "Español"),
        Language("ta", "Tamil", "தமிழ்"),
        Language("te", "Telugu", "తెలుగు"),
        Language("tr", "Turkish", "Türkçe"),
        Language("ur", "Urdu", "اردو"),
        Language("vi", "Vietnamese", "Tiếng Việt"),
    )

    fun byCode(code: String): Language? = all.firstOrNull { it.code == code }
}
