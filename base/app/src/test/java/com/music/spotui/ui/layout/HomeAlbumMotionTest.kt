/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.layout

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import app.myspoti.engine.R
import com.music.spotui.data.DataSaver
import com.music.spotui.data.api.Response
import com.music.spotui.data.entity.HomeFeedModel
import com.music.spotui.data.entity.HomeItem
import com.music.spotui.data.entity.HomeSection
import com.music.spotui.data.preferences.HomeLayout
import com.music.spotui.data.preferences.HomeLayoutPref
import com.music.spotui.data.preferences.Look
import com.music.spotui.ui.immersive.motion.ImmersiveAlbumCoverHost
import com.music.spotui.ui.immersive.motion.rememberImmersiveAlbumDestinationCover
import com.music.spotui.ui.immersive.screens.HomeEditionLibrary
import com.music.spotui.ui.immersive.screens.ImmersiveHomeContent
import com.music.spotui.ui.look.LocalLook
import com.music.spotui.ui.look.LocalReduceMotion
import com.music.spotui.ui.navigation.Routes
import com.music.spotui.ui.navigation.page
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
class HomeAlbumMotionTest {
    @get:Rule val rule = createComposeRule()

    @Test fun apertureCarriesItsRealAlbumAndStillNavigatesWithMotionOff() {
        val app = RuntimeEnvironment.getApplication()
        val original = HomeLayoutPref.current
        val offline = DataSaver.offline
        val reduced = mutableStateOf(false)
        val cover = "android.resource://" + app.packageName + "/" + R.drawable.album
        val album = HomeItem.Album("Album123", "Melodrama", cover, "Lorde")
        val feed = Response.Success(HomeFeedModel(sections = listOf(HomeSection("Albums", listOf(album)))))
        try {
            DataSaver.setOfflineMode(true)
            HomeLayoutPref.set(app, HomeLayout.APERTURE)
            rule.setContent {
                CompositionLocalProvider(LocalLook provides Look.IMMERSIVE, LocalReduceMotion provides reduced.value) {
                    val nav = rememberNavController()
                    ImmersiveAlbumCoverHost(enabled = true) {
                        NavHost(nav, startDestination = Routes.Home.route, modifier = Modifier.fillMaxSize()) {
                            page(Routes.Home.route) {
                                LayoutChecks.host {
                                    ImmersiveHomeContent(nav, feed, "", null, emptyList(), {}, {},
                                        editionLibrary = HomeEditionLibrary())
                                }
                            }
                            page(Routes.Album.route + "/{uString}?artist={artist}&id={albumId}",
                                arguments = listOf(navArgument("artist") { defaultValue = "" },
                                    navArgument("albumId") { defaultValue = "" })) { entry ->
                                val id = entry.arguments?.getString("albumId").orEmpty()
                                val motion = rememberImmersiveAlbumDestinationCover(id)
                                Box(Modifier.fillMaxSize().then(motion?.artworkModifier() ?: Modifier)) {
                                    val mode = if (motion?.coverUrl == cover) "shared" else "static"
                                    Text("$id $mode", Modifier.clickable { nav.popBackStack() })
                                }
                            }
                        }
                    }
                }
            }
            for (mode in listOf("shared", "static")) {
                rule.runOnIdle { reduced.value = mode == "static" }
                rule.onNodeWithText(album.name).assertIsDisplayed().performClick()
                rule.onNodeWithText(album.id + " " + mode).assertIsDisplayed().performClick()
                rule.onNodeWithText(album.name).assertIsDisplayed()
            }
        } finally {
            rule.runOnUiThread {
                HomeLayoutPref.set(app, original)
                DataSaver.setOfflineMode(offline)
            }
        }
    }
}
