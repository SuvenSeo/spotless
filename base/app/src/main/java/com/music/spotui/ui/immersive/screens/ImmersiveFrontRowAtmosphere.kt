package com.music.spotui.ui.immersive.screens

import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.bumptech.glide.Glide
import com.bumptech.glide.load.engine.bitmap_recycle.BitmapPool
import com.bumptech.glide.load.resource.bitmap.BitmapTransformation
import com.bumptech.glide.load.resource.bitmap.TransformationUtils
import com.bumptech.glide.request.target.CustomTarget
import com.bumptech.glide.request.transition.Transition
import com.music.spotui.data.preferences.SolidSurfacesPref
import com.music.spotui.ui.components.spotifyImageUrl
import com.music.spotui.ui.immersive.Immersive
import java.security.MessageDigest

/** An intentionally tiny software bitmap, processed and cached by Glide, not by the frame loop. */
private object FrontRowFrost : BitmapTransformation() {
    override fun transform(pool: BitmapPool, source: Bitmap, outWidth: Int, outHeight: Int): Bitmap {
        // Source aspect ratios, including unusually tall local art, do not change the work bound.
        val scale = Bitmap.createScaledBitmap(source, 12, 12, true)
        val pixels = IntArray(144)
        scale.getPixels(pixels, 0, 12, 0, 0, 12, 12)
        if (scale !== source) scale.recycle()
        val soft = IntArray(144)
        for (y in 0..11) for (x in 0..11) {
            var red = 0
            var green = 0
            var blue = 0
            for (dy in -2..2) for (dx in -2..2) {
                val sample = pixels[(y + dy).coerceIn(0, 11) * 12 + (x + dx).coerceIn(0, 11)]
                red += (sample shr 16) and 255
                green += (sample shr 8) and 255
                blue += sample and 255
            }
            soft[y * 12 + x] = android.graphics.Color.rgb(red / 25, green / 25, blue / 25)
        }
        return pool.get(12, 12, Bitmap.Config.ARGB_8888).apply { setPixels(soft, 0, 12, 0, 0, 12, 12) }
    }

    override fun updateDiskCacheKey(digest: MessageDigest) {
        digest.update("app.myspoti.front-row-frost.v1".toByteArray(Charsets.UTF_8))
    }
    override fun equals(other: Any?) = other === this
    override fun hashCode() = 17383431
}

/** A separate cache key and square crop for Aperture, leaving Front Row's 12px frost intact. */
private data class OpticalGradient(val light: Boolean) : BitmapTransformation() {
    override fun transform(pool: BitmapPool, source: Bitmap, outWidth: Int, outHeight: Int): Bitmap {
        val width = ApertureOptics.EDGE
        val square = TransformationUtils.centerCrop(pool, source, width, width)
        val pixels = IntArray(width * width)
        square.getPixels(pixels, 0, width, 0, 0, width, width)
        if (square !== source) pool.put(square)
        val optical = ApertureOptics.render(pixels, light)
        return pool.get(width, width, Bitmap.Config.ARGB_8888).apply {
            setHasAlpha(true)
            setPixels(optical, 0, width, 0, 0, width, width)
        }
    }

    override fun updateDiskCacheKey(digest: MessageDigest) {
        digest.update("app.spotless.aperture.optical.v3.$light".toByteArray(Charsets.UTF_8))
    }
}

@Composable
internal fun rememberApertureGradient(cover: String?): Bitmap? {
    val light = Immersive.light
    return rememberHomeFrost(cover, remember(light) { OpticalGradient(light) })
}

@Composable
internal fun rememberFrontRowFrost(cover: String?): Bitmap? = rememberHomeFrost(cover, FrontRowFrost)

@Composable
private fun rememberHomeFrost(cover: String?, transform: BitmapTransformation): Bitmap? {
    val url = if (SolidSurfacesPref.on) null else spotifyImageUrl(cover)
    val context = LocalContext.current.applicationContext
    var bitmap by remember(url, context, transform) { mutableStateOf<Bitmap?>(null) }
    DisposableEffect(url, context, transform) {
        if (url == null) return@DisposableEffect onDispose {}
        val manager = Glide.with(context)
        val target = url.let {
            manager.asBitmap().load(it).override(64, 64).onlyRetrieveFromCache(true).disallowHardwareConfig().transform(transform)
                .into(object : CustomTarget<Bitmap>() {
                    override fun onResourceReady(resource: Bitmap, transition: Transition<in Bitmap>?) {
                        bitmap = resource
                    }
                    override fun onLoadCleared(placeholder: Drawable?) { bitmap = null }
                })
        }
        onDispose { manager.clear(target) }
    }
    return bitmap
}

/** One static artwork wash anchored to the top of Home, not a second animated surface. */
@Composable
internal fun FrontRowAtmosphere(bitmap: Bitmap?, modifier: Modifier = Modifier) {
    val page = Immersive.Page
    val light = Immersive.light
    val scrim = remember(page, light) {
        Brush.verticalGradient(
            0f to page.copy(alpha = if (light) 0.78f else 0.47f),
            0.26f to page.copy(alpha = if (light) 0.86f else 0.54f),
            0.67f to page.copy(alpha = 0.81f),
            1f to page,
        )
    }
    if (bitmap != null) Box(modifier.background(page)) {
        Image(remember(bitmap) { bitmap.asImageBitmap() }, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
        Box(Modifier.fillMaxSize().background(scrim))
    }
}

/** Gloss and a fine rim over genuine artwork frost. No per-control backdrop recording. */
@Composable
internal fun Modifier.frontRowGlass(shape: Shape, selected: Boolean = false, onArtwork: Boolean = false): Modifier {
    val light = Immersive.light && !onArtwork
    val solid = SolidSurfacesPref.on
    val material = remember(light, selected, solid) {
        if (solid) return@remember Brush.verticalGradient(
            listOf(if (light) Color(0xFFF3F1EE) else Color(0xFF242329),
                if (light) Color(0xFFE5E3E0) else Color(0xFF141319)),
        )
        val base = if (light) Color.White else Color(0xFF101016)
        Brush.verticalGradient(
            0f to Color.White.copy(alpha = if (selected) 0.29f else 0.13f),
            0.22f to base.copy(alpha = if (light) 0.76f else 0.46f),
            0.83f to base.copy(alpha = if (light) 0.69f else 0.61f),
            1f to Color.White.copy(alpha = if (selected) 0.16f else 0.08f),
        )
    }
    val rim = remember(light, selected) {
        val edge = if (light) Color(0xFF44434B) else Color.White
        Brush.verticalGradient(listOf(
            edge.copy(alpha = if (selected) 0.72f else 0.37f),
            edge.copy(alpha = 0.12f),
            edge.copy(alpha = if (selected) 0.44f else 0.25f),
        ))
    }
    return clip(shape).background(material).border(1.dp, rim, shape)
}

/** Sharp asset owns the only source request. Frost reads its disk cache after it is ready. */
@OptIn(com.bumptech.glide.integration.compose.ExperimentalGlideComposeApi::class)
@Composable
internal fun FrontRowSharpArtwork(cover: String, onReady: () -> Unit, modifier: Modifier = Modifier) {
    val url = spotifyImageUrl(cover)
    val ready = androidx.compose.runtime.key(url) { androidx.compose.runtime.rememberUpdatedState(onReady) }
    val transform: (com.bumptech.glide.RequestBuilder<Drawable>) -> com.bumptech.glide.RequestBuilder<Drawable> =
        remember(url) {
            { request ->
                request.diskCacheStrategy(com.bumptech.glide.load.engine.DiskCacheStrategy.DATA)
                    .addListener(object : com.bumptech.glide.request.RequestListener<Drawable> {
                        override fun onLoadFailed(
                            e: com.bumptech.glide.load.engine.GlideException?,
                            model: Any?,
                            target: com.bumptech.glide.request.target.Target<Drawable>,
                            isFirstResource: Boolean,
                        ): Boolean = false

                        override fun onResourceReady(
                            resource: Drawable,
                            model: Any,
                            target: com.bumptech.glide.request.target.Target<Drawable>?,
                            dataSource: com.bumptech.glide.load.DataSource,
                            isFirstResource: Boolean,
                        ): Boolean {
                            ready.value()
                            return false
                        }
                    })
            }
        }
    if (url == null) {
        com.music.spotui.ui.immersive.components.ImmersiveCoverPlaceholder(
            icon = androidx.compose.material.icons.Icons.Rounded.MusicNote, modifier = modifier,
        )
    } else {
        com.bumptech.glide.integration.compose.GlideImage(
            model = url, contentDescription = null, modifier = modifier,
            contentScale = ContentScale.Crop, requestBuilderTransform = transform,
        )
    }
}
