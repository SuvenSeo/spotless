package com.music.spotui.di

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.palette.graphics.Palette
import com.bumptech.glide.Glide
import com.bumptech.glide.request.target.CustomTarget
import com.bumptech.glide.request.transition.Transition
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

/**
 * Side of the cover decode for colours and the mesh gradient. Glide keys its decodes on the size,
 * so one size means the cover is decoded once for both.
 */
const val COVER_DECODE_PX = 128

class Palette {
    companion object {
        /** The tint when a cover gives none (none loaded). */
        val NEUTRAL = Color(0xFF2A2A2A)
        // Cover colours already computed (process-wide): a screen opening on a known
        // cover gets its colour in the first frame instead of popping in afterwards.
        private val colors = java.util.Collections.synchronizedMap(object : java.util.LinkedHashMap<String, Color>(64, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Color>?) = size > 200
        })
        /** The tint a screen opens on: the server's when already read, else the local colour, else none. */
        fun cachedSecond(imageUrl: String): Color? = ServerTints.cached(imageUrl)?.second ?: colors["2|$imageUrl"]
        fun cachedFirst(imageUrl: String): Color? = ServerTints.cached(imageUrl)?.first ?: colors["1|$imageUrl"]

        /**
         * [imageUrl]'s first colour: white text and icons read on it. Null when there is no cover
         * to read.
         *
         * Suspends until the colour is answered for *this* cover. A caller waiting in a
         * `LaunchedEffect(songCoverUri)` is cancelled the moment the song changes, which cancels
         * the decode with it: the colour of a song skipped past can no longer land on the next
         * one's screen.
         */
        suspend fun firstColor(context: Context, imageUrl: String): Color? =
            coverColor(context, imageUrl, "1", null, Tint::first) { palette ->
                palette.firstCoverSwatch()?.let { readableUnderWhite(Color(it or (0xFF shl 24))) }
            }

        /**
         * [imageUrl]'s second colour: the page's own ground. Null when there is no cover to read.
         * Suspends and cancels as [firstColor] does.
         */
        suspend fun secondColor(context: Context, imageUrl: String): Color? =
            coverColor(context, imageUrl, "2", 50, Tint::second) { palette ->
                palette.secondCoverSwatch()?.let { Color(it or (0xFF shl 24)) }
            }

        /**
         * One slot's colour: the server's when it has answered, else the one already read, else the
         * cover itself. The cover is decoded on the application context, so a screen closing
         * mid-read no longer takes the colour with it: it still reaches the cache for the next
         * screen that opens on it.
         */
        private suspend fun coverColor(
            context: Context,
            imageUrl: String,
            slot: String,
            scaleTo: Int?,
            of: (Tint) -> Color,
            swatch: (Palette) -> Color?,
        ): Color? {
            if (imageUrl.isBlank()) return null
            val key = "$slot|$imageUrl"
            ServerTints.cached(imageUrl)?.let { return of(it) }
            // Asked alongside the read: the screen paints the local colour now, and the server's is
            // in the cache for the next screen on this cover (a slow answer never leaves it grey).
            if (!ServerTints.known(imageUrl)) ServerTints.request(imageUrl) { tint -> tint?.let { colors[key] = of(it) } }
            colors[key]?.let { return it }
            val bitmap = bitmapOf(context, imageUrl) ?: return NEUTRAL
            // The page tint needs no detail: its 50 px copy keeps the scaling (and its allocation) small.
            val sample = scaleTo?.let { Bitmap.createScaledBitmap(bitmap, it, it, true) } ?: bitmap
            val color = withContext(Dispatchers.Default) { Palette.from(sample).generate().let(swatch) } ?: return null
            // The server may have answered while the cover was read: its colour is the one the page
            // will look like under a dark theme, and it is already the one in the cache.
            colors[key]?.let { return it }
            colors[key] = color
            return color
        }

        /** Read a small cover locally, without changing the existing player tint/cache. */
        internal suspend fun <T> inspectCover(context: Context, url: String, sample: (Bitmap) -> T): T? {
            // Unlike the two shared swatches, this is a one-shot analysis. Keep the decode
            // referenced until the CPU work completes, and clear its request even on cancellation.
            val manager = Glide.with(context.applicationContext)
            val target = manager.asBitmap().load(url)
                .override(COVER_DECODE_PX, COVER_DECODE_PX).disallowHardwareConfig().submit()
            return try {
                withContext(Dispatchers.IO) {
                    val bitmap = try { kotlinx.coroutines.runInterruptible { target.get() } }
                    catch (_: java.util.concurrent.ExecutionException) { null }
                    bitmap?.let(sample)
                }
            } finally {
                manager.clear(target)
            }
        }

        /**
         * The cover as a software bitmap at [COVER_DECODE_PX], the square both the colours and the
         * mesh gradient read. Cancelling the caller drops the decode rather than letting it answer
         * a question nobody is asking any more.
         */
        private suspend fun bitmapOf(context: Context, imageUrl: String): Bitmap? {
            val app = context.applicationContext
            return suspendCancellableCoroutine { continuation ->
                val target = object : CustomTarget<Bitmap>() {
                    override fun onResourceReady(resource: Bitmap, transition: Transition<in Bitmap>?) {
                        continuation.resume(resource)
                    }

                    override fun onLoadCleared(placeholder: Drawable?) {}

                    override fun onLoadFailed(errorDrawable: Drawable?) {
                        continuation.resume(null)
                    }
                }
                continuation.invokeOnCancellation { Glide.with(app).clear(target) }
                Glide.with(app)
                    .asBitmap()
                    .load(imageUrl)
                    .override(COVER_DECODE_PX, COVER_DECODE_PX)
                    .disallowHardwareConfig()
                    .into(target)
                // Cancelled between the registration above and the request itself: nothing would
                // clear what was just started.
                if (!continuation.isActive) Glide.with(app).clear(target)
            }
        }

        /**
         * The first colour carries white text and icons (the mini player, the player's gradient). A
         * cover with no dark swatch gave its dominant colour, a pale yellow or pink the white text
         * vanished on: darkened, same hue, until white reads on it.
         */
        internal fun readableUnderWhite(c: Color): Color {
            var out = c
            var t = 0f
            while (out.luminance() > MAX_TINT_LUMINANCE && t < 0.8f) {
                t += 0.05f
                out = androidx.compose.ui.graphics.lerp(c, Color.Black, t)
            }
            return out
        }

        /** White on a colour of this luminance has a contrast ratio of about 5.5:1. */
        private const val MAX_TINT_LUMINANCE = 0.14f
    }

    fun extractFirstColorFromImageUrl(context: Context, imageUrl: String, onColorExtracted: (Color) -> Unit) {
        val key = "1|$imageUrl"
        ServerTints.cached(imageUrl)?.let { onColorExtracted(it.first); return }
        // The server's colour when it arrives, the local read meanwhile: one provider for every tint path.
        val resolver = TintResolver()
        if (!ServerTints.known(imageUrl)) ServerTints.request(imageUrl) { tint ->
            val color = resolver.onServer(tint?.first) ?: return@request
            colors[key] = color
            onColorExtracted(color)
        }
        colors[key]?.let { onColorExtracted(it); return }
        // The application context, not the screen's: Glide cancels a request bound to an Activity
        // when that screen closes, and the colour went with it instead of into the cache.
        Glide.with(context.applicationContext)
            .asBitmap()
            .load(imageUrl)
            .override(COVER_DECODE_PX, COVER_DECODE_PX)
            .disallowHardwareConfig()
            .into(object : CustomTarget<Bitmap>() {
                override fun onResourceReady(resource: Bitmap, transition: Transition<in Bitmap>?) {
                    Palette.from(resource).generate { palette ->
                        // Not every cover has a dark vibrant swatch: without one the colour of the song
                        // before stayed (reported: the tint "doesn't change" between some songs).
                        palette?.firstCoverSwatch()?.let {
                            val argbColor = readableUnderWhite(Color(it or (0xFF shl 24)))
                            colors[key] = argbColor
                            resolver.onLocal(argbColor)?.let(onColorExtracted)
                        }
                    }
                }

                override fun onLoadCleared(placeholder: Drawable?) {}

                // No cover (failed load): a neutral tint, never the song before's.
                override fun onLoadFailed(errorDrawable: Drawable?) { onColorExtracted(NEUTRAL) }
            })
    }
    fun extractSecondColorFromCoverUrl(context: Context, imageUrl: String, onColorExtracted: (Color) -> Unit) {
        val key = "2|$imageUrl"
        ServerTints.cached(imageUrl)?.let { onColorExtracted(it.second); return }
        val resolver = TintResolver()
        if (!ServerTints.known(imageUrl)) ServerTints.request(imageUrl) { tint ->
            val color = resolver.onServer(tint?.second) ?: return@request
            colors[key] = color
            onColorExtracted(color)
        }
        colors[key]?.let { onColorExtracted(it); return }
        Glide.with(context.applicationContext)
            .asBitmap()
            .load(imageUrl)
            .override(COVER_DECODE_PX, COVER_DECODE_PX)
            .disallowHardwareConfig()
            .into(object : CustomTarget<Bitmap>() {
                override fun onResourceReady(resource: Bitmap, transition: Transition<in Bitmap>?) {
                    // A palette needs no detail: 50 px keeps the scaling (and its allocation) small.
                    val scaledBitmap = Bitmap.createScaledBitmap(resource, 50, 50, true)

                    Palette
                        .from(scaledBitmap)
                        .generate { palette ->
                        palette?.secondCoverSwatch()?.let {
                            val argbColor = Color(it or (0xFF shl 24))
                            colors[key] = argbColor
                            resolver.onLocal(argbColor)?.let(onColorExtracted)
                        }
                    }
                }

                override fun onLoadCleared(placeholder: Drawable?) {}

                // No cover (failed load): a neutral tint, never the song before's.
                override fun onLoadFailed(errorDrawable: Drawable?) { onColorExtracted(NEUTRAL) }
            })
    }
}

/**
 * The swatch the first colour is read from: dark enough that white text and icons read on it,
 * else whatever dominates.
 */
private fun androidx.palette.graphics.Palette.firstCoverSwatch(): Int? =
    (darkVibrantSwatch ?: darkMutedSwatch ?: dominantSwatch ?: vibrantSwatch)?.rgb

/** The swatch the second colour is read from: the page's ground, muted rather than vivid. */
private fun androidx.palette.graphics.Palette.secondCoverSwatch(): Int? =
    (mutedSwatch ?: darkMutedSwatch ?: dominantSwatch ?: vibrantSwatch)?.rgb