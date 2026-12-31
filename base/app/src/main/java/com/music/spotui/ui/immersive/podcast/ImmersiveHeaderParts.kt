package com.music.spotui.ui.immersive.podcast

import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyItemScope
import com.music.spotui.ui.immersive.motion.immersiveItemPlacement
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.components.rememberImmersiveOverscrollFactory
import com.music.spotui.ui.immersive.screens.EditorialArtworkColor
import com.music.spotui.ui.immersive.screens.rememberPageLight
import com.music.spotui.ui.immersive.shell.immersiveTopBarHeight
import com.music.spotui.ui.immersive.shell.scrollProjection

/**
 * The bar's small title takes over once a page's header (the first list item) has scrolled up
 * under it: 0 while the header's large title shows, 1 after. Read inside draw layers only.
 */
@Composable
fun rememberHeaderCollapse(listState: LazyListState): () -> Float {
    val barPx = with(LocalDensity.current) { immersiveTopBarHeight().toPx() }
    val fadePx = with(LocalDensity.current) { 40.dp.toPx() }
    return remember(listState, barPx, fadePx) {
        scrollProjection {
            if (listState.firstVisibleItemIndex > 0) 1f
            else {
                val header = listState.layoutInfo.visibleItemsInfo.firstOrNull()?.size?.toFloat() ?: 0f
                if (header <= 0f) 0f
                else ((listState.firstVisibleItemScrollOffset - (header - barPx - fadePx)) / fadePx).coerceIn(0f, 1f)
            }
        }
    }
}

/**
 * A header's wash of its cover's own colour. [colour] is read while drawing and cross-fades when the
 * cover does; [accent] and [secondary] are the look's own inks, moved only as far as they need to
 * read on that colour. The wash always stays on the theme's side (deep in dark, pale in light), so
 * the theme's text reads anywhere between it and the page it fades into.
 */
@Stable
internal class HeaderGlow(val colour: () -> Color, val accent: Color, val secondary: Color)

/** [colour] moved towards black or white until the theme's own text reads on it. */
internal fun themedGlow(colour: Color, light: Boolean): Color {
    val end = if (light) Color.White else Color.Black
    for (step in 0..20) {
        val candidate = lerp(colour.copy(alpha = 1f), end, step / 20f)
        if (if (light) candidate.luminance() >= .72f else candidate.luminance() <= .08f) return candidate
    }
    return end
}

@Composable
internal fun rememberHeaderGlow(coverUrl: String): HeaderGlow {
    val page = rememberPageLight(coverUrl)
    val light = Immersive.light
    val steady = themedGlow(page.palette.ground, light)
    val reads = EditorialArtworkColor(steady, if (light) Color.Black else Color.White)
    val accent = reads.readable(Immersive.AccentInk)
    val secondary = reads.readable(Immersive.TextSecondary.compositeOver(steady))
    return remember(page, light, accent, secondary) {
        HeaderGlow({ themedGlow(page.ground(), light) }, accent, secondary)
    }
}

/** The backdrop of a header whose artwork is not full bleed: [glow] at the top, gone by its foot. */
@Composable
internal fun CoverGlow(glow: HeaderGlow, height: Dp, modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .height(height)
            .drawBehind {
                val colour = glow.colour()
                drawRect(Brush.verticalGradient(0f to colour, .45f to colour.copy(alpha = .72f), 1f to colour.copy(alpha = 0f)))
            },
    )
}

/** Gives every list and page inside [content] the Immersive look's iOS-style rubber-band overscroll. */
@Composable
fun ImmersiveOverscrollHost(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalOverscrollFactory provides rememberImmersiveOverscrollFactory(), content = content)
}

/**
 * A list row's placement animation: rows slide to their new place on one soft spring when the
 * list changes (a sort, a removal) and do not fade. Nothing moves when the phone asks for no animation.
 */
@Composable
fun LazyItemScope.rowPlacement(): Modifier = immersiveItemPlacement()
