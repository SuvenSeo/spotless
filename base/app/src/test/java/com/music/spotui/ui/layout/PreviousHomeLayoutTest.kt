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
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.Density
import androidx.navigation.compose.rememberNavController
import app.myspoti.engine.R
import com.music.spotui.data.api.Response
import com.music.spotui.data.entity.HomeFeedModel
import com.music.spotui.data.entity.HomeItem
import com.music.spotui.data.entity.HomeSection
import com.music.spotui.data.preferences.HomeLayout
import com.music.spotui.data.preferences.HomeLayoutPref
import com.music.spotui.data.preferences.PreviousHomeLayoutPref
import com.music.spotui.ui.immersive.pages.HomeLayoutPage
import com.music.spotui.ui.immersive.pages.ImmersiveSettingsScreen
import com.music.spotui.ui.immersive.screens.FrontRowSession
import com.music.spotui.ui.immersive.screens.ImmersiveHomeContent
import com.music.spotui.ui.look.LocalReduceMotion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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
class PreviousHomeLayoutTest {
    @get:Rule val rule = createComposeRule()

    // The single switches show with "Show every setting" on.
    @org.junit.Before fun everySetting() = com.music.spotui.data.preferences.SettingsEssentialsPref.set(RuntimeEnvironment.getApplication(), false)
    @org.junit.After fun essentialsAgain() = com.music.spotui.data.preferences.SettingsEssentialsPref.set(RuntimeEnvironment.getApplication(), true)

    private fun option(layout: HomeLayout) = rule.onNodeWithTag("home-layout-${layout.name}")

    private fun scrollTo(layout: HomeLayout) {
        // The large page title precedes the choices. Bring even a partially visible row above
        // floating controls rather than assuming its presence in the tree makes it reachable.
        rule.onNodeWithTag("home-layout-picker").performScrollToIndex(layout.ordinal + 1)
    }

    @Test fun displayPickerRestoresOldHomeAndCanSwitchBack() {
        val context = RuntimeEnvironment.getApplication()
        assertFalse(PreviousHomeLayoutPref.read(context))
        val settings = mutableStateOf(false)
        val shortcuts = (1..8).map { HomeItem.Album("fixture-$it", "Night Drive $it", "", "Fixture artist") }
        val recents = listOf(HomeItem.Album("recent", "Recently played album", "", "Fixture artist"))
        val lead = HomeItem.Album("discovery", "Afterglow", "", "Fixture artist")
        val feed = Response.Success(HomeFeedModel("Good evening", listOf(
            HomeSection("", shortcuts),
            HomeSection("Made for you", listOf(lead)),
        )))
        val session = FrontRowSession("spotify:track:fixture", "One More Time", "Daft Punk", "", false)
        val opening = context.getString(R.string.settings_section_display)
        val picker = context.getString(R.string.settings_home_layout_title)
        val legacySwitch = context.getString(R.string.settings_previous_home_layout_title)
        val title = context.getString(R.string.app_name)
        val front = context.getString(R.string.spotless_home_front_row)
        rule.setContent {
            val nav = rememberNavController()
            LayoutChecks.host {
                if (settings.value) ImmersiveSettingsScreen(nav)
                else ImmersiveHomeContent(nav, feed, "", session, recents, {}, {})
            }
        }

        fun openDisplay() {
            rule.runOnIdle { settings.value = true }
            rule.onNodeWithText(opening).performClick()
            rule.onNodeWithTag("spotless_display_settings_list").performScrollToKey("group:home-screen")
        }
        fun goHome() = rule.runOnIdle { settings.value = false }

        try {
            rule.onNodeWithText(title).assertIsDisplayed()
            rule.onNodeWithText(front).assertIsDisplayed()
            rule.onNodeWithText("Good evening").assertDoesNotExist()

            openDisplay()
            rule.onNodeWithText(legacySwitch).assertIsOff().performClick().assertIsOn()
            rule.onNodeWithText(picker).performClick()
            scrollTo(HomeLayout.PREVIOUS)
            option(HomeLayout.PREVIOUS).assertIsSelected()

            goHome()
            rule.onNodeWithText("Good evening").assertIsDisplayed()

            openDisplay()
            rule.onNodeWithText(legacySwitch).assertIsOn().performClick().assertIsOff()
            rule.onNodeWithText(picker).performClick()
            option(HomeLayout.CURRENT).assertIsSelected()
            scrollTo(HomeLayout.PREVIOUS)
            option(HomeLayout.PREVIOUS).assertIsNotSelected().performClick().assertIsSelected()
            rule.runOnIdle { assertTrue(PreviousHomeLayoutPref.read(context)) }

            goHome()
            rule.onNodeWithText("Good evening").assertIsDisplayed()
            // The original 13.0.1 default had no experimental Continue/Recents
            // sections, even when a track and playback history are available.
            rule.onNodeWithText("One More Time").assertDoesNotExist()
            rule.onNodeWithText("Recently played album").assertDoesNotExist()
            rule.onNodeWithTag("home-v13-shortcuts").assertIsDisplayed()
                .assert(hasAnyDescendant(hasText("Night Drive 7")))
            // The tagged layout caps the grid at eight tiles, including Liked Songs.
            rule.onNodeWithText("Night Drive 8").assertDoesNotExist()
            rule.onNodeWithText(context.getString(R.string.collection_liked_songs_title)).assertIsDisplayed()
            rule.onNodeWithText(front).assertDoesNotExist()

            openDisplay()
            rule.onNodeWithText(legacySwitch).assertIsOn()
            rule.onNodeWithText(picker).performClick()
            scrollTo(HomeLayout.PREVIOUS)
            option(HomeLayout.PREVIOUS).assertIsSelected()
            scrollTo(HomeLayout.CURRENT)
            option(HomeLayout.CURRENT).assertIsNotSelected().performClick().assertIsSelected()
            rule.runOnIdle { assertFalse(PreviousHomeLayoutPref.read(context)) }

            goHome()
            rule.onNodeWithText(title).assertIsDisplayed()
            rule.onNodeWithText(front).assertIsDisplayed()
            rule.onNodeWithText("Good evening").assertDoesNotExist()
        } finally {
            rule.runOnUiThread { PreviousHomeLayoutPref.set(context, false) }
        }
    }

    @Test
    @Config(qualifiers = "w320dp-h700dp-xhdpi")
    fun eachChoiceIsReachableAndAppliesImmediatelyWithLargeTextAndReducedMotion() {
        val context = RuntimeEnvironment.getApplication()
        try {
            HomeLayoutPref.set(context, HomeLayout.CURRENT)
            rule.setContent {
                CompositionLocalProvider(
                    LocalDensity provides Density(LocalDensity.current.density, 2f),
                    LocalReduceMotion provides true,
                ) {
                    LayoutChecks.host { HomeLayoutPage(back = {}) }
                }
            }
            for (layout in HomeLayout.entries.drop(1) + HomeLayout.CURRENT) {
                scrollTo(layout)
                option(layout).assertIsDisplayed().assertHasClickAction()
                    .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
                    .assertIsNotSelected().performClick().assertIsSelected()
                rule.runOnIdle {
                    assertEquals(layout, HomeLayoutPref.current)
                    assertEquals(layout, HomeLayoutPref.read(context))
                }
            }
        } finally {
            rule.runOnUiThread { HomeLayoutPref.set(context, HomeLayout.CURRENT) }
        }
    }
    @Test fun startupLogoCanBeDisabledAndReenabledFromDisplay() {
        val app = RuntimeEnvironment.getApplication()
        val launch = com.music.spotui.data.preferences.LaunchAnimationPref
        launch.set(app, true)
        try {
            rule.setContent {
                val nav = rememberNavController()
                LayoutChecks.host { ImmersiveSettingsScreen(nav) }
            }
            rule.onNodeWithText(app.getString(R.string.settings_section_display)).performClick()
            rule.onNodeWithTag("spotless_display_settings_list").performScrollToKey("group:display")
            val toggle = rule.onNodeWithText(app.getString(R.string.settings_launch_animation_title))
            toggle.assertIsOn().performClick().assertIsOff()
            rule.captureSpotless13("startup-logo-off")
            rule.runOnIdle { launch.init(app) }
            toggle.assertIsOff().performClick().assertIsOn()
        } finally {
            launch.set(app, true)
        }
    }

}
