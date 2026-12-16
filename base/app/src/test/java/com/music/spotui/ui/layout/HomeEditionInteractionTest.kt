/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.layout

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.Density
import androidx.navigation.compose.rememberNavController
import com.music.spotui.data.DataSaver
import com.music.spotui.data.api.Response
import com.music.spotui.data.entity.HomeFeedModel
import com.music.spotui.data.entity.HomeItem
import com.music.spotui.data.entity.HomeSection
import com.music.spotui.data.local.ListenHistory
import com.music.spotui.data.preferences.FluidMotionPref
import com.music.spotui.data.preferences.HomeHeader
import com.music.spotui.data.preferences.HomeHeaderPref
import com.music.spotui.data.preferences.HomeLayout
import com.music.spotui.data.preferences.HomeLayoutPref
import com.music.spotui.di.Graph
import com.music.spotui.di.SongPlayer
import com.music.spotui.ui.immersive.screens.FrontRowSession
import com.music.spotui.ui.immersive.screens.HomeEditionLibrary
import com.music.spotui.ui.immersive.screens.ImmersiveHomeContent
import com.music.spotui.ui.look.LocalReduceMotion
import org.junit.Assert.assertEquals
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
class HomeEditionInteractionTest {
    @get:Rule val rule = createComposeRule()

    @Test fun fluidApertureRetainsPagerGesturesAndGlassRailFiltersWithoutPlaying() {
        val app = RuntimeEnvironment.getApplication()
        val original = HomeLayoutPref.current
        val header = HomeHeaderPref.current
        val offline = DataSaver.offline
        val intent = SongPlayer.playbackIntentVersion
        val albums = List(2) { HomeItem.Album("id$it", "Record $it", "", "Artist") }
        val feed = Response.Success(HomeFeedModel(sections = listOf(HomeSection("Albums", albums))))
        val facet = mutableStateOf("")
        try {
            DataSaver.setOfflineMode(true)
            FluidMotionPref.set(app, true)
            HomeLayoutPref.set(app, HomeLayout.APERTURE)
            HomeHeaderPref.set(app, HomeHeader.GLASS_RAIL)
            rule.setContent {
                val nav = rememberNavController()
                CompositionLocalProvider(LocalReduceMotion provides false) {
                    LayoutChecks.host {
                        ImmersiveHomeContent(nav, feed, facet.value, null, emptyList(), { facet.value = it }, {},
                            editionLibrary = HomeEditionLibrary())
                    }
                }
            }
            val pager = rule.onNodeWithTag("home_aperture")
            pager.performTouchInput { swipeLeft() }
            rule.onNodeWithTag("home_edition_play_spotify:album:id1").assertIsDisplayed()
            pager.performTouchInput { swipeRight() }
            rule.onNodeWithTag("home_edition_play_spotify:album:id0").assertIsDisplayed()
            rule.onNodeWithTag("home_header_filter_music-chip").performClick().assertIsSelected()
            rule.onNodeWithTag("home_header_filter_all").performClick().assertIsSelected()
            rule.runOnIdle { assertEquals(intent, SongPlayer.playbackIntentVersion) }
        } finally {
            rule.runOnUiThread {
                FluidMotionPref.set(app, false)
                HomeLayoutPref.set(app, original)
                HomeHeaderPref.set(app, header)
                DataSaver.setOfflineMode(offline)
            }
        }
    }

    @Test fun apertureFillsTheViewportBehindEveryHeaderAndKeepsTheCaptionBelowIt() {
        val app = RuntimeEnvironment.getApplication()
        val original = HomeLayoutPref.current
        val originalHeader = HomeHeaderPref.current
        val offline = DataSaver.offline
        val album = HomeItem.Album("fixture", "Melodrama", "", "Lorde")
        val feed = Response.Success(HomeFeedModel(sections = listOf(HomeSection("Albums", listOf(album)))))
        try {
            DataSaver.setOfflineMode(true)
            HomeLayoutPref.set(app, HomeLayout.APERTURE)
            rule.setContent {
                val nav = rememberNavController()
                CompositionLocalProvider(LocalReduceMotion provides true) {
                    LayoutChecks.host {
                        ImmersiveHomeContent(nav, feed, "", null, emptyList(), {}, {},
                            editionLibrary = HomeEditionLibrary())
                    }
                }
            }
            fun bounds(tag: String) = rule.onNodeWithTag(tag, useUnmergedTree = true)
                .assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            for (style in HomeHeader.entries) {
                rule.runOnIdle { HomeHeaderPref.set(app, style) }
                val bar = bounds("home_aperture_header")
                val art = bounds("home_aperture_art")
                val pager = bounds("home_aperture")
                val title = rule.onNodeWithText(album.name, useUnmergedTree = true)
                    .assertIsDisplayed().fetchSemanticsNode().boundsInRoot
                assertEquals("$style full bleed", pager.top, art.top, 1f)
                assertTrue("$style header on art", art.top <= bar.top && art.bottom > bar.bottom)
                assertTrue("$style caption stays below the controls", title.top > bar.bottom)
                assertEquals("$style left", pager.left, art.left, 1f)
                assertEquals("$style right", pager.right, art.right, 1f)
            }
        } finally {
            rule.runOnUiThread {
                HomeHeaderPref.set(app, originalHeader)
                HomeLayoutPref.set(app, original)
                DataSaver.setOfflineMode(offline)
            }
        }
    }

    @Config(qualifiers = "w320dp-h700dp-xhdpi")
    @Test fun apertureGivesTheTitleTheFullRowWithDoubleSizeType() {
        val app = RuntimeEnvironment.getApplication()
        val original = HomeLayoutPref.current
        val offline = DataSaver.offline
        val album = HomeItem.Album("fixture", "Melodrama", "", "Lorde")
        val feed = Response.Success(HomeFeedModel(sections = listOf(HomeSection("Albums", listOf(album)))))
        try {
            DataSaver.setOfflineMode(true)
            HomeLayoutPref.set(app, HomeLayout.APERTURE)
            rule.setContent {
                val nav = rememberNavController()
                CompositionLocalProvider(LocalReduceMotion provides true,
                    LocalDensity provides Density(LocalDensity.current.density, 2f)) {
                    LayoutChecks.host {
                        ImmersiveHomeContent(nav, feed, "", null, emptyList(), {}, {},
                            editionLibrary = HomeEditionLibrary())
                    }
                }
            }
            val title = rule.onNodeWithText(album.name, useUnmergedTree = true).assertIsDisplayed()
            val play = rule.onNodeWithTag("home_edition_play_spotify:album:fixture")
                .assertIsDisplayed().assertHasClickAction()
            assertTrue(title.fetchSemanticsNode().boundsInRoot.bottom <= play.fetchSemanticsNode().boundsInRoot.top)
        } finally {
            rule.runOnUiThread {
                HomeLayoutPref.set(app, original)
                DataSaver.setOfflineMode(offline)
            }
        }
    }

    @Config(qualifiers = "w320dp-h620dp-xhdpi")
    @Test fun rewindDefersTheLastDayAndStillFindsAnExactListenByKey() {
        val app = RuntimeEnvironment.getApplication()
        val original = HomeLayoutPref.current
        val offline = DataSaver.offline
        val noon = java.time.LocalDate.of(2025, 5, 15).atTime(12, 0).atZone(java.time.ZoneId.systemDefault())
        val listens = List(9) { index ->
            val time = noon.minusDays((index / 3).toLong()).minusMinutes(index.toLong()).toInstant().toEpochMilli()
            ListenHistory.Listen(time, "spotify:track:" + index.toString().repeat(22), "Record $index",
                "Artist", "Album", "", 55_000, ListenHistory.Source.SPOTIFY)
        }
        val feed = Response.Success(HomeFeedModel(sections = listOf(
            HomeSection("Artists", listOf(HomeItem.Artist("Artist", "", "artist"))),
        )))
        val library = HomeEditionLibrary(listens = listens)
        try {
            DataSaver.setOfflineMode(true)
            HomeLayoutPref.set(app, HomeLayout.REWIND)
            rule.setContent {
                val nav = rememberNavController()
                CompositionLocalProvider(LocalReduceMotion provides true) {
                    LayoutChecks.host {
                        ImmersiveHomeContent(nav, feed, "", null, emptyList(), {}, {}, editionLibrary = library)
                    }
                }
            }
            val id = "8".repeat(22)
            val row = rule.onNodeWithTag("home_song_$id", useUnmergedTree = true)
            row.assertDoesNotExist()
            rule.onNodeWithTag("sonnet_home_scroll").performScrollToKey("home:edition:play:" + listens.last().atMs + ":" + id)
            row.assertIsDisplayed().assertHasClickAction()
        } finally {
            rule.runOnUiThread {
                HomeLayoutPref.set(app, original)
                DataSaver.setOfflineMode(offline)
            }
        }
    }

    @Test fun fiveChoicesRenderAndRemainInteractiveWithoutStartingPlayback() {
        val app = RuntimeEnvironment.getApplication()
        val original = HomeLayoutPref.current
        val offline = DataSaver.offline
        val intent = SongPlayer.playbackIntentVersion
        val queue = Graph.currentSongState.queue.value
        val albums = List(3) { HomeItem.Album("album-$it", "Record $it", "", "Artist") }
        val mixes = List(4) { HomeItem.Playlist("Playlist $it", "", "Curator", "playlist-$it") }
        val feed = Response.Success(HomeFeedModel(sections = listOf(
            HomeSection("", albums), HomeSection("Mixes", mixes), HomeSection("Records", albums),
        )))
        val session = FrontRowSession("spotify:track:fixture", "Song", "Artist", "", false)
        val facet = mutableStateOf("")
        val styles = mapOf(
            HomeLayout.APERTURE to "home_aperture",
            HomeLayout.RECORD_DESK to "home_record_desk",
            HomeLayout.REWIND to "home_rewind",
            HomeLayout.PRISM to "home_prism",
            HomeLayout.LISTENING_ROOM to "home_listening_room",
        )
        fun node(tag: String) = rule.onNodeWithTag(tag)
        try {
            DataSaver.setOfflineMode(true)
            HomeLayoutPref.set(app, HomeLayout.APERTURE)
            rule.setContent {
                val nav = rememberNavController()
                CompositionLocalProvider(LocalReduceMotion provides true) {
                    LayoutChecks.host {
                        ImmersiveHomeContent(nav, feed, facet.value, session, emptyList(), { facet.value = it }, {},
                            editionLibrary = HomeEditionLibrary(album = "Album", elapsedMs = 12600L, durationMs = 90000L))
                    }
                }
            }
            for ((layout, tag) in styles) {
                rule.runOnIdle { HomeLayoutPref.set(app, layout) }
                node(tag).assertIsDisplayed()
                when (layout) {
                    HomeLayout.APERTURE -> node("home_edition_play_spotify:album:album-0").assertHasClickAction()
                    HomeLayout.RECORD_DESK -> {
                        node("home_edit_shortcuts").performClick()
                        node("home_shortcut_0").performClick()
                        node("home_shortcut_1").performClick()
                        node("home_edit_shortcuts").performClick()
                        node("home_shortcut_0").assert(hasText("Record 1"))
                        node("home_shortcut_1").assert(hasText("Record 0"))
                    }
                    // A stale session must never play a different song.
                    HomeLayout.REWIND -> node("home_rewind_resume").performClick()
                    HomeLayout.PRISM -> node("home_edition_play_spotify:playlist:playlist-0").assertHasClickAction()
                    HomeLayout.LISTENING_ROOM -> node("home_album_menu").assertHasClickAction()
                    else -> error("Unexpected style")
                }
                rule.runOnIdle { facet.value = "podcasts-chip" }
                node(tag).assertDoesNotExist()
                rule.runOnIdle { facet.value = "" }
                node(tag).assertIsDisplayed()
                rule.runOnIdle {
                    assertEquals(layout, HomeLayoutPref.read(app))
                    assertEquals(intent, SongPlayer.playbackIntentVersion)
                    assertEquals(queue, Graph.currentSongState.queue.value)
                }
            }
        } finally {
            rule.runOnUiThread {
                HomeLayoutPref.set(app, original)
                DataSaver.setOfflineMode(offline)
            }
        }
    }
}
