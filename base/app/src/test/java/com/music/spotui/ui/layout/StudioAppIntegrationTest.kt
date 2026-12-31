/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.layout

import android.content.res.Configuration
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToKey
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import app.myspoti.engine.R
import com.music.spotui.data.api.Response
import com.music.spotui.data.entity.HomeFeedModel
import com.music.spotui.data.entity.HomeItem
import com.music.spotui.data.entity.HomeSection
import com.music.spotui.data.preferences.HomeLayout
import com.music.spotui.data.preferences.HomeLayoutPref
import com.music.spotui.data.preferences.Look
import com.music.spotui.data.preferences.LookPref
import com.music.spotui.data.preferences.PlayerStyle
import com.music.spotui.data.preferences.PlayerStylePref
import com.music.spotui.data.preferences.Spotless13LookPref
import com.music.spotui.data.preferences.StudioLayoutPref
import com.music.spotui.di.Graph
import com.music.spotui.di.SongPlayer
import com.music.spotui.ui.immersive.pages.ImmersiveSettingsScreen
import com.music.spotui.ui.immersive.player.ImmersiveMiniPlayer
import com.music.spotui.ui.immersive.player.ImmersivePlayerOverlay
import com.music.spotui.ui.immersive.screens.ImmersiveHomeContent
import com.music.spotui.ui.immersive.shell.ImmersiveBottomChrome
import com.music.spotui.ui.look.LocalReduceMotion
import com.music.spotui.ui.navigation.PlayerSheet
import com.music.spotui.ui.navigation.Routes
import com.music.spotui.ui.screens.SettingsSearch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = app.myspoti.MyspotiApplication::class)
class StudioAppIntegrationTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val app get() = rule.activity.applicationContext
    private val nowPlaying get() = SongPlayer.nowPlaying as MutableState<SongPlayer.NowPlaying>
    private val state get() = Graph.currentSongState
    private val title = "Blinding Lights"

    // The single switches show with "Show every setting" on.
    @org.junit.Before fun everySetting() = com.music.spotui.data.preferences.SettingsEssentialsPref.set(app, false)

    @After fun reset() {
        rule.runOnUiThread {
            com.music.spotui.data.preferences.SettingsEssentialsPref.set(app, true)
            PlayerSheet.close()
            PlayerSheet.covering.value = false
            nowPlaying.value = SongPlayer.NowPlaying()
            state.updateSongState("", "", "", false, 0, 0, "")
            StudioLayoutPref.set(app, false)
            Spotless13LookPref.set(app, false)
            HomeLayoutPref.set(app, HomeLayout.CURRENT)
            PlayerStylePref.set(app, PlayerStyle.ORIGINAL)
        }
    }

    @Test fun displaySwitchIsOptInAndBackRestoresTheHomeAndItsSavedChoices() {
        val settings = mutableStateOf(true)
        rule.runOnUiThread {
            LookPref.set(app, Look.IMMERSIVE)
            StudioLayoutPref.set(app, false)
            Spotless13LookPref.set(app, true)
            HomeLayoutPref.set(app, HomeLayout.PRISM)
            PlayerStylePref.set(app, PlayerStyle.FULL_BLEED)
        }
        val label = app.getString(R.string.settings_studio_layout_title)
        assertEquals("Display", SettingsSearch.search(SettingsSearch.immersive, "studio layout", app::getString)
            .single { it.title == R.string.settings_studio_layout_title }.place)
        assertEquals(0, SettingsSearch.search(SettingsSearch.classic, "studio layout", app::getString).size)
        val home = fixture()
        rule.setContent {
            val nav = rememberNavController()
            TestEnvironment {
                if (settings.value) ImmersiveSettingsScreen(nav)
                else ImmersiveHomeContent(nav, home, "", null, emptyList(), {}, {})
            }
        }
        fun showDisplay() {
            rule.onNodeWithText(app.getString(R.string.settings_section_display)).performClick()
            rule.onNodeWithTag("spotless_display_settings_list").performScrollToKey("group:look")
        }
        showDisplay()
        val toggle = rule.onNodeWithText(label)
        toggle.assertIsOff().performClick().assertIsOn()
        rule.runOnIdle { settings.value = false }
        rule.onNodeWithTag("studio-home-navigation").assertIsDisplayed().assertHasClickAction()
        rule.onNodeWithTag("studio-home-search").assertIsDisplayed().assertHasClickAction()
        rule.onNodeWithTag("studio-home-hero").assertIsDisplayed()
        capture("studio-app-home")
        rule.runOnIdle { settings.value = true }
        showDisplay()
        toggle.assertIsOn().performClick().assertIsOff()
        rule.runOnIdle { settings.value = false }
        rule.onNodeWithTag("studio-home-scroll").assertDoesNotExist()
        rule.onNodeWithText("Good evening").assertIsDisplayed()
        rule.runOnIdle {
            assertEquals(HomeLayout.PRISM, HomeLayoutPref.current)
            assertEquals(PlayerStyle.FULL_BLEED, PlayerStylePref.style)
            assertEquals(true, Spotless13LookPref.on)
        }
    }

    @Test fun fromStudioHomeSearchIsReachableAndTheExistingPlayerOpensClosesAndFallsBackWhenWide() {
        val configuration = mutableStateOf(false)
        val art = sleeve()
        val home = fixture(art)
        rule.runOnUiThread {
            LookPref.set(app, Look.IMMERSIVE)
            StudioLayoutPref.set(app, true)
            nowPlaying.value = SongPlayer.NowPlaying(uri = "spotify:track:studio-fixture")
            state.updateSongState(art, title, "The Weeknd", false, 1, 0, "After Hours")
        }
        rule.setContent {
            val nav = rememberNavController()
            TestEnvironment(wide = configuration.value) {
                Box(Modifier.fillMaxSize()) {
                    NavHost(nav, startDestination = Routes.Home.route) {
                        composable(Routes.Home.route) {
                            ImmersiveHomeContent(nav, home, "", null, emptyList(), {}, {})
                        }
                        composable(Routes.Search.route) { Text("Reached search tab") }
                        composable(Routes.Library.route) { Text("Reached library tab") }
                    }
                    ImmersiveBottomChrome(nav, { ImmersiveMiniPlayer(it) }, Modifier.align(Alignment.BottomCenter))
                    ImmersivePlayerOverlay(nav)
                }
            }
        }
        val opener = rule.onNodeWithTag("studio_mini_open")
        opener.assertIsDisplayed().assertHasClickAction().performClick()
        rule.onNodeWithTag("studio_player").assertIsDisplayed()
        rule.onNodeWithTag("studio_play").assertIsDisplayed().assertHasClickAction()
        rule.onNodeWithTag("studio_queue").assertIsDisplayed().assertHasClickAction()
        capture("studio-app-player")
        rule.runOnIdle { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.onNodeWithTag("studio_player").assertDoesNotExist()
        rule.onNodeWithTag("studio-home-navigation").assertIsDisplayed()
        opener.assertIsDisplayed()
        rule.runOnIdle { configuration.value = true }
        rule.onNodeWithTag("studio-home-scroll").assertDoesNotExist()
        opener.assertDoesNotExist()
        rule.runOnIdle {
            assertEquals("spotify:track:studio-fixture", nowPlaying.value.uri)
            assertEquals(title, state.title.value)
            configuration.value = false
        }
        rule.onNodeWithTag("studio-home-navigation").assertIsDisplayed().performClick()
        rule.onNodeWithTag("studio-navigation-sheet").assertIsDisplayed()
        rule.onNodeWithText(app.getString(Routes.Library.labelRes)).assertHasClickAction().performClick()
        rule.onNodeWithText("Reached library tab").assertIsDisplayed()
        rule.runOnIdle { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.onNodeWithTag("studio-home-search").assertIsDisplayed().performClick()
        rule.onNodeWithText("Reached search tab").assertIsDisplayed()
        rule.onNodeWithTag("studio-home-scroll").assertDoesNotExist()
    }

    @Composable
    private fun TestEnvironment(wide: Boolean = false, content: @Composable () -> Unit) {
        val current = LocalConfiguration.current
        val fixture = Configuration(current).apply {
            screenWidthDp = if (wide) 891 else 411
            screenHeightDp = if (wide) 411 else 891
            orientation = if (wide) Configuration.ORIENTATION_LANDSCAPE else Configuration.ORIENTATION_PORTRAIT
        }
        CompositionLocalProvider(LocalConfiguration provides fixture, LocalReduceMotion provides true) {
            LayoutChecks.host(content)
        }
    }

    private fun fixture(cover: String = sleeve()): Response<HomeFeedModel> = Response.Success(HomeFeedModel(
        "Good evening", listOf(HomeSection("New releases", listOf(
            HomeItem.Album("after-hours", "After Hours", cover, "The Weeknd"),
            HomeItem.Album("starboy", "Starboy", cover, "The Weeknd"),
            HomeItem.Album("ram", "Random Access Memories", cover, "Daft Punk"),
            HomeItem.Album("hollywood", "Hollywood's Bleeding", cover, "Post Malone"),
        ))),
    ))

    /** Bundled public-domain photo by default; an approved local album image can be supplied for a proof. */
    private fun sleeve(): String {
        val folder = System.getenv("SPOTLESS_STUDIO_PREVIEW_ART")
        if (folder != null) File(folder, "after.jpg").takeIf { it.isFile }?.let { return it.toURI().toString() }
        val target = File(app.cacheDir, "studio-app-test-sleeve.jpg")
        if (!target.isFile) requireNotNull(javaClass.getResourceAsStream("/preview/cassini-pia17172.jpg")).use { src ->
            target.outputStream().use { src.copyTo(it) }
        }
        return target.toURI().toString()
    }

    private fun capture(name: String) {
        if (System.getenv("SPOTLESS_STUDIO_CAPTURE") != "true") return
        val parent = File("build/reports/spotless-studio-visuals").apply { mkdirs() }
        File(parent, "$name.png").outputStream().use { output ->
            check(rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, output))
        }
    }
}
