/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.theme

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.music.spotui.data.preferences.AppFont
import com.music.spotui.data.preferences.AppFontPref
import com.music.spotui.data.preferences.Look
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.pages.FontPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = app.myspoti.MyspotiApplication::class)
class SpotlessFontPresetTest {
    @get:Rule val rule = createComposeRule()

    @Test fun selectingSpotlessKeepsCalSansForTitlesAndJakartaForBody() {
        val context = RuntimeEnvironment.getApplication()
        val before = AppFontPref.current(Look.IMMERSIVE)
        try {
            rule.setContent { FontPage(back = {}) }
            rule.onNodeWithText("Cal Sans titles · Plus Jakarta Sans body").assertIsDisplayed()
            rule.onNodeWithText("Spotless").performClick()
            rule.runOnIdle {
                assertEquals(AppFont.SPOTLESS, AppFontPref.current(Look.IMMERSIVE))
                assertEquals("SPOTLESS", context.getSharedPreferences("settings_prefs", Context.MODE_PRIVATE)
                    .getString("app_font_name", null))
                assertSame(families(AppFont.CAL_SANS).display, Immersive.LargeTitle.fontFamily)
                assertSame(SpotlessBodyFont, Immersive.Body.fontFamily)
                assertSame(families(AppFont.CAL_SANS).display, Typography.headlineMedium.fontFamily)
                assertSame(SpotlessBodyFont, Typography.bodyMedium.fontFamily)
            }
        } finally {
            rule.runOnIdle { AppFontPref.set(context, before) }
        }
    }

    @Test fun existingNamedAndOrdinalChoicesKeepTheirMeaning() {
        val context = RuntimeEnvironment.getApplication()
        val values = context.getSharedPreferences("preset-compat-test", Context.MODE_PRIVATE)
        val legacy = listOf(AppFont.MANROPE, AppFont.INTER, AppFont.CAL_SANS, AppFont.GOOGLE_SANS_FLEX, AppFont.SYSTEM)
        legacy.forEachIndexed { index, font ->
            values.edit().clear().putInt("app_font", index).commit()
            assertEquals(font, AppFontPref.read(values))
            assertEquals(font.name, values.getString("app_font_name", null))
            assertFalse(values.contains("app_font"))
        }
        AppFont.entries.forEach { font ->
            values.edit().clear().putString("app_font_name", font.name).commit()
            assertEquals(font, AppFontPref.read(values))
        }
        values.edit().clear().putInt("app_font", legacy.size).commit()
        assertNull(AppFontPref.read(values))
    }
}
