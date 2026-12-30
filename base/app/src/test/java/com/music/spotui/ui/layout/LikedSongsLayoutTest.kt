/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.layout

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.rememberNavController
import com.music.spotui.data.api.Response
import com.music.spotui.data.entity.ContextPageModel
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.data.preferences.Look
import com.music.spotui.ui.immersive.screens.ImmersiveContextPage
import com.music.spotui.ui.look.LocalLook
import com.music.spotui.ui.look.LocalReduceMotion
import com.music.spotui.ui.screens.ContextViewModel
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = app.myspoti.MyspotiApplication::class)
class LikedSongsLayoutTest {
    @get:Rule val rule = createComposeRule()

    @Test fun likeCollectionHasNativeControlsAndInteractiveArtworkWithReducedMotion() {
        showLiked(covers = 3)

        val stack = rule.onNodeWithContentDescription("Liked Songs album covers")
        stack.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Cover 1 of 3"))
        stack.performClick()
        stack.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Cover 2 of 3"))
        stack.performTouchInput { swipeLeft() }
        stack.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Cover 3 of 3"))
        rule.onNodeWithText("Play").assertIsDisplayed()
        rule.onNodeWithContentDescription("Shuffle").assertIsDisplayed()
        rule.onNodeWithContentDescription("Save").assertDoesNotExist()
        rule.onNodeWithTag("collection-top-more").performClick()
        rule.onNodeWithText("Find", substring = true).assertIsDisplayed()
        rule.onNodeWithText("Track one").assertIsDisplayed()
    }

    @Test fun missingArtworkDoesNotHideTracksOrPlayback() {
        showLiked(covers = 0)
        rule.onNodeWithContentDescription("Liked Songs album covers").assertDoesNotExist()
        rule.onNodeWithText("Play").assertIsDisplayed()
        rule.onNodeWithText("Track one").assertIsDisplayed()
    }

    private fun showLiked(covers: Int) {
        // Nonexistent local files: exercise offline placeholders without any network fixtures.
        val tracks = listOf("Track one", "Track two", "Track three").mapIndexed { i, title ->
            SongsModel(i, title, "Album $i", "Artist $i",
                if (i < covers) "file:///nonexistent/liked-cover-$i.jpg" else "",
                "spotify:track:fixture$i", spotifyTrackId = "fixture$i")
        }
        val model = ContextPageModel("spotify:collection:tracks", "liked", "Liked Songs", "",
            metaLine = "3 songs", tracks = tracks)
        rule.setContent {
            CompositionLocalProvider(LocalLook provides Look.IMMERSIVE, LocalReduceMotion provides true) {
                LayoutChecks.host {
                    val nav = rememberNavController()
                    val vm: ContextViewModel = viewModel()
                    Box(Modifier.fillMaxSize()) { ImmersiveContextPage(nav, vm, Response.Success(model)) }
                }
            }
        }
    }
}
