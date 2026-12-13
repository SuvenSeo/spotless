/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.myspoti.engine.R
import com.music.spotui.ui.look.LocalReduceMotion
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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
class CollectionTitleBarTest {
    @get:Rule val rule = createComposeRule()

    private enum class Display { Fits, Marquee, Ellipsis }

    private fun checkBar(
        title: String, width: Int, display: Display, reduced: Boolean = false,
        scale: Float = 1f, share: Boolean = true, rtl: Boolean = false,
    ) {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            CompositionLocalProvider(
                LocalReduceMotion provides reduced,
                LocalDensity provides Density(LocalDensity.current.density, scale),
                LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
            ) {
                Box(Modifier.width(width.dp)) {
                    AppleFloatingBar(
                        title = title, collapse = { 1f }, buttonSize = 48.dp,
                        onBack = {}, onMore = {}, onShare = if (share) ({}) else null,
                    )
                }
            }
        }
        rule.mainClock.advanceTimeBy(100)
        val app = RuntimeEnvironment.getApplication()
        val back = rule.onNodeWithContentDescription(app.getString(R.string.immersive_shell_back))
            .assertHasClickAction().fetchSemanticsNode().boundsInRoot
        val more = rule.onNodeWithTag("collection-top-more").assertHasClickAction().fetchSemanticsNode().boundsInRoot
        val action = rule.onNodeWithContentDescription(app.getString(R.string.context_menu_share))
        val near = if (share) action.assertHasClickAction().fetchSemanticsNode().boundsInRoot else {
            action.assertDoesNotExist()
            more
        }
        val left = if (rtl) near.right else back.right
        val right = if (rtl) back.left else near.left
        val gap = with(rule.density) { 10.dp.toPx() } - 1f
        val node = rule.onNodeWithText(title)
        val bounds = node.fetchSemanticsNode().boundsInRoot
        assertTrue(bounds.width > 0f && bounds.left >= left + gap && bounds.right <= right - gap)
        assertEquals((left + right) / 2f, bounds.center.x, 1f)
        node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { getLayout ->
            val results = mutableListOf<TextLayoutResult>()
            assertTrue(getLayout(results))
            val text = results.single()
            assertEquals(display == Display.Ellipsis, text.isLineEllipsized(0))
        }
        fun pixels(): IntArray {
            val frame = node.captureToImage().asAndroidBitmap()
            return IntArray(frame.width * frame.height).also {
                frame.getPixels(it, 0, frame.width, 0, 0, frame.width, frame.height)
            }
        }
        val first = pixels()
        rule.mainClock.advanceTimeBy(900)
        assertArrayEquals("Let the reader see the start", first, pixels())
        rule.mainClock.advanceTimeBy(2_100)
        assertEquals(display == Display.Marquee, !first.contentEquals(pixels()))
    }

    @Test fun albumNameFitsBetweenBackAndShare() =
        checkBar("Hollywood’s Bleeding", 384, Display.Fits)

    @Test fun longPlaylistUsesMarqueeInsideNarrowLane() =
        checkBar("Hollywood’s Bleeding · Late Night Rotation", 280, Display.Marquee)

    @Test fun largeTextWithMotionRemovedStaysStaticAndClearOfButtons() =
        checkBar("Hollywood’s Bleeding · Late Night Rotation", 320, Display.Ellipsis, reduced = true, scale = 2f)

    @Test fun noShareReclaimsSpaceAndMirrorsForRtl() =
        checkBar("Hollywood’s Bleeding", 360, Display.Fits, reduced = true, share = false, rtl = true)
}
