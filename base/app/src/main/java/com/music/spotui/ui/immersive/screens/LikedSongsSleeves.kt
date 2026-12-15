/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.key
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import com.music.spotui.di.rememberSpotlessHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import app.myspoti.engine.R
import com.bumptech.glide.integration.compose.ExperimentalGlideComposeApi
import com.bumptech.glide.integration.compose.GlideImage
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.ui.components.spotifyImageUrl
import com.music.spotui.ui.look.rememberReduceMotion
import kotlinx.coroutines.flow.first

internal fun usesEditorialCollection(type: String, apple: Boolean) =
    apple && (type == "album" || type == "playlist" || type == "liked")

/** Follow the collection's original order, independent of user sort and Find. */
internal fun likedSleeveCovers(tracks: List<SongsModel>): List<String> = buildList {
    val albums = HashSet<String>()
    for (track in tracks) {
        val cover = spotifyImageUrl(track.coverUri.trim()) ?: continue
        if (cover in this || (track.albumId.isNotBlank() && !albums.add(track.albumId))) continue
        add(cover)
        if (size == 3) break
    }
}

internal fun likedSongsPagePalette(light: Boolean) = if (light) {
    EditorialArtworkColor(Color(0xFFF6F6F4), Color(0xFF151617))
} else {
    EditorialArtworkColor(Color(0xFF0E1011), Color(0xFFF7F7F7))
}

private val SleeveEasing = CubicBezierEasing(.18f, .78f, .24f, 1f)

@Composable
internal fun LikedSongsSleeves(
    covers: List<String>,
    ground: Color,
    coverTint: Color?,
    settled: Boolean,
    introPlayed: Boolean,
    onIntroPlayed: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val reduceMotion = rememberReduceMotion()
    val open = remember { Animatable(if (!introPlayed && !reduceMotion) .25f else 1f) }
    LaunchedEffect(settled, reduceMotion, covers.size) {
        if (settled && covers.size > 1 && !introPlayed) {
            if (reduceMotion) open.snapTo(1f) else open.animateTo(1f, tween(500, easing = SleeveEasing))
            onIntroPlayed()
        } else if (reduceMotion || introPlayed) {
            open.snapTo(1f)
        }
    }

    // Local artwork interaction only. Neither the queue nor the ordering of the track list changes.
    var front by remember(covers) { mutableIntStateOf(0) }
    val handoff = remember(covers) { Animatable(1f) }
    val turns = remember(covers) { SleeveTurns() }
    val haptics = rememberSpotlessHapticFeedback()
    LaunchedEffect(turns, reduceMotion) {
        handoff.snapTo(1f)
        if (covers.size < 2) return@LaunchedEffect
        while (true) {
            val direction = turns.nextAfter {
                if (!reduceMotion) snapshotFlow { open.value }.first { it >= .95f }
            }
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            if (!reduceMotion) handoff.animateTo(.48f, tween(100))
            front = (front + direction + covers.size) % covers.size
            if (!reduceMotion) handoff.animateTo(1f, tween(260, easing = SleeveEasing))
        }
    }

    // Keep the held offset in the layer, not in the composition or a new animation per
    // pointer sample. On re-grab, continue from the return animation's position.
    val dragLimit = with(LocalDensity.current) { 56.dp.toPx() }
    val release = remember(covers, reduceMotion) { Animatable(0f) }
    var held by remember(release) { mutableStateOf(false) }
    var pickup by remember(release) { mutableFloatStateOf(0f) }
    var drag by remember(release) { mutableFloatStateOf(0f) }
    fun dragOffset() = when {
        reduceMotion -> 0f
        held -> (pickup + drag).coerceIn(-dragLimit, dragLimit)
        else -> release.value
    }
    val dragState = rememberDraggableState { delta -> drag = (drag + delta).coerceIn(-dragLimit, dragLimit) }
    val stackLabel = stringResource(R.string.liked_sleeve_label)
    val position = stringResource(R.string.liked_sleeve_position, front + 1, covers.size)
    val action = if (covers.size > 1) Modifier
        .semantics {
            contentDescription = stackLabel
            stateDescription = position
        }
        .clickable(
            interactionSource = null, indication = null, role = Role.Button,
            onClickLabel = stringResource(R.string.liked_sleeve_next_cover),
            onClick = { turns.offer(1) },
        )
        .draggable(
            state = dragState,
            orientation = Orientation.Horizontal,
            onDragStarted = {
                release.stop()
                pickup = release.value
                drag = 0f
                held = true
            },
            onDragStopped = { velocity ->
                val direction = sleeveSwipe(drag, velocity, dragLimit)
                release.snapTo(dragOffset())
                held = false
                drag = 0f
                turns.offer(direction)
                if (!reduceMotion) release.animateTo(0f, tween(180, easing = SleeveEasing))
            },
        )
        else Modifier
    BoxWithConstraints(modifier.then(action), contentAlignment = Alignment.Center) {
        val frontSize = minOf(maxWidth * .48f, maxHeight * .68f)
        val spread = with(LocalDensity.current) { (frontSize * .43f).toPx() }
        val drop = with(LocalDensity.current) { (frontSize * .15f).toPx() }
        val centerY = with(LocalDensity.current) { (maxHeight * -.045f).toPx() }
        val haloRadius = with(LocalDensity.current) { (frontSize * .98f).toPx() }
        if (coverTint != null) Box(Modifier.fillMaxSize().drawBehind {
            if (haloRadius > 0f) drawRect(Brush.radialGradient(
                0f to coverTint.copy(alpha = .37f),
                .50f to coverTint.copy(alpha = .22f),
                1f to Color.Transparent,
                center = center + Offset(0f, centerY),
                radius = haloRadius,
            ))
        })
        // Keep each image at its full target size and in its own keyed composition as
        // it moves between slots; never reload an image into the next slot mid-turn.
        val count = covers.size.coerceAtLeast(1)
        for (order in 1..count) {
            val slot = order % count // draw front last, immediately below the heart
            val url = covers.getOrNull((front + slot) % count)
            key(url) {
                val side by animateFloatAsState(
                    targetValue = when (slot) { 0 -> 0f; 1 -> -1f; else -> 1f },
                    animationSpec = if (reduceMotion) snap() else tween(250, easing = SleeveEasing),
                    label = "sleeve lane",
                )
                val depth by animateFloatAsState(
                    targetValue = if (slot == 0) 0f else 1f,
                    animationSpec = if (reduceMotion) snap() else tween(250, easing = SleeveEasing),
                    label = "sleeve depth",
                )
                SleeveCard(url, ground, Modifier.size(frontSize).graphicsLayer {
                    val fan = open.value * handoff.value
                    val dx = dragOffset()
                    val foreground = 1f - depth
                    translationX = side * spread * fan + dx * (.12f + .09f * foreground)
                    translationY = centerY + drop * (depth * fan + foreground * .28f * (1f - open.value))
                    val scale = depth * .79f + foreground * (.82f + .18f * handoff.value)
                    scaleX = scale
                    scaleY = scale
                    rotationZ = side * 12.5f * fan + foreground * dx / dragLimit * 4f
                    alpha = depth * .86f + foreground * (.35f + .65f * handoff.value)
                })
            }
        }
        if (covers.isNotEmpty()) {
            val badgeSize = (frontSize * .22f).coerceIn(32.dp, 46.dp)
            val badgeX = with(LocalDensity.current) { (frontSize * .46f).toPx() }
            val badgeY = with(LocalDensity.current) { (frontSize * .44f).toPx() }
            Box(
                Modifier.size(badgeSize).graphicsLayer {
                    translationX = badgeX + dragOffset() * .21f
                    translationY = centerY + badgeY
                    alpha = if (covers.size == 1) 1f else open.value
                }
                    .shadow(8.dp, CircleShape)
                    .clip(CircleShape)
                    .background(Brush.linearGradient(listOf(Color(0xFF77716F), Color(0xFF2E282B))))
                    .border(1.dp, Color.White.copy(alpha = .43f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Favorite, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
            }
        }
    }
}

@OptIn(ExperimentalGlideComposeApi::class)
@Composable
private fun SleeveCard(url: String?, ground: Color, modifier: Modifier) {
    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier.shadow(14.dp, shape).clip(shape)
            .background(Brush.linearGradient(
                listOf(lerp(ground, Color(0xFF657E70), .56f), lerp(ground, Color(0xFF10271C), .72f)),
                start = Offset.Zero,
            )),
        contentAlignment = Alignment.Center,
    ) {
        // Under the image, so it survives offline/cache misses without an empty black card.
        Icon(Icons.Rounded.Favorite, contentDescription = null, tint = Color.White.copy(alpha = .84f), modifier = Modifier.fillMaxSize(.26f))
        if (url != null) GlideImage(model = url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        Box(Modifier.matchParentSize().border(1.dp, Color.White.copy(alpha = .24f), shape))
    }
}
