/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.layout

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import app.myspoti.engine.R
import com.music.spotui.data.DataSaver
import com.music.spotui.data.entity.HomeItem
import com.music.spotui.data.preferences.Look
import com.music.spotui.ui.immersive.motion.ImmersiveAlbumCoverHost
import com.music.spotui.ui.immersive.motion.rememberImmersiveDestinationCover
import com.music.spotui.ui.immersive.screens.HomeShortcutRail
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

/** Home's shortcut tiles hand their cover to the page they open, also when one item is on screen twice. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w411dp-h891dp-xxhdpi", application = app.myspoti.MyspotiApplication::class)
class HomeCardCoverTest {
    @get:Rule val rule = createComposeRule()

    @Test fun playlistAndArtistTilesCarryTheirCoverAndSayTheyNeedAConnection() {
        val app = RuntimeEnvironment.getApplication()
        val offline = DataSaver.offline
        val cover = "android.resource://" + app.packageName + "/" + R.drawable.album
        val items = listOf(HomeItem.Playlist("Mix", cover, "", "Playlist123"), HomeItem.Artist("Singer", cover, "Artist123"))
        try {
            DataSaver.setOfflineMode(true)
            rule.setContent {
                CompositionLocalProvider(LocalLook provides Look.IMMERSIVE, LocalReduceMotion provides false) {
                    val nav = rememberNavController()
                    ImmersiveAlbumCoverHost(enabled = true, nav = nav) {
                        NavHost(nav, startDestination = Routes.Home.route, modifier = Modifier.fillMaxSize()) {
                            page(Routes.Home.route) {
                                val playing = remember { mutableStateOf("") }
                                // Every item is on the page twice, as in Front Row and a shelf under it.
                                LayoutChecks.host {
                                    Column {
                                        HomeShortcutRail(nav, items, playing)
                                        HomeShortcutRail(nav, items, playing)
                                    }
                                }
                            }
                            for (route in listOf(Routes.Playlist.route + "/{id}?name={name}", Routes.Artist.route + "/{id}?id={name}")) {
                                page(route, arguments = listOf(navArgument("name") { defaultValue = "" })) {
                                    val motion = rememberImmersiveDestinationCover()
                                    Box(Modifier.fillMaxSize().then(motion?.artworkModifier() ?: Modifier)) {
                                        val mode = if (motion?.coverUrl == cover) "carried" else "plain"
                                        Text(mode, Modifier.clickable { nav.popBackStack() })
                                    }
                                }
                            }
                        }
                    }
                }
            }
            for (item in items) for (copy in 0..1) {
                rule.onAllNodesWithText(item.name)[copy]
                    .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription,
                        app.getString(R.string.immersive_offline_needs_connection)))
                    .performClick()
                rule.onNodeWithText("carried").performClick()
                rule.waitForIdle()
            }
        } finally {
            rule.runOnUiThread { DataSaver.setOfflineMode(offline) }
        }
    }
}
