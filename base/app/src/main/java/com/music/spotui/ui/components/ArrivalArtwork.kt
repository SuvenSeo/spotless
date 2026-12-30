/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.components

import android.graphics.BitmapFactory
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The nodpi launch assets are decorative, not a prerequisite for interacting
 * with the app. Request them only when the matching screen is composed. No
 * process-wide bitmap is retained after the launch surface is dismissed.
 */
@Composable
internal fun rememberArrivalArtwork(@androidx.annotation.DrawableRes id: Int): State<ImageBitmap?> {
    val resources = LocalContext.current.resources
    return produceState<ImageBitmap?>(null, resources, id) {
        value = withContext(Dispatchers.IO) {
            try {
                BitmapFactory.decodeResource(resources, id)?.let {
                    it.prepareToDraw()
                    it.asImageBitmap()
                }
            } catch (_: RuntimeException) {
                // The controls and original fill still work without a decorative asset.
                null
            }
        }
    }
}
