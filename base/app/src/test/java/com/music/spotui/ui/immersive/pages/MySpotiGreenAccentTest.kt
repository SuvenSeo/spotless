/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.pages

import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.myspoti.engine.R
import com.music.spotui.data.api.SupportReminder
import com.music.spotui.data.preferences.BubblyMotionPref
import com.music.spotui.data.preferences.Look
import com.music.spotui.data.preferences.ThemeMode
import com.music.spotui.data.preferences.ThemeModePref
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.screens.HomeAccent
import com.music.spotui.ui.immersive.screens.HomeOnAccent
import com.music.spotui.ui.immersive.screens.SpotlessHomeGreen
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = app.myspoti.MyspotiApplication::class)
class MySpotiGreenAccentTest {
    @get:Rule val rule = createComposeRule()
    private val app get() = RuntimeEnvironment.getApplication()
    private val prefs get() = app.getSharedPreferences("support_reminder", Context.MODE_PRIVATE)
    private val previousTheme get() = ThemeModePref.mode

    @After fun reset() {
        prefs.edit().remove("accent").remove("accent_classic").remove("accent_immersive").commit()
        SupportReminder.init(app)
    }

    @Test fun immersiveThemeChooserHasAnExplicitPersistentBrandAccent() {
        val prior = previousTheme
        try {
            rule.setContent { AccentRow(Look.IMMERSIVE) }
            val choice = rule.onNodeWithText(app.getString(R.string.color_myspoti_green))
            choice.assertIsNotSelected().performClick().assertIsSelected()
            rule.runOnIdle {
                val brand = SupportReminder.Accent.MYSPOTI_GREEN
                assertEquals("myspoti_green", prefs.getString("accent_immersive", null))
                SupportReminder.init(app)
                assertEquals(brand, SupportReminder.accentOf(Look.IMMERSIVE))
                assertEquals(Color(0xFF02DE53), Immersive.Accent)
                assertEquals(SupportReminder.Accent.GREEN, SupportReminder.accentOf(Look.CLASSIC))
                assertFalse(brand in SupportReminder.Accent.defaultOptions)
                assertTrue(contrast(Immersive.Accent, Immersive.OnAccent) >= 4.5f)
                ThemeModePref.set(app, ThemeMode.LIGHT)
                assertTrue(contrast(Immersive.AccentInk, Immersive.Raised) >= 5f)
            }
        } finally {
            ThemeModePref.set(app, prior)
        }
    }

    @Test fun untilAColourIsChosenTheLookIsPinkAndHomeIsGreen() {
        val prior = previousTheme
        try {
            SupportReminder.init(app)
            ThemeModePref.set(app, ThemeMode.DARK)
            assertEquals(Color(0xFFFF4F7B), Immersive.Accent)
            assertEquals(Color.White, Immersive.OnAccentLabel)
            assertEquals(SpotlessHomeGreen, HomeAccent)
            ThemeModePref.set(app, ThemeMode.LIGHT)
            assertEquals(Color(0xFFFF4F7B), Immersive.Accent)
            assertTrue(contrast(Immersive.AccentInk, Immersive.Raised) >= 5f)
            assertTrue(contrast(HomeAccent, HomeOnAccent) >= 4.5f)

            ThemeModePref.set(app, ThemeMode.DARK)
            SupportReminder.setAccent(app, Look.IMMERSIVE, SupportReminder.Accent.MYSPOTI_GREEN)
            assertEquals(Immersive.Accent, HomeAccent)
            // White would be 1.7:1 on the green.
            assertEquals(Color.Black, Immersive.OnAccentLabel)
        } finally {
            ThemeModePref.set(app, prior)
        }
    }

    @Test fun bouncyMotionIsOnUntilTurnedOff() {
        assertTrue(BubblyMotionPref.on)
    }

    private fun contrast(a: Color, b: Color): Float {
        val first = a.luminance()
        val second = b.luminance()
        return (maxOf(first, second) + 0.05f) / (minOf(first, second) + 0.05f)
    }
}
