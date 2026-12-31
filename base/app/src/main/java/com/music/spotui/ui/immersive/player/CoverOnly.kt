/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.player

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.myspoti.engine.R
import com.music.spotui.di.SongPlayer
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.look.rememberReduceMotion
import com.music.spotui.ui.screens.playingFromLabels
import kotlinx.coroutines.delay

private const val COVER_ONLY_PROGRESS_MS = 500L
private const val COVER_ONLY_FADE_MS = 260

/** The cover standing alone, as the player hands it to its arrangement on its side. */
internal class CoverOnly(val enabled: Boolean, val on: Boolean, val away: State<Float>, val set: (Boolean) -> Unit)

/** False while the player is still opening: a second tap on the mini lands on the cover. */
@Composable
internal fun rememberCoverReady(): Boolean {
    val dock = LocalFluidPlayerDock.current
    val ready by remember(dock) { derivedStateOf { (dock?.controlsOpacity() ?: 1f) >= 0.99f } }
    return ready
}

/** How far the controls are put away for the cover (0 all there, 1 gone). Read while drawing. */
@Composable
internal fun rememberCoverOnly(on: Boolean): State<Float> = animateFloatAsState(
    if (on) 1f else 0f,
    if (rememberReduceMotion()) snap() else tween(COVER_ONLY_FADE_MS),
    label = "coverOnly",
)

/** A tap on the whole cover puts the controls away, and another brings them back. */
@Composable
internal fun Modifier.coverOnlyTap(enabled: Boolean, on: Boolean, onToggle: () -> Unit): Modifier = clickable(
    interactionSource = remember { MutableInteractionSource() },
    indication = com.music.spotui.ui.components.FocusOnlyIndication,
    enabled = enabled,
    onClickLabel = stringResource(if (on) R.string.player_controls_show else R.string.player_controls_hide),
    role = Role.Button,
    onClick = onToggle,
)

/** Over controls that are out of sight: none is pressed unseen, and a tap brings them back. */
@Composable
internal fun BoxScope.CoverOnlyShield(onShow: () -> Unit) {
    val label = stringResource(R.string.player_controls_show)
    Box(
        Modifier.matchParentSize().semantics { contentDescription = label }.clickable(
            interactionSource = remember { MutableInteractionSource() }, indication = null,
            role = Role.Button, onClick = onShow,
        ),
    )
}

/** Controls that go away for the cover. With [state], the thin line and the source stay in their place. */
@Composable
internal fun CoverOnlyArea(
    cover: CoverOnly,
    modifier: Modifier = Modifier,
    state: ImmersivePlayerState? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Box(modifier) {
        Column(Modifier.fillMaxWidth().graphicsLayer { alpha = 1f - cover.away.value }, content = content)
        if (state != null) CoverOnlyFoot(state, cover.on, cover.away, 0.dp, top = 8.dp, gap = 8.dp) { cover.set(false) }
        else if (cover.on) CoverOnlyShield { cover.set(false) }
    }
}

/**
 * What stays in the controls' place while only the cover is up: where the music plays from, and a
 * thin line for how far it is. It lies over the controls and takes their touches, so none of them
 * is pressed unseen; a tap anywhere on it brings them back.
 */
@Composable
internal fun BoxScope.CoverOnlyFoot(
    state: ImmersivePlayerState,
    on: Boolean,
    away: State<Float>,
    gutter: Dp,
    top: Dp = 22.dp,
    gap: Dp = 18.dp,
    ink: Color = Immersive.OnArtwork,
    fromStyle: TextStyle = Immersive.Caption,
    nameStyle: TextStyle = Immersive.Subhead,
    onShow: () -> Unit,
) {
    val drawn by remember(away) { derivedStateOf { away.value > 0.01f } }
    if (!on && !drawn) return
    val latest by rememberUpdatedState(state)
    val progress = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        while (true) {
            val length = latest.durationMs
            progress.floatValue = if (length > 0L) (latest.positionMs().toFloat() / length).coerceIn(0f, 1f) else 0f
            delay(COVER_ONLY_PROGRESS_MS)
        }
    }
    val (from, name) = playingFromLabels(SongPlayer.nowPlaying.value, "")
    val tint = LocalPlayerTint.current
    val quiet = LocalPlayerQuiet.current
    Box(
        Modifier.matchParentSize()
            .then(
                if (on) Modifier.clickable(
                    interactionSource = remember { MutableInteractionSource() }, indication = com.music.spotui.ui.components.FocusOnlyIndication,
                    onClickLabel = stringResource(R.string.player_controls_show), role = Role.Button, onClick = onShow,
                ) else Modifier,
            )
            .graphicsLayer { alpha = away.value }
            .padding(horizontal = gutter),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(Modifier.fillMaxWidth(), Arrangement.Top, Alignment.CenterHorizontally) {
            Spacer(Modifier.height(top))
            Box(
                Modifier.fillMaxWidth().height(3.dp).drawBehind {
                    val y = size.height / 2f
                    val inset = size.height / 2f
                    val reach = size.width - 2f * inset
                    if (reach <= 0f) return@drawBehind
                    drawLine(ink.copy(alpha = 0.22f), Offset(inset, y), Offset(inset + reach, y), size.height, StrokeCap.Round)
                    val share = progress.floatValue
                    if (share > 0f) drawLine(ink.copy(alpha = 0.90f), Offset(inset, y), Offset(inset + reach * share, y), size.height, StrokeCap.Round)
                },
            )
            Spacer(Modifier.height(gap))
            Text(
                text = from,
                style = fromStyle,
                color = ColorProducer { tint.value.copy(alpha = quiet) },
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (name.isNotBlank()) Text(
                text = name,
                style = nameStyle,
                color = ColorProducer { tint.value },
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
