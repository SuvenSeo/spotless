/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.screens

import org.junit.Assert.assertEquals
import org.junit.Test

class HomeHeaderLiftTest {
    private fun lift(
        safeTop: Int = 52, gesture: Int = 12, left: Int = 389, right: Int = 433,
        cameraBottom: Int = 52, brandRight: Int = 298, actionsLeft: Int = 508,
        rowHeight: Int = 112, touchHeight: Int = 96,
    ) = safeHomeHeaderLift(
        40, 822, safeTop, gesture, left, right, cameraBottom, 16,
        brandRight, actionsLeft, rowHeight, touchHeight, 16,
    )

    @Test fun validCenterHoleMovesTheWholeGroupExactlyTwentyDp() {
        assertEquals(40, lift())
    }

    @Test fun missingWideOffCenterAndInconsistentCutoutsRetainOriginalPlacement() {
        assertEquals(0, lift(safeTop = 0))
        assertEquals(0, lift(left = 370, right = 552))
        assertEquals(0, lift(left = 90, right = 146))
        assertEquals(0, lift(cameraBottom = 51))
    }

    @Test fun realTitleWidthAndTouchLanesCannotOverlapCameraGuard() {
        assertEquals(0, lift(brandRight = 374))
        assertEquals(0, lift(brandRight = 0))
        assertEquals(0, lift(actionsLeft = 448))
        assertEquals(40, lift(brandRight = 373, actionsLeft = 449))
    }

    @Test fun reservedGestureBandAndShorterTapAreaTriggerFallback() {
        assertEquals(40, lift(gesture = 12))
        assertEquals(0, lift(gesture = 13))
        assertEquals(0, lift(rowHeight = 95))
    }
}
