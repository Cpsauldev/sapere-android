package com.cpsauldev.sapere

import android.content.res.Resources

/** The languages of the app, with their own names. */
val LANGUAGES = mapOf(
    "en" to "English",
    "ar" to "العربية",
    "ca" to "Català",
    "cs" to "Čeština",
    "de" to "Deutsch",
    "eu" to "Euskara",
    "eo" to "Esperanto",
    "es" to "Español",
    "fa" to "فارسی",
    "fr" to "Français",
    "he" to "עברית",
    "hu" to "Magyar",
    "id" to "Bahasa Indonesia",
    "it" to "Italiano",
    "ja" to "日本語",
    "ko" to "한국어",
    "nl" to "Nederlands",
    "pl" to "Polski",
    "pt" to "Português",
    "pt-BR" to "Português (Brasil)",
    "ru" to "Русский",
    "sl" to "Slovenščina",
    "th" to "ไทย",
    "tr" to "Türkçe",
    "uk" to "Українська",
    "vi" to "Tiếng Việt",
    "zh-Hans-CN" to "中文（简体）",
    "zh-Hant-TW" to "中文（繁體）",
)

/** The one of [LANGUAGES] that the app is in now. */
fun currentLanguage(resources: Resources): String {
    val locale = resources.configuration.locales[0]
    // Android still has the old codes of these ones
    val language = when (locale.language) {
        "iw" -> "he"
        "in" -> "id"
        else -> locale.language
    }
    return when (language) {
        "zh" -> if (locale.script == "Hant" || locale.country in setOf("TW", "HK", "MO")) "zh-Hant-TW" else "zh-Hans-CN"
        "pt" -> if (locale.country == "BR") "pt-BR" else "pt"
        else -> language.takeIf { it in LANGUAGES } ?: "en"
    }
}
