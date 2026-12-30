/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.screens

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.os.PowerManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import app.myspoti.engine.R
import com.bumptech.glide.Glide
import com.bumptech.glide.request.target.CustomTarget
import com.bumptech.glide.request.transition.Transition
import com.music.spotui.ui.look.rememberReduceMotion
import kotlinx.coroutines.delay
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

private val TileSize = 112.dp
private val TileGap = 7.dp
private val TileCorner = 12.dp

internal const val LikedMarqueeMinMovingCovers = 6
internal const val LikedMarqueeMaxCovers = 12

/**
 * The Liked Songs header only. Models arrive in newest-first order independent of sorting and filters.
 * The artwork and its clock own no playback, scrolling or selection state.
 */
@Composable
internal fun LikedRecentMarquee(
    covers: List<String>,
    active: Boolean,
    ground: Color,
    modifier: Modifier = Modifier,
    fallback: @Composable () -> Unit = {},
) {
    val models = remember(covers) { boundedLikedMarqueeCovers(covers) }
    var manuallyPaused by rememberSaveable { mutableStateOf(false) }
    if (models.size < LikedMarqueeMinMovingCovers) {
        Box(modifier) { fallback() }
        return
    }
    val context = LocalContext.current
    val density = LocalDensity.current
    val tilePx = with(density) { TileSize.roundToPx() }
    val images = rememberLikedMarqueeImages(models, tilePx.coerceIn(1, 512))
    val decoded by remember(images) { derivedStateOf { images.indices.filter { images[it].value != null } } }
    // Hold a single, continuous ribbon. A slow or broken cover never contributes a blank square
    // or shifts the pitch of a moving row; late decodes are eligible on the next header load.
    var committed by remember(images) { mutableStateOf<List<Int>>(emptyList()) }
    LaunchedEffect(images, decoded) {
        if (committed.any { it !in decoded }) committed = emptyList()
        if (committed.isEmpty() && decoded.size >= LikedMarqueeMinMovingCovers) {
            if (decoded.size < models.size) delay(180)
            committed = decoded
        }
    }
    val painted = committed.takeIf { it.size >= LikedMarqueeMinMovingCovers && it.all(decoded::contains) }
    if (painted == null) {
        Box(modifier) { fallback() }
        return
    }
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val resumed = lifecycle.isAtLeast(Lifecycle.State.RESUMED)
    val reduced = rememberReduceMotion()
    val powerSave = rememberLikedMarqueePowerSave(context, resumed)
    // Survives LazyColumn disposal, a rotation, and an app recreation. This is a decoration preference,
    // not the track-list or playback state.
    val canMove = !reduced && !powerSave
    val advancing = likedMarqueeAdvances(active, resumed, canMove, manuallyPaused)
    val elapsed = remember { mutableLongStateOf(0L) }

    LaunchedEffect(advancing) {
        if (!advancing) return@LaunchedEffect
        // Exclude suspension and fling time; resuming starts precisely from the held position.
        val retained = elapsed.longValue
        val start = withFrameNanos { it }
        while (true) withFrameNanos { elapsed.longValue = retained + (it - start) }
    }

    val artworkLabel = stringResource(R.string.liked_recent_covers_a11y)
    Box(modifier.clipToBounds().semantics { contentDescription = artworkLabel }) {
        // Read frame time in draw only, never in composition or in a lazy-list measurement pass.
        Box(Modifier.fillMaxSize().drawWithCache {
            val tile = TileSize.toPx()
            val gap = TileGap.toPx()
            val step = tile + gap
            val corner = CornerRadius(TileCorner.toPx())
            val outline = Path().apply { addRoundRect(RoundRect(Rect(0f, 0f, tile, tile), corner)) }
            val ink = if (ground.luminance() > .45f) Color.Black else Color.White
            val rim = Brush.horizontalGradient(
                0f to ground.copy(alpha = .36f), .16f to Color.Transparent,
                .84f to Color.Transparent, 1f to ground.copy(alpha = .36f),
            )
            val scrim = Brush.verticalGradient(
                0f to ground, .13f to ground.copy(alpha = .15f), .28f to Color.Transparent,
                .69f to Color.Transparent, .85f to ground.copy(alpha = .11f), 1f to ground,
            )
            val placeholder = lerp(ground, ink, .095f)
            val border = ink.copy(alpha = .105f)
            val stroke = Stroke(1.dp.toPx())
            val half = (painted.size + 1) / 2
            val yBase = (size.height - tile * (if (painted.size == 1) 1 else 2) -
                if (painted.size == 1) 0f else gap) / 2
            val centered = (size.width - tile) / 2
            // Allow for the 5-degree tilt when culling outside edges.
            val overscan = size.height * .05f + 1.dp.toPx()
            onDrawBehind {
                drawRect(ground)
                val time = elapsed.longValue
                rotate(-5f, pivot = center) {
                    for (row in 0..1) {
                        val count = if (row == 0) half else painted.size - half
                        if (count == 0) continue
                        val baseIndex = if (row == 0) 0 else half
                        val repeats = painted.size >= LikedMarqueeMinMovingCovers
                        val start = if (repeats) {
                            centered + likedMarqueeShift(time, count, step, row) -
                                step * if (row == 0) .75f else 1.75f
                        } else {
                            // Sparse playlists show each available cover once, not a repeating pattern.
                            (size.width - count * step + gap) / 2
                        }
                        val first = if (repeats) floor((-overscan - tile - start) / step).toInt() else 0
                        val last = if (repeats) ceil((size.width + overscan - start) / step).toInt() else count - 1
                        for (slot in first..last) {
                            val x = start + slot * step
                            if (x > size.width + overscan || x + tile < -overscan) continue
                            val index = baseIndex + if (repeats) Math.floorMod(slot, count) else slot
                            val image = images[painted[index]].value
                            translate(x, yBase + row * step) {
                                drawPath(outline, placeholder)
                                if (image != null) {
                                    // Keep the original square when it is available; fit non-square artwork
                                    // rather than distorting it.
                                    val scale = tile / maxOf(image.width, image.height)
                                    val width = (image.width * scale).roundToInt().coerceAtLeast(1)
                                    val height = (image.height * scale).roundToInt().coerceAtLeast(1)
                                    clipPath(outline) {
                                        drawImage(
                                            image,
                                            dstOffset = IntOffset((tilePx - width) / 2, (tilePx - height) / 2),
                                            dstSize = IntSize(width, height),
                                            filterQuality = FilterQuality.Medium,
                                        )
                                    }
                                }
                                drawPath(outline, border, style = stroke)
                            }
                        }
                    }
                }
                drawRect(rim)
                drawRect(scrim)
            }
        })
        if (canMove) {
            val controlLabel = stringResource(
                if (manuallyPaused) R.string.liked_recent_covers_resume else R.string.liked_recent_covers_pause,
            )
            val light = ground.luminance() > .45f
            IconButton(
                onClick = { manuallyPaused = !manuallyPaused },
                modifier = Modifier.align(Alignment.BottomEnd).size(48.dp),
            ) {
                Box(
                    Modifier.size(28.dp).background(ground.copy(alpha = .93f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (manuallyPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                        contentDescription = controlLabel,
                        tint = if (light) Color.Black.copy(alpha = .86f) else Color.White.copy(alpha = .86f),
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}

internal fun boundedLikedMarqueeCovers(covers: List<String>): List<String> =
    covers.asSequence().map(String::trim).filter(String::isNotEmpty).distinct()
        .take(LikedMarqueeMaxCovers).toList()

internal fun likedMarqueeAdvances(
    active: Boolean,
    resumed: Boolean,
    canMove: Boolean,
    manuallyPaused: Boolean,
): Boolean = active && resumed && canMove && !manuallyPaused

/** 36s and 42s for six tiles; scale the period with count so sparse rows don't slow down. */
internal fun likedMarqueeShift(timeNanos: Long, count: Int, step: Float, row: Int): Float {
    if (count <= 0 || step <= 0f) return 0f
    val perTile = if (row == 0) 6_000_000_000L else 7_000_000_000L
    val period = perTile * count
    val progress = (timeNanos.coerceAtLeast(0L) % period).toDouble() / period
    return (progress * step * count * if (row == 0) -1 else 1).toFloat()
}

@Composable
private fun rememberLikedMarqueeImages(
    covers: List<String>,
    decodeSize: Int,
): List<State<ImageBitmap?>> {
    val context = LocalContext.current
    val images = remember(covers, decodeSize) { covers.map { mutableStateOf<ImageBitmap?>(null) } }
    DisposableEffect(context, images) {
        val glide = Glide.with(context)
        val targets = covers.mapIndexed { index, model ->
            val target = object : CustomTarget<Bitmap>(decodeSize, decodeSize) {
                override fun onResourceReady(resource: Bitmap, transition: Transition<in Bitmap>?) {
                    images[index].value = resource.asImageBitmap()
                }
                override fun onLoadFailed(errorDrawable: Drawable?) {
                    images[index].value = null
                }
                override fun onLoadCleared(placeholder: Drawable?) {
                    // Glide owns these bitmaps, so do not retain a bitmap after its request clears.
                    images[index].value = null
                }
            }
            glide.asBitmap().load(model).fitCenter().dontAnimate().disallowHardwareConfig().into(target)
            target
        }
        onDispose { targets.forEach { glide.clear(it) } }
    }
    return images
}

@Composable
private fun rememberLikedMarqueePowerSave(context: Context, resumed: Boolean): Boolean {
    val host = context.applicationContext
    val power = remember(host) { host.getSystemService(PowerManager::class.java) }
    var powerSave by remember(power) { mutableStateOf(power?.isPowerSaveMode == true) }
    DisposableEffect(host, power, resumed) {
        if (!resumed || power == null) return@DisposableEffect onDispose {}
        powerSave = power.isPowerSaveMode
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action == PowerManager.ACTION_POWER_SAVE_MODE_CHANGED) powerSave = power.isPowerSaveMode
            }
        }
        val registered = runCatching {
            ContextCompat.registerReceiver(
                host, receiver, IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
        }.isSuccess
        // Read again so the state cannot be missed between the first read and registration.
        powerSave = power.isPowerSaveMode
        onDispose { if (registered) host.unregisterReceiver(receiver) }
    }
    return powerSave
}
