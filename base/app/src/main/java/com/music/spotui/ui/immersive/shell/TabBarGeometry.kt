/*
 * The floating tab bar's own measurements: the numbers its height, its tab cells and its room for
 * a label are made of. Kept out of ImmersiveTabBar.kt (whose type tokens need the running app)
 * so the geometry can be checked at a phone's width and text scale on the computer.
 */
package com.music.spotui.ui.immersive.shell

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The gap between the pill's glass edge and the tabs inside it. Shared with the mini player so
 * the two floating bars measure alike.
 */
internal val PILL_INSET = 4.dp

/**
 * Each tab's own vertical padding, the counterweight to [PILL_INSET]: the pill has no height of
 * its own, so the two numbers are a pair — change one and the bar's height moves unless the other
 * moves against it.
 */
internal val TAB_VERTICAL_PADDING = 7.dp

/** The gap between a tab's glyph and its label. */
internal val TAB_ICON_LABEL_GAP = 1.dp

/** The gap between the pill and the Search circle. */
internal val TAB_COMPONENT_SPACING = 8.dp

/** A tab label's own horizontal padding: the room its text has to fit in its cell, less this. */
internal val TAB_LABEL_SIDE_PADDING = 6.dp

/** The label's 14 sp line height, at scale 1: what the bar's height is measured from. */
internal val TAB_LABEL_LINE_HEIGHT = 14.dp

/**
 * The floating chrome's distance from the screen's sides, and from its foot where no system bar asks
 * for more: iOS's 21 points.
 */
internal val CHROME_MARGIN = 21.dp

/**
 * The bar's own height at a text scale: a 25 dp glyph, the gap, an 11 sp label, the tab padding and
 * the pill inset; 62 dp, as Apple's.
 */
internal fun tabBarHeight(fontScale: Float): Dp {
    // The label's line grows with the system text size, and so does the bar (the pill is as tall
    // as its content): at fontScale 2 that line is 28 dp instead of 14.
    val labelHeight = TAB_LABEL_LINE_HEIGHT * fontScale
    return (PILL_INSET + TAB_VERTICAL_PADDING) * 2 + 25.dp + TAB_ICON_LABEL_GAP + labelHeight
}

/**
 * The room a tab's label has in the pill: the bar's width less the Search circle (square, as tall
 * as the bar) and the pill's insets, divided by the tabs, less the label's own padding. Pure, so
 * the answer at a phone's width and text scale can be checked without drawing anything.
 */
internal fun tabLabelRoom(barWidth: Dp, barHeight: Dp, tabs: Int): Dp =
    (barWidth - barHeight - TAB_COMPONENT_SPACING - PILL_INSET * 2) / tabs.coerceAtLeast(1) -
        TAB_LABEL_SIDE_PADDING * 2
