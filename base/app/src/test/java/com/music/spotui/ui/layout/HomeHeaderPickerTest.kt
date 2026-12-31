/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.layout

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.Density
import androidx.navigation.compose.rememberNavController
import app.myspoti.engine.R
import com.music.spotui.data.preferences.HomeHeader
import com.music.spotui.data.preferences.HomeHeaderPref
import com.music.spotui.data.preferences.HomeLayout
import com.music.spotui.data.preferences.HomeLayoutPref
import com.music.spotui.ui.immersive.pages.HomeHeaderPage
import com.music.spotui.ui.immersive.pages.ImmersiveSettingsScreen
import com.music.spotui.ui.immersive.pages.headerTitleRes
import com.music.spotui.ui.look.LocalReduceMotion
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = app.myspoti.MyspotiApplication::class)
class HomeHeaderPickerTest {
    @get:Rule val rule = createComposeRule()

    // The single switches show with "Show every setting" on.
    @org.junit.Before fun everySetting() = com.music.spotui.data.preferences.SettingsEssentialsPref.set(app, false)
    @org.junit.After fun essentialsAgain() = com.music.spotui.data.preferences.SettingsEssentialsPref.set(app, true)
    private val app get() = RuntimeEnvironment.getApplication()
    private fun option(header: HomeHeader) = rule.onNodeWithTag("home-header-${header.name}")
    // The row is below the looks, so its group has to be scrolled into the list first.
    private fun showTopBarRow() = rule.onNodeWithTag("spotless_display_settings_list").performScrollToKey("group:home-screen")

    @Test fun displayHasOnePickerAndRemembersTheSelectionOnReturn() {
        val open = mutableStateOf(true)
        val display = app.getString(R.string.settings_section_display)
        val title = app.getString(R.string.home_header_title)
        val original = HomeLayoutPref.current
        // setContent itself waits for idle and can fail. Never leak Record Desk into a later test.
        try {
            HomeLayoutPref.set(app, HomeLayout.RECORD_DESK)
            rule.setContent {
                val nav = rememberNavController()
                LayoutChecks.host { if (open.value) ImmersiveSettingsScreen(nav) }
            }
            rule.onNodeWithText(display).performClick()
            showTopBarRow()
            rule.onNodeWithText(title).performScrollTo().assert(hasText(app.getString(R.string.home_header_current))).performClick()
            option(HomeHeader.CURRENT).assertIsSelected()
            option(HomeHeader.GLASS_RAIL).performClick().assertIsSelected()
            option(HomeHeader.CURRENT).assertIsNotSelected()
            rule.runOnIdle { open.value = false }
            rule.runOnIdle { open.value = true }
            rule.onNodeWithText(display).performClick()
            showTopBarRow()
            rule.onNodeWithText(title).performScrollTo().assert(hasText(app.getString(R.string.home_header_glass_rail))).performClick()
            option(HomeHeader.GLASS_RAIL).assertIsSelected()
            option(HomeHeader.CURRENT).performClick().assertIsSelected()
            rule.runOnIdle { assertEquals(HomeLayout.RECORD_DESK, HomeLayoutPref.read(app)) }
        } finally {
            rule.runOnUiThread {
                HomeLayoutPref.set(app, original)
                HomeHeaderPref.set(app, HomeHeader.CURRENT)
            }
        }
    }

    @Test
    @Config(qualifiers = "w320dp-h700dp-xhdpi")
    fun allFourChoicesAreAccessibleAtDoubleTextSizeWithReducedMotion() {
        rule.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(LocalDensity.current.density, 2f),
                LocalReduceMotion provides true,
            ) {
                LayoutChecks.host { HomeHeaderPage(back = {}) }
            }
        }
        try {
            for (header in HomeHeader.entries.drop(1) + HomeHeader.CURRENT) {
                rule.onNodeWithTag("home-header-picker").performScrollToIndex(header.ordinal + 1)
                option(header).assertIsDisplayed().assertHasClickAction()
                    .assert(hasText(app.getString(header.headerTitleRes)))
                    .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
                    .assertIsNotSelected().performClick().assertIsSelected()
                rule.runOnIdle {
                    assertEquals(header, HomeHeaderPref.current)
                    assertEquals(header, HomeHeaderPref.read(app))
                }
            }
        } finally {
            rule.runOnUiThread { HomeHeaderPref.set(app, HomeHeader.CURRENT) }
        }
    }
}
