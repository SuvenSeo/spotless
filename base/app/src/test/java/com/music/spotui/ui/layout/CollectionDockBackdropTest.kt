/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.layout

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import app.myspoti.engine.R
import app.myspoti.power.EnergySettings
import com.music.spotui.data.DataSaver
import com.music.spotui.data.api.Response
import com.music.spotui.data.entity.ContextPageModel
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.data.preferences.AdaptiveLiquidGlassPref
import com.music.spotui.data.preferences.Look
import com.music.spotui.data.preferences.LookPref
import com.music.spotui.data.preferences.Spotless13LookPref
import com.music.spotui.data.preferences.StudioLayoutPref
import com.music.spotui.data.preferences.ThemeMode
import com.music.spotui.data.preferences.ThemeModePref
import com.music.spotui.data.preferences.Transparency
import com.music.spotui.data.preferences.TransparencyPref
import com.music.spotui.di.Graph
import com.music.spotui.di.SongPlayer
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.player.ImmersiveMiniPlayer
import com.music.spotui.ui.immersive.screens.ImmersiveContextPage
import com.music.spotui.ui.immersive.screens.cachedEditorialArtwork
import com.music.spotui.ui.immersive.shell.ImmersiveBottomChrome
import com.music.spotui.ui.immersive.shell.LocalImmersiveBackdrop
import com.music.spotui.ui.immersive.shell.LocalImmersiveFrostPage
import com.music.spotui.ui.immersive.shell.backdrop.backdrops.LayerBackdrop
import com.music.spotui.ui.immersive.shell.rememberImmersiveBackdrop
import com.music.spotui.ui.immersive.shell.rememberLiquidGlassActive
import com.music.spotui.ui.look.LocalReduceMotion
import com.music.spotui.ui.screens.ContextViewModel
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Renders the real collection, native player and folded tab through the shared page recording. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xhdpi", application = app.myspoti.MyspotiApplication::class)
class CollectionDockBackdropTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val app get() = rule.activity.applicationContext
    private val reduce = mutableStateOf(false)
    private val detail = mutableStateOf<ContextPageModel?>(null)
    private lateinit var glass: LayerBackdrop
    private lateinit var frost: LayerBackdrop
    private val mini get() = rule.onNodeWithTag("spotless_mini_player")
    private val pill get() = rule.onNodeWithContentDescription(app.getString(R.string.immersive_expand_tab_bar))
    private val playing get() = SongPlayer.nowPlaying as MutableState<SongPlayer.NowPlaying>

    @After fun reset() = rule.runOnUiThread {
        Graph.currentSongState.updateSongState("", "", "", false, 0, 0, "")
        playing.value = SongPlayer.NowPlaying()
        EnergySettings.setBlackBackground(false)
        ThemeModePref.set(app, ThemeMode.DARK)
        TransparencyPref.set(app, Transparency.GLASS)
        AdaptiveLiquidGlassPref.set(app, true)
        DataSaver.setOfflineMode(false)
    }

    @Test fun amberAlbumTintStaysVisibleAfterRowsScrollAboveTheDock() {
        mount("album", false)
        scrollToPadding("amber")
        val live = read("amber-end")
        // Both surfaces keep the warm hue. Previously the opaque page ground was outside the recording.
        assertTrue(live.toString(), red(live.mini) - blue(live.mini) >= 25)
        assertTrue(live.toString(), red(live.home) - blue(live.home) >= 25)
        live.assertContrast(light = false)

        // Turning the enhanced finish off should still sample the same real page through the old lens.
        rule.runOnIdle { AdaptiveLiquidGlassPref.set(app, false) }
        val original = read("amber-original-lens")
        assertTrue(original.toString(), red(original.mini) - blue(original.mini) >= 25)
        assertTrue(original.toString(), red(original.home) - blue(original.home) >= 25)
        original.assertContrast(light = false)
    }

    @Test fun lightPlaylistUsesItsBlueGroundAndMaterialFallbacksTakePriority() {
        mount("playlist", true)
        scrollToPadding("blue")
        val live = read("blue-end")
        live.assertContrast(light = true)
        live.reportHomeContrast()

        // Both controls follow palette changes without moving or remounting the collection.
        val shades = listOf("teal" to 0xff078e86.toInt(), "amber" to 0xffcb7919.toInt(), "violet" to 0xff4b0ee6.toInt())
        val samples = shades.map { (shade, color) ->
            val uri = cover("light-$shade", true, color)
            rule.runOnIdle { detail.value = detail.value!!.copy(coverUri = uri) }
            rule.waitUntil(8_000) { cachedEditorialArtwork(uri, true) != null }
            var sampled = read("light-$shade")
            // The cover's colour is read off the main thread, and Compose's idle does not wait for it:
            // give the page a few turns to take the new colour before judging it.
            var turns = 0
            while (sampled.page == live.page && turns++ < 40) {
                Thread.sleep(100)
                rule.waitForIdle()
                sampled = read("light-$shade")
            }
            sampled.assertContrast(light = true)
            sampled.reportHomeContrast()
            assertTrue("same dock bounds after palette change", sampled.miniBounds == live.miniBounds && sampled.homeBounds == live.homeBounds)
            assertTrue("$shade changed the visible page: $sampled after $live", sampled.page != live.page)
            sampled
        }

        rule.runOnIdle { TransparencyPref.set(app, Transparency.FROSTED) }
        val frosted = read("blue-frosted")
        assertTrue(frosted.toString(), frosted.mini != live.mini && frosted.home != live.home)
        assertTrue("the original neutral Frosted finish: $frosted", abs(blue(frosted.mini) - red(frosted.mini)) <= 3)
        frosted.assertContrast(light = true)
        assertSources(hasGlass = false, hasFrost = true)

        rule.runOnIdle { TransparencyPref.set(app, Transparency.SOLID) }
        val solid = read("blue-solid")
        assertTrue("Solid remains opaque white: $solid", red(solid.mini) >= 253 && blue(solid.mini) >= 253)
        assertSources(hasGlass = false, hasFrost = false)
        solid.assertContrast(light = true)

        rule.runOnIdle {
            TransparencyPref.set(app, Transparency.GLASS)
            reduce.value = true
        }
        val reduced = read("blue-reduced")
        // Still glass is not motion: "Remove animations" keeps the material.
        assertSources(hasGlass = true, hasFrost = false)
        reduced.assertContrast(light = true)

        assertTrue(live.toString(), blue(live.mini) - red(live.mini) >= 12)
        assertTrue(live.toString(), blue(live.home) - red(live.home) >= 12)
        assertTrue("each palette changes both plates without remounting", samples.all { it.mini != live.mini && it.home != live.home })
    }

    private fun assertSources(hasGlass: Boolean, hasFrost: Boolean) = rule.runOnIdle {
        assertTrue("only the selected path records page pixels", (glass.recordedSize().width > 0) == hasGlass)
        assertTrue("Frosted uses the frost recording", (frost.recordedSize().width > 0) == hasFrost)
    }

    private fun mount(type: String, light: Boolean) {
        val cover = cover(type, light)
        val name = if (light) "Cobalt Room" else "Amber Score"
        val tracks = (1..24).map { i ->
            SongsModel(i, "Track $i · $name", name, "Instrumental collection", cover,
                "spotify:track:fixture$i", durationMs = 170_000 + i * 4_000)
        }
        val model = ContextPageModel("spotify:$type:spotless-test", type, name, cover,
            ownerName = "Instrumental collection", metaLine = "24 songs", tracks = tracks)
        rule.runOnUiThread {
            detail.value = model
            LookPref.set(app, Look.IMMERSIVE)
            StudioLayoutPref.set(app, false)
            Spotless13LookPref.set(app, false)
            EnergySettings.setBlackBackground(!light)
            ThemeModePref.set(app, if (light) ThemeMode.LIGHT else ThemeMode.DARK)
            TransparencyPref.set(app, Transparency.GLASS)
            AdaptiveLiquidGlassPref.set(app, true)
            DataSaver.setOfflineMode(true)
            playing.value = SongPlayer.NowPlaying(uri = "spotify:track:fixture-mini")
            Graph.currentSongState.updateSongState(cover, "Radioactive", "Imagine Dragons", false, 1, 0, "Night Visions")
        }
        rule.setContent {
            val nav = rememberNavController()
            CompositionLocalProvider(LocalReduceMotion provides reduce.value) {
                LayoutChecks.host {
                    val live = rememberImmersiveBackdrop()
                    val frosted = rememberImmersiveBackdrop()
                    val liveOn = rememberLiquidGlassActive()
                    SideEffect { glass = live; frost = frosted }
                    CompositionLocalProvider(
                        LocalImmersiveBackdrop provides live.takeIf { liveOn },
                        LocalImmersiveFrostPage provides frosted.takeIf { !liveOn && TransparencyPref.current != Transparency.SOLID },
                    ) {
                        Box(Modifier.fillMaxSize()) {
                            NavHost(nav, startDestination = type, modifier = Modifier.fillMaxSize()) {
                                composable(type) {
                                    val vm: ContextViewModel = viewModel()
                                    ImmersiveContextPage(nav, vm, Response.Success(requireNotNull(detail.value)), pageType = type)
                                }
                            }
                            ImmersiveBottomChrome(nav, { ImmersiveMiniPlayer(it) }, Modifier.align(Alignment.BottomCenter))
                        }
                    }
                }
            }
        }
        mini.assertIsDisplayed()
        rule.waitUntil(8_000) { cachedEditorialArtwork(cover, light) != null }
    }

    // Local generated covers keep this test network-free while exercising live art extraction.
    private fun cover(name: String, light: Boolean, base: Int? = null): String {
        val file = File(app.cacheDir, "glass-$name.png")
        val bitmap = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(base ?: if (light) 0xff2468c8.toInt() else 0xffa75327.toInt())
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).also { it.color = if (light) 0xff102c56.toInt() else 0xff2a140f.toInt() }
        for (i in 0..6) canvas.drawCircle(25f + i * 30, 62f + i * 6, 11f, paint)
        file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        bitmap.recycle()
        return file.toURI().toASCIIString()
    }

    private fun scrollToPadding(prefix: String) {
        fun scroll() = rule.onRoot().performTouchInput {
            swipe(Offset(width * .57f, height * .81f), Offset(width * .57f, height * .25f), 440L)
        }
        scroll()
        pill.assertIsDisplayed()
        val rows = read("$prefix-rows")
        repeat(4) { scroll() }
        val title = if (prefix == "amber") "Amber Score" else "Cobalt Room"
        val last = rule.onNodeWithText("Track 24 · $title").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val dock = mini.fetchSemanticsNode().boundsInRoot
        assertTrue("empty bottom padding separates final track from dock: $last vs $dock", last.bottom + 24f < dock.top)
        val end = read("$prefix-scroll-end")
        assertTrue("the same collapsed dock persists while rows scroll out: $end / $rows", end.miniBounds == rows.miniBounds && end.homeBounds == rows.homeBounds)
    }

    private data class Sample(val mini: Int, val home: Int, val page: Int, val miniBounds: Rect, val homeBounds: Rect) {
        override fun toString() = "mini=#%06x home=#%06x page=#%06x".format(mini and 0xffffff, home and 0xffffff, page and 0xffffff)
        fun assertContrast(light: Boolean) {
            val ink = if (light) Color(0xff0b0b0c) else Color.White
            val ratio = contrast(ink, Color(mini))
            println("COLLECTION_DOCK primary title contrast: $ratio:1 $this")
            assertTrue("mini-player primary text $ratio:1 on $this", ratio >= 4.5f)
        }
    }

    private fun read(name: String): Sample {
        val m = mini.fetchSemanticsNode().boundsInRoot
        val h = pill.fetchSemanticsNode().boundsInRoot
        val b = rule.onRoot().captureToImage().asAndroidBitmap()
        try {
            System.getenv("SPOTLESS_COLLECTION_DOCK_PREVIEW")?.let { dir ->
                File(dir, "$name.png").outputStream().use { check(b.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            }
            fun Rect.at(x: Float, y: Float) = b.getPixel((left + width * x).roundToInt(), (top + height * y).roundToInt())
            return Sample(m.at(.66f, .46f), h.at(.29f, .27f), b.getPixel(b.width / 2, (m.top - 36).roundToInt()), m, h)
                .also { println("COLLECTION_DOCK: $name $it mini=$m home=$h") }
        } finally { b.recycle() }
    }

    private fun Sample.reportHomeContrast() {
        val accent = rule.runOnIdle { Immersive.Accent }
        println("COLLECTION_DOCK Home accent contrast: ${contrast(accent, Color(home))}:1 $this")
    }

    private fun red(color: Int) = android.graphics.Color.red(color)
    private fun blue(color: Int) = android.graphics.Color.blue(color)
}

private fun contrast(ink: Color, plate: Color): Float {
    val fg = ink.luminance()
    val bg = plate.luminance()
    return (maxOf(fg, bg) + .05f) / (minOf(fg, bg) + .05f)
}
