/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.layout

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextInput
import androidx.navigation.compose.rememberNavController
import app.myspoti.engine.R
import com.music.spotui.data.api.Api
import com.music.spotui.data.api.Response
import com.music.spotui.data.entity.HomeFeedModel
import com.music.spotui.data.entity.HomeItem
import com.music.spotui.data.entity.HomeSection
import com.music.spotui.data.entity.LibraryEntry
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.data.preferences.Look
import com.music.spotui.data.preferences.PlayerSourceLinePref
import com.music.spotui.data.preferences.PlayerStyle
import com.music.spotui.data.preferences.PlayerStylePref
import com.music.spotui.data.preferences.PreviousHomeLayoutPref
import com.music.spotui.data.preferences.setLibraryGridView
import com.music.spotui.ui.immersive.player.ImmersivePlayer
import com.music.spotui.ui.immersive.player.ImmersivePlayerActions
import com.music.spotui.ui.immersive.player.ImmersivePlayerState
import com.music.spotui.ui.immersive.screens.ImmersiveHomeContent
import com.music.spotui.ui.immersive.screens.ImmersiveLibraryScreen
import com.music.spotui.ui.look.LocalLook
import com.music.spotui.ui.look.LocalReduceMotion
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Exercise the screen controls, not only the filters and label builders behind them. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = app.myspoti.MyspotiApplication::class)
class ImmersiveEntryPointsTest {
    @get:Rule val rule = createComposeRule()
    private val app get() = RuntimeEnvironment.getApplication()

    private fun show(content: @Composable () -> Unit) {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            CompositionLocalProvider(LocalLook provides Look.IMMERSIVE, LocalReduceMotion provides true) {
                LayoutChecks.host(content)
            }
        }
        settle()
    }

    private fun settle() {
        rule.mainClock.advanceTimeBy(850)
        rule.waitForIdle()
    }

    @Test fun listSearchCanBeUsedFromBelowTheFold() = search(grid = false)
    @Test fun gridSearchCanBeUsedFromBelowTheFold() = search(grid = true)

    private fun search(grid: Boolean) {
        setLibraryGridView(app, grid)
        seedLibraryFixture(app, List(48) {
            LibraryEntry("album$it", "Album $it", "Artist", "", isPlaylist = false)
        })
        show { ImmersiveLibraryScreen(rememberNavController()) }
        val scroll = rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollToIndex))[0]
        scroll.performScrollToIndex(25)
        settle()
        val search = rule.onNodeWithContentDescription(app.getString(R.string.library_search_text_hint))
        search.performClick()
        settle()
        val input = rule.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.SetText))
        input.assertIsDisplayed().assertIsFocused().performTextInput("nosuchalbum")
        settle()
        rule.onNodeWithText(app.getString(R.string.assisted_curation_search_empty_view_no_result_title, "nosuchalbum")).assertIsDisplayed()
        rule.onNodeWithText(app.getString(R.string.library_empty)).assertDoesNotExist()
        rule.onNodeWithText(app.getString(R.string.library_empty_find_music)).assertDoesNotExist()
        rule.onNodeWithContentDescription(app.getString(R.string.immersive_shell_search_clear)).performClick()
        settle()
        rule.onNodeWithText("Album 0").assertIsDisplayed()
        input.assertIsFocused()
        search.performClick()
        settle()
        input.assertDoesNotExist()
    }

    @Test fun defaultHomeShowsLikedSongsWhenItWasSeventh() = home(withGrid = true)
    @Test fun defaultHomeShowsLikedSongsWhenTheFeedHasNoShortcutGrid() = home(withGrid = false)

    private fun home(withGrid: Boolean) {
        PreviousHomeLayoutPref.set(app, false)
        val liked = app.getString(R.string.collection_liked_songs_title)
        val items = List(6) { HomeItem.Album("id$it", "Album $it", "", "Artist") }
        val sections = buildList {
            if (withGrid) add(HomeSection("", items + HomeItem.Playlist(liked, "", "", Api.HomeCache.LIKED_SONGS_ID)))
            add(HomeSection("Picked for you", items))
        }
        val feed = Response.Success(HomeFeedModel(sections = sections))
        show { ImmersiveHomeContent(rememberNavController(), feed, "", null, emptyList(), {}, {}) }
        rule.onNodeWithText(liked).assertIsDisplayed()
    }

    @Test fun fullBleedOpensQualityWhileWaiting() = openQuality(PlayerStyle.FULL_BLEED)
    @Test fun originalOpensQualityWhileWaiting() = openQuality(PlayerStyle.ORIGINAL)

    private fun openQuality(style: PlayerStyle) {
        PlayerStylePref.set(app, style)
        PlayerSourceLinePref.set(app, true)
        val song = SongsModel(1, "Evening Signal", "Blue Hour", "Coastline Static", "", "local:1")
        show {
            ImmersivePlayer(
                ImmersivePlayerState(
                    title = song.title, artist = song.singer, song = song,
                    buffering = true, playbackRequested = true,
                ),
                ImmersivePlayerActions(),
            )
        }
        rule.onNodeWithText(app.getString(R.string.lossless_badge)).assertDoesNotExist()
        // The Material sheet mounts in a second Android window. Give its first layout
        // and show animation a running clock, not the player's paused capture clock.
        rule.mainClock.autoAdvance = true
        rule.onNodeWithText(app.getString(R.string.quality_sheet_title)).assertIsDisplayed().performClick()
        val message = app.getString(R.string.immersive_quality_unverified)
        rule.waitUntil(5_000) { rule.onAllNodesWithText(message).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText(message).assertIsDisplayed()
    }
}
