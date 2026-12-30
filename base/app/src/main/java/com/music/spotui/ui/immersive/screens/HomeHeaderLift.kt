/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.screens

import android.content.res.Configuration
import android.os.Build
import android.view.WindowInsets as AndroidInsets
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.systemGestures
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.music.spotui.data.preferences.FullScreenPref
import kotlin.math.abs

/** The candidate lift is all-or-nothing. Preserve the original spacing and hitboxes. */
internal fun safeHomeHeaderLift(
    proposed: Int, width: Int, safeTop: Int, gestureTop: Int,
    cameraLeft: Int, cameraRight: Int, cameraBottom: Int,
    guard: Int, brandRight: Int, actionsLeft: Int,
    titleRowHeight: Int, actionHeight: Int, filterGap: Int,
): Int {
    if (proposed <= 0 || width <= 0 || safeTop <= 0 ||
        cameraLeft <= 0 || cameraLeft >= cameraRight || cameraRight >= width ||
        cameraBottom <= 0 || cameraBottom != safeTop || guard <= 0 ||
        (cameraRight - cameraLeft) * 5 > width ||
        abs(cameraLeft + cameraRight - width) > guard * 2 ||
        brandRight <= 0 || brandRight + guard > cameraLeft ||
        actionsLeft < cameraRight + guard || actionsLeft >= width ||
        actionHeight <= 0 || titleRowHeight < actionHeight
    ) return 0
    val actionTop = safeTop + (titleRowHeight - actionHeight) / 2 - proposed
    val filterTop = safeTop + titleRowHeight + filterGap - proposed
    return proposed.takeIf { actionTop >= gestureTop + guard / 2 && filterTop >= cameraBottom + guard } ?: 0
}

/** Prefer the ordinary safe-drawing header unless the current window proves both side lanes fit. */
@Composable
internal fun homeHeaderLift(
    enabled: Boolean, width: Int, brandRight: Int, actionsLeft: Int, titleRowHeight: Int,
): Int {
    val configuration = LocalConfiguration.current
    val density = LocalDensity.current
    if (!enabled || !FullScreenPref.on || Build.VERSION.SDK_INT < 30 ||
        configuration.orientation != Configuration.ORIENTATION_PORTRAIT ||
        configuration.screenWidthDp !in 360..599 ||
        LocalActivity.current?.isInMultiWindowMode != false ||
        LocalLayoutDirection.current != LayoutDirection.Ltr || density.fontScale > 1f
    ) return 0
    // Observe AndroidX's inset state as well as consulting the root's actual cutout rectangles.
    // A bar shown by a swipe wins immediately, independently of the saved fullscreen preference.
    if (WindowInsets.statusBars.getTop(density) != 0) return 0
    val safeTop = WindowInsets.displayCutout.getTop(density)
    val systemGesture = WindowInsets.systemGestures.getTop(density)
    val view = LocalView.current
    if (view.rootView.width != width) return 0
    val root = view.rootWindowInsets ?: return 0
    if (root.isVisible(AndroidInsets.Type.statusBars())) return 0
    val cutout = root.displayCutout ?: return 0
    val camera = cutout.boundingRects.singleOrNull() ?: return 0
    if (camera.top != 0 || cutout.safeInsetLeft != 0 ||
        cutout.safeInsetRight != 0 || cutout.safeInsetBottom != 0
    ) return 0
    val mandatory = root.getInsets(AndroidInsets.Type.mandatorySystemGestures())
    if (mandatory.left > 0 || mandatory.right > 0) return 0
    val gestures = maxOf(systemGesture, root.getInsets(
        AndroidInsets.Type.systemGestures() or AndroidInsets.Type.mandatorySystemGestures(),
    ).top)
    return with(density) {
        safeHomeHeaderLift(
            proposed = 20.dp.roundToPx(), width = width, safeTop = safeTop,
            gestureTop = gestures, cameraLeft = camera.left, cameraRight = camera.right,
            cameraBottom = camera.bottom, guard = 8.dp.roundToPx(),
            brandRight = brandRight, actionsLeft = actionsLeft,
            titleRowHeight = titleRowHeight, actionHeight = 48.dp.roundToPx(),
            filterGap = 8.dp.roundToPx(),
        )
    }
}
