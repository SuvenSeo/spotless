/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.bumptech.glide.integration.compose.ExperimentalGlideComposeApi
import com.bumptech.glide.integration.compose.GlideImage
import com.music.spotui.data.preferences.Transparency
import com.music.spotui.data.preferences.TransparencyPref
import com.music.spotui.ui.components.spotifyImageUrl
import com.music.spotui.ui.immersive.Immersive

internal val ArtistHeroTextShadow = Shadow(Color.Black.copy(alpha = 0.72f), Offset(0f, 1f), 5f)

/** The photo follows the actual label, optional rank and action-row height in the same lazy item.
 * There is one image draw (two when it was opened from another picture): no blurred copy, offscreen
 * mask or independently scrolling tail. */
@OptIn(ExperimentalGlideComposeApi::class)
@Composable
internal fun ArtistFullBleedHero(
    imageUrl: String?,
    tint: Color,
    page: Color = Immersive.Page.compositeOver(Color.Black),
    /** The page's colour while it cross-fades, read while drawing; null when it is just [page]. */
    livePage: (() -> Color)? = null,
    artworkModifier: Modifier = Modifier,
    /** The picture the page was opened from, held under the photo until the photo has loaded. */
    arrivalUrl: String? = null,
    arrivalModifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val arrival = spotifyImageUrl(arrivalUrl)
    val model = spotifyImageUrl(imageUrl)
    ArtistHeroFrame(tint, page, artwork = {
        if (arrival != null) GlideImage(
            model = arrival, contentDescription = null,
            contentScale = ContentScale.Crop, alignment = Alignment.TopCenter,
            modifier = Modifier.matchParentSize().then(arrivalModifier),
        )
        if (model != null) GlideImage(
            model = model, contentDescription = null,
            contentScale = ContentScale.Crop, alignment = Alignment.TopCenter,
            modifier = Modifier.matchParentSize().then(artworkModifier),
        )
    }, livePage = livePage, content = content)
}

@Composable
internal fun ArtistHeroFrame(
    tint: Color,
    page: Color = Immersive.Page.compositeOver(Color.Black),
    artwork: @Composable BoxScope.() -> Unit,
    livePage: (() -> Color)? = null,
    content: @Composable () -> Unit,
) {
    val light = Immersive.light
    // A neutral veil helps type over highlights and does not brighten back up into the feather.
    val veil = if (light) Color.White else Color.Black
    val ground = livePage ?: { page }
    Box(Modifier.fillMaxWidth().drawBehind { drawRect(lerp(ground(), tint, if (light) .14f else .30f)) }) {
        artwork()
        Box(Modifier.matchParentSize().drawWithCache {
            val scrim = Brush.verticalGradient(
                0f to Color.Black.copy(alpha = .22f), .20f to Color.Transparent, .47f to Color.Transparent,
                .65f to veil.copy(alpha = if (light) .74f else .57f),
                1f to veil.copy(alpha = if (light) .74f else .57f),
            )
            // Finish *inside* the photo; its last rows can contain a scan border or a bright
            // stripe. The same opaque page color then carries across the lazy-item boundary.
            // Quintic smootherstep has zero slope at both ends; sampled once per draw cache.
            val foot = ground()
            val feather = Brush.verticalGradient(
                *Array(25) { index ->
                    val t = index / 24f
                    val alpha = t * t * t * (t * (t * 6f - 15f) + 10f)
                    t to foot.copy(alpha = alpha)
                },
                startY = size.height - minOf(40.dp.toPx(), size.height * .105f),
                endY = size.height - minOf(12.dp.toPx(), size.height * .03f),
            )
            onDrawBehind { drawRect(scrim); drawRect(feather) }
        })
        Column(Modifier.fillMaxWidth()) { content() }
    }
}

/** Local to the two artist side buttons. A sampled tint over the actual photo, not a second GPU blur.
 * The system's reduce-transparency choice remains an opaque plate. */
@Composable
internal fun artistHeroControlPlate(tint: Color): Modifier {
    val theme = TransparencyPref.current
    val light = Immersive.light
    val base = if (light) Color.White else Color(0xFF19191B)
    val fill = when (theme) {
        Transparency.SOLID -> Immersive.Raised
        Transparency.FROSTED -> lerp(base, tint, .12f).copy(alpha = .88f)
        Transparency.GLASS -> lerp(base, tint, .18f).copy(alpha = if (light) .78f else .68f)
    }
    return Modifier.background(fill, CircleShape)
        .border(1.dp, (if (light) Color.Black else Color.White).copy(alpha = if (light) .16f else .21f), CircleShape)
}
