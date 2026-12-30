/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.layout

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.navigation.NavHostController
import androidx.navigation.compose.ComposeNavigator
import app.myspoti.engine.R
import com.music.spotui.data.api.Api
import com.music.spotui.data.entity.HomeFeedModel
import com.music.spotui.data.entity.HomeItem
import com.music.spotui.data.entity.HomeSection
import com.music.spotui.ui.immersive.lyrics.ImmersiveLyricsPanel
import com.music.spotui.ui.immersive.lyrics.ImmersiveQueuePanel
import com.music.spotui.ui.immersive.pages.ImmersiveSettingsScreen
import com.music.spotui.ui.immersive.screens.ImmersiveHomeScreen
import com.music.spotui.ui.immersive.screens.ImmersiveLibraryScreen
import com.music.spotui.ui.immersive.screens.ImmersiveSearchScreen
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The Immersive look's pages, rendered off-device at a phone's size and read back as a layout tree,
 * so a page that loses its header, crushes a row to nothing or pushes its content off the window
 * fails here instead of on a phone.
 *
 * The data is made up and comes from the app's own caches — Home's last feed, the library kept in
 * preferences — so no request goes out: the screens draw what they were handed and fall back to
 * their skeletons for the rest. The two pages that are built from a fetched page (an album or
 * playlist, an artist) are in PageLayoutCheckTest.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = app.myspoti.MyspotiApplication::class)
class ScreenLayoutCheckTest {
    @get:Rule val rule = createComposeRule()

    private lateinit var nav: NavHostController

    // Not the id PageLayoutCheckTest opens: the library prefetches the lists it shows, and a
    // look-up already in flight is joined instead of the page's own copy being read.
    private val playlistId = "libdrive"
    private val playlistName = "Night Drive"

    @Before fun seed() {
        val context = RuntimeEnvironment.getApplication()

        fun mixes(prefix: String, n: Int) = List(n) { HomeItem.Playlist("$prefix ${it + 1}", "", "Mix of the week", id = "pl$prefix$it") }
        Api.HomeCache.home = HomeFeedModel(
            greeting = "Good evening",
            sections = listOf(
                HomeSection("", mixes("Daily Mix", 6)),
                HomeSection("Made for you", mixes("Discover", 8)),
                HomeSection("Recently played", mixes("Radio", 8)),
            ),
        )

        nav = NavHostController(context).apply { navigatorProvider.addNavigator(ComposeNavigator()) }
    }

    /** Composes [content] at the test's window and reads the tree back. Time moves by hand. */
    private fun render(name: String, content: @Composable () -> Unit) {
        rule.mainClock.autoAdvance = false
        rule.setContent { LayoutChecks.host(content) }
        rule.mainClock.advanceTimeBy(1_000)
        LayoutChecks.check(rule, name)
    }

    // ── Home ────────────────────────────────────────────────────────────────

    @Test fun home() {
        render("home/411x891") { ImmersiveHomeScreen(nav) }
        LayoutChecks.assertShowsText(rule, RuntimeEnvironment.getApplication().getString(R.string.app_name))
        LayoutChecks.assertShowsText(rule, "Your shortcuts")
        LayoutChecks.assertShowsText(rule, "Daily Mix 1")
        LayoutChecks.assertShowsText(rule, "Front Row")
    }

    @Config(qualifiers = "w320dp-h700dp-xhdpi")
    @Test fun homeNarrow() {
        render("home/320x700") { ImmersiveHomeScreen(nav) }
        LayoutChecks.assertShowsText(rule, RuntimeEnvironment.getApplication().getString(R.string.app_name))
    }

    // ── Search ──────────────────────────────────────────────────────────────

    @Test fun search() {
        render("search/411x891") { ImmersiveSearchScreen(nav) }
        LayoutChecks.assertShowsText(rule, RuntimeEnvironment.getApplication().getString(R.string.navigationbar_musicappitems_search_title))
        LayoutChecks.assertShowsText(rule, RuntimeEnvironment.getApplication().getString(R.string.browse_all))
    }

    @Config(qualifiers = "w320dp-h700dp-xhdpi")
    @Test fun searchNarrow() {
        render("search/320x700") { ImmersiveSearchScreen(nav) }
        LayoutChecks.assertShowsText(rule, RuntimeEnvironment.getApplication().getString(R.string.browse_all))
    }

    // ── Library ─────────────────────────────────────────────────────────────

    @Test fun library() {
        seedPlaylistFixture(RuntimeEnvironment.getApplication(), playlistId, playlistName)
        render("library/411x891") { ImmersiveLibraryScreen(nav) }
        LayoutChecks.assertShowsText(rule, RuntimeEnvironment.getApplication().getString(R.string.navigationbar_musicappitems_yourlibrary_title))
        LayoutChecks.assertShowsText(rule, playlistName)
    }

    @Config(qualifiers = "w320dp-h700dp-xhdpi")
    @Test fun libraryNarrow() {
        seedPlaylistFixture(RuntimeEnvironment.getApplication(), playlistId, playlistName)
        render("library/320x700") { ImmersiveLibraryScreen(nav) }
        LayoutChecks.assertShowsText(rule, playlistName)
    }

    // ── Settings ────────────────────────────────────────────────────────────

    @Test fun settings() {
        render("settings/411x891") { ImmersiveSettingsScreen(nav) }
        LayoutChecks.assertShowsText(rule, RuntimeEnvironment.getApplication().getString(R.string.settings_title))
        LayoutChecks.assertShowsText(rule, RuntimeEnvironment.getApplication().getString(R.string.settings_section_playback))
        LayoutChecks.assertShowsText(rule, RuntimeEnvironment.getApplication().getString(R.string.settings_section_display))
    }

    @Config(qualifiers = "w320dp-h700dp-xhdpi")
    @Test fun settingsNarrow() {
        render("settings/320x700") { ImmersiveSettingsScreen(nav) }
        LayoutChecks.assertShowsText(rule, RuntimeEnvironment.getApplication().getString(R.string.settings_section_playback))
    }

    // ── The queue and the lyrics panels ─────────────────────────────────────

    @Test fun queuePanel() {
        render("queue/411x891") { ImmersiveQueuePanel(Modifier.fillMaxSize()) }
        LayoutChecks.assertShowsControl(rule, RuntimeEnvironment.getApplication().getString(R.string.immersive_queue_shuffle))
    }

    @Config(qualifiers = "w320dp-h700dp-xhdpi")
    @Test fun queuePanelNarrow() {
        render("queue/320x700") { ImmersiveQueuePanel(Modifier.fillMaxSize()) }
        LayoutChecks.assertShowsControl(rule, RuntimeEnvironment.getApplication().getString(R.string.immersive_queue_shuffle))
    }

    // The panel reads its lines from the extensions, which this test does not run: what is checked
    // is that the panel it draws meanwhile (its skeleton, or "no lyrics") has a sane layout.
    @Test fun lyricsPanel() {
        render("lyrics/411x891") { ImmersiveLyricsPanel(Modifier.fillMaxSize()) }
        LayoutChecks.assertSomethingDrawn(rule, "lyrics")
    }

    @Config(qualifiers = "w320dp-h700dp-xhdpi")
    @Test fun lyricsPanelNarrow() {
        render("lyrics/320x700") { ImmersiveLyricsPanel(Modifier.fillMaxSize()) }
        LayoutChecks.assertSomethingDrawn(rule, "lyrics")
    }
}
