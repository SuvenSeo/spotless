/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import app.myspoti.FrameSurface

/** Report only fixed labels. No track identity, text, position samples or per-frame state read. */
internal object PlayerFrameAttribution {
    val overlay = mutableStateOf<FrameSurface?>(null)
    val inlinePanel = mutableStateOf<FrameSurface?>(null)
    internal val overlayOwner = FrameOwner { overlay.value = it }
    internal val panelOwner = FrameOwner { inlinePanel.value = it }
}

internal class FrameOwner(private val publish: (FrameSurface?) -> Unit) {
    private var owner: Any? = null

    fun update(token: Any, label: FrameSurface?) {
        if (label != null) {
            owner = token
            publish(label)
        } else if (owner === token) {
            owner = null
            publish(null)
        }
    }
}

internal val LocalInsidePlayerOverlay = staticCompositionLocalOf { false }

@Composable
internal fun RecordPlayerOverlayFrames(label: FrameSurface?) =
    RecordPlayerFrames(PlayerFrameAttribution.overlayOwner, label)

@Composable
internal fun RecordPlayerPanelFrames(label: FrameSurface, active: Boolean = true) {
    if (LocalInsidePlayerOverlay.current) {
        RecordPlayerFrames(PlayerFrameAttribution.panelOwner, label.takeIf { active })
    }
}

@Composable
private fun RecordPlayerFrames(owner: FrameOwner, label: FrameSurface?) {
    val token = remember { Any() }
    SideEffect { owner.update(token, label) }
    DisposableEffect(owner, token) { onDispose { owner.update(token, null) } }
}
