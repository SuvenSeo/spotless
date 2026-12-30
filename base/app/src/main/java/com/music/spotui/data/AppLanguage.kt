package com.music.spotui.data

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import java.util.Locale

/** The app's own language (per-app locale), independent of the phone's. */
object AppLanguage {
    /** Follow the phone. */
    const val SYSTEM = ""

    /** Languages the app has strings for, as BCP 47 tags, after "automatic". */
    val AVAILABLE: List<String> = listOf(SYSTEM) + listOf(
        "af", "am", "ar", "az", "bg", "bn", "bs", "ca", "cs", "da", "de", "el", "en", "en-GB", "es", "es-AR", "es-MX",
        "et", "eu", "fa", "fi", "fr", "fr-CA", "gl", "gu", "hi", "hr", "hu", "id", "is", "it", "he", "ja", "kn", "ko",
        "lt", "lv", "mk", "ml", "mr", "ms", "nb", "ne", "nl", "or", "pa-IN", "pl", "pt", "pt-BR", "pt-PT", "ro", "ru", "sk", "sl",
        "sr", "sv", "sw", "ta", "te", "th", "tl", "tr", "uk", "ur", "vi", "zh", "zh-HK", "zh-TW", "zu",
    ).sortedBy { nativeName(it).lowercase() }

    /** A language at or above this share of the app's texts counts as translated. */
    const val TRANSLATED = 90

    private val coverage: Map<String, Int> by lazy {
        app.myspoti.engine.BuildConfig.TRANSLATION_COVERAGE.split(';').mapNotNull { entry ->
            val (tag, percent) = entry.split('=').takeIf { it.size == 2 } ?: return@mapNotNull null
            percent.toIntOrNull()?.let { tag to it }
        }.toMap()
    }

    /**
     * How much of the app [tag] translates, in percent (computed from res/ at build time).
     * English is the app's own language; a regional tag with no strings of its own reads its parent's.
     */
    fun coverage(tag: String): Int {
        val language = tag.substringBefore('-')
        if (tag == SYSTEM || language == "en") return 100
        coverage[tag]?.let { return it }
        return if (language == "zh") 0 else coverage[language] ?: 0
    }

    fun current(context: Context): String =
        AppCompatDelegate.getApplicationLocales().takeIf { !it.isEmpty }?.get(0)?.toLanguageTag() ?: SYSTEM

    fun apply(context: Context, tag: String) {
        AppCompatDelegate.setApplicationLocales(
            if (tag == SYSTEM) LocaleListCompat.getEmptyLocaleList() else LocaleListCompat.forLanguageTags(tag)
        )
    }

    /** The language's name in itself ("Français", "Deutsch"…). */
    fun nativeName(tag: String): String {
        val locale = Locale.forLanguageTag(tag)
        return locale.getDisplayName(locale).replaceFirstChar { it.titlecase(locale) }
    }
}
