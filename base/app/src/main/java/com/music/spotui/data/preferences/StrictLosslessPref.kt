package com.music.spotui.data.preferences

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Explicit, durable opt-in. Local files still play; only FLAC-tagged extension streams qualify. */
object StrictLosslessPref {
    private const val KEY = "strict_lossless"
    private const val ONLY_KEY = "flac_only"
    private const val SKIP_KEY = "flac_only_skip_unavailable"
    private fun prefs(c: Context) = c.getSharedPreferences("myspoti_prefs", Context.MODE_PRIVATE)

    private const val PARALLEL_KEY = "experimental_parallel_flac"
    @Volatile private var parallel = false
    private var parallelChecked by mutableStateOf(false)
    val parallelOn: Boolean get() = parallel
    val parallelEnabled: Boolean get() = parallelChecked

    fun setParallel(c: Context, enabled: Boolean) {
        parallel = enabled
        parallelChecked = enabled
        prefs(c).edit().putBoolean(PARALLEL_KEY, enabled).apply()
    }

    @Volatile private var strict = false
    private var checked by mutableStateOf(false)
    @Volatile private var only = false
    private var onlyChecked by mutableStateOf(false)
    var skipUnavailableEnabled by mutableStateOf(false)
        private set
    /** A saved switch is inert whenever FLAC only is off. The local player reads this on Main. */
    val skipUnavailable: Boolean get() = only && skipUnavailableEnabled
    val onlyOn: Boolean get() = only
    val onlyEnabled: Boolean get() = onlyChecked
    val on: Boolean get() = strict || only
    val enabled: Boolean get() = checked

    fun init(c: Context) {
        strict = prefs(c).getBoolean(KEY, false)
        checked = strict
        only = prefs(c).getBoolean(ONLY_KEY, false)
        onlyChecked = only
        skipUnavailableEnabled = prefs(c).getBoolean(SKIP_KEY, false)
        parallel = prefs(c).getBoolean(PARALLEL_KEY, false)
        parallelChecked = parallel
    }

    fun set(c: Context, enabled: Boolean) {
        if (strict != enabled) com.music.spotui.di.SongPlayer.resetSpotifyRecovery()
        strict = enabled
        checked = enabled
        prefs(c).edit().putBoolean(KEY, enabled).apply()
        if (!on) applyStreamingQuality(c)
    }

    fun setSkipUnavailable(c: Context, enabled: Boolean) {
        skipUnavailableEnabled = enabled
        prefs(c).edit().putBoolean(SKIP_KEY, enabled).apply()
    }

    fun setOnly(c: Context, enabled: Boolean) {
        if (only == enabled) return
        only = enabled
        onlyChecked = enabled
        prefs(c).edit().putBoolean(ONLY_KEY, enabled).apply()
        if (enabled) com.music.spotui.di.SongPlayer.flacOnlyEnabled()
        else if (!on) applyStreamingQuality(c)
    }
}
