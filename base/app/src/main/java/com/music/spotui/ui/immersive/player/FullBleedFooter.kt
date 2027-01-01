/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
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
    val source = remember { MutableInteractionSource() }
    val focus = rememberLit(active == true)
    Box(
        Modifier.size(48.dp)
            .glassToggleDisc(source, focus)
            .clickable(
                interactionSource = source,
                indication = com.music.spotui.ui.components.FocusOnlyIndication,
                role = Role.Button,
            ) { Haptics.click(); onClick() }
            .semantics {
                contentDescription = label
                if (active != null) selected = active
                if (status != null) stateDescription = status
            },
        contentAlignment = Alignment.Center,
    ) {
        // The output glyph follows the route (phone, headphones, a speaker): it swaps, never blinks.
        com.music.spotui.ui.components.GlyphSwap(icon) { glyph ->
            Icon(glyph, contentDescription = null, tint = tint.copy(alpha = if (active == true) 1f else 0.82f),
                modifier = Modifier.size(25.dp).graphicsLayer {
                    scaleX = 1f + 0.06f * focus.value
                    scaleY = scaleX
                })
        }
    }
}
