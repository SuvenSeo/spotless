/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.settings

import android.content.Context
import android.content.SharedPreferences
import com.music.spotui.automix.AutoMix
import com.music.spotui.data.preferences.AdaptiveLiquidGlassPref
import com.music.spotui.data.preferences.ContentFilters
import com.music.spotui.data.preferences.CrossfadePref
import com.music.spotui.data.preferences.HapticModePref
import com.music.spotui.data.preferences.HiddenSongs
import com.music.spotui.data.preferences.Spotless13LookPref
import com.music.spotui.data.preferences.LaunchAnimationPref
import com.music.spotui.data.preferences.StudioLayoutPref
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

/** Portable preferences only. A backup is neither a session nor a library export. */
object SettingsBackup {
    const val VERSION = 2
    private const val APP = "sonnet"
    private const val MYSPOTI = "myspoti_prefs"
    private const val SETTINGS = "settings_prefs"
    private const val EQ = "equalizer_prefs"
    private const val HIDDEN = "HiddenSongs"
    private const val FILTERS = "content_filters"
    private const val CROSSFADE = "crossfade_seconds"
    private const val AUTOMIX = "automix_on"
    // Text goes through the Android share sheet; bound its size before parceling or parsing.
    private const val MAX_BYTES = 320_000
    private val files = listOf(MYSPOTI, SETTINGS, "lyrics", "music_video", EQ, HIDDEN, FILTERS)
    private val mutex = Any()
    private val keepOut = Regex("(?i)token|cookie|auth|password|passwd|secret|e-?mail|device|account|csrf|otp|verifier")
    private val notPortable = setOf("LoggedIn", "confirmed_library_profile", "automix_start_lead", "compatible_output")
    private val typedBooleans = setOf(
        "spotless_13_look", StudioLayoutPref.KEY, AdaptiveLiquidGlassPref.KEY, LaunchAnimationPref.KEY,
        "strict_lossless", "hide_podcasts", "hide_explicit", "hide_ai_guess",
        "enabled", "skip_silence", "spatial", "crossfeed", "loudness_opt_in",
        AUTOMIX, "automix_on_next", "automix_album_order", "automix_show", "automix_session_dj",
        "automix_eq", "automix_harmonic", "automix_podcasts", "automix_mobile_data", "automix_segue",
    )
    private val mixModes = setOf("automix_next_style", "automix_style", "automix_length", "automix_tempo", "automix_pulse")
    private val eqFloats = setOf("preamp", "speed", "spatial_width", "crossfeed_strength") + (0..9).map { "gain$it" }

    data class Exported(val json: String, val count: Int)
    class Applied internal constructor(val count: Int, val files: Int, internal val edited: Map<String, Set<String>>)
    class StorageFailure internal constructor(val rollbackCompleted: Boolean) : IOException("settings write did not complete")

    private fun portable(name: String, key: String): Boolean {
        if (key in notPortable || keepOut.containsMatchIn(key)) return false
        return when (name) {
            EQ -> key in eqFloats || key in setOf("preset", "loudness_level", "enabled", "skip_silence", "spatial", "crossfeed", "loudness_opt_in")
            HIDDEN -> key == "songs"
            FILTERS -> key in setOf("hide_podcasts", "hide_explicit", "hide_ai_guess")
            else -> true
        }
    }

    fun export(context: Context): Exported = synchronized(mutex) {
        val prefs = JSONObject()
        var count = 0
        for (name in files) {
            val file = JSONObject()
            for ((key, value) in context.getSharedPreferences(name, Context.MODE_PRIVATE).all) {
                if (!portable(name, key)) continue
                val encoded = encodeValue(value) ?: continue
                file.put(key, encoded)
                count++
            }
            if (file.length() > 0) prefs.put(name, file)
        }
        val text = JSONObject().put("app", APP).put("version", VERSION).put("prefs", prefs).toString(2)
        require(text.toByteArray(Charsets.UTF_8).size <= MAX_BYTES) { "settings document is too large" }
        Exported(text, count)
    }

    /** Compatibility entry point for existing non-UI callers, including release regressions. */
    fun apply(context: Context, text: String): Applied = write(context, text).also { refresh(context, it) }

    /** Only disk work. Call from I/O; publish in-memory preferences on Main after it completes. */
    fun write(context: Context, text: String): Applied = write(text) { context.getSharedPreferences(it, Context.MODE_PRIVATE) }

    internal fun write(text: String, preferences: (String) -> SharedPreferences): Applied = synchronized(mutex) {
        require(text.length <= MAX_BYTES && text.toByteArray(Charsets.UTF_8).size <= MAX_BYTES) { "settings document is too large" }
        val root = runCatching { JSONObject(text.trim()) }.getOrElse { throw IllegalArgumentException("not a settings document") }
        require(root.optString("app") == APP) { "not a Spotless settings document" }
        val version = root.opt("version")
        require(version == 1 || version == VERSION) { "unsupported settings version" }
        val prefs = root.optJSONObject("prefs") ?: throw IllegalArgumentException("no settings in it")
        val edits = LinkedHashMap<String, MutableMap<String, Any>>()
        val stores = mutableMapOf<String, SharedPreferences>()
        fun store(name: String) = stores.getOrPut(name) { preferences(name) }

        // Parse, validate, and normalize before any store is modified.
        for (name in files.filter { prefs.has(it) }) {
            val file = prefs.optJSONObject(name) ?: throw IllegalArgumentException("invalid settings section")
            val prior = store(name).all
            val values = LinkedHashMap<String, Any>()
            for (key in file.keys()) {
                if (!portable(name, key)) continue
                val raw = file.opt(key)
                decode(name, key, raw, prior[key])?.let { values[key] = it }
            }
            if (values.isNotEmpty()) edits[name] = values
        }
        // Older exports may omit one half of the transition switch. Commit both as one operation.
        val automatic = edits[MYSPOTI]?.get(AUTOMIX) as? Boolean
        val seconds = edits[SETTINGS]?.get(CROSSFADE) as? Int
        if (automatic != null || seconds != null) {
            edits.getOrPut(MYSPOTI) { linkedMapOf() }[AUTOMIX] = automatic ?: false
            edits.getOrPut(SETTINGS) { linkedMapOf() }[CROSSFADE] = seconds ?: 0
        }

        val undo = ArrayList<Pair<SharedPreferences, Map<String, Any?>>>()
        for ((name, values) in edits) {
            val target = store(name)
            val prior = target.all
            undo += target to values.keys.associateWith { prior[it] }
            val saved = runCatching { commit(target, values) }.getOrDefault(false)
            if (!saved) {
                var rolledBack = true
                // commit(false) may still have updated the in-memory value. Restore that store too.
                for ((old, keys) in undo.asReversed()) {
                    if (!runCatching { commit(old, keys) }.getOrDefault(false)) rolledBack = false
                }
                throw StorageFailure(rolledBack)
            }
        }
        Applied(edits.values.sumOf { it.size }, edits.size, edits.mapValues { (_, v) -> v.keys.toSet() })
    }

    private fun commit(target: SharedPreferences, values: Map<String, Any?>): Boolean {
        val editor = target.edit()
        for ((key, value) in values) when (value) {
            null -> editor.remove(key)
            is Boolean -> editor.putBoolean(key, value)
            is Int -> editor.putInt(key, value)
            is Long -> editor.putLong(key, value)
            is Float -> editor.putFloat(key, value)
            is String -> editor.putString(key, value)
            is Set<*> -> editor.putStringSet(key, value.filterIsInstance<String>().toSet())
            else -> error("unsupported preference")
        }
        return editor.commit()
    }

    /** Publish only after a successful commit. Settings initialized elsewhere are picked up on reopen. */
    fun refresh(context: Context, result: Applied) {
        val display = result.edited[SETTINGS].orEmpty()
        if ("spotless_13_look" in display) Spotless13LookPref.init(context)
        if (LaunchAnimationPref.KEY in display) LaunchAnimationPref.init(context)
        if (StudioLayoutPref.KEY in display) StudioLayoutPref.init(context)
        if (AdaptiveLiquidGlassPref.KEY in display) AdaptiveLiquidGlassPref.init(context)
        if (HapticModePref.KEY in display || "haptics" in display) HapticModePref.init(context)
        if (FILTERS in result.edited) ContentFilters.init(context)
        if (HIDDEN in result.edited) HiddenSongs.reload(context)
        if (CROSSFADE in display) {
            CrossfadePref.reload(context)
            AutoMix.reloadEnabled(context)
            com.music.spotui.di.LocalPlayer.transitionPolicyChanged()
        }
    }

    private fun decode(name: String, key: String, raw: Any?, old: Any?): Any? {
        val value = decodeValue(raw)
        return when {
            name == SETTINGS && key == CROSSFADE -> whole(value, 0, CrossfadePref.MAX)
            name == MYSPOTI && key in mixModes -> whole(value, 0, 2)
            key in typedBooleans || old is Boolean -> (value as? Boolean) ?: invalid()
            name == EQ && key in eqFloats || old is Float -> {
                val f = (value as? Number)?.toFloat()?.takeIf { it.isFinite() } ?: invalid()
                val range = when (key) {
                    "speed" -> 0.5f..2f
                    "preamp" -> com.music.spotui.di.EqBands.PREAMP_MIN_DB..com.music.spotui.di.EqBands.PREAMP_MAX_DB
                    "spatial_width" -> com.music.spotui.di.Spatial.MIN_WIDTH..com.music.spotui.di.Spatial.MAX_WIDTH
                    "crossfeed_strength" -> com.music.spotui.di.Crossfeed.MIN_STRENGTH..com.music.spotui.di.Crossfeed.MAX_STRENGTH
                    else -> if (name == EQ) com.music.spotui.di.EqBands.MIN_DB..com.music.spotui.di.EqBands.MAX_DB else null
                }
                require(range == null || f in range) { "setting is out of range" }
                f
            }
            old is Long -> when (value) { is Int -> value.toLong(); is Long -> value; else -> invalid() }
            old is Int -> whole(value, Int.MIN_VALUE, Int.MAX_VALUE)
            name == HIDDEN -> {
                val text = value as? String ?: invalid()
                val list = runCatching { JSONArray(text) }.getOrNull() ?: invalid()
                for (i in 0 until list.length()) {
                    val row = list.optJSONObject(i) ?: invalid()
                    if (row.optString("id").isBlank()) invalid()
                }
                text
            }
            old is String || name == EQ -> (value as? String) ?: invalid()
            old is Set<*> -> (value as? Set<*>) ?: invalid()
            else -> value
        }
    }

    private fun whole(value: Any?, min: Int, max: Int): Int {
        val n = when (value) { is Int -> value; is Long -> value.toInt().takeIf { it.toLong() == value }; else -> null }
        return n?.takeIf { it in min..max } ?: invalid()
    }

    private fun invalid(): Nothing = throw IllegalArgumentException("invalid setting value")

    /** Version 2 tags numbers that JSON would otherwise confuse with a different preference type. */
    internal fun encodeValue(value: Any?): Any? = when (value) {
        is Boolean, is Int, is String -> value
        is Float -> value.takeIf { it.isFinite() }?.let { JSONObject().put("type", "float").put("value", it.toDouble()) }
        is Long -> JSONObject().put("type", "long").put("value", value.toString())
        is Set<*> -> if (value.all { it is String }) JSONArray(value) else null
        else -> null
    }

    internal fun decodeValue(o: Any?): Any? = when (o) {
        is Boolean, is Int, is Long, is Float, is String -> o
        is JSONArray -> (0 until o.length()).mapNotNull { i -> o.opt(i) as? String }.toSet()
        is Double -> o.toFloat().takeIf { it.isFinite() }
        is JSONObject -> when (o.optString("type")) {
            "float" -> (o.opt("value") as? Number)?.toFloat()?.takeIf { it.isFinite() } ?: invalid()
            "long" -> (o.opt("value") as? String)?.toLongOrNull() ?: invalid()
            else -> null
        }
        else -> null
    }
}
