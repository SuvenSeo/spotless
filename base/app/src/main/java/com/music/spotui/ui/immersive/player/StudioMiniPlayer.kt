/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.player

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import app.myspoti.engine.R
import com.music.spotui.ui.components.SongBlend
import com.music.spotui.ui.components.SongBlendCover
import com.music.spotui.ui.immersive.components.immersiveClickable
import com.music.spotui.ui.look.rememberReduceMotion
import com.music.spotui.ui.navigation.PlayerSheet

private val StudioCapsule = RoundedCornerShape(percent = 50)
private val StudioMiniArtwork = RoundedCornerShape(10.dp)
private val StudioEQ = Color(0xFFDD085F)

/** Draw into the existing mini player's shell: its VM, gestures, anchor and visibility are shared. */
@Composable
internal fun StudioMiniPlayerContent(
    modifier: Modifier = Modifier,
    coverModifier: Modifier = Modifier,
    title: String,
    artist: String,
    cover: String,
    playing: Boolean,
    buffering: Boolean,
    playbackRequested: Boolean,
    blend: SongBlend?,
    textAlpha: () -> Float = { 1f },
    /** The song under the finger: the cover and the words go aside, the next one's come in beside them. */
    swipe: TrackSwipe? = null,
    /** How far the song is, for the thin line along the bar's foot. */
    progress: FloatState? = null,
    onOpen: () -> Unit,
    onPrevious: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit,
) {
    BoxWithConstraints(
        modifier.fillMaxWidth().heightIn(min = 56.dp)
            .clip(StudioCapsule).background(StudioPlayerPaint.Capsule)
            .then(if (progress == null) Modifier else Modifier.miniProgressLine(progress, StudioPlayerPaint.OnCapsule, textAlpha))
            .testTag("studio_mini"),
    ) {
        val wide = maxWidth >= 345.dp
        val withPrev = maxWidth >= 272.dp
        val short = maxWidth < 225.dp
        val side = if (wide) 51.dp else if (short) 34.dp else 42.dp
        val description = stringResource(R.string.widget_queue_open_player)
        val previousLabel = stringResource(R.string.immersive_player_previous)
        val nextLabel = stringResource(R.string.immersive_player_next)
        val queueLabel = stringResource(R.string.player_half_show)
        val halfFits = rememberPlayerHalfFits()
        val gap = if (short) 6.dp else 11.dp
        Row(
            Modifier.fillMaxWidth().heightIn(min = if (wide) 84.dp else if (short) 56.dp else 64.dp)
                .padding(start = if (wide) 23.dp else if (short) 8.dp else 12.dp, end = if (wide) 6.dp else 1.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier.weight(1f).heightIn(min = 48.dp).testTag("studio_mini_open").semantics {
                        contentDescription = description
                        // The swipe along the bar, for those who do not see or cannot make it.
                        customActions = listOfNotNull(
                            CustomAccessibilityAction(previousLabel) { onPrevious(); true },
                            CustomAccessibilityAction(nextLabel) { onNext(); true },
                            CustomAccessibilityAction(queueLabel) { PlayerSheet.showHalf(); true }.takeIf { halfFits },
                        )
                    }
                    .immersiveClickable(onClick = onOpen, role = Role.Button),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (wide) {
                    StudioEqualizer(Modifier.size(17.dp, 19.dp), playing)
                    Spacer(Modifier.width(13.dp))
                }
                Box(Modifier.weight(1f).onSizeChanged { swipe?.stageWidth = it.width }.clipToBounds()) {
                Row(
                    Modifier.fillMaxWidth().graphicsLayer { translationX = swipe?.offset ?: 0f },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                Box(
                    Modifier.size(side).then(coverModifier)
                        .clip(StudioMiniArtwork).background(Color(0xFF454548)),
                ) {
                    PlayerCover(
                        url = cover, contentDescription = null, modifier = Modifier.fillMaxSize(),
                        skip = (swipe?.side ?: 0) != 0 || blend != null,
                    )
                    SongBlendCover(blend, Modifier.fillMaxSize())
                }
                Spacer(Modifier.width(gap))
                Column(
                    Modifier.weight(1f).padding(end = 3.dp, top = 6.dp, bottom = 6.dp)
                        .graphicsLayer { alpha = textAlpha().coerceIn(0f, 1f) * (swipe?.wordsAlpha() ?: 1f) },
                    verticalArrangement = Arrangement.Center,
                ) { StudioMiniWords(title, artist, short) }
                }
                if (swipe != null && swipe.side != 0) StudioMiniPeek(swipe, side, gap, short, Modifier.matchParentSize())
                }
            }
            if (withPrev) StudioButton(stringResource(R.string.immersive_player_previous), onPrevious) {
                StudioGlyphIcon(StudioGlyph.PREVIOUS, StudioPlayerPaint.OnCapsule, 20.dp)
            }
            StudioPlayButton(playing, buffering, playbackRequested, onTogglePlayPause, mini = true)
            StudioButton(stringResource(R.string.immersive_player_next), onNext, Modifier.testTag("studio_mini_next")) {
                StudioGlyphIcon(StudioGlyph.NEXT, StudioPlayerPaint.OnCapsule, 20.dp)
            }
        }
    }
}

@Composable
private fun StudioMiniWords(title: String, artist: String, short: Boolean) {
    Text(
        title, maxLines = 1, overflow = TextOverflow.Ellipsis,
        style = StudioPlayerPaint.Credits.copy(
            fontWeight = FontWeight.SemiBold, color = StudioPlayerPaint.OnCapsule,
            fontSize = (if (short) 12 else 14).sp, lineHeight = 18.sp,
        ),
    )
    if (artist.isNotBlank()) Text(
        artist, maxLines = 1, overflow = TextOverflow.Ellipsis,
        style = StudioPlayerPaint.Credits.copy(
            color = StudioPlayerPaint.CapsuleSecondary, fontSize = 12.sp, lineHeight = 16.sp,
        ),
    )
}

/** The neighbouring song in the bar, cover and words, coming in beside the one that goes. */
@Composable
private fun StudioMiniPeek(swipe: TrackSwipe, side: Dp, gap: Dp, short: Boolean, modifier: Modifier) {
    val song = swipe.peek ?: return
    Row(
        modifier.graphicsLayer {
            translationX = swipe.peekOffset()
            alpha = swipe.peekAlpha()
        }.clearAndSetSemantics {},
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TrackPeekCover(song, modifier = Modifier.size(side).clip(StudioMiniArtwork).background(Color(0xFF454548)))
        Spacer(Modifier.width(gap))
        Column(Modifier.weight(1f).padding(end = 3.dp), verticalArrangement = Arrangement.Center) {
            StudioMiniWords(song.title, song.singer, short)
        }
    }
}

private val StudioBarsUp = floatArrayOf(.50f, .90f, .65f)
private val StudioBarsDown = floatArrayOf(.30f, .71f, .49f)

/** The mark is a state glyph, not a promised visualization of the audio signal. */
@Composable
private fun StudioEqualizer(modifier: Modifier, playing: Boolean) {
    // The bars stand up as the song starts and sink as it stops, rather than switching.
    val up = animateFloatAsState(
        if (playing) 1f else 0f, if (rememberReduceMotion()) snap() else spring(dampingRatio = .62f, stiffness = 380f),
        label = "studioBars",
    )
    Canvas(modifier) {
        val bar = size.width * .17f
        val radius = CornerRadius(bar / 2f)
        for (i in 0..2) {
            val height = lerp(StudioBarsDown[i], StudioBarsUp[i], up.value) * size.height
            drawRoundRect(StudioEQ, Offset((size.width - 3 * bar - 2 * bar * .60f) / 2f + i * bar * 1.60f, size.height - height),
                Size(bar, height), radius)
        }
    }
}
