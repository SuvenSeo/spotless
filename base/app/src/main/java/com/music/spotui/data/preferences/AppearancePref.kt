package com.music.spotui.data.preferences

/*
 * Appearance choices on top of the look: the wallpaper's colours (Material You) for the Classic
 * look, the font of both looks, and how strong the Immersive look's glass is. Compose state, so
 * every screen redraws when one changes.
 */

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color

private const val PREF = "settings_prefs"

private fun prefs(c: Context) = c.getSharedPreferences(PREF, Context.MODE_PRIVATE)

/**
 * "Dynamic colors (Material You)": the Classic look's accent taken from the wallpaper (Android 12
 * and later), in place of the accent chosen in the settings. Off by default. The Immersive look
 * keeps its own colours, taken from the playing cover.
 */
object DynamicColorPref {
    private const val KEY = "dynamic_color"

    /** The phone has wallpaper colours to give (Android 12 and later). */
    val available: Boolean get() = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S

    var on by mutableStateOf(prefs(com.music.spotui.di.Graph.app).getBoolean(KEY, false))
        private set

    /** On, and the phone can give the colours. */
    val active: Boolean get() = on && available

    fun set(c: Context, value: Boolean) {
        on = value
        cached = null
        prefs(c).edit().putBoolean(KEY, value).apply()
    }

    // The wallpaper's accent, read once per configuration (see [refresh]): it is asked at every draw.
    @Volatile private var cached: Color? = null

    /** The configuration changed (a new wallpaper recreates the activity): the accent is read again. */
    fun refresh() { cached = null }

    /**
     * The wallpaper's accent for the Classic look, or null (off, Immersive, before Android 12). The
     * same tone Material's dynamic dark scheme gives its primary colour (system_accent1_200).
     */
    fun accent(): Color? {
        if (!on || android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.S || LookPref.look != Look.CLASSIC) return null
        cached?.let { return it }
        return runCatching { Color(com.music.spotui.di.Graph.app.getColor(android.R.color.system_accent1_200)) }
            .getOrNull()?.also { cached = it }
    }
}

/**
 * The typeface both looks draw in: one of the app's own (see `ui/theme/Fonts.kt`) or the phone's.
 * The order is the order of the picker in Settings > Display.
 */
enum class AppFont { MANROPE, INTER, CAL_SANS, GOOGLE_SANS_FLEX, SYSTEM, SPOTLESS }

/**
 * "App font": the typeface of the whole app, both looks. Until one is picked each look keeps its
 * own ([current]): Manrope in the Classic look, Inter in the Immersive one. The phone's own font
 * ([AppFont.SYSTEM]) bundles nothing: it is the phone's.
 */
object AppFontPref {
    /** Before 13.5.0 the pick was kept by its place in [AppFont]: read once, then kept by name. */
    private const val LEGACY_KEY = "app_font"
    private const val KEY = "app_font_name"
    private const val UNSET = -1
    // Historical order only: newer named presets are never valid legacy ordinals.
    private val legacyOrder = listOf(AppFont.MANROPE, AppFont.INTER, AppFont.CAL_SANS, AppFont.GOOGLE_SANS_FLEX, AppFont.SYSTEM)

    /**
     * The font picked in the settings, or null while each look keeps its own. Kept by name, so a
     * font added to or moved in the picker can't change anyone's font.
     */
    private var picked by mutableStateOf(read(prefs(com.music.spotui.di.Graph.app)))

    internal fun read(p: android.content.SharedPreferences): AppFont? {
        p.getString(KEY, null)?.let { name -> return AppFont.entries.firstOrNull { it.name == name } }
        val legacy = legacyOrder.getOrNull(p.getInt(LEGACY_KEY, UNSET)) ?: return null
        p.edit().putString(KEY, legacy.name).remove(LEGACY_KEY).apply()
        return legacy
    }

    /** The font [look] draws in now: the pick, or the look's own when nothing is picked. */
    fun current(look: Look): AppFont = picked ?: if (look == Look.IMMERSIVE) AppFont.INTER else AppFont.MANROPE

    fun set(c: Context, value: AppFont) {
        picked = value
        prefs(c).edit().putString(KEY, value.name).remove(LEGACY_KEY).apply()
    }
}

/**
 * "Glass" (Settings > Display, Immersive look): how strong the glass is, in the three steps iOS
 * gave its glass an opacity slider for. [CLEAR] lets more of the page through, [STRONG] diffuses
 * more and carries text better. [BALANCED] is the material as it was tuned; the default.
 */
enum class GlassIntensity { CLEAR, BALANCED, STRONG }

/** The chosen [GlassIntensity]; the material scales its body and its diffusion by it. */
object GlassIntensityPref {
    private const val KEY = "glass_intensity"

    var level by mutableStateOf(
        GlassIntensity.entries.getOrElse(prefs(com.music.spotui.di.Graph.app).getInt(KEY, GlassIntensity.BALANCED.ordinal)) {
            GlassIntensity.BALANCED
        },
    )
        private set

    fun set(c: Context, value: GlassIntensity) {
        level = value
        prefs(c).edit().putInt(KEY, value.ordinal).apply()
    }
}

/**
 * "Solid surfaces" (Settings > Display, both looks): the Immersive look's glass becomes the app's
 * own opaque raised material instead of a translucent plate — no page showing through, no blur —
 * and text on it sits on a known colour. iOS calls the same switch Reduce Transparency, and on
 * Android it is the answer to a lower-contrast display setting; the app's own flat-glass fallback
 * ([com.music.spotui.ui.immersive.shell] `immersiveFlatGlass`, what Android 10 and 11 already get)
 * is the material it turns into. Off by default, so the look is unchanged until it is asked for.
 * Read as state where the glass decides its path, so the app redraws the moment it is flipped.
 */
object SolidSurfacesPref {
    private const val KEY = "solid_surfaces"

    var on by mutableStateOf(prefs(com.music.spotui.di.Graph.app).getBoolean(KEY, false))
        private set

    fun set(c: Context, value: Boolean) {
        on = value
        prefs(c).edit().putBoolean(KEY, value).apply()
    }
}

/**
 * "Transparency" (Settings > Display, Immersive look): one choice for how see-through the look's
 * bars, sheets and plates are, in place of the five glass switches it had before 13.6.0.
 * [GLASS] bends and blurs the page behind (Liquid Glass where the phone can, frost elsewhere) and
 * lets Home's artwork run under its controls; [FROSTED] is the plain frost; [SOLID] is the opaque
 * raised material (iOS calls it Reduce Transparency).
 */
enum class Transparency { GLASS, FROSTED, SOLID }

/**
 * The [Transparency] in use. Read from the switches it replaced ([SolidSurfacesPref],
 * [LiquidGlassPref]), so everyone keeps the look they had: nothing is moved on update, and a
 * choice here writes those switches. Compose state through them, so the app redraws at once.
 */
object TransparencyPref {
    val current: Transparency
        get() = when {
            SolidSurfacesPref.on -> Transparency.SOLID
            LiquidGlassPref.on -> Transparency.GLASS
            else -> Transparency.FROSTED
        }

    fun set(c: Context, value: Transparency) {
        SolidSurfacesPref.set(c, value == Transparency.SOLID)
        LiquidGlassPref.set(c, value == Transparency.GLASS)
        // The strength steps are gone with their row: a choice here is the material as tuned.
        GlassIntensityPref.set(c, GlassIntensity.BALANCED)
    }
}

/**
 * "Download lyrics with songs": a downloaded song's lyrics are looked up and kept with it, so the
 * lyrics show without a connection. On by default.
 */
object LyricsOfflinePref {
    private const val KEY = "download_lyrics"

    var on by mutableStateOf(prefs(com.music.spotui.di.Graph.app).getBoolean(KEY, true))
        private set

    fun set(c: Context, value: Boolean) {
        on = value
        prefs(c).edit().putBoolean(KEY, value).apply()
    }
}
