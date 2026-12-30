/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.layout

import android.graphics.Bitmap
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.Density
import app.myspoti.engine.R
import com.music.spotui.data.entity.HomeItem
import com.music.spotui.data.entity.HomeSection
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.ui.immersive.screens.StudioHomeLayout
import com.music.spotui.ui.immersive.screens.StudioHomeMenu
import com.music.spotui.ui.immersive.screens.StudioHomeStatus
import com.music.spotui.ui.immersive.screens.studioHomeFeed
import com.music.spotui.ui.immersive.screens.studioSongRows
import com.music.spotui.ui.look.LocalReduceMotion
import com.music.spotui.ui.navigation.Routes
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private fun sampleAlbum(i: Int, title: String = "Record $i") =
    HomeItem.Album(id = "record-$i", name = title, imageUrl = "", subtitle = "Artist $i")
private fun sampleSong(i: Int, title: String = "Sample song $i") =
    SongsModel(i, title, "Record $i", "Artist $i", "", "play:$i", "track-$i")

class StudioHomeFeedTest {
    @Test fun promotesRealCoversAndKeepsFullTailAndNonAlbums() {
        val hero = HomeItem.Playlist("From your mixes", "test-art", "", "mix123")
        val albums = List(31) { sampleAlbum(it) }
        val later = albums.first().copy(name = "Same id with a revised title")
        val artist = HomeItem.Artist("Artist mix", "", "artist123")
        val plan = studioHomeFeed(listOf(HomeSection("Picks", listOf(hero, later, artist)),
            HomeSection("Albums", albums)), music = true)
        assertEquals(hero, plan.feature)
        assertEquals(16, plan.albums.size)
        assertEquals(later, plan.albums.first())
        assertEquals(albums.drop(16), plan.other.last().items)
        assertEquals(listOf(artist), plan.other.first().items)
    }

    @Test fun nonMusicIsNeverGivenAlbumOrSongPromotions() {
        val shows = listOf(HomeSection("Shows", listOf(HomeItem.Show("s", "Show", "cover", "Creator", false))))
        val plan = studioHomeFeed(shows, music = false)
        assertNull(plan.feature)
        assertTrue(plan.albums.isEmpty())
        assertEquals(shows, plan.other)
    }

    @Test fun missingIdentityIsNotGivenHeroOrInventedArt() {
        val unknown = sampleAlbum(0).copy(id = "", imageUrl = "placeholder")
        val plan = studioHomeFeed(listOf(HomeSection("Spotify", listOf(unknown))), music = true)
        assertNull(plan.feature)
        assertTrue(plan.albums.isEmpty())
        assertEquals(listOf(unknown), plan.other.single().items)
    }

    @Test fun tracksAreRealDistinctAndVisible() {
        val played = List(20) { sampleSong(it) }
        val episode = sampleSong(20).copy(url = "episode:20")
        val anonymous = sampleSong(21).copy(spotifyTrackId = "")
        val result = studioSongRows(listOf(episode, anonymous) + played.take(5),
            played.drop(4)) { it.id != 2 }
        assertEquals(listOf(0, 1, 3, 4, 5, 6, 7, 8), result.map { it.id })
        assertFalse(result.any { it.isEpisode })
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w390dp-h844dp-xhdpi", application = app.myspoti.MyspotiApplication::class)
class StudioHomeLayoutTest {
    @get:Rule val rule = createComposeRule()

    @Test fun homeRenderAndActionsAccessible() {
        val fixture = File("src/test/resources/preview/cassini-pia17172.jpg")
        val art = if (fixture.isFile) android.net.Uri.fromFile(fixture.canonicalFile).toString() else ""
        val album = sampleAlbum(1).copy(imageUrl = art)
        val albums = listOf(album, sampleAlbum(2), sampleAlbum(3))
        val hero = HomeItem.Playlist("A real fixture destination", art, "", "fixture-playlist")
        val songs = List(8) { sampleSong(it).copy(coverUri = art) }
        val calls = mutableListOf<String>()
        rule.setContent {
            CompositionLocalProvider(LocalReduceMotion provides true) {
                LayoutChecks.host {
                    StudioHomeLayout(
                        feed = studioHomeFeed(listOf(HomeSection("Albums", albums), HomeSection("Mixes", listOf(hero))), true),
                        songs = songs, state = rememberLazyListState(),
                        title = stringResource(R.string.recents_content_filter_music),
                        status = StudioHomeStatus.Ready, onMenu = { calls += "navigation" },
                        onSearch = { calls += "search" }, onOpenAlbumList = { calls += "browse" },
                        onOpen = { calls += it.name }, onSong = { calls += it.title },
                        onSongMenu = { calls += "options:${it.title}" },
                    )
                }
            }
        }
        rule.onNodeWithTag("studio-home-scroll").assertIsDisplayed()
        if (art.isNotBlank()) rule.onNodeWithTag("studio-home-hero").assertHasClickAction()
        capture("studio-home-390")
        rule.onNodeWithTag("studio-home-navigation").assertHasClickAction().performClick()
        rule.onNodeWithTag("studio-home-search").assertHasClickAction().performClick()
        rule.onNodeWithContentDescription("See all: Albums").assertHasClickAction().performClick()
        rule.onNodeWithText("Record 1").assertHasClickAction().performClick()
        rule.onNodeWithTag("studio-home-scroll").performScrollToKey("studio-track:track-7")
        rule.onNodeWithText("Sample song 7").assertHasClickAction().performClick()
        rule.onNodeWithContentDescription("More options for Sample song 7").assertHasClickAction().performClick()
        rule.runOnIdle { assertEquals(listOf("navigation", "search", "browse", "Record 1", "Sample song 7",
            "options:Sample song 7"), calls) }
    }

    @Test
    @Config(qualifiers = "en-rUS-w320dp-h630dp-xhdpi")
    fun largeTextKeepsTamilSongRowsAndOfflineActionReachable() {
        val album = sampleAlbum(0, "வாரணம் ஆயிரம்")
        val songs = listOf(sampleSong(0, "முந்தினம் பார்த்தேனே என் நெஞ்சம்"))
        var downloads = false
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 2f),
                LocalReduceMotion provides true) {
                LayoutChecks.host {
                    StudioHomeLayout(studioHomeFeed(listOf(HomeSection("Albums", listOf(album))), true),
                        songs, rememberLazyListState(), "Music", StudioHomeStatus.Offline,
                        onDownloads = { downloads = true })
                }
            }
        }
        rule.onNodeWithTag("studio-home-search").assertHasClickAction().assertIsDisplayed()
        rule.onNodeWithText("Downloads").assertHasClickAction().performClick()
        rule.onNodeWithTag("studio-home-scroll").performScrollToKey("studio-track:track-0")
        rule.onNodeWithText(songs.single().title).assertIsDisplayed().assertHasClickAction()
        rule.runOnIdle { assertTrue(downloads) }
        capture("studio-home-320-large-type")
    }

    @Test fun navigationDoesNotDependOnTabsOrSwipe() {
        val visited = mutableListOf<String>()
        rule.setContent {
            CompositionLocalProvider(LocalReduceMotion provides true) {
                LayoutChecks.host {
                    StudioHomeMenu("", { visited += "facet:$it" }, {},
                        { visited += it.route }, { visited += it }, { visited += "profile" })
                }
            }
        }
        rule.onNodeWithText("Search").assertHasClickAction().performClick()
        rule.onNodeWithText("Your Library").assertHasClickAction().performClick()
        rule.onNodeWithText("Settings").assertHasClickAction().performClick()
        rule.onNodeWithTag("studio-navigation-sheet").performScrollToNode(hasText("Music"))
        rule.onNodeWithText("Music").assertHasClickAction().performClick()
        rule.runOnIdle { assertEquals(listOf(Routes.Search.route, Routes.Library.route, Routes.Settings.route, "facet:music-chip"),
            visited) }
    }

    private fun capture(name: String) {
        if (System.getenv("SPOTLESS_STUDIO_CAPTURE") != "true") return
        val dir = File("build/reports/spotless-studio-visuals").apply { mkdirs() }
        val screenshot = rule.onRoot().captureToImage().asAndroidBitmap()
        File(dir, "$name.png").outputStream().use { check(screenshot.compress(Bitmap.CompressFormat.PNG, 100, it)) }
    }
}
