/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.layout

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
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
import java.time.Instant
import org.junit.Rule
import org.junit.Test
import org.junit.Assert.assertTrue
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk=[35],qualifiers="w411dp-h891dp-xxhdpi",application=app.myspoti.MyspotiApplication::class)
class LikedFiltersLayoutTest {
    @get:Rule val rule=createComposeRule()
    private fun waitRail()=rule.waitUntil(12000) {
        rule.onAllNodesWithText("Recently liked").fetchSemanticsNodes().size==1
    }
    @Test fun inlineRecentNarrowsAndAllRestores(){
        show()
        val play=rule.onNodeWithText("Play").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val filters=rule.onNodeWithTag("liked-filters").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue(filters.top>play.bottom)
        waitRail()
        rule.onNodeWithText("Recently liked").performClick().assertIsSelected()
        rule.onNodeWithText("In the rain").assertIsDisplayed()
        rule.onNodeWithText("Sailing away").assertDoesNotExist()
        rule.onNodeWithText("1 song").assertIsDisplayed()
        rule.onNodeWithText("All").performClick()
        rule.onNodeWithText("Sailing away").assertIsDisplayed()
    }
    // Material3 sheets use a separate dialog. Test dialog accessibility actions here
    // (Robolectric #9595); the instrumentation gate injects real Android touch events.
    @Test fun searchableChooserCombinesRealFacetsAndClearsEmpty(){
        show()
        waitRail()
        rule.onNodeWithContentDescription("Filter liked songs").assertIsEnabled().performClick()
        val search=rule.onNodeWithTag("liked-filter-search").assertIsDisplayed()
        search.performTextInput("Tyler, The Creator")
        search.performImeAction()
        rule.onNode(hasText("Tyler, The Creator") and hasClickAction() and !hasSetTextAction()).assertIsOff().performSemanticsAction(SemanticsActions.OnClick).assertIsOn()
        search.performTextClearance()
        search.performTextInput("5 minutes or longer")
        search.performImeAction()
        rule.onNode(hasText("5 minutes or longer") and hasClickAction() and !hasSetTextAction()).assertIsOff().performSemanticsAction(SemanticsActions.OnClick).assertIsOn()
        rule.onNodeWithText("Apply").assertIsDisplayed().performSemanticsAction(SemanticsActions.OnClick)
        rule.waitUntil(5_000) { rule.onAllNodesWithText("0 songs").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("No liked songs match these filters.").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Play").assertIsNotEnabled()
        rule.onNodeWithText("Clear filters").performClick()
        rule.onNodeWithText("In the rain").assertIsDisplayed()
        rule.onNodeWithText("Play").assertIsEnabled()
    }
    @Test fun incompleteLibraryCannotBrowsePartialCounts(){
        show(false)
        rule.onNodeWithContentDescription("Filter liked songs").assertIsNotEnabled()
        rule.onNodeWithText("All").assertIsSelected()
        rule.onNodeWithText("Sailing away").assertIsDisplayed()
    }
    private fun show(complete:Boolean=true){
        val tracks=listOf(
            SongsModel(1,"In the rain","Raindrops","Tyler, The Creator","","spotify:track:a",
                spotifyTrackId="a",durationMs=140000,albumId="rain",addedAt=Instant.now().minusSeconds(600).toString(),artistIds=listOf("tyler")),
            SongsModel(2,"Sailing away","Blue Ocean","Coral Two","","spotify:track:b",
                spotifyTrackId="b",durationMs=362000,albumId="sea",addedAt=Instant.now().minusSeconds(5000000).toString(),artistIds=listOf("coral")),
            SongsModel(3,"Stargazing","Night Tales","Night Owl","","spotify:track:c",
                spotifyTrackId="c",durationMs=206000,albumId="night",artistIds=listOf("owl"),explicit=true),
        )
        val page=ContextPageModel("spotify:collection:tracks","liked","Liked Songs","",metaLine="3 songs",tracks=tracks,complete=complete)
        rule.setContent {
            CompositionLocalProvider(LocalLook provides Look.IMMERSIVE, LocalReduceMotion provides true) {
                LayoutChecks.host {
                    val nav=rememberNavController()
                    val vm:ContextViewModel=viewModel()
                    Box(Modifier.fillMaxSize()) { ImmersiveContextPage(nav,vm,Response.Success(page)) }
                }
            }
        }
    }
}
