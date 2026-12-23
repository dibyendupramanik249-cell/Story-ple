package com.example.engine

import com.google.mlkit.nl.translate.TranslateLanguage

enum class StoryLanguage(
    val code: String,
    val displayName: String,
    val nativeName: String,
    val mlKitCode: String,
) {
    ENGLISH("en", "English", "English", TranslateLanguage.ENGLISH),
    HINDI("hi", "Hindi", "हिन्दी", TranslateLanguage.HINDI),
    BENGALI("bn", "Bengali", "বাংলা", TranslateLanguage.BENGALI),
    TAMIL("ta", "Tamil", "தமிழ்", TranslateLanguage.TAMIL),
    SPANISH("es", "Spanish", "Español", TranslateLanguage.SPANISH),
    FRENCH("fr", "French", "Français", TranslateLanguage.FRENCH),
    GERMAN("de", "German", "Deutsch", TranslateLanguage.GERMAN),
    ARABIC("ar", "Arabic", "العربية", TranslateLanguage.ARABIC),
    JAPANESE("ja", "Japanese", "日本語", TranslateLanguage.JAPANESE),
    KOREAN("ko", "Korean", "한국어", TranslateLanguage.KOREAN),
    PORTUGUESE("pt", "Portuguese", "Português", TranslateLanguage.PORTUGUESE);

    val requiresTranslation: Boolean
        get() = this != ENGLISH

    companion object {
        fun fromCode(code: String?): StoryLanguage =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: ENGLISH
    }
}
