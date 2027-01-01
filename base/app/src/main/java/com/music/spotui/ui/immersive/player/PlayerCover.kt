/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.player

import android.graphics.drawable.Drawable
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import app.myspoti.engine.R
import com.bumptech.glide.integration.compose.CrossFade
import com.bumptech.glide.integration.compose.ExperimentalGlideComposeApi
import com.bumptech.glide.integration.compose.GlideImage
import com.bumptech.glide.integration.compose.RequestBuilderTransform
import com.bumptech.glide.integration.compose.placeholder
import com.bumptech.glide.load.DataSource
import com.bumptech.glide.load.engine.GlideException
import com.bumptech.glide.request.RequestListener
import com.bumptech.glide.request.target.Target
import com.music.spotui.ui.look.rememberReduceMotion
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** How long the old cover waits for the new one; longer, and it would be naming the wrong song. */
private const val COVER_WAIT_MS = 1_200L

/** One cover dissolving into the next. */
private const val COVER_DISSOLVE_MS = 280

/** The size the original sleeve is decoded at while a larger one is on its way. */
private const val COVER_THUMB_PX = 640

private data class CoverPicture(val url: String, val decodePx: Int?)

/** What lies over the image while it changes, and the last picture that came in under it. */
@Stable
private class CoverHandOver(first: CoverPicture) : RequestListener<Drawable> {
    /** The picture over the image: the one it showed before. The same as the image's own at rest. */
    var held by mutableStateOf(first)

    /** What the image was asked to show last. */
    var asked = first

    /** The last address that loaded, or failed: either way there is nothing more to wait for. */
    var arrived by mutableStateOf("")
        private set

    val fade = Animatable(1f)

    fun covers(url: String): Boolean = held.url.isNotBlank() && held.url != url

    override fun onLoadFailed(e: GlideException?, model: Any?, target: Target<Drawable>, isFirstResource: Boolean): Boolean {
        arrived = model?.toString().orEmpty()
        return false
    }

    override fun onResourceReady(resource: Drawable, model: Any, target: Target<Drawable>?, dataSource: DataSource, isFirstResource: Boolean): Boolean {
        arrived = model.toString()
        return false
    }
}

/**
 * The cover of the song that plays, for every player. The image empties itself the moment it is given
 * another address, so a tap on Next, and even the same sleeve coming back from a catalogue at a larger
 * size, used to show a hole and then a hard cut. Here the cover that was on screen stays over it until
 * the next one has loaded, then dissolves into it.
 *
 * Give it a Box of its own: the two pictures lie over each other, both with [modifier].
 *
 * @param fallbackUrl the original sleeve, shown while [url] loads and kept if it cannot be had.
 * @param skip something else carries the change: a swipe lands the next cover itself, a crossfade
 * dissolves the old one.
 * @param placeholders the app's own sleeve while nothing has loaded, and for a cover that cannot be.
 */
@OptIn(ExperimentalGlideComposeApi::class)
@Composable
internal fun PlayerCover(
    url: String,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    fallbackUrl: String = "",
    decodePx: Int? = null,
    skip: Boolean = false,
    placeholders: Boolean = true,
    contentScale: ContentScale = ContentScale.Crop,
) {
    val still = rememberReduceMotion()
    val hand = remember { CoverHandOver(CoverPicture(url, decodePx)) }
    val fallback = fallbackUrl.takeIf { it.isNotBlank() && it != url }
    // Remembered: Glide keeps its request by this function's identity, so a fresh lambda per
    // composition would run the request again on every recomposition.
    val request = remember(hand, fallback, decodePx) {
        val sized: RequestBuilderTransform<Drawable> = { builder ->
            val asked = builder.addListener(hand)
            if (decodePx != null) asked.override(decodePx)
            if (fallback != null) {
                val original = asked.clone().load(fallback).override(COVER_THUMB_PX)
                asked.thumbnail(original)
                asked.error(original.clone())
            }
            asked
        }
        sized
    }
    LaunchedEffect(url, decodePx, skip) {
        val next = CoverPicture(url, decodePx)
        val before = hand.asked
        hand.asked = next
        if (!skip && url.isNotBlank() && hand.covers(url)) {
            // Skipped again in the middle of a dissolve: the one that had already come in is held now.
            if (before.url != url && hand.fade.value < 1f) hand.held = before
            hand.fade.snapTo(1f)
            withTimeoutOrNull(COVER_WAIT_MS) { snapshotFlow { hand.arrived }.first { it == url || it == fallback } }
            if (!still) hand.fade.animateTo(0f, tween(COVER_DISSOLVE_MS))
        }
        hand.held = next
        hand.fade.snapTo(1f)
    }
    val covered = hand.covers(url)
    GlideImage(
        model = url.takeIf { it.isNotBlank() },
        contentDescription = contentDescription,
        contentScale = contentScale,
        // Solid under the old cover: two pictures both half there would let the page through.
        transition = if (still || covered) null else CrossFade,
        loading = if (placeholders) placeholder(R.drawable.placeholder) else null,
        failure = if (placeholders) placeholder(R.drawable.placeholder) else null,
        modifier = modifier,
        requestBuilderTransform = request,
    )
    // Always there, so its picture is ready the moment it is needed; the two share one bitmap, and at
    // rest its layer is fully clear and not drawn.
    val held = hand.held
    val heldRequest = remember(held.decodePx) {
        val sized: RequestBuilderTransform<Drawable> = { if (held.decodePx == null) it else it.override(held.decodePx) }
        sized
    }
    GlideImage(
        model = held.url.takeIf { it.isNotBlank() },
        contentDescription = null,
        contentScale = contentScale,
        modifier = Modifier.graphicsLayer { alpha = if (covered) hand.fade.value else 0f }.then(modifier),
        requestBuilderTransform = heldRequest,
    )
}
