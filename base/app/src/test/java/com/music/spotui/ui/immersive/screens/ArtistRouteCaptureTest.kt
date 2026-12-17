/* SPDX-License-Identifier: GPL-3.0-only */
// QA-only: seed a disposable VM and protocol caches. Native production screen, no live credentials.
package com.music.spotui.ui.immersive.screens

import android.graphics.Bitmap
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.compose.ComposeNavigator
import app.myspoti.api.Artist
import app.myspoti.api.TimeRange
import app.myspoti.api.TopContent
import app.myspoti.engine.R
import com.music.spotui.data.api.Response
import com.music.spotui.data.api.TopStats
import com.music.spotui.data.entity.*
import com.music.spotui.data.preferences.*
import com.music.spotui.di.*
import com.music.spotui.ui.viewmodel.ArtistViewModel
import java.io.File
import java.time.Duration
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk=[35], qualifiers="w411dp-h891dp-xxhdpi", application=app.myspoti.MyspotiApplication::class)
class ArtistRouteCaptureTest {
    @get:Rule val rule = createComposeRule()
    @Test fun recordActualArtistEntry() = record(ThemeMode.DARK, "artist-route.png")
    @Test fun recordActualArtistEntryInLight() = record(ThemeMode.LIGHT, "artist-route-light.png")

    @Suppress("UNCHECKED_CAST")
    private fun record(theme: ThemeMode, filename: String) {
        val app = RuntimeEnvironment.getApplication()
        Graph::class.java.getDeclaredField("app").apply { isAccessible=true }.set(Graph,app)
        val file = File(app.cacheDir,"artist-portrait.jpg")
        requireNotNull(javaClass.getResourceAsStream("/artist-hero/billie-holiday.jpg")).use { input ->
            file.outputStream().use { input.copyTo(it) }
        }
        val cover = "file://${file.absolutePath}"
        val id="fixturebillie"; val name="Billie Holiday"; val uri="spotify:artist:$id"
        val songs=listOf("Fine and Mellow","All of Me","God Bless the Child").mapIndexed { i, title ->
            ArtistTrackUi(SongsModel(i + 1,title,"Studio selections",name,cover,"local:fixture-$i",spotifyTrackId="fixture$i"))
        }
        val data = ArtistOverviewModel(id=id, name=name, monthlyListeners=10000,
            headerImage=cover, topTracks=songs, popularReleases=listOf(AlbumsModel(
                1,name,cover,"Studio selections","2026","album","fixture-release")))
        val tints=ServerTints::class.java.getDeclaredField("cache").apply{isAccessible=true}.get(ServerTints) as MutableMap<String,Tint>
        tints[cover]=Tint(Color(0xFF38332E),Color(0xFF645846))
        val stats=TopStats::class.java.getDeclaredField("cache").apply{isAccessible=true}.get(TopStats) as MutableMap<TimeRange,Pair<Long,TopContent>>
        for (r in TimeRange.entries) stats[r]=System.currentTimeMillis() to TopContent(listOf(Artist(uri,name,emptyList())), emptyList())
        val saved=SongPlayer::class.java.getDeclaredField("savedAt").apply{isAccessible=true}.get(SongPlayer) as MutableMap<String,Long>
        for (key in songs.map{"spotify:track:${it.song.spotifyTrackId}"} + uri) {
            SongPlayer.library[key]=(key==uri)
            saved[key]=SystemClock.elapsedRealtime()
        }
        ArtistLikedSongsPref.set(app,false); ThemeModePref.set(app,theme)
        TransparencyPref.set(app,Transparency.GLASS); Spotless13LookPref.set(app,false)
        val nav=NavHostController(app).apply{navigatorProvider.addNavigator(ComposeNavigator())}
        rule.mainClock.autoAdvance=false
        rule.setContent {
            val vm: ArtistViewModel=viewModel()
            remember(vm) {
                ArtistViewModel::class.java.getDeclaredField("loadedOverview").apply{isAccessible=true}.set(vm,id)
                val f=ArtistViewModel::class.java.getDeclaredField("_overview").apply{isAccessible=true}.get(vm) as MutableStateFlow<Response<ArtistOverviewModel>>
                f.value=Response.Success(data)
                true
            }
            ImmersiveArtistScreen(nav,name,id)
        }
        val looper=shadowOf(Looper.getMainLooper())
        var ready=false
        for (i in 0 until 40) {
            Thread.sleep(40); looper.idleFor(Duration.ofMillis(64)); rule.mainClock.advanceTimeBy(128)
            val b=rule.onRoot().captureToImage().asAndroidBitmap()
            // Discriminate the actual high-frequency photographic image from placeholder/color field.
            var contrasts=0
            for (y in b.height/10 until b.height*3/10 step 6) for(x in b.width/8 until 7*b.width/8 step 6) {
                if(kotlin.math.abs(android.graphics.Color.red(b.getPixel(x,y))-android.graphics.Color.red(b.getPixel(x+5,y+3)))>35) contrasts++
            }
            if(contrasts>150) { ready=true;break }
        }
        assertTrue("Local portrait must be decoded before capture",ready)
        rule.mainClock.advanceTimeBy(640); looper.idleFor(Duration.ofMillis(200))
        rule.onAllNodesWithText(name).onFirst().assertExists()
        rule.onAllNodesWithText("Studio selections").onFirst().assertIsDisplayed()
        val finalBitmap=rule.onRoot().captureToImage().asAndroidBitmap()
        val rankText = app.getString(R.string.artist_top_short, 1)
        val bound = rule.onNodeWithText(rankText).fetchSemanticsNode().boundsInRoot
        val histogram = mutableMapOf<Int,Int>()
        for (y in bound.top.toInt() until bound.bottom.toInt()) for (x in bound.left.toInt() until bound.right.toInt()) {
            val c = finalBitmap.getPixel(x, y)
            histogram[c] = (histogram[c] ?: 0) + 1
        }
        val ink = if (theme == ThemeMode.LIGHT) 0xFF0B0B0C.toInt() else android.graphics.Color.WHITE
        assertTrue("The actual artist route must render solid rank glyph pixels", (histogram[ink] ?: 0) > 40)
        // The pill has 5dp of vertical padding, so take its median below-trophy backing
        // on the row immediately above the caption, rather than counting the glyph itself.
        val y = (bound.top.toInt() - 4).coerceAtLeast(0)
        val backing = (bound.left.toInt() + 8 until bound.right.toInt() - 8)
            .map { x -> Color(finalBitmap.getPixel(x, y)).luminance() }.sorted()
        val plate = backing[backing.size / 2]
        val inkLum = Color(ink).luminance()
        val contrast = (maxOf(plate, inkLum) + .05f) / (minOf(plate, inkLum) + .05f)
        assertTrue("Real artist route rank contrast ($theme): $contrast", contrast >= 7f)
        println("Artist rank contrast: actual $theme $contrast:1")
        val out=File("build/outputs/artist-route/$filename");out.parentFile.mkdirs()
        out.outputStream().use { assertTrue(finalBitmap.compress(Bitmap.CompressFormat.PNG,100,it)) }
    }
}
