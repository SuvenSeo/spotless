/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.player

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.music.spotui.data.api.Response
import com.music.spotui.data.entity.HomeFeedModel
import com.music.spotui.data.entity.HomeItem
import com.music.spotui.data.entity.HomeSection
import com.music.spotui.data.preferences.HomeLayout
import com.music.spotui.data.preferences.HomeLayoutPref
import com.music.spotui.data.preferences.Look
import com.music.spotui.data.preferences.PlayerStyle
import com.music.spotui.data.preferences.PlayerStylePref
import com.music.spotui.di.Graph
import com.music.spotui.ui.immersive.screens.ImmersiveHomeContent
import com.music.spotui.ui.immersive.shell.ImmersiveBottomChrome
import com.music.spotui.ui.immersive.shell.LocalImmersiveBackdrop
import com.music.spotui.ui.immersive.shell.LocalImmersiveChrome
import com.music.spotui.ui.immersive.shell.LocalImmersiveHaze
import com.music.spotui.ui.immersive.shell.rememberImmersiveBackdrop
import com.music.spotui.ui.immersive.shell.rememberImmersiveChromeState
import com.music.spotui.ui.immersive.shell.rememberImmersiveHazeState
import com.music.spotui.ui.look.LocalLook
import com.music.spotui.ui.navigation.PlayerSheet
import com.music.spotui.ui.navigation.Routes
import com.music.spotui.ui.theme.SpotuiTheme
import java.io.File

/** Real Home, chrome and player, with account-independent, paused fixture metadata. No network tracks. */
class MiniDockPreviewActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).hide(WindowInsetsCompat.Type.statusBars())
        com.music.spotui.data.preferences.LookPref.set(this, Look.IMMERSIVE)
        if (intent.getIntExtra("variant", 3) == 3) {
            com.music.spotui.data.preferences.FluidMotionPref.set(this, true)
        } else {
            check(!com.music.spotui.data.preferences.FluidMotionPref.read(this))
        }
        val covers = listOf(
            0xff8a3559, 0xff355e74, 0xff624844, 0xff2b5e54, 0xff6c586c, 0xff5f6051,
        ).mapIndexed { i, c -> sleeve(i, c.toInt()) }
        val names = listOf("Evening Signal", "Blue Hour", "After the Rain", "Quiet Coast", "City at Dusk", "Low Tide")
        val albums = names.mapIndexed { index, name -> HomeItem.Album("", name, covers[index], "Coastline Static") }
        val home = Response.Success(HomeFeedModel(
            "Good evening", listOf(HomeSection("", albums.take(4)), HomeSection("On repeat", albums),
                HomeSection("More to explore", albums.reversed())),
        ))
        HomeLayoutPref.set(this, HomeLayout.CURRENT)
        PlayerStylePref.set(this, PlayerStyle.FULL_BLEED)
        Graph.currentSongState.updateSongState(covers.first(), names.first(), "Coastline Static", false, -1001, 0, "Blue Hour")
        PlayerSheet.close()
        setContent {
            SpotuiTheme {
                val nav = rememberNavController()
                CompositionLocalProvider(
                    LocalLook provides Look.IMMERSIVE,
                    LocalImmersiveBackdrop provides rememberImmersiveBackdrop(),
                    LocalImmersiveChrome provides rememberImmersiveChromeState(),
                    LocalImmersiveHaze provides rememberImmersiveHazeState(),
                ) {
                    Box(Modifier.fillMaxSize()) {
                        NavHost(nav, startDestination = Routes.Home.route, modifier = Modifier.fillMaxSize()) {
                            composable(Routes.Home.route) {
                                ImmersiveHomeContent(nav, home, "", null, emptyList(), {}, {})
                            }
                        }
                        ImmersiveBottomChrome(nav, { ImmersiveMiniPlayer(it) }, Modifier.align(Alignment.BottomCenter))
                        ImmersivePlayerOverlay(nav)
                    }
                }
            }
        }
    }

    private fun sleeve(index: Int, base: Int): String {
        val file = File(cacheDir, "motion-preview-$index.png")
        val image = Bitmap.createBitmap(760, 760, Bitmap.Config.ARGB_8888)
        val c = Canvas(image)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, 760f, 760f, base, 0xff15213c.toInt(), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, 760f, 760f, p)
        p.shader = null
        p.color = if (index % 2 == 0) 0xffffbe8e.toInt() else 0xffdde6ce.toInt()
        c.drawCircle(454f, 327f, (148 - index * 6).toFloat(), p)
        p.color = 0xff172742.toInt()
        c.drawRect(0f, 407f, 760f, 760f, p)
        p.color = Color.argb(55, 242, 224, 216)
        p.strokeWidth = 2f
        for (i in 0..8) c.drawLine(287f + i * 14, 420f + i * 23, 622f - i * 18, 420f + i * 23, p)
        file.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        image.recycle()
        return file.toURI().toString()
    }
}
