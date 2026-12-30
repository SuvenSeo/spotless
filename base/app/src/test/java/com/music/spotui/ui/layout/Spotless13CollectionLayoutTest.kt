/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.layout

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.rememberNavController
import app.myspoti.engine.R
import com.music.spotui.data.api.Response
import com.music.spotui.data.entity.ContextPageModel
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.data.preferences.Look
import com.music.spotui.data.preferences.Spotless13LookPref
import com.music.spotui.ui.immersive.screens.ImmersiveContextPage
import com.music.spotui.ui.look.LocalLook
import com.music.spotui.ui.look.LocalReduceMotion
import com.music.spotui.ui.screens.ContextViewModel
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Switch a mounted detail page, without reloading its model or creating another activity. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = app.myspoti.MyspotiApplication::class)
class Spotless13CollectionLayoutTest {
    @get:Rule val rule = createComposeRule()
    private val app get() = RuntimeEnvironment.getApplication()

    @After fun reset() { Spotless13LookPref.set(app, false) }

    private fun show(type: String, name: String = "Collection fixture", fontScale: Float = 1f) {
        val tracks = (1..3).map {
            SongsModel(it, "Fixture track $it", "Record $it", "Artist $it",
                "file:///nonexistent/cover-$it.jpg", "file:///nonexistent/track-$it.flac",
                durationMs = 187_000)
        }
        val model = ContextPageModel(
            uri = if (type == "liked") "spotify:collection:tracks" else "spotify:$type:fixture",
            type = type, name = name, coverUri = "", metaLine = "3 songs", tracks = tracks,
        )
        Spotless13LookPref.set(app, true)
        rule.setContent {
            CompositionLocalProvider(
                LocalLook provides Look.IMMERSIVE, LocalReduceMotion provides true,
                LocalDensity provides Density(LocalDensity.current.density, fontScale),
            ) {
                LayoutChecks.host {
                    val vm: ContextViewModel = viewModel()
                    ImmersiveContextPage(rememberNavController(), vm, Response.Success(model), pageType = type)
                }
            }
        }
        LayoutChecks.assertShowsText(rule, "Fixture track 1")
        rule.onNodeWithText(app.getString(R.string.immersive_shell_play)).assertIsDisplayed()
        rule.onNodeWithText(app.getString(R.string.immersive_shell_shuffle)).assertIsDisplayed()
        rule.onNodeWithTag("collection-top-more").assertDoesNotExist()
    }

    private fun switchBack() {
        rule.runOnIdle { Spotless13LookPref.set(app, false) }
        rule.onNodeWithTag("collection-top-more").assertIsDisplayed()
        rule.onNodeWithContentDescription(app.getString(R.string.immersive_shell_shuffle)).assertIsDisplayed()
        LayoutChecks.assertShowsText(rule, "Fixture track 1")
    }

    @Test fun albumUsesPairedButtonsAndNumberedRowsThenRestoresCurrentControls() {
        show("album")
        LayoutChecks.assertShowsText(rule, "3:07")
        rule.captureSpotless13("album-13")
        switchBack()
        rule.captureSpotless13("album-current")
    }

    @Config(qualifiers = "w320dp-h700dp-xhdpi")
    @Test fun narrowPlaylistKeepsFindAndSortInTheBar() {
        show("playlist")
        rule.onNodeWithContentDescription(app.getString(R.string.immersive_detail_find)).assertIsDisplayed()
        rule.onNodeWithContentDescription(app.getString(R.string.filter_and_sort_sort_section_title)).performClick()
        rule.onNodeWithText(app.getString(R.string.track_sort_title)).performClick()
        rule.onNodeWithText(app.getString(R.string.track_sort_title)).assertDoesNotExist()
        switchBack()
    }

    @Test fun likedShowsOneSleeveThenRestoresInteractiveStack() {
        show("liked")
        val label = app.getString(R.string.liked_sleeve_label)
        rule.onNodeWithContentDescription(label).assertDoesNotExist()
        rule.captureSpotless13("liked-13")
        switchBack()
        rule.onNodeWithContentDescription(label).assertIsDisplayed()
        rule.captureSpotless13("liked-current")
    }

    @Config(qualifiers = "w320dp-h880dp-xhdpi")
    @Test fun longTitleWrapsBetweenTheBarAndMetadataWithoutMotion() {
        val name = "A long drive home through the city after midnight"
        show("playlist", name, fontScale = 1.4f)
        // The other copy is in the compact title bar and intentionally stays one line.
        val title = rule.onNode(hasText(name) and hasAnyAncestor(hasScrollAction()), useUnmergedTree = true)
        title.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { get ->
            val results = mutableListOf<TextLayoutResult>()
            assertTrue(get(results))
            val text = results.single()
            val last = text.lineCount - 1
            assertTrue(last >= 2 && !text.isLineEllipsized(last))
            assertTrue(text.getLineEnd(last, visibleEnd = true) == name.length)
            assertTrue(text.getLineBaseline(last) <= text.size.height.toFloat())
        }
        val heading = title.fetchSemanticsNode().boundsInRoot
        val back = rule.onNodeWithContentDescription(app.getString(R.string.immersive_shell_back))
        assertTrue(heading.top >= back.fetchSemanticsNode().boundsInRoot.bottom)
        assertTrue(heading.bottom <= rule.onNodeWithText("3 songs").fetchSemanticsNode().boundsInRoot.top)
    }
}
