/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.layout

import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.navigation.compose.rememberNavController
import app.myspoti.engine.R
import com.music.spotui.data.preferences.ArtistLikedSongsPref
import com.music.spotui.ui.immersive.pages.ImmersiveSettingsScreen
import com.music.spotui.ui.immersive.screens.artistLikedSongsItem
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
class ArtistLikedSongsToggleTest {
    @get:Rule val rule = createComposeRule()

    @Test fun displaySwitchPersistsAndRemovesOnlyTheArtistShortcut() {
        val ctx = RuntimeEnvironment.getApplication()
        assertFalse(ArtistLikedSongsPref.read(ctx))
        val settings = mutableStateOf(false)
        val count = mutableStateOf(61)
        var rowClicks = 0
        val artist = "Fixture Artist"
        val shortcutLabel = ctx.getString(R.string.artist_liked_songs)
        val display = ctx.getString(R.string.settings_section_display)
        val label = ctx.getString(R.string.settings_artist_liked_songs_title)
        val latest = ctx.getString(R.string.latest_release_title)
        rule.setContent {
            val nav = rememberNavController()
            LayoutChecks.host {
                if (settings.value) ImmersiveSettingsScreen(nav) else LazyColumn {
                    artistLikedSongsItem(ArtistLikedSongsPref.on, count.value, artist) { rowClicks++ }
                    item { Text(latest) }
                }
            }
        }
        fun openDisplay() {
            rule.runOnIdle { settings.value = true }
            rule.onNodeWithText(display).performClick()
            rule.onNodeWithTag("spotless_display_settings_list").performScrollToKey("group:artist-pages")
        }
        fun goArtist() = rule.runOnIdle { settings.value = false }
        try {
            rule.onNodeWithText(shortcutLabel).assertDoesNotExist()
            rule.onNodeWithText(latest).assertIsDisplayed()

            openDisplay()
            rule.onNodeWithText(label).assertIsOff().performClick()
            rule.onNodeWithText(label).assertIsOn()
            rule.runOnIdle { assertTrue(ArtistLikedSongsPref.read(ctx)) }

            goArtist()
            rule.onNodeWithText(shortcutLabel).assertIsDisplayed().performClick()
            rule.onNodeWithText(ctx.resources.getQuantityString(R.plurals.artist_liked_songs_count, 61, 61, artist)).assertIsDisplayed()
            rule.onNodeWithText(latest).assertIsDisplayed()
            rule.runOnIdle { assertEquals(1, rowClicks); count.value = 0 }
            rule.onNodeWithText(shortcutLabel).assertDoesNotExist()
            rule.runOnIdle { count.value = 61 }

            openDisplay()
            rule.onNodeWithText(label).assertIsOn().performClick()
            rule.onNodeWithText(label).assertIsOff()
            rule.runOnIdle { assertFalse(ArtistLikedSongsPref.read(ctx)) }
            goArtist()
            rule.onNodeWithText(shortcutLabel).assertDoesNotExist()
            rule.onNodeWithText(latest).assertIsDisplayed()
        } finally {
            rule.runOnIdle { ArtistLikedSongsPref.set(ctx, false) }
        }
    }
}
