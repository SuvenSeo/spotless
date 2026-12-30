/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import app.myspoti.engine.R
import com.music.spotui.data.preferences.PlayerButtonsPref
import com.music.spotui.di.Haptics

/** Free-standing, equally spaced controls. Playback modes live in the inline Queue. */
@Composable
internal fun FullBleedFooter(
    lyricsOpen: Boolean,
    queueOpen: Boolean,
    output: OutputGlyph,
    onLyrics: () -> Unit,
    onOutput: () -> Unit,
    onQueue: () -> Unit,
    modifier: Modifier = Modifier,
    showPanels: Boolean = PlayerButtonsPref.on,
) {
    val outputLabel = stringResource(R.string.fullbleed_audio_output)
    val genericDevices = stringResource(R.string.immersive_player_devices)
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            if (showPanels) FooterButton(
                Icons.Rounded.Lyrics,
                stringResource(if (lyricsOpen) R.string.immersive_player_lyrics_close else R.string.immersive_player_lyrics),
                onLyrics, active = lyricsOpen,
            )
        }
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            FooterButton(output.icon, outputLabel, onOutput, status = output.description.takeUnless { it == genericDevices })
        }
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            if (showPanels) FooterButton(
                Icons.AutoMirrored.Rounded.QueueMusic,
                stringResource(if (queueOpen) R.string.immersive_player_queue_close else R.string.immersive_player_queue),
                onQueue, active = queueOpen,
            )
        }
    }
}

@Composable
private fun FooterButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    active: Boolean? = null,
    status: String? = null,
) {
    val tint = LocalPlayerTint.current.value
    val fluid = com.music.spotui.ui.look.rememberFluidMotion()
    val focus = if (fluid) androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (active == true) 1f else 0f,
        animationSpec = androidx.compose.animation.core.spring(dampingRatio = 0.9f, stiffness = 620f),
        label = "playerFooterFocus",
    ) else null
    val action: () -> Unit = { Haptics.click(); onClick() }
    val button = if (focus == null) Modifier
        .background(if (active == true) tint.copy(alpha = 0.20f) else Color.Transparent)
        .clickable(role = Role.Button, onClick = action)
    else Modifier
        .drawBehind { drawCircle(tint.copy(alpha = 0.20f * focus.value.coerceIn(0f, 1f))) }
        .clickable(interactionSource = null, indication = PlayerControlPress, role = Role.Button, onClick = action)
    Box(
        Modifier.size(48.dp).clip(CircleShape)
            .then(button)
            .semantics {
                contentDescription = label
                if (active != null) selected = active
                if (status != null) stateDescription = status
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = tint.copy(alpha = if (active == true) 1f else 0.82f),
            modifier = Modifier.size(25.dp).then(if (focus == null) Modifier else Modifier.graphicsLayer {
                scaleX = 1f + 0.06f * focus.value
                scaleY = scaleX
            }))
    }
}
