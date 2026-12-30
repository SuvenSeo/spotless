/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.di

import android.app.Activity
import android.content.Context
import android.os.Looper
import android.provider.Settings
import android.view.HapticFeedbackConstants as Native
import android.view.View
import android.view.ViewGroup
import androidx.test.core.app.ApplicationProvider
import com.music.spotui.data.preferences.HapticMode
import com.music.spotui.data.preferences.HapticModePref
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
@Suppress("DEPRECATION")
class HapticsWindowTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val values get() = ctx.getSharedPreferences("settings_prefs", Context.MODE_PRIVATE)
    private var previousSystemSetting = 1

    @Before fun before() {
        previousSystemSetting = Settings.System.getInt(ctx.contentResolver, Settings.System.HAPTIC_FEEDBACK_ENABLED, 1)
        Settings.System.putInt(ctx.contentResolver, Settings.System.HAPTIC_FEEDBACK_ENABLED, 1)
        values.edit().clear().commit()
        HapticModePref.init(ctx)
    }

    @After fun after() {
        values.edit().clear().commit()
        HapticModePref.init(ctx)
        Settings.System.putInt(ctx.contentResolver, Settings.System.HAPTIC_FEEDBACK_ENABLED, previousSystemSetting)
    }

    @Test fun defaultAndStoredModesRespectAnOlderOptOutAndBadData() {
        assertEquals(HapticMode.SUBTLE, HapticModePref.mode)
        values.edit().putBoolean("haptics", false).commit()
        HapticModePref.init(ctx)
        assertEquals(HapticMode.OFF, HapticModePref.mode)
        HapticModePref.set(ctx, HapticMode.CRISP)
        HapticModePref.init(ctx)
        assertEquals(HapticMode.CRISP, HapticModePref.mode)
        values.edit().remove("haptics").putInt(HapticModePref.KEY, 999).commit()
        HapticModePref.init(ctx)
        assertEquals(HapticMode.SUBTLE, HapticModePref.mode)
    }

    @Test fun appSystemAndViewOffSuppressEvenRichEffects() = withView { v ->
        Haptics.click()
        HapticModePref.set(ctx, HapticMode.OFF)
        Haptics.click()
        Haptics.confirm()
        HapticModePref.set(ctx, HapticMode.CRISP)
        Settings.System.putInt(ctx.contentResolver, Settings.System.HAPTIC_FEEDBACK_ENABLED, 0)
        Haptics.click()
        Settings.System.putInt(ctx.contentResolver, Settings.System.HAPTIC_FEEDBACK_ENABLED, 1)
        v.isHapticFeedbackEnabled = false
        Haptics.confirm()
        assertEquals(listOf(Native.CONTEXT_CLICK), v.cues)
    }

    @Test fun foregroundViewGetsOneNativeAttemptAndFailedEffectIsNotRetried() = withView { v ->
        v.accept = false
        HapticModePref.set(ctx, HapticMode.CRISP)
        Haptics.transport("user")
        Haptics.transport("playback recovery")
        Haptics.transport("media session")
        Haptics.transport("user")
        Haptics.saved(true)
        v.focused = false
        Haptics.transport("user")
        assertEquals(listOf(Native.VIRTUAL_KEY, Native.VIRTUAL_KEY, Native.CONFIRM), v.cues)
    }

    @Test fun registeredFocusedModalClaimsItsOwnActionAndUntouchedBackgroundStaysSilent() {
        withView { background ->
            withView { modal ->
                background.focused = false
                Haptics.confirm()
                assertEquals(emptyList<Int>(), background.cues)
                assertEquals(listOf(Native.CONFIRM), modal.cues)
                modal.focused = false
                Haptics.confirm()
                assertEquals(listOf(Native.CONFIRM), modal.cues)
            }
        }
    }

    @Test fun hiddenOrDetachedWindowsCannotRequestADeviceEffect() = withView { view ->
        view.windowVisible = false
        Haptics.confirm()
        assertTrue(view.cues.isEmpty())

        view.windowVisible = true
        Haptics.confirm()
        assertEquals(listOf(Native.CONFIRM), view.cues)

        (view.parent as ViewGroup).removeView(view)
        assertFalse(view.isAttachedToWindow)
        Haptics.confirm()
        assertEquals(listOf(Native.CONFIRM), view.cues)
    }

    private fun withView(block: (ProbeView) -> Unit) {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val view = ProbeView(controller.get())
        controller.get().setContentView(view)
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(view.isAttachedToWindow)
        // SDK 35 Robolectric can report GONE for a visible activity with app resources loaded.
        // Drive window visibility and focus on the probe while keeping real attachment and testing both gates.
        Haptics.attach(view)
        try { block(view) }
        finally {
            Haptics.detach(view)
            controller.pause().stop().destroy()
        }
    }

    private class ProbeView(context: Context) : View(context) {
        val cues = mutableListOf<Int>()
        var accept = true
        var focused = true
        var windowVisible = true
        override fun hasWindowFocus() = focused
        override fun getWindowVisibility() = if (windowVisible) View.VISIBLE else View.GONE
        override fun performHapticFeedback(feedbackConstant: Int): Boolean {
            cues += feedbackConstant
            return accept
        }
    }
}
