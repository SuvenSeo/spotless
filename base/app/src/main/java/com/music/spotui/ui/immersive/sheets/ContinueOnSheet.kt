/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.sheets

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.myspoti.engine.R
import com.music.spotui.handoff.ContinueOn
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.components.ImmersiveButton

/** A song handed over by another device: it plays here only after a tap. */
@Composable
internal fun ContinueOnHost() {
    val waiting by ContinueOn.pending.collectAsStateWithLifecycle()
    val point = waiting ?: return
    val close = { ContinueOn.pending.value = null }
    ImmersiveSheet(onDismiss = close) {
        ImmersiveSheetTitle(stringResource(R.string.outside_continue_title))
        val minutes = (point.positionMs / 60_000L).toInt()
        val seconds = (point.positionMs / 1_000L % 60).toInt()
        val song = listOf(point.title, point.artist).filter { it.isNotBlank() }.joinToString(" · ")
        Text(
            if (song.isBlank()) stringResource(R.string.outside_continue_unnamed, minutes, seconds)
            else stringResource(R.string.outside_continue_song, song, minutes, seconds),
            style = Immersive.Body, modifier = Modifier.padding(horizontal = 22.dp),
        )
        Column(Modifier.padding(horizontal = 22.dp, vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            ImmersiveButton(stringResource(R.string.outside_continue_play), modifier = Modifier.fillMaxWidth(), filled = true, onClick = {
                close()
                ContinueOn.play(point)
            })
            ImmersiveButton(stringResource(R.string.outside_continue_not_now), onClick = close, modifier = Modifier.fillMaxWidth())
        }
    }
}
