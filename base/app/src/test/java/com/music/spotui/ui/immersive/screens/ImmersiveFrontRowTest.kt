package com.music.spotui.ui.immersive.screens

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.music.spotui.data.entity.HomeItem
import com.music.spotui.data.preferences.RecentItem
import com.music.spotui.ui.look.LocalReduceMotion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = app.myspoti.MyspotiApplication::class, qualifiers = "w360dp-h640dp")
class ImmersiveFrontRowTest {
    @get:Rule val compose = createComposeRule()

    private val uri = "spotify:track:AnActualCurrentId"
    private val id = "track:AnActualCurrentId".hashCode() and 0x7fffffff

    private fun select(
        track: String = uri, songId: Int = id, playing: Boolean = false, pending: Boolean = false,
        ad: Boolean = false, dataSaver: Boolean = false, local: Boolean = false,
    ) = frontRowSession(track, songId, "Olive Horizon", "Sonnet Studio", "", playing, pending, ad, dataSaver, local)

    @Test fun onlyAllFacetGetsOptedInFrontRowAndOnlyConfirmedSessionsAreShown() {
        assertFalse(frontRowForFacet(false, ""))
        assertFalse(frontRowForFacet(true, "podcasts-chip"))
        assertTrue(frontRowForFacet(true, ""))
        assertEquals(uri, select()?.uri)
        assertNull(select(songId = id + 1))
        assertNull(select(track = "spotify:track:"))
        assertNull(select(pending = true))
        assertNull(select(ad = true))
        assertNull(select(dataSaver = true))
        assertEquals(uri, select(dataSaver = true, local = true)?.uri)
    }

    @Test fun resumeNeverSelectsAnotherTrackOrPausesCurrentPlayback() {
        val paused = checkNotNull(select())
        assertEquals(FrontRowAction.Resume, frontRowAction(uri, paused))
        assertEquals(FrontRowAction.OpenPlayer, frontRowAction(uri, paused.copy(playing = true)))
        assertEquals(FrontRowAction.None, frontRowAction(uri, null))
        assertEquals(FrontRowAction.None, frontRowAction(uri, paused.copy(uri = "spotify:track:AReplacement")))
    }

    @Test fun bufferingHoldsOnlyTheVerifiedIdentityAndDisablesItsAction() {
        val old = checkNotNull(select(playing = true))
        val pending = old.copy(pending = true, title = "Unconfirmed")
        assertNull(displayedFrontSession(null, pending))
        assertNull(displayedFrontSession(old, pending.copy(uri = "spotify:track:Other")))
        assertNull(displayedFrontSession(old, select(ad = true)))
        assertNull(displayedFrontSession(old, select(dataSaver = true)))
        val held = checkNotNull(displayedFrontSession(old, pending))
        assertEquals(old.copy(playing = false, pending = true), held)
        assertEquals(FrontRowAction.None, frontRowAction(uri, held))
        assertEquals(old, displayedFrontSession(held, old))
        compose.setContent {
            FrontRowContinueCard(held, onOpen = {}, onToggle = {})
        }
        compose.onNodeWithTag("sonnet_front_row_continue").assertIsNotEnabled()
        compose.onNodeWithTag("sonnet_front_row_toggle", useUnmergedTree = true).assertIsNotEnabled()
    }

    @Test fun compactContinueCardGivesTitleItsOwnLineAndKeepsTheControl() {
        compose.setContent {
            HomePortraitCard("Olive Horizon", "Studio", "Continue", "", 180.dp, onOpen = {}, onToggle = {})
        }
        val title = compose.onNodeWithText("Olive Horizon", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val button = compose.onNodeWithTag("sonnet_front_row_toggle", useUnmergedTree = true).assertHasClickAction()
            .fetchSemanticsNode().boundsInRoot
        assertTrue(button.bottom <= title.top)
        assertTrue(title.width > button.width)
    }

    @Test fun recentsAreLocalTargetsWithStableIdentityAndAreBounded() {
        val a = RecentItem(type = "album", key = "a", name = "An album")
        val p = RecentItem(type = "playlist", key = "a", name = "A playlist")
        val show = RecentItem(type = "show", key = "s", name = "A show")
        val track = RecentItem(type = "song", key = "t", name = "A track")
        val legacy = RecentItem(type = "artist", key = "Legacy Name", name = "Legacy Name")
        val selected = frontRowRecentItems(listOf(a, a.copy(name = "duplicate"), track, legacy, p, show), podcasts = false)
        assertEquals(listOf("An album", "A playlist"), selected.map { it.name })
        assertTrue(selected[0] is HomeItem.Album)
        assertTrue(selected[1] is HomeItem.Playlist)
        assertEquals(listOf("A show"), frontRowRecentItems(listOf(show), podcasts = true).map { it.name })
        assertEquals(6, frontRowRecentItems((0..10).map { a.copy(key = "album-$it") }, podcasts = false).size)
    }

    @Test fun reducedMotionStillDrawsAndDispatchesSeparateResumeAndOpenActions() {
        val session = mutableStateOf(checkNotNull(select()))
        val actions = mutableListOf<FrontRowAction>()
        compose.setContent {
            CompositionLocalProvider(LocalReduceMotion provides true) {
                FrontRowContinueCard(session.value,
                    onOpen = { actions += FrontRowAction.OpenPlayer },
                    onToggle = { actions += frontRowAction(uri, session.value) })
            }
        }
        compose.onNodeWithText("Olive Horizon").assertExists()
        compose.onRoot().captureRoboImage("src/test/screenshots/edition-front-row.png")
        compose.onNodeWithTag("sonnet_front_row_continue").assertHasClickAction()
        compose.onNodeWithContentDescription("Resume playback", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("sonnet_front_row_toggle", useUnmergedTree = true).performClick()
        compose.runOnIdle {
            assertEquals(listOf(FrontRowAction.Resume), actions)
            session.value = session.value.copy(playing = true)
        }
        compose.onNodeWithContentDescription("Open Now Playing", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("sonnet_front_row_toggle", useUnmergedTree = true).performClick()
        compose.runOnIdle { assertEquals(listOf(FrontRowAction.Resume, FrontRowAction.OpenPlayer), actions) }
    }
}
