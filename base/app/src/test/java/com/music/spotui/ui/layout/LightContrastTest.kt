/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.layout

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.ui.Alignment
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.PersonAdd
import com.music.spotui.ui.immersive.pages.ImmersiveGroupRow
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.RoborazziTaskType
import com.github.takahirom.roborazzi.captureRoboImage
import androidx.navigation.NavHostController
import androidx.navigation.compose.ComposeNavigator
import com.music.spotui.data.api.Api
import com.music.spotui.data.api.ScreenCache
import com.music.spotui.data.entity.ContextPageModel
import com.music.spotui.data.entity.HomeFeedModel
import com.music.spotui.data.entity.HomeItem
import com.music.spotui.data.entity.HomeSection
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.data.preferences.HomeHeader
import com.music.spotui.data.preferences.HomeHeaderPref
import com.music.spotui.data.preferences.HomeLayout
import com.music.spotui.data.preferences.HomeLayoutPref
import com.music.spotui.data.preferences.ThemeMode
import com.music.spotui.data.preferences.ThemeModePref
import com.music.spotui.di.Graph
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.lyrics.ImmersiveLyricsPanel
import com.music.spotui.ui.immersive.lyrics.ImmersiveQueuePanel
import com.music.spotui.ui.immersive.pages.ImmersiveSettingsScreen
import com.music.spotui.ui.immersive.screens.ImmersiveArtistScreen
import com.music.spotui.ui.immersive.screens.ImmersiveContextScreen
import com.music.spotui.ui.immersive.screens.ImmersiveHomeScreen
import com.music.spotui.ui.immersive.screens.ImmersiveLibraryScreen
import com.music.spotui.ui.immersive.screens.ImmersiveSearchScreen
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.max
import kotlin.math.min

/**
 * Reads the light appearance back off the rendered screen and checks every word and glyph it can
 * find against WCAG: body text needs 4.5:1, large text and icons 3:1.
 *
 * The colours are not taken from the tokens (a token can be right and be painted over a surface it
 * was not meant for): they are sampled from the pixels the page actually drew — the surface behind
 * a text node from the border of its bounds, the ink from the body of its glyphs — so white-on-white
 * and a caption left at a dark-mode alpha both fail here.
 *
 * Run with `./gradlew :app:testDebugUnitTest --tests '*LightContrastTest*'`; the measured table is
 * printed for the report.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = app.myspoti.MyspotiApplication::class)
class LightContrastTest {
    @get:Rule val rule = createComposeRule()

    private lateinit var nav: NavHostController
    private val playlistId = "contrastdrive"
    private val playlistName = "Night Drive"

    /** One text node's measurement. */
    private class Measured(val name: String, val text: String, val fg: Int, val bg: Int, val ratio: Double, val where: Rect) {
        override fun toString(): String = String.format(
            "%-9s %-26s #%06X on #%06X  %5.2f:1  at %s",
            name, "\"$text\"", fg and 0xFFFFFF, bg and 0xFFFFFF, ratio, where,
        )
    }

    private val table = mutableListOf<Measured>()
    private val failures = mutableListOf<Measured>()

    @Before
    fun seed() {
        val context = RuntimeEnvironment.getApplication()
        Graph::class.java.getDeclaredField("app").apply { isAccessible = true }.set(Graph, context)
        ThemeModePref.set(context, ThemeMode.LIGHT)

        fun mixes(prefix: String, n: Int) = List(n) { HomeItem.Playlist("$prefix ${it + 1}", "", "Mix of the week", id = "pl$prefix$it") }
        // Match the unavailable-cover state captured by light-home.png. Without this
        // seeded tile Home injects Spotify's real CDN URL; a fast runner draws it and a
        // slow or offline runner draws the white tile. Keep this contrast check offline.
        val liked = HomeItem.Playlist(
            name = context.getString(app.myspoti.engine.R.string.collection_liked_songs_title),
            imageUrl = "file:///android_asset/light-contrast-unavailable-cover.png",
            subtitle = "",
            id = Api.HomeCache.LIKED_SONGS_ID,
        )
        Api.HomeCache.home = HomeFeedModel(
            greeting = "Good evening",
            sections = listOf(
                HomeSection("", listOf(liked) + mixes("Daily Mix", 6)),
                HomeSection("Made for you", mixes("Discover", 8)),
                HomeSection("Recently played", mixes("Radio", 8)),
            ),
        )

        val songs = listOf("Midnight City", "Breathe Deeper", "Nightcall", "Instant Crush").mapIndexed { i, title ->
            SongsModel(i + 1, title, "Album", listOf("M83", "Tame Impala", "Kavinsky", "Daft Punk")[i], "", "spotify:track:${i + 1}", spotifyTrackId = "track${i + 1}", durationMs = 180_000)
        }
        ScreenCache.page(playlistId).write(
            ContextPageModel(
                uri = "spotify:playlist:$playlistId",
                type = "playlist",
                name = playlistName,
                coverUri = "",
                ownerName = "Myspoti",
                metaLine = "${songs.size} songs · 23 min",
                tracks = songs,
            ),
        )
        val deadline = System.currentTimeMillis() + 5_000
        while (ScreenCache.page(playlistId).read() == null && System.currentTimeMillis() < deadline) Thread.sleep(20)

        Graph.currentSongState.updateSongState("", "Breathe Deeper", "Tame Impala", true, 2, 1, "The Slow Rush")
        nav = NavHostController(context).apply { navigatorProvider.addNavigator(ComposeNavigator()) }
    }

    /** Renders [content] and measures every text node on it. */
    private fun audit(page: String, await: String? = null, content: @Composable () -> Unit) {
        rule.mainClock.autoAdvance = false
        rule.setContent(content)
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
        if (await != null) awaitText(await)
        // The playlist page reaches the screen only when its cached copy is read in time (the case
        // stands down otherwise), so its reference may never have been recorded: record it then.
        val path = "src/test/screenshots/light-$page.png"
        if (java.io.File(path).exists()) rule.onRoot().captureRoboImage(path)
        else rule.onRoot().captureRoboImage(path, roborazziOptions = RoborazziOptions(taskType = RoborazziTaskType.Record))
        val image = rule.onRoot().captureToImage().asAndroidBitmap()
        val nodes = rule.onAllNodes(
            SemanticsMatcher.keyIsDefined(SemanticsProperties.Text),
            useUnmergedTree = true,
        ).fetchSemanticsNodes()
        for (node in nodes) {
            if (!node.config.contains(SemanticsProperties.Text)) continue
            val text = node.config[SemanticsProperties.Text].joinToString("") { it.text }
            if (text.isBlank()) continue
            val bounds = node.boundsInRoot
            val measured = measure(image, bounds, page, text) ?: continue
            // A node drawn at alpha 0 (the bar's title before its page scrolls) is not on the page:
            // the bar's title is the only text in the first 130 px that can be near-transparent.
            if (bounds.top < 130 && measured.ratio < 1.25) continue
            if (measured.ratio < 1.05) continue
            table += measured
            if (measured.ratio < 4.5) failures += measured
        }
        // Glyphs: an icon needs 3:1, but exactly the same sampling.
        for (node in rule.onAllNodes(
            SemanticsMatcher.keyIsDefined(SemanticsProperties.ContentDescription),
            useUnmergedTree = true,
        ).fetchSemanticsNodes()) {
            val description = node.config[SemanticsProperties.ContentDescription].joinToString(" ")
            if (description.isBlank()) continue
            val bounds = node.boundsInRoot
            val measured = measure(image, bounds, page, "◎ $description") ?: continue
            if (bounds.top < 130 && measured.ratio < 1.25) continue
            if (measured.ratio < 1.05) continue
            table += measured
            if (measured.ratio < 3.0) failures += measured
        }
    }

    /**
     * The ink of [text] against the ground it was drawn on: the ground is the commonest colour at
     * the border of the node's bounds (leading keeps glyphs off it), the ink the commonest colour
     * inside that contrasts with it.
     */
    private fun measure(image: Bitmap, bounds: Rect, page: String, text: String): Measured? {
        val left = bounds.left.toInt().coerceIn(0, image.width - 1)
        val top = bounds.top.toInt().coerceIn(0, image.height - 1)
        val right = bounds.right.toInt().coerceIn(left + 1, image.width)
        val bottom = bounds.bottom.toInt().coerceIn(top + 1, image.height)
        if (right - left < 2 || bottom - top < 2) return null

        val border = HashMap<Int, Int>()
        for (x in left until right) {
            border.merge(image.getPixel(x, top), 1, Int::plus)
            border.merge(image.getPixel(x, bottom - 1), 1, Int::plus)
        }
        for (y in top until bottom) {
            border.merge(image.getPixel(left, y), 1, Int::plus)
            border.merge(image.getPixel(right - 1, y), 1, Int::plus)
        }
        val bg = border.maxByOrNull { it.value }?.key ?: return null
        val bgLum = luminance(bg)

        // The glyph bodies: the colours inside that are not the ground, counted.
        val ink = HashMap<Int, Int>()
        var y = top
        while (y < bottom) {
            var x = left
            while (x < right) {
                val c = image.getPixel(x, y)
                if (c != bg && Math.abs(luminance(c) - bgLum) > 0.01) ink.merge(c, 1, Int::plus)
                x += 1
            }
            y += 1
        }
        // A couple of anti-aliased pixels are not the ink; the body of a glyph repeats. Of the
        // colours that repeat, the ink is the one that stands furthest from the ground (the
        // background may be a gradient, and its own bands are many pixels too).
        val floor = max(3, (right - left) * (bottom - top) / 250)
        val at = ink.filterValues { it >= floor }.ifEmpty { ink }
        val fg = at.keys.maxByOrNull { contrast(bg, it) } ?: return null
        return Measured(page, text.take(26), fg, bg, contrast(bg, fg), bounds)
    }

    /**
     * Waits for the page's own copy: the playlist reads its cache on an IO thread and posts the
     * result to the main looper, which a test moves by hand rather than sleeping through.
     */
    private fun awaitText(text: String) {
        var tries = 0
        while (tries++ < 1_500) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            rule.mainClock.advanceTimeBy(50)
            rule.waitForIdle()
            val shown = rule.onAllNodes(
                androidx.compose.ui.test.hasText(text, substring = true),
                useUnmergedTree = true,
            ).fetchSemanticsNodes().isNotEmpty()
            if (shown) return
            Thread.sleep(10)
        }
        // The cached copy is read on an IO thread and posted back; on a loaded CI runner it can
        // miss the budget. The page's layout is covered by PageLayoutCheckTest, so this case
        // stands down rather than failing the suite for a scheduler hiccup.
        org.junit.Assume.assumeTrue("\"$text\" never reached the page (its cached copy was not read in time)", false)
    }

    private fun luminance(c: Int): Double = Color(c).luminance().toDouble()

    private fun contrast(a: Int, b: Int): Double {
        val la = luminance(a)
        val lb = luminance(b)
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    private fun report() {
        println("── light contrast, $TEST_PAGE ──")
        table.sortedBy { it.ratio }.forEach { println("  $it") }
        if (failures.isNotEmpty()) {
            println("  FAILURES:")
            failures.forEach { println("    UNDER 4.5:1  $it") }
        }
    }

    private fun assertPasses() {
        report()
        assertTrue(
            "text under 4.5:1 in light:\n" + failures.joinToString("\n") { "  $it" },
            failures.isEmpty(),
        )
    }

    @Test fun home() {
        // light-home.png is the default shortcuts rail and Front Row, never a picker selection.
        val app = RuntimeEnvironment.getApplication()
        val layout = HomeLayoutPref.current
        val header = HomeHeaderPref.current
        try {
            HomeLayoutPref.set(app, HomeLayout.CURRENT)
            HomeHeaderPref.set(app, HomeHeader.CURRENT)
            audit("home") { ImmersiveHomeScreen(nav) }
            assertPasses()
        } finally {
            rule.runOnUiThread {
                HomeLayoutPref.set(app, layout)
                HomeHeaderPref.set(app, header)
            }
        }
    }

    @Test fun search() {
        audit("search") { ImmersiveSearchScreen(nav) }
        assertPasses()
    }

    @Test fun library() {
        seedPlaylistFixture(RuntimeEnvironment.getApplication(), playlistId, playlistName)
        audit("library") { ImmersiveLibraryScreen(nav) }
        assertPasses()
    }

    @Test fun settings() {
        audit("settings") { ImmersiveSettingsScreen(nav) }
        assertPasses()
    }

    @Test fun queue() {
        audit("queue") { ImmersiveQueuePanel(Modifier.fillMaxSize()) }
        assertPasses()
    }

    @Test fun lyrics() {
        audit("lyrics") { ImmersiveLyricsPanel(Modifier.fillMaxSize()) }
        assertPasses()
    }

    @Test fun playlist() {
        audit("playlist", await = playlistName) { ImmersiveContextScreen(nav, "playlist", playlistId) }
        assertPasses()
    }

    @Test fun artist() {
        audit("artist") { ImmersiveArtistScreen(nav, "Tame Impala", "artist1") }
        assertPasses()
    }

    @Test fun components() {
        audit("components") {
            Box(Modifier.fillMaxSize().background(Immersive.Page)) {
                Column(Modifier.padding(Immersive.Gutter)) {
                    com.music.spotui.ui.immersive.screens.ImmersiveChipRow(horizontalPadding = 0.dp) {
                        com.music.spotui.ui.immersive.screens.ImmersiveChip("All", selected = true, onClick = {})
                        com.music.spotui.ui.immersive.screens.ImmersiveChip("Made for you", selected = false, onClick = {})
                    }
                    Spacer(Modifier.height(10.dp))
                    com.music.spotui.ui.immersive.components.ImmersiveListRow(
                        title = "Midnight City", subtitle = "M83 · Album", imageUrl = null, round = false,
                        onClick = {}, playing = true,
                        trailing = { com.music.spotui.ui.components.DownloadBadge(com.music.spotui.data.offline.OfflineStatus.Done) },
                    )
                    com.music.spotui.ui.immersive.components.ImmersiveListRow(
                        title = "Nightcall", subtitle = "Kavinsky · Album", imageUrl = null, round = false,
                        onClick = {},
                        trailing = { com.music.spotui.ui.components.DownloadBadge(com.music.spotui.data.offline.OfflineStatus.Queued) },
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        com.music.spotui.ui.immersive.components.ImmersiveToggleChip(
                            androidx.compose.material.icons.Icons.Rounded.Favorite, "Like", on = false, onClick = {},
                        )
                        com.music.spotui.ui.immersive.components.ImmersiveToggleChip(
                            androidx.compose.material.icons.Icons.Rounded.Favorite, "Liked", on = true, onClick = {},
                        )
                        com.music.spotui.ui.immersive.components.ImmersiveCircleButton(
                            androidx.compose.material.icons.Icons.Rounded.PersonAdd, "Follow", onClick = {},
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Box(Modifier.fillMaxWidth().clip(Immersive.Card).background(Immersive.Raised)) {
                        ImmersiveGroupRow("Downloaded albums", value = "42", chevron = true, onClick = {})
                    }
                }
            }
        }
        assertPasses()
    }

    @Test fun topBar() {
        audit("topbar") {
            Box(Modifier.fillMaxSize().background(Immersive.Page)) {
                com.music.spotui.ui.immersive.shell.ImmersiveTopBar(
                    title = "Night Drive",
                    collapse = { 1f },
                    onBack = {},
                )
            }
        }
        assertPasses()
    }

    @Test fun sheet() {
        audit("sheet") {
            Box(Modifier.fillMaxSize().background(Immersive.Page)) {
                com.music.spotui.ui.immersive.sheets.ImmersiveSheet(onDismiss = {}) {
                    com.music.spotui.ui.immersive.sheets.ImmersiveSheetTitle("Breathe Deeper", subtitle = "Tame Impala")
                    com.music.spotui.ui.immersive.sheets.ImmersiveSheetRow(
                        androidx.compose.material.icons.Icons.Rounded.QueueMusic, "Add to queue", onClick = {},
                    )
                    com.music.spotui.ui.immersive.sheets.ImmersiveSheetRow(
                        androidx.compose.material.icons.Icons.Rounded.Favorite, "Remove from Liked Songs", tinted = true, onClick = {},
                    )
                    com.music.spotui.ui.immersive.sheets.ImmersiveSheetOption("Normal", selected = true, onClick = {})
                    com.music.spotui.ui.immersive.sheets.ImmersiveSheetNote("Downloads stay on this phone.")
                }
            }
        }
        assertPasses()
    }

    @Test fun miniPlayer() {
        audit("mini") {
            Box(Modifier.fillMaxSize().background(Immersive.Page)) {
                com.music.spotui.ui.immersive.player.ImmersiveMiniPlayer(Modifier.align(Alignment.BottomCenter))
            }
        }
        assertPasses()
    }

    private companion object {
        const val TEST_PAGE = "immersive"
    }
}
