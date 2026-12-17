/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.layout

import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.myspoti.engine.R
import com.music.spotui.data.DataSaver
import com.music.spotui.data.api.Response
import com.music.spotui.data.entity.ContextPageModel
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.data.preferences.Look
import com.music.spotui.ui.immersive.screens.ImmersiveContextPage
import com.music.spotui.ui.look.LocalLook
import com.music.spotui.ui.look.LocalReduceMotion
import com.music.spotui.ui.screens.ContextViewModel
import java.time.Instant
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Real Android WindowManager + InputDispatcher, not a Robolectric dialog and not a semantics click.
 * All music and timestamps are synthetic. No account, media, Internet or production sign-in.
 */
@RunWith(AndroidJUnit4::class)
class LikedFiltersDeviceTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val automation get() = InstrumentationRegistry.getInstrumentation().uiAutomation

    @Test fun rawTapFiltersApplyAndClear() {
        mount()
        val choose = text(R.string.liked_filter_choose)
        rule.waitUntil(15_000) {
            rule.onAllNodes(hasContentDescription(choose) and isEnabled()).fetchSemanticsNodes().isNotEmpty()
        }
        tapOnScreen(choose)
        search("Tyler, The Creator")
        tapOnScreen("Tyler, The Creator", checkbox = true)
        rule.onNode(hasText("Tyler, The Creator") and isToggleable()).assertIsOn()
        tapOnScreen(text(R.string.liked_filter_apply))
        rule.onNodeWithTag("liked-filter-search").assertDoesNotExist()
        rule.onNodeWithText("In the rain").assertIsDisplayed()
        rule.onNodeWithText("Sailing away").assertDoesNotExist()
        rule.onNodeWithText("Stargazing").assertDoesNotExist()
        val one = rule.activity.resources.getQuantityString(R.plurals.liked_songs_header_metadata_text, 1, 1)
        rule.onNodeWithText(one).assertIsDisplayed()

        tapOnScreen(choose)
        val lengthLabel = text(R.string.liked_filter_long)
        search(lengthLabel)
        tapOnScreen(lengthLabel, checkbox = true)
        rule.onNode(hasText(lengthLabel) and isToggleable()).assertIsOn()
        tapOnScreen(text(R.string.liked_filter_apply))
        val empty = text(R.string.liked_filter_no_songs)
        val zero = rule.activity.resources.getQuantityString(R.plurals.liked_songs_header_metadata_text, 0, 0)
        rule.onNodeWithTag("liked-filter-search").assertDoesNotExist()
        rule.onNodeWithText(zero).assertIsDisplayed()
        rule.onNodeWithText(text(R.string.collection_play)).assertIsNotEnabled()
        val emptyNotice = rule.onNodeWithText(empty)
        val clear = text(R.string.liked_filter_clear)
        // The header icon and the empty-state action can share a label. Use visible text
        // to distinguish the intended button, including when it begins below the viewport.
        val emptyAction = hasText(clear) and hasClickAction() and isEnabled()
        if (rule.onAllNodes(emptyAction).fetchSemanticsNodes().isEmpty() ||
            !rule.onNode(emptyAction).isDisplayed() ||
            rule.onAllNodes(hasText(empty)).fetchSemanticsNodes().isEmpty() || !emptyNotice.isDisplayed()) {
            rule.onNode(hasScrollToIndexAction() and hasAnyDescendant(hasText(zero)))
                .performScrollToKey("liked-filter-empty")
        }
        emptyNotice.assertIsDisplayed()
        tapOnScreen(clear, visibleTextOnly = true)
        rule.onNodeWithText("In the rain").assertIsDisplayed()
        rule.onNodeWithText(text(R.string.collection_play)).assertIsEnabled()
    }

    private fun text(id: Int) = rule.activity.getString(id)

    private fun search(label: String) {
        val field = rule.onNodeWithTag("liked-filter-search").assertIsDisplayed()
        field.performTextInput(label)
        field.performImeAction()
    }

    private fun tapOnScreen(label: String, checkbox: Boolean = false, visibleTextOnly: Boolean = false) {
        val displayedLabel = if (visibleTextOnly) hasText(label) else (hasText(label) or hasContentDescription(label))
        val match = if (checkbox) displayedLabel and isToggleable() else displayedLabel and hasClickAction()
        val target = rule.onNode(match and isEnabled()).assertIsDisplayed().assertIsEnabled()
        val node = target.fetchSemanticsNode("Find visible pointer target: " + label)
        val owner = (node.root as ViewRootForTest).view
        // Compose only identifies the correct Activity/Dialog root and view-relative bounds.
        // Verify platform hit testing by sending raw touchscreen events through InputDispatcher.
        val (x, y) = rule.runOnIdle {
            val bounds = node.boundsInRoot
            check(!bounds.isEmpty && owner.isAttachedToWindow) { "No screen bounds for " + label }
            val origin = IntArray(2).also(owner::getLocationOnScreen)
            val position = (origin[0] + bounds.center.x) to (origin[1] + bounds.center.y)
            Log.i("LikedFiltersPointer", "Screen tap " + label + " " + position +
                " focused=" + owner.hasWindowFocus() + " ime=" +
                ViewCompat.getRootWindowInsets(owner)?.isVisible(WindowInsetsCompat.Type.ime()))
            position
        }
        val downAt = SystemClock.uptimeMillis()
        fun send(action: Int) {
            val event = MotionEvent.obtain(downAt, SystemClock.uptimeMillis(), action, x, y, 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            try {
                assertTrue("Injecting system touch for " + label + " at (" + x + ", " + y + ")",
                    automation.injectInputEvent(event, true))
            } finally { event.recycle() }
        }
        send(MotionEvent.ACTION_DOWN)
        SystemClock.sleep(32)
        send(MotionEvent.ACTION_UP)
        rule.waitForIdle()
    }

    private fun mount() {
        rule.runOnUiThread { DataSaver.setOfflineMode(true) }
        val now = Instant.now()
        val tracks = listOf(
            SongsModel(1, "In the rain", "Raindrops", "Tyler, The Creator", "", "spotify:track:a",
                spotifyTrackId = "a", durationMs = 140_000, albumId = "rain",
                addedAt = now.minusSeconds(600).toString(), artistIds = listOf("tyler")),
            SongsModel(2, "Sailing away", "Blue Ocean", "Coral Two", "", "spotify:track:b",
                spotifyTrackId = "b", durationMs = 362_000, albumId = "sea",
                addedAt = now.minusSeconds(5_000_000).toString(), artistIds = listOf("coral")),
            SongsModel(3, "Stargazing", "Night Tales", "Night Owl", "", "spotify:track:c",
                spotifyTrackId = "c", durationMs = 206_000, albumId = "night", artistIds = listOf("owl")),
        )
        val page = ContextPageModel("spotify:collection:tracks", "liked", "Liked Songs", "",
            metaLine = "3 songs", tracks = tracks, complete = true)
        rule.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalLook provides Look.IMMERSIVE, LocalReduceMotion provides true) {
                    val nav = rememberNavController()
                    val vm: ContextViewModel = viewModel()
                    Box(Modifier.fillMaxSize()) { ImmersiveContextPage(nav, vm, Response.Success(page)) }
                }
            }
        }
    }
}
