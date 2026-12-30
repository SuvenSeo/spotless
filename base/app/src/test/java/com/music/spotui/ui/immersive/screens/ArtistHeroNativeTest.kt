/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.music.spotui.data.preferences.ThemeMode
import com.music.spotui.data.preferences.ThemeModePref
import com.music.spotui.data.preferences.Transparency
import com.music.spotui.data.preferences.TransparencyPref
import com.music.spotui.di.Graph
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.components.ImmersiveCircleButton
import com.music.spotui.ui.screens.ArtistRankPill
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = app.myspoti.MyspotiApplication::class)
class ArtistHeroNativeTest {
    @get:Rule val rule = createComposeRule()
    private val context get() = RuntimeEnvironment.getApplication()
    private val warm = Color(0xFF805C40)

    @Before fun setup() {
        Graph::class.java.getDeclaredField("app").apply { isAccessible = true }.set(Graph, context)
        ThemeModePref.set(context, ThemeMode.DARK)
        TransparencyPref.set(context, Transparency.GLASS)
    }

    @Test fun sharpPhotoUnderActionsAndShortSeamlessFoot() {
        rule.setContent {
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                ArtistHeroFrame(warm, artwork = {
                    Row(Modifier.matchParentSize()) {
                        Box(Modifier.weight(1f).fillMaxHeight().background(Color.Red))
                        Box(Modifier.weight(1f).fillMaxHeight().background(Color.Blue))
                    }
                }) { Spacer(Modifier.fillMaxWidth().height(470.dp).testTag("hero")) }
            }
        }
        val bmp = rule.onNodeWithTag("hero").captureToImage().asAndroidBitmap()
        fun px(x: Float, y: Float) = Color(bmp.getPixel((bmp.width*x).toInt(), (bmp.height*y).toInt()))
        for (y in listOf(.36f, .70f, .90f)) {
            val l = px(.49f, y); val r = px(.51f, y)
            assertTrue("artwork detail lost at $y: $l/$r", l.red-r.red > .34f && r.blue-l.blue > .34f)
        }
        val tail = px(.25f, .998f)
        assertTrue("hero must meet black page: $tail", tail.red < .055f && tail.green < .055f && tail.blue < .055f)
    }

    @Test fun brightScanEdgeIsGoneBeforeDarkContentBegins() {
        assertFeatherProfile(ThemeMode.DARK, Color.Black, Color.White, Color(0xFFFFE241))
    }

    @Test fun darkScanEdgeIsGoneBeforeLightContentBegins() {
        assertFeatherProfile(ThemeMode.LIGHT, Color(0xFFF7F7FA), Color.Black, Color(0xFF273171))
    }

    @Test fun colouredPageUsesExactlyTheSameSurfaceAboveAndBelowTheItemBoundary() {
        assertFeatherProfile(ThemeMode.DARK, Color(0xFF412A32), Color.White, Color(0xFFFFE241))
    }

    private fun assertFeatherProfile(theme: ThemeMode, page: Color, art: Color, scanEdge: Color) {
        ThemeModePref.set(context, theme)
        rule.setContent {
            Column(Modifier.fillMaxSize().background(page)) {
                ArtistHeroFrame(warm, page, artwork = {
                    Box(Modifier.matchParentSize().background(art)) {
                        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(5.dp).background(scanEdge))
                    }
                }) {
                    Spacer(Modifier.fillMaxWidth().height(410.dp).testTag("heroBoundary"))
                }
                Spacer(Modifier.fillMaxWidth().height(32.dp))
            }
        }
        val bounds = rule.onNodeWithTag("heroBoundary").fetchSemanticsNode().boundsInRoot
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        val edge = bounds.bottom.toInt()
        val unit = bounds.height / 410f
        val scanStart = (edge - unit * 5f).toInt()
        val settleStart = (edge - unit * 10f).toInt()
        val begin = (edge - unit * 44f).toInt()
        val pxPage = page.toArgb()
        fun distance(c: Int): Int = listOf(0, 8, 16).maxOf { shift ->
            abs(((c shr shift) and 255) - ((pxPage shr shift) and 255))
        }
        var largestStep = 0
        for (x in 0 until bmp.width step (bmp.width / 9).coerceAtLeast(1)) {
            val first = distance(bmp.getPixel(x, begin))
            assertTrue("Should keep visible art near the buttons, delta=$first", first >= 20)
            for (y in settleStart until (edge + unit * 10f).toInt()) {
                assertEquals("Art footprint remains at ($x,$y), original scan edge begins at $scanStart",
                    pxPage, bmp.getPixel(x, y))
            }
            var prev = first
            for (y in begin + 1 until settleStart) {
                val next = distance(bmp.getPixel(x, y))
                val step = prev - next
                assertTrue("Feather brightened again at ($x,$y): $prev -> $next", step >= -1)
                largestStep = maxOf(largestStep, step)
                prev = next
            }
        }
        assertTrue("A visible jump remained within the feather: $largestStep/255 per row", largestStep <= 5)
        println("Artist seam: theme=$theme page=$pxPage RGB max jump $largestStep/255; final 10dp + following page exact")
    }

    @Test fun lightArtistRankHasReadableInkOverBlackAndWhiteArt() {
        val label = "Your #1 artist of the past 4 weeks"
        ThemeModePref.set(context, ThemeMode.LIGHT)
        rule.setContent {
            Column(Modifier.fillMaxSize()) {
                for (art in listOf(Color.Black, Color.White)) {
                    Box(Modifier.fillMaxWidth().background(art)) {
                        ArtistRankPill(label, lightPhoto = true)
                    }
                }
            }
        }
        val screenshot = rule.onRoot().captureToImage().asAndroidBitmap()
        val solidInk = 0xFF0B0B0C.toInt()
        val nodes = rule.onAllNodesWithText(label).fetchSemanticsNodes()
        assertEquals(2, nodes.size)
        for (node in nodes) {
            val region = node.boundsInRoot
            val histogram = mutableMapOf<Int, Int>()
            for (y in region.top.toInt() until region.bottom.toInt()) {
                for (x in region.left.toInt() until region.right.toInt()) {
                    val px = screenshot.getPixel(x, y)
                    histogram[px] = (histogram[px] ?: 0) + 1
                }
            }
            assertTrue("The rank caption lacks solid dark glyph pixels", (histogram[solidInk] ?: 0) > 20)
            val background = requireNotNull(histogram.maxByOrNull { it.value }).key
            val contrast = (Color(background).luminance() + .05f) / (Color(solidInk).luminance() + .05f)
            assertTrue("Light artist rank should exceed 7:1 even over black art: $contrast", contrast >= 7f)
            println("Artist rank contrast: $contrast:1")
        }
    }

    @Test fun photoPlateRemainsTranslucentAndSolidIsActuallyOpaque() {
        rule.setContent {
            Column(Modifier.fillMaxSize()) {
                for (bg in listOf(Color.White, Color.Black)) {
                    Box(Modifier.size(90.dp).background(bg)) {
                        Box(Modifier.size(64.dp).testTag(if (bg==Color.White) "bright" else "dark")
                            .then(artistHeroControlPlate(warm)))
                    }
                }
            }
        }
        fun center(tag: String): Color {
            val b = rule.onNodeWithTag(tag).captureToImage().asAndroidBitmap()
            return Color(b.getPixel(b.width/2, b.height/2))
        }
        val dark = center("dark"); val bright = center("bright")
        assertTrue("glass should transmit the underlying image: $bright / $dark", bright.red-dark.red > .19f)
        assertTrue("white glyph must stay legible over bright art", 1.05f/(bright.luminance()+.05f) >= 3.0f)
        rule.runOnIdle { TransparencyPref.set(context, Transparency.SOLID) }
        val solidDark = center("dark"); val solidBright = center("bright")
        assertTrue(abs(solidBright.red-solidDark.red)<.01f && abs(solidBright.blue-solidDark.blue)<.01f)
    }

    @Test fun noArtworkLightFallbackEndsOnPageAndPlayStaysVisible() {
        ThemeModePref.set(context, ThemeMode.LIGHT)
        rule.setContent {
            Box(Modifier.fillMaxSize().background(Immersive.Page)) {
                ArtistFullBleedHero(null, warm) {
                    Spacer(Modifier.fillMaxWidth().height(280.dp))
                    Box(Modifier.fillMaxWidth(), contentAlignment=Alignment.Center) {
                        ArtistPlayCircle(false, {}, 70.dp, .56f, Color.White, Color(0xFF171719))
                    }
                    Spacer(Modifier.fillMaxWidth().height(24.dp))
                }
            }
        }
        val b = rule.onNodeWithContentDescription(context.getString(app.myspoti.engine.R.string.immersive_shell_play))
            .captureToImage().asAndroidBitmap()
        val ink = Color(b.getPixel(b.width/2,b.height/2))
        val paper = Color(b.getPixel(b.width/5,b.height/2))
        assertTrue("fixed dark Play glyph on white plate", (paper.luminance()+.05f)/(ink.luminance()+.05f)>7f)
    }

    @Test fun nativePortraitUsesLiveControlsAndRealOfflineArt() {
        val picture = requireNotNull(javaClass.getResourceAsStream("/artist-hero/billie-holiday.jpg")).use {
            BitmapFactory.decodeStream(it).asImageBitmap()
        }
        var shuffle = 0; var play = 0; var follow = 0
        rule.setContent {
            Column(Modifier.fillMaxSize().background(Immersive.Page)) {
                ArtistHeroFrame(warm, artwork = {
                    Image(picture, null, Modifier.matchParentSize(), alignment=Alignment.TopCenter, contentScale=ContentScale.Crop)
                }) {
                    ArtistNameHeader("Billie Holiday", 390.dp, remember { mutableFloatStateOf(Float.NaN) }, photoText=true) {
                        Text("Artist", style=Immersive.Subhead.copy(color=Immersive.Text))
                    }
                    Row(Modifier.fillMaxWidth().padding(top=14.dp, bottom=22.dp),
                        horizontalArrangement=Arrangement.spacedBy(24.dp, Alignment.CenterHorizontally), verticalAlignment=Alignment.CenterVertically) {
                        ImmersiveCircleButton(Icons.Rounded.Shuffle, "Shuffle", { shuffle++ }, tint=Immersive.Text, size=52.dp, plate=artistHeroControlPlate(warm))
                        ArtistPlayCircle(false, { play++ }, 70.dp, .56f, Color.White, Color(0xFF171719))
                        ImmersiveCircleButton(Icons.Rounded.Check, "Following", { follow++ }, tint=Immersive.AccentInk, size=52.dp, plate=artistHeroControlPlate(warm))
                    }
                }
                Text("Popular", style=Immersive.LargeTitle, modifier=Modifier.padding(24.dp))
            }
        }
        val preview = rule.onRoot().captureToImage().asAndroidBitmap()
        val out = File("build/outputs/artist-hero/spotless-artist-16.0.1.png")
        out.parentFile.mkdirs()
        out.outputStream().use { assertTrue(preview.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        rule.onNodeWithContentDescription("Shuffle").performClick()
        rule.onNodeWithContentDescription(context.getString(app.myspoti.engine.R.string.immersive_shell_play)).performClick()
        rule.onNodeWithContentDescription("Following").performClick()
        assertEquals(listOf(1,1,1), listOf(shuffle,play,follow))
    }
}
