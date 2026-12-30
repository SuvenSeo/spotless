package com.music.spotui.data.preferences

/*
 * The app's look: Classic (today's) or Immersive, picked during the onboarding.
 */

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

private const val PREF = "settings_prefs"
private const val KEY = "look"
private const val KEY_CHOSEN = "look_chosen"
private const val KEY_OFFERED = "look_offered"
/** Which version's default decision was applied: written once, so it is never applied twice. */
private const val KEY_DECIDED = "look_decided"
private const val DECIDED = 2
// An install older than the package's last update was updated, not installed fresh (a minute of
// slack: both times are the same on a fresh install).
private const val UPDATED_GAP_MS = 60_000L

/** The two looks. [IMMERSIVE] is what a new install opens in; [CLASSIC] stays a choice in Settings. */
enum class Look {
    CLASSIC, IMMERSIVE;

    companion object {
        /** The look a new install opens in. */
        val DEFAULT = IMMERSIVE

        /** The stored look; nothing stored (never picked) gives [DEFAULT]. */
        fun of(name: String?): Look = entries.firstOrNull { it.name == name } ?: DEFAULT
    }
}

object LookPref {

    /** The chosen look, as Compose state: everything reading it redraws when it changes. */
    var look by mutableStateOf(startLook(com.music.spotui.di.Graph.app))
        private set

    fun set(c: Context, value: Look) {
        val changed = look != value
        look = value
        prefs(c).edit().putString(KEY, value.name).apply()
        if (!changed) return
        // Never carry a prepared advanced mix or a Spotify volume ramp into the simple player.
        applyCrossfade(CrossfadePref.seconds)
        com.music.spotui.di.LocalPlayer.transitionPolicyChanged()
    }

    /** The look step of the onboarding was seen (new installs and updates alike). */
    fun isChosen(c: Context): Boolean = prefs(c).getBoolean(KEY_CHOSEN, false)

    /** The onboarding's look step is done: the look on screen is the one left. Kept explicitly, so a
     *  later change of the default never moves this install. */
    fun setChosen(c: Context) = prefs(c).edit().putString(KEY, look.name).putBoolean(KEY_CHOSEN, true).putBoolean(KEY_OFFERED, true).apply()

    /** The new-look popup was shown to an existing user (or the onboarding look step covered it). */
    fun isOffered(c: Context): Boolean = prefs(c).getBoolean(KEY_OFFERED, false)
    fun setOffered(c: Context) = prefs(c).edit().putBoolean(KEY_OFFERED, true).apply()
    fun clearOffered(c: Context) = prefs(c).edit().remove(KEY_OFFERED).apply()
}

/**
 * The look this version starts on, decided once (see [DECIDED]). A stored look is a choice the user
 * made and is never touched. An install from before 2.9.0 that never picked one was on Classic only
 * because that was the default: it stays on Classic, since nothing may switch under someone who
 * never chose, and the offer popup asks once (the offered flag cleared). A new install opens in
 * [Look.DEFAULT].
 */
private fun startLook(c: Context): Look {
    val p = prefs(c)
    if (p.getInt(KEY_DECIDED, 0) < DECIDED) {
        val editor = p.edit().putInt(KEY_DECIDED, DECIDED)
        when {
            p.getString(KEY, null) != null -> Unit
            !usedBefore(c, p) -> Unit
            else -> editor.putString(KEY, Look.CLASSIC.name).putBoolean(KEY_OFFERED, false)
        }
        editor.apply()
    }
    return Look.of(p.getString(KEY, null))
}

/**
 * The app was already installed and used before this version: the look step or the offer was seen,
 * something was written to its stores, or the package was updated rather than installed.
 */
private fun usedBefore(c: Context, p: SharedPreferences): Boolean {
    if (p.getBoolean(KEY_CHOSEN, false) || p.getBoolean(KEY_OFFERED, false)) return true
    val setup = c.getSharedPreferences("myspoti_prefs", Context.MODE_PRIVATE)
    if (setup.getBoolean("LoggedIn", false) || setup.getBoolean("SetupDone", false) || setup.all.isNotEmpty()) return true
    return runCatching {
        val info = c.packageManager.getPackageInfo(c.packageName, 0)
        info.lastUpdateTime - info.firstInstallTime > UPDATED_GAP_MS
    }.getOrDefault(false)
}

private fun prefs(c: Context) = c.getSharedPreferences(PREF, Context.MODE_PRIVATE)
