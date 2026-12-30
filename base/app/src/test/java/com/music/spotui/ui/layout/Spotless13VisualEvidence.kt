/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.layout

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onRoot
import java.io.File

/** Opt-in screenshots from the same mounted screens used by the appearance regressions. */
internal fun ComposeTestRule.captureSpotless13(name: String) {
    if (System.getenv("SPOTLESS13_CAPTURE") != "true") return
    val dir = File("build/reports/spotless13-visuals").apply { mkdirs() }
    val screenshot = onRoot().captureToImage().asAndroidBitmap()
    File(dir, "$name.png").outputStream().use {
        check(screenshot.compress(Bitmap.CompressFormat.PNG, 100, it))
    }
}
