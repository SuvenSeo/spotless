/*
 * Adapted from BitChord (https://github.com/kushagrasinghx/BitChord), GPL-3.0-or-later,
 * sharedUi/src/jvmSharedMain/kotlin/com/music/bitchord/ui/screens/ExploreScreen.kt at edc1e6f.
 * Modified for Myspoti, 2026-10.
 */
package com.music.spotui.ui.immersive.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.myspoti.engine.R
import app.myspoti.host.android.MyspotiRuntime
import com.bumptech.glide.integration.compose.CrossFade
import com.bumptech.glide.integration.compose.ExperimentalGlideComposeApi
import com.bumptech.glide.integration.compose.GlideImage
import com.music.spotui.data.Connection
import com.music.spotui.data.api.Features
import com.music.spotui.data.api.ScreenCache
import com.music.spotui.ui.components.spotifyImageUrl
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.components.ImmersiveShimmerBox
import com.music.spotui.ui.immersive.components.immersiveClickable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Genre key of the "New releases" tile, opened in its own screen (same key as the Classic screen). */
internal const val ImmersiveNewReleasesGenre = "new-releases"

/** One "Browse all" tile: a category's title, colour and artwork. */
internal data class BrowseTile(val key: String, val title: String, val color: Color, val image: String)

/** "Browse all" as it stands: its tiles, and whether they are on their way or could not be had. */
internal class BrowseTiles(val tiles: List<BrowseTile>, val loading: Boolean, val failed: Boolean, val retry: () -> Unit)

/** The last categories read, each as uri, title, colour and image: kept so returning to Search shows them at once. */
@Volatile private var knownCategories: List<List<String>> = emptyList()

/**
 * The catalogue's categories, "New releases" first. The last ones (from memory, or from the phone
 * after a restart) show at once and are read again behind; a failure is asked again when the
 * network returns, or by the page's Retry.
 */
@Composable
internal fun rememberBrowse(): BrowseTiles {
    val newReleases = stringResource(R.string.browse_new_releases)
    var rows by remember { mutableStateOf(knownCategories) }
    var loading by remember { mutableStateOf(rows.isEmpty()) }
    var failed by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    val offline = Connection.offline
    LaunchedEffect(attempt, offline) {
        failed = false
        loading = rows.isEmpty()
        if (rows.isEmpty()) {
            val kept = withContext(Dispatchers.IO) { runCatching { ScreenCache.browse.read() }.getOrNull() }.orEmpty()
            if (kept.isNotEmpty()) { rows = kept; knownCategories = kept; loading = false }
        }
        if (offline) {
            loading = false
            failed = rows.isEmpty()
            return@LaunchedEffect
        }
        val fresh = try {
            MyspotiRuntime.api.home.categories()
                .map { listOf(it.uri, it.title, it.color.orEmpty(), it.images.firstOrNull()?.url.orEmpty()) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            emptyList()
        }
        if (fresh.isNotEmpty()) {
            if (fresh != rows) {
                rows = fresh
                runCatching { ScreenCache.browse.write(fresh) }
            }
            knownCategories = fresh
        }
        loading = false
        failed = rows.isEmpty()
    }
    val tiles = remember(rows, newReleases, loading) {
        if (loading) emptyList()
        else listOf(BrowseTile(ImmersiveNewReleasesGenre, newReleases, Color(0xFFE8115B), "")) + rows
            .filter { it.size == 4 && (Features.PODCASTS || !it[1].contains("odcast", ignoreCase = true)) }
            .map { (uri, title, tint, image) ->
                val color = runCatching { Color(android.graphics.Color.parseColor(tint.ifBlank { "#333333" })) }
                    .getOrDefault(Color(0xFF333333))
                BrowseTile(uri, title, color, image)
            }
    }
    return BrowseTiles(tiles, loading, failed) { attempt++ }
}

/** Grey tiles in the shape of the real ones, while the categories load. */
internal fun LazyListScope.immersiveBrowseSkeleton(columns: Int) {
    items(4, key = { "skeleton:browse:$it" }, contentType = { "browse-skeleton" }) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(TileSpacing),
            modifier = Modifier.padding(horizontal = Immersive.Gutter).padding(bottom = TileSpacing),
        ) {
            repeat(columns) { ImmersiveShimmerBox(Modifier.weight(1f).aspectRatio(TileAspect), TileShape) }
        }
    }
}

/** A row of [columns] browse tiles; a short last row keeps its tiles the size of a full row's. */
@Composable
internal fun BrowseTileRow(
    row: List<BrowseTile>,
    columns: Int,
    onClick: (BrowseTile) -> Unit,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(TileSpacing),
        modifier = Modifier.padding(horizontal = Immersive.Gutter).padding(bottom = TileSpacing),
    ) {
        row.forEach { tile ->
            BrowseTileCard(
                tile = tile,
                modifier = Modifier
                    .weight(1f)
                    .aspectRatio(TileAspect)
                    .clip(TileShape)
                    .immersiveClickable(onClick = { onClick(tile) }),
            )
        }
        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
    }
}

/**
 * A solid stripe down the left and the category's cover filling the rest, redrawn as a duotone
 * of the stripe's colour so every card reads as one tinted sleeve rather than a photo pasted
 * onto a swatch. Only the artwork: the caller sizes, clips and makes it clickable.
 */
@OptIn(ExperimentalGlideComposeApi::class)
@Composable
internal fun BrowseTileCard(tile: BrowseTile, modifier: Modifier = Modifier) {
    val tone = remember(tile.color) { moodTone(tile.color) }
    val artwork = spotifyImageUrl(tile.image)
    Box(modifier = modifier.background(tone.stripe)) {
        Box(
            Modifier
                .align(Alignment.CenterEnd)
                .fillMaxHeight()
                .fillMaxWidth(1f - StripeFraction)
                .background(tone.placeholder),
        ) {
            if (artwork != null) {
                GlideImage(
                    model = artwork,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    transition = CrossFade,
                    colorFilter = tone.duotone,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        // Pale stripes would swallow white type; a soft shade under the title keeps it legible.
        Box(
            Modifier
                .matchParentSize()
                .background(Brush.verticalGradient(0f to Color.Black.copy(alpha = .24f), .62f to Color.Transparent)),
        )
        Text(
            text = tile.title,
            style = Immersive.BodyStrong.copy(
                color = Color.White,
                fontWeight = FontWeight.Bold,
                shadow = Shadow(Color.Black.copy(alpha = .35f), offset = Offset(0f, 1f), blurRadius = 6f),
            ),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.TopStart).padding(horizontal = 14.dp, vertical = 12.dp),
        )
    }
}

private class MoodTone(val stripe: Color, val placeholder: Color, val duotone: ColorFilter)

private fun moodTone(base: Color): MoodTone {
    // A touch of black keeps a bright palette from glowing against the black page.
    val stripe = lerp(base, Color.Black, .08f)
    val shadow = lerp(base, Color.Black, .68f)
    val highlight = lerp(base, Color.White, .32f)
    return MoodTone(
        stripe = stripe,
        placeholder = lerp(shadow, highlight, .45f),
        duotone = duotone(shadow, highlight),
    )
}

/** Maps each pixel's luminance onto the ramp [shadow] to [highlight]. */
private fun duotone(shadow: Color, highlight: Color): ColorFilter {
    fun channel(from: Float, to: Float): FloatArray {
        val span = to - from
        return floatArrayOf(span * .299f, span * .587f, span * .114f, 0f, from * 255f)
    }
    return ColorFilter.colorMatrix(
        ColorMatrix(
            channel(shadow.red, highlight.red) +
                channel(shadow.green, highlight.green) +
                channel(shadow.blue, highlight.blue) +
                floatArrayOf(0f, 0f, 0f, 1f, 0f),
        ),
    )
}

/** Gap between tiles, in both directions. */
private val TileSpacing = 12.dp

private val TileShape = RoundedCornerShape(18.dp)

/** Width over height; a two-column phone row lands at about 100 dp tall. */
private const val TileAspect = 1.72f

/** How much of the card the solid stripe covers before the artwork starts. */
private const val StripeFraction = .28f
