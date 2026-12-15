/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.pages

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import com.music.spotui.di.rememberSpotlessHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.myspoti.engine.R
import com.music.spotui.data.preferences.HomeHeader
import com.music.spotui.data.preferences.HomeHeaderPref
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.screens.SpotlessHomeGreen
import com.music.spotui.ui.immersive.shell.immersiveTabBarHeight
import com.music.spotui.ui.look.rememberReduceMotion

@get:StringRes
internal val HomeHeader.headerTitleRes: Int get() = when (this) {
    HomeHeader.CURRENT -> R.string.home_header_current
    HomeHeader.GLASS_RAIL -> R.string.home_header_glass_rail
    HomeHeader.UNDERLINE -> R.string.home_header_underline
    HomeHeader.SINGLE_ROW -> R.string.home_header_single_row
}

@get:StringRes
private val HomeHeader.headerDetailRes: Int get() = when (this) {
    HomeHeader.CURRENT -> R.string.home_header_current_detail
    HomeHeader.GLASS_RAIL -> R.string.home_header_glass_rail_detail
    HomeHeader.UNDERLINE -> R.string.home_header_underline_detail
    HomeHeader.SINGLE_ROW -> R.string.home_header_single_row_detail
}

/** A separate choice from the layout. The preview never starts a Home feed or fetches artwork. */
@Composable
internal fun HomeHeaderPage(back: () -> Unit) {
    val context = LocalContext.current
    val haptics = rememberSpotlessHapticFeedback()
    val reduce = rememberReduceMotion()
    ImmersivePage(
        title = stringResource(R.string.home_header_title),
        onBack = back,
        modifier = Modifier.testTag("home-header-picker").selectableGroup(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        bottomPadding = maxOf(Immersive.BottomChrome, immersiveTabBarHeight() + 104.dp),
    ) {
        items(HomeHeader.entries, key = { it.name }) { header ->
            HomeChoiceCard(
                tag = "home-header-${header.name}", title = header.headerTitleRes, detail = header.headerDetailRes,
                chosen = HomeHeaderPref.current == header, reduce = reduce, miniature = { HeaderMiniature(header, it) },
            ) {
                if (HomeHeaderPref.current != header) {
                    HomeHeaderPref.set(context, header)
                    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                }
            }
        }
    }
}

/** Same little record sleeve in each preview: only the arrangement of the controls changes. */
@Composable
private fun HeaderMiniature(header: HomeHeader, modifier: Modifier) {
    val ink = Immersive.Text
    val accent = Immersive.inkOf(SpotlessHomeGreen)
    val base = Immersive.Page
    Box(modifier.clip(RoundedCornerShape(12.dp)).drawWithCache {
        val unit = size.minDimension / 64f
        val wash = Brush.linearGradient(listOf(base, ink.copy(alpha = .12f), accent.copy(alpha = .28f)))
        val glass = ink.copy(alpha = .24f)
        val muted = ink.copy(alpha = .72f)
        onDrawBehind {
            drawRect(base)
            drawRect(wash)
            scale(unit, pivot = Offset.Zero) {
                drawCircle(accent.copy(alpha = .19f), 30f, Offset(47f, 70f))
                drawCircle(ink.copy(alpha = .12f), 25f, Offset(47f, 70f))
                drawCircle(accent.copy(alpha = .27f), 11f, Offset(47f, 70f))

                drawRoundRect(accent, Offset(5f, 9f), Size(7f, 7f), CornerRadius(2f))
                pill(ink, 14f, 11f, if (header == HomeHeader.SINGLE_ROW) 10f else 16f, 3f)
                if (header == HomeHeader.UNDERLINE) pill(glass, 36f, 7f, 25f, 11f)
                drawCircle(muted, 1.8f, Offset(42f, 12.5f))
                drawCircle(muted, 1.8f, Offset(49f, 12.5f))
                drawCircle(if (header == HomeHeader.GLASS_RAIL) accent else ink, 3.3f, Offset(56f, 12.5f))

                when (header) {
                    HomeHeader.CURRENT -> {
                        pill(accent, 5f, 23f, 10f, 8f)
                        pill(glass, 17f, 23f, 12f, 8f)
                        pill(glass, 31f, 23f, 13f, 8f)
                        pill(glass, 46f, 23f, 13f, 8f)
                    }
                    HomeHeader.GLASS_RAIL -> {
                        pill(glass, 4f, 21f, 56f, 12f)
                        pill(ink, 6f, 23f, 10f, 8f)
                        pill(muted, 19f, 26f, 8f, 2f)
                        pill(muted, 31f, 26f, 10f, 2f)
                        pill(muted, 45f, 26f, 11f, 2f)
                    }
                    HomeHeader.UNDERLINE -> {
                        pill(ink, 5f, 25f, 7f, 3f)
                        pill(muted, 17f, 25f, 9f, 3f)
                        pill(muted, 31f, 25f, 11f, 3f)
                        pill(muted, 47f, 25f, 12f, 3f)
                        pill(accent, 5f, 31f, 7f, 2f)
                    }
                    HomeHeader.SINGLE_ROW -> {
                        pill(glass, 26f, 7.5f, 13f, 10f)
                        pill(ink, 28f, 11.5f, 4f, 2f)
                        drawLine(ink, Offset(34f, 12f), Offset(35.5f, 13.5f), 1.3f, StrokeCap.Round)
                        drawLine(ink, Offset(35.5f, 13.5f), Offset(37f, 12f), 1.3f, StrokeCap.Round)
                    }
                }
            }
        }
    })
}

private fun DrawScope.pill(color: Color, x: Float, y: Float, width: Float, height: Float) {
    drawRoundRect(color, Offset(x, y), Size(width, height), CornerRadius(height / 2f))
}
