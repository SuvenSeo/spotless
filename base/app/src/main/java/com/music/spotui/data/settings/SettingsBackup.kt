package com.music.spotui.data.settings

import android.content.Context
import com.music.spotui.data.preferences.AdaptiveLiquidGlassPref
import com.music.spotui.data.preferences.HapticModePref
import com.music.spotui.data.preferences.StudioLayoutPref
import org.json.JSONArray
import org.json.JSONObject

/**
 * The app's own settings as one document, so they can leave one install and come back in another —
 * the look, the font, the crossfade, the equaliser, the quality, the data saver, the lyrics
 * preferences, what is hidden. Not a library export (that is `TransferScreen`'s) and never a
 * session: what opens an account or belongs to one device stays out, by [KEEP_OUT].
 *
 * The shape is a version and a map of preferences file to key to value:
 * `{"app":"sonnet","version":1,"prefs":{"myspoti_prefs":{"oledBlack":true,…}}}`.
 */
object SettingsBackup {

    const val VERSION = 1
    private const val APP = "sonnet"

    /**
     * The files that hold settings. `updates`, `remote_ad_mute` and the like are left out: the first
     * is this device's update check, the second an extension's, and neither is a preference a user
     * set. The gain values of the equaliser are in `myspoti_prefs` and come with it.
     */
    private val FILES = listOf("myspoti_prefs", "settings_prefs", "lyrics", "music_video")

    /**
     * What is never written out, whatever file it is in: what opens an account (tokens, cookies,
     * the Authorization header, passwords, sign-in codes), the e-mail address, this device's id,
     * and the account's own name. A settings backup is a document a user may paste anywhere.
     */
    private val KEEP_OUT = Regex("(?i)token|cookie|auth|password|passwd|secret|e-?mail|device|account|csrf|otp|verifier")

    /** What an export found: the document, and how many settings went into it. */
    data class Exported(val json: String, val count: Int)

    /** What an import did: how many settings it wrote, and how many files it touched. */
    data class Applied(val count: Int, val files: Int)

    /** The settings in [context] as one JSON document; [Exported.count] is what it holds. */
    fun export(context: Context): Exported {
        val prefs = JSONObject()
        var count = 0
        for (name in FILES) {
            val all = context.getSharedPreferences(name, Context.MODE_PRIVATE).all
            val file = JSONObject()
            for ((key, value) in all) {
                if (KEEP_OUT.containsMatchIn(key)) continue
                val encoded = encodeValue(value) ?: continue
                file.put(key, encoded)
                count++
            }
            if (file.length() > 0) prefs.put(name, file)
        }
        val root = JSONObject().put("app", APP).put("version", VERSION).put("prefs", prefs)
        return Exported(root.toString(2), count)
    }

    /**
     * Writes the settings in [text] back into this install. The document is read as a whole first:
     * a file, a version or a value it cannot use leaves the app's settings as they are rather than
     * applying half of it.
     */
    fun apply(context: Context, text: String): Applied {
        val root = runCatching { JSONObject(text.trim()) }.getOrElse { throw IllegalArgumentException("not a settings document") }
        if (root.optString("app") != APP) throw IllegalArgumentException("not a Spotless settings document")
        if (root.optInt("version") > VERSION) throw IllegalArgumentException("saved by a newer version")
        val prefs = root.optJSONObject("prefs") ?: throw IllegalArgumentException("no settings in it")
        // Read it all before writing anything.
        val edits = LinkedHashMap<String, Map<String, Any>>()
        for (name in prefs.keys().asSequence().filter { it in FILES }) {
            val file = prefs.optJSONObject(name) ?: continue
            val values = LinkedHashMap<String, Any>()
            for (key in file.keys()) {
                if (KEEP_OUT.containsMatchIn(key)) continue
                val value = file.opt(key)
                if (name == "settings_prefs" && key == StudioLayoutPref.KEY) {
                    require(value is Boolean) { "invalid Studio layout setting" }
                }
                if (name == "settings_prefs" && key == AdaptiveLiquidGlassPref.KEY) {
                    require(value is Boolean) { "invalid Liquid Glass setting" }
                }
                decodeValue(value)?.let { values[key] = it }
            }
            if (values.isNotEmpty()) edits[name] = values
        }
        if (edits.isEmpty()) return Applied(0, 0)
        // Old exports may contain only the slider OR the AutoMix key. Together they represent
        // one preference; an omitted counterpart must not resurrect a previous opt-in.
        val automatic = edits["myspoti_prefs"]?.get("automix_on")
        val seconds = edits["settings_prefs"]?.get("crossfade_seconds")
        require(automatic == null || automatic is Boolean) { "invalid AutoMix setting" }
        require(seconds == null || seconds is Int) { "invalid crossfade setting" }
        var count = 0
        for ((name, values) in edits) {
            val editor = context.getSharedPreferences(name, Context.MODE_PRIVATE).edit()
            for ((key, value) in values) {
                when (value) {
                    is Boolean -> editor.putBoolean(key, value)
                    is Int -> editor.putInt(key, value)
                    is Long -> editor.putLong(key, value)
                    is Float -> editor.putFloat(key, value)
                    is String -> editor.putString(key, value)
                    is Set<*> -> editor.putStringSet(key, value.filterIsInstance<String>().toSet())
                }
                count++
            }
            editor.commit()
        }
        if (edits["settings_prefs"]?.containsKey("spotless_13_look") == true) {
            com.music.spotui.data.preferences.Spotless13LookPref.init(context)
        }
        if (edits["settings_prefs"]?.containsKey(StudioLayoutPref.KEY) == true) {
            StudioLayoutPref.init(context)
        }
        if (edits["settings_prefs"]?.containsKey(AdaptiveLiquidGlassPref.KEY) == true) {
            AdaptiveLiquidGlassPref.init(context)
        }
        if (edits["settings_prefs"]?.keys?.any { it == HapticModePref.KEY || it == "haptics" } == true) {
            HapticModePref.init(context)
        }
        if (automatic != null || seconds != null) {
            com.music.spotui.data.preferences.CrossfadePref.set(context, seconds ?: 0)
            com.music.spotui.automix.AutoMix.set(automatic == true)
            com.music.spotui.di.LocalPlayer.transitionPolicyChanged()
        }
        return Applied(count, edits.size)
    }

    /**
     * A preference value as JSON, or null for one the document does not carry. A set of strings
     * becomes an array; anything else (a set of other types, an object) is left out rather than
     * guessed at.
     */
    internal fun encodeValue(value: Any?): Any? = when (value) {
        is Boolean, is Int, is Long, is Float, is String -> value
        is Set<*> -> if (value.all { it is String }) JSONArray(value) else null
        else -> null
    }

    /** The value [o] names, in the types a preferences file takes; null when it is not one of them. */
    internal fun decodeValue(o: Any?): Any? = when (o) {
        is Boolean, is Int, is Long, is Float, is String -> o
        is JSONArray -> (0 until o.length()).mapNotNull { i -> o.opt(i) as? String }.toSet()
        // JSON numbers arrive as Int/Long/Double: a Double is a float preference that came back as one.
        is Double -> o.toFloat()
        is JSONObject -> null
        else -> null
    }
}
