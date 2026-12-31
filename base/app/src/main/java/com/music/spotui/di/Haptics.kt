/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.di

import android.content.Context
import android.os.Build
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import com.music.spotui.data.preferences.HapticMode
import com.music.spotui.data.preferences.HapticModePref
import java.lang.ref.WeakReference
import java.util.concurrent.CopyOnWriteArrayList

/** One semantic path for buttons, gestures and modal windows. Never overrides Android's settings. */
object Haptics {
    private val windows = CopyOnWriteArrayList<WeakReference<View>>()

    internal fun attach(view: View) {
        detach(view)
        windows += WeakReference(view)
    }

    internal fun detach(view: View) {
        windows.removeIf { it.get() == null || it.get() === view }
    }

    private fun active(view: View) =
        view.isAttachedToWindow && view.windowVisibility == View.VISIBLE && view.hasWindowFocus() &&
            view.isHapticFeedbackEnabled

    // The native effect is the authority. Also observe this legacy switch before custom Show mode pulses.
    @Suppress("DEPRECATION")
    internal fun systemOn(context: Context): Boolean = Settings.System.getInt(
        context.contentResolver, Settings.System.HAPTIC_FEEDBACK_ENABLED, 1,
    ) != 0

    internal fun send(cue: HapticCue, target: View? = null) {
        if (HapticModePref.mode == HapticMode.OFF) return
        val view = target ?: windows.toList().asReversed().firstNotNullOfOrNull { it.get()?.takeIf(::active) } ?: return
        val deliver = Runnable {
            if (!active(view) || !systemOn(view.context)) return@Runnable
            val effect = HapticPolicy.effect(cue, HapticModePref.mode, Build.VERSION.SDK_INT) ?: return@Runnable
            // The platform supplies a hardware fallback. Retrying on false would try to defeat system gating.
            view.performHapticFeedback(effect)
        }
        if (Looper.myLooper() == Looper.getMainLooper()) deliver.run() else view.post(deliver)
    }

    fun click() = send(HapticCue.ACTION)
    internal fun transport(source: String) {
        if (!transportFelt && HapticPolicy.deliberateTransport(source)) click()
    }

    /** A swipe has already been felt at its threshold: the skip it makes does not click a second time. */
    private var transportFelt = false
    internal fun withoutTransportClick(block: () -> Unit) {
        transportFelt = true
        try { block() } finally { transportFelt = false }
    }
    internal fun arm() = send(HapticCue.ARM)
    internal fun pick() = send(HapticCue.PICK)
    internal fun detent() = send(HapticCue.DETENT)
    internal fun grab() = send(HapticCue.GRAB)
    internal fun settle() = send(HapticCue.SETTLE)
    fun toggle(on: Boolean) = send(if (on) HapticCue.TOGGLE_ON else HapticCue.TOGGLE_OFF)
    fun confirm() = send(HapticCue.CONFIRM)
    internal fun saved(on: Boolean) = if (on) confirm() else toggle(false)

    // Debug affordance: a native tick at most once every 100 ms, and a confirmation on completion.
    // No custom raw vibration that ignores the user's choice.
    private var lastDebugTick = 0L
    fun ramp(level: Float) {
        val now = SystemClock.uptimeMillis()
        if (level > 0f && now - lastDebugTick >= 100L) {
            lastDebugTick = now
            detent()
        }
    }
    fun thud() = confirm()
}

@Composable
internal fun rememberSpotlessHapticFeedback(focusedWindow: Boolean = false): HapticFeedback {
    val local = LocalView.current
    val view = if (focusedWindow) null else local
    return remember(view) {
        object : HapticFeedback {
            override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
                val cue = when (hapticFeedbackType) {
                    HapticFeedbackType.SegmentTick -> HapticCue.PICK
                    HapticFeedbackType.SegmentFrequentTick -> HapticCue.DETENT
                    HapticFeedbackType.LongPress -> HapticCue.GRAB
                    HapticFeedbackType.GestureThresholdActivate -> HapticCue.ARM
                    HapticFeedbackType.GestureEnd -> HapticCue.SETTLE
                    HapticFeedbackType.Confirm -> HapticCue.CONFIRM
                    HapticFeedbackType.Reject -> HapticCue.REJECT
                    HapticFeedbackType.ToggleOn -> HapticCue.TOGGLE_ON
                    HapticFeedbackType.ToggleOff -> HapticCue.TOGGLE_OFF
                    HapticFeedbackType.TextHandleMove -> HapticCue.TEXT
                    else -> HapticCue.ACTION
                }
                Haptics.send(cue, view)
            }
        }
    }
}

@Composable
internal fun RegisterSpotlessHapticWindow() {
    val view = LocalView.current
    val initiallyEnabled = remember(view) { view.isHapticFeedbackEnabled }
    val enabled = initiallyEnabled && HapticModePref.mode != HapticMode.OFF
    // This also covers native/Material long-press behavior on this window.
    SideEffect { view.isHapticFeedbackEnabled = enabled }
    DisposableEffect(view) {
        Haptics.attach(view)
        onDispose {
            Haptics.detach(view)
            view.isHapticFeedbackEnabled = initiallyEnabled
        }
    }
}

@Composable
internal fun ProvideSpotlessHaptics(content: @Composable () -> Unit) {
    RegisterSpotlessHapticWindow()
    CompositionLocalProvider(LocalHapticFeedback provides rememberSpotlessHapticFeedback(focusedWindow = true), content = content)
}
