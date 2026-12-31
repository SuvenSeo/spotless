/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.shell

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.music.spotui.data.preferences.Transparency
import com.music.spotui.data.preferences.TransparencyPref
import kotlinx.coroutines.delay

/** The material a glass surface is drawn in, from the most see-through to opaque. */
enum class GlassTier { GLASS, FROSTED, SOLID }

/** What the phone is going through that the glass should make room for. */
internal data class GlassLoad(
    val lowRam: Boolean = false,
    val batterySaver: Boolean = false,
    val thermal: Int = PowerManager.THERMAL_STATUS_NONE,
    val highContrastText: Boolean = false,
)

/**
 * The most the phone should draw right now, whatever was chosen. "Remove animations" is not here on
 * purpose: glass that stands still is not motion, it only loses its press bulge and moving lens.
 */
internal fun glassCeiling(load: GlassLoad, sdk: Int = Build.VERSION.SDK_INT): GlassTier = when {
    // Nothing can blur the page live before Android 12, and unblurred glass cannot be read.
    sdk < Build.VERSION_CODES.S -> GlassTier.SOLID
    load.highContrastText || load.thermal >= PowerManager.THERMAL_STATUS_SEVERE -> GlassTier.SOLID
    load.lowRam && load.batterySaver -> GlassTier.SOLID
    load.lowRam || load.batterySaver || load.thermal >= PowerManager.THERMAL_STATUS_MODERATE -> GlassTier.FROSTED
    else -> GlassTier.GLASS
}

/** The one decision every glass surface follows: the user's choice, lowered when the phone needs it. */
internal fun glassTierOf(choice: Transparency, load: GlassLoad, sdk: Int = Build.VERSION.SDK_INT): GlassTier {
    val wanted = when (choice) {
        Transparency.GLASS -> GlassTier.GLASS
        Transparency.FROSTED -> GlassTier.FROSTED
        Transparency.SOLID -> GlassTier.SOLID
    }
    return maxOf(wanted, glassCeiling(load, sdk))
}

/** The state behind [glassTierOf], kept up to date by [ObserveGlassLoad]. Compose state: surfaces redraw with it. */
internal object GlassDevice {
    var load by mutableStateOf(GlassLoad())

    val ceiling: GlassTier get() = glassCeiling(load)
    val tier: GlassTier get() = glassTierOf(TransparencyPref.current, load)

    /** No sampling, no blur: the opaque raised material. */
    val solid: Boolean get() = tier == GlassTier.SOLID
}

/** How long the phone has to be well again before the glass comes back, so it does not flicker between two looks. */
private const val RECOVER_MS = 10_000L

/** Follows battery saver, heat, low RAM and high contrast text while the app's shell is on screen. */
@Composable
internal fun ObserveGlassLoad() {
    val context = LocalContext.current.applicationContext
    var seen by remember {
        val first = readGlassLoad(context)
        // A phone that is already saving power never draws the first frame in full glass.
        if (glassCeiling(first) > GlassDevice.ceiling) GlassDevice.load = first
        mutableStateOf(first)
    }
    DisposableEffect(context) {
        fun refresh() { seen = readGlassLoad(context) }
        val power = context.getSystemService(PowerManager::class.java)
        val saver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = refresh()
        }
        val saverOn = runCatching {
            ContextCompat.registerReceiver(
                context, saver, IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
        }.isSuccess
        val heat = PowerManager.OnThermalStatusChangedListener { refresh() }
        val heatOn = runCatching { power?.addThermalStatusListener(ContextCompat.getMainExecutor(context), heat) }.isSuccess
        val contrast = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) = refresh()
        }
        val contrastOn = runCatching {
            context.contentResolver.registerContentObserver(Settings.Secure.getUriFor(HIGH_CONTRAST_TEXT), false, contrast)
        }.isSuccess
        refresh()
        onDispose {
            if (saverOn) runCatching { context.unregisterReceiver(saver) }
            if (heatOn) runCatching { power?.removeThermalStatusListener(heat) }
            if (contrastOn) runCatching { context.contentResolver.unregisterContentObserver(contrast) }
        }
    }
    LaunchedEffect(seen) {
        // Down at once, up only once it has lasted.
        if (glassCeiling(seen) < GlassDevice.ceiling) delay(RECOVER_MS)
        GlassDevice.load = seen
    }
}

/** The system's "High contrast text" key; it has no public constant. */
private const val HIGH_CONTRAST_TEXT = "high_text_contrast_enabled"

private fun readGlassLoad(context: Context): GlassLoad {
    val power = context.getSystemService(PowerManager::class.java)
    val memory = context.getSystemService(android.app.ActivityManager::class.java)
    return GlassLoad(
        lowRam = memory?.isLowRamDevice == true,
        batterySaver = power?.isPowerSaveMode == true,
        thermal = runCatching { power?.currentThermalStatus }.getOrNull() ?: PowerManager.THERMAL_STATUS_NONE,
        // Some phones refuse to share the key: then it counts as off.
        highContrastText = runCatching {
            Settings.Secure.getInt(context.contentResolver, HIGH_CONTRAST_TEXT, 0) == 1
        }.getOrDefault(false),
    )
}
