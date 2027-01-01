package com.music.spotui.ui.immersive.shell

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The four-tab pill's geometry, without a phone: how much room a label has once the Search circle
 * has taken its square off the bar, at a narrow phone (320 dp), a normal one (411 dp) and double
 * text. The bar's own decision ([tabLabelRoom]) is applied to labels measured at 11 sp — about
 * 60 dp for "Your Library" at scale 1, twice that at scale 2 — so a change to the pill's insets or
 * to the number of tabs shows up here as labels that no longer fit where they used to.
 */
class TabBarGeometryTest {

    private val gutter = CHROME_MARGIN

    private fun room(widthDp: Int, fontScale: Float, tabs: Int = 3) =
        tabLabelRoom(barWidth = widthDp.dp - gutter * 2, barHeight = tabBarHeight(fontScale), tabs = tabs)

    @Test
    fun barHeightGrowsWithTheText() {
        // A 25 dp glyph, the gap, the label's line and the two paddings either side.
        assertTrue(tabBarHeight(1f).value == 62f)
        assertTrue(tabBarHeight(2f).value == 76f)
    }

    @Test
    fun narrowPhoneHasNoRoomForLabels() {
        // 320 dp: (278 - 62 - 8 - 8) / 3 - 12 = 54.7 dp, short of a 60 dp label.
        assertTrue(room(320, 1f).value < 55f)
    }

    @Test
    fun aNormalPhoneStillShowsThem() {
        // 411 dp: (369 - 62 - 8 - 8) / 3 - 12 = 85 dp.
        assertTrue(room(411, 1f).value > 60f)
    }

    @Test
    fun doubleTextLeavesRoomForGlyphsOnly() {
        // The label doubles and the circle grows with the bar: 50 dp at 320 dp, 80.3 dp at 411 dp.
        assertTrue(room(320, 2f).value < 60f)
        assertTrue(room(411, 2f).value < 120f)
    }

    @Test
    fun theFourthTabIsWhatCostsTheRoom() {
        // At 320 dp the bar held its labels with two tabs in the pill (88 dp each) and does not
        // with three (54.7 dp): it is the destination that costs them, not a label being cut.
        assertTrue(room(320, 1f, tabs = 2).value > 60f)
        assertTrue(room(320, 1f, tabs = 3).value < 60f)
    }
}
