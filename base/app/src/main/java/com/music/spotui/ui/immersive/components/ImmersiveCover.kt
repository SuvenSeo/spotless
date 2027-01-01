/*
 * Adapted from BitChord (https://github.com/kushagrasinghx/BitChord), GPL-3.0-or-later,
 * sharedUi/src/jvmSharedMain/kotlin/com/music/bitchord/ui/components/Common.kt
 * (and app/src/main/java/com/music/bitchord/ui/components/CoverPlaceholder.kt) at edc1e6f. Modified for Myspoti, 2026-10.
 */
package com.music.spotui.ui.immersive.components

import android.graphics.drawable.Drawable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.bumptech.glide.integration.compose.CrossFade
import com.bumptech.glide.integration.compose.ExperimentalGlideComposeApi
import com.bumptech.glide.integration.compose.GlideImage
import com.bumptech.glide.load.DataSource
import com.bumptech.glide.load.engine.GlideException
import com.bumptech.glide.request.RequestListener
import com.bumptech.glide.request.target.Target
import com.music.spotui.data.Connection
import com.music.spotui.data.api.Api
import com.music.spotui.ui.components.spotifyImageUrl
import com.music.spotui.ui.immersive.ImmersiveIdentity
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.look.rememberReduceMotion
import kotlinx.coroutines.flow.first

/**
 * Covers load at [com.bumptech.glide.Priority.LOW]: they are the bulk of every list, and a cover
 * that is on screen is still less urgent than the player's artwork. Remembered per cover because
 * Glide's Compose image remembers its request builder by the transform's identity: a fresh lambda
 * per composition built a new builder, and re-ran the request, on every recomposition of a row.
 */
private fun coverRequest(onFailed: () -> Unit): (com.bumptech.glide.RequestBuilder<Drawable>) -> com.bumptech.glide.RequestBuilder<Drawable> = {
    it.priority(com.bumptech.glide.Priority.LOW).addListener(object : RequestListener<Drawable> {
        override fun onLoadFailed(e: GlideException?, model: Any?, target: Target<Drawable>, isFirstResource: Boolean): Boolean {
            onFailed()
            return false
        }
        override fun onResourceReady(resource: Drawable, model: Any, target: Target<Drawable>?, dataSource: DataSource, isFirstResource: Boolean) = false
    })
}

/** The hairline every cover carries, so a cover with light edges does not dissolve into the page. */
fun Modifier.immersiveThumbnailBorder(shape: Shape): Modifier =
    this.border(width = 1.dp, color = Immersive.ArtworkEdge, shape = shape)

/**
 * A cover (album, playlist, artist, show) from [url], clipped to [shape] with the thumbnail
 * hairline and a [Immersive.Raised] fill that shows while it loads. [url] may be a
 * `spotify:image:` uri (see `spotifyImageUrl`); null or blank draws [placeholderIcon] instead.
 *
 * The size comes from [modifier]: `ImmersiveCover(url, Modifier.size(52.dp))`,
 * `Modifier.fillMaxWidth().aspectRatio(1f)`. Use `CircleShape` for artists.
 *
 * @param previewUrl for a page's one large cover: the picture already on screen (the tapped card's),
 * held under [url] so a change to the bigger one never shows the empty plate in between.
 * @param fade the cover fades in when it has to be fetched. Only for a page's large cover, never a row's.
 */
@OptIn(ExperimentalGlideComposeApi::class)
@Composable
fun ImmersiveCover(
    url: String?,
    modifier: Modifier = Modifier,
    shape: Shape = Immersive.CoverMedium,
    contentDescription: String? = null,
    border: Boolean = true,
    placeholderIcon: ImageVector = Icons.Rounded.MusicNote,
    previewUrl: String? = null,
    fade: Boolean = false,
) {
    val model = spotifyImageUrl(url)
    val preview = spotifyImageUrl(previewUrl)
    Box(
        modifier = modifier
            .clip(shape)
            .background(Immersive.Raised)
            .then(if (border) Modifier.immersiveThumbnailBorder(shape) else Modifier),
    ) {
        if (model == null) {
            ImmersiveCoverPlaceholder(icon = placeholderIcon, modifier = Modifier.fillMaxSize())
        } else {
            // The built-in shortcut points to remote art even when Home is offline.
            // Keep its own sleeve underneath the existing request, never over real art.
            if (model == Api.HomeCache.LIKED_COVER) {
                Box(Modifier.matchParentSize().background(ImmersiveIdentity.LikedSleeve),
                    contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Favorite, contentDescription = null,
                        tint = Color.White, modifier = Modifier.fillMaxSize(.44f))
                }
            }
            // A cover that could not be had shows the placeholder, not an empty plate, and is asked
            // for again when the network returns.
            var failed by remember(model) { mutableStateOf(false) }
            var attempt by remember(model) { mutableIntStateOf(0) }
            val request = remember(model, attempt) { coverRequest { failed = true } }
            // Composed from the start, also while it is the same picture: one added at the change
            // would itself need a frame to arrive.
            if (preview != null) GlideImage(
                model = preview,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
            )
            if (failed) {
                if (preview == null && model != Api.HomeCache.LIKED_COVER) ImmersiveCoverPlaceholder(icon = placeholderIcon, modifier = Modifier.matchParentSize())
                LaunchedEffect(model) {
                    var wasDown = Connection.offline
                    snapshotFlow { Connection.offline }.first { down -> (!down && wasDown).also { if (down) wasDown = true } }
                    failed = false
                    attempt++
                }
            }
            GlideImage(
                model = model,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                // No crossfade unless asked for: this is the cover under thirty lists and grids, and a crossfade
                // per resolving row means an animator per row across every fling. Rows are short-
                // lived and their covers are cached, so the fade bought nothing but frame time.
                modifier = Modifier.fillMaxSize(),
                transition = if (fade && !rememberReduceMotion()) CrossFade else null,
                requestBuilderTransform = request,
            )
        }
    }
}

/**
 * What stands in for a cover that is not there: a playlist with nothing on it yet, an album whose
 * files carry no picture. A soft diagonal gradient off [base] with a glyph for what the thing is.
 * Callers draw it behind the image, so a cover that loads late simply covers it.
 */
@Composable
fun ImmersiveCoverPlaceholder(
    icon: ImageVector,
    modifier: Modifier = Modifier,
    base: Color = Immersive.Raised,
    tint: Color = Immersive.Text,
    /** The glyph's share of the tile. */
    iconFraction: Float = 0.36f,
) {
    Box(
        modifier = modifier.background(Brush.linearGradient(listOf(lerp(base, tint, 0.16f), base))),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint.copy(alpha = 0.6f),
            modifier = Modifier.fillMaxSize(iconFraction),
        )
    }
}

/**
 * Three bars dancing on a dark plate, laid over a cover to mark the song that is playing.
 * The plate is a fixed square so only the bars move.
 */
@Composable
fun ImmersivePlayingBars(modifier: Modifier = Modifier) {
    val stationary = rememberReduceMotion() || com.music.spotui.ui.navigation.PlayerSheet.covering.value
    // One clock per playing marker, not one per bar. A fully covering player
    // or reduced motion removes the transition rather than just hiding it.
    val transition = if (stationary) null else rememberInfiniteTransition(label = "immersive playing bars")
    val barHeights = listOf(0.38f, 0.78f, 0.52f).mapIndexed { index, minimum ->
        // Under "reduce motion" the bars rest at their low mark instead of dancing.
        if (transition == null) return@mapIndexed ({ minimum })
        val height = transition.animateFloat(
            initialValue = minimum,
            targetValue = 1f - (index * 0.12f),
            animationSpec = infiniteRepeatable(
                animation = keyframes {
                    durationMillis = 520 + index * 130
                    minimum at 0
                    1f at (260 + index * 50)
                    minimum at durationMillis
                },
                repeatMode = RepeatMode.Reverse,
            ),
            label = "immersive playing bar height $index",
        )
        ({ height.value })
    }
    Box(
        modifier = modifier
            .size(24.dp)
            // Its own layer: the dance repaints this 24 dp plate every frame, and without a layer
            // of its own every frame of it also re-records the whole page the card sits in (the
            // page recording the bars' glass samples), for as long as a song plays.
            .graphicsLayer()
            .clip(RoundedCornerShape(6.dp))
            .background(Immersive.Scrim.copy(alpha = 0.52f)),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier.height(14.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            barHeights.forEach { height ->
                Box(
                    Modifier
                        .width(3.dp)
                        .height(14.dp)
                        // Drawn at its height from the bottom: the dance does not relayout (and
                        // recompose) the bars sixty times a second, and the corners stay round.
                        .drawBehind {
                            val barHeight = size.height * height()
                            drawRoundRect(
                                color = Immersive.OnArtwork,
                                topLeft = Offset(0f, size.height - barHeight),
                                size = Size(size.width, barHeight),
                                cornerRadius = CornerRadius(2.dp.toPx()),
                            )
                        },
                )
            }
        }
    }
}
