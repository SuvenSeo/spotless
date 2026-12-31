/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.pages

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.myspoti.engine.R
import com.music.spotui.data.preferences.HomeHeader
import com.music.spotui.data.preferences.HomeHeaderPref
import com.music.spotui.data.preferences.HomeLayout
import com.music.spotui.data.preferences.HomeLayoutPref
import com.music.spotui.data.preferences.PlayerStyle
import com.music.spotui.data.preferences.PlayerStylePref
import com.music.spotui.data.preferences.Spotless13LookPref
import com.music.spotui.data.preferences.StudioLayoutPref
import com.music.spotui.data.preferences.Transparency
import com.music.spotui.data.preferences.TransparencyPref
import com.music.spotui.ui.feedback.Feedback
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.StudioLayout
import com.music.spotui.ui.immersive.components.immersiveClickable

/** Every switch a look is made of, so one can be applied, recognised and undone as a whole. */
internal data class LookParts(
    val home: HomeLayout,
    val header: HomeHeader,
    val player: PlayerStyle,
    val material: Transparency,
    val studio: Boolean = false,
    val spotless13: Boolean = false,
) {
    fun apply(context: Context) {
        Spotless13LookPref.set(context, spotless13)
        StudioLayoutPref.set(context, studio)
        HomeLayoutPref.set(context, home)
        HomeHeaderPref.set(context, header)
        PlayerStylePref.set(context, player)
        TransparencyPref.set(context, material)
    }

    companion object {
        /** What is set now; read in composition, it follows every one of those settings. */
        fun current() = LookParts(
            HomeLayoutPref.current, HomeHeaderPref.current, PlayerStylePref.style, TransparencyPref.current,
            StudioLayoutPref.requested, Spotless13LookPref.on,
        )
    }
}

/** The complete looks offered in Settings > Display. The single switches behind them are under "Show every setting". */
internal enum class CuratedLook(@StringRes val title: Int, @StringRes val detail: Int, val parts: LookParts) {
    SPOTLESS(
        R.string.look_spotless, R.string.look_spotless_detail,
        LookParts(HomeLayout.CURRENT, HomeHeader.CURRENT, PlayerStyle.ORIGINAL, Transparency.GLASS),
    ),
    GALLERY(
        R.string.look_gallery, R.string.look_gallery_detail,
        LookParts(HomeLayout.APERTURE, HomeHeader.UNDERLINE, PlayerStyle.FULL_BLEED, Transparency.GLASS),
    ),
    STUDIO(
        R.string.look_studio, R.string.look_studio_detail,
        LookParts(HomeLayout.CURRENT, HomeHeader.CURRENT, PlayerStyle.ORIGINAL, Transparency.FROSTED, studio = true),
    ),
    QUIET(
        R.string.look_quiet, R.string.look_quiet_detail,
        LookParts(HomeLayout.RECORD_DESK, HomeHeader.SINGLE_ROW, PlayerStyle.ORIGINAL, Transparency.SOLID),
    );

    companion object {
        val offered: List<CuratedLook> get() = entries.filter { !it.parts.studio || StudioLayout.current.available }

        /** The look [parts] make up, or null for a mix of the user's own. */
        fun of(parts: LookParts): CuratedLook? = entries.firstOrNull { it.parts == parts }
    }
}

private val PreviewShape = RoundedCornerShape(18.dp)

/** The looks side by side, each drawn as the phone would show it; a tap applies one, with an Undo. */
@Composable
internal fun CuratedLooksRow() {
    val context = LocalContext.current
    val now = LookParts.current()
    val chosen = CuratedLook.of(now)
    val undo = stringResource(R.string.look_undo)
    Column(Modifier.fillMaxWidth().padding(vertical = 14.dp)) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp)
                .testTag("curated-looks").selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            for (look in CuratedLook.offered) {
                val name = stringResource(look.title)
                val applied = stringResource(R.string.look_applied, name)
                LookCard(look, name, selected = look == chosen) {
                    val before = LookParts.current()
                    if (before != look.parts) {
                        look.parts.apply(context)
                        Feedback.show(context, applied, action = Feedback.Action(undo) { before.apply(context) })
                    }
                }
            }
        }
        Text(
            stringResource(chosen?.detail ?: R.string.look_own_mix),
            style = Immersive.Caption,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp),
        )
    }
}

@Composable
private fun LookCard(look: CuratedLook, name: String, selected: Boolean, choose: () -> Unit) {
    Column(
        Modifier
            .width(112.dp)
            .testTag("curated-look-${look.name}")
            .semantics { this.selected = selected }
            .immersiveClickable(onClick = choose, role = Role.RadioButton)
            .padding(2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            Modifier.fillMaxWidth().height(190.dp)
                .border(if (selected) 2.5.dp else 1.dp, if (selected) Immersive.AccentInk else Immersive.GlassEdge, PreviewShape)
                .padding(4.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Immersive.Page)
                .lookPreview(look.parts),
        )
        Text(
            name,
            style = Immersive.Subhead.copy(
                color = if (selected) Immersive.Text else Immersive.TextSecondary,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** A drawn page in the current colours: this look's bar, Home and dock in their material. Nothing is loaded. */
@Composable
private fun Modifier.lookPreview(parts: LookParts): Modifier {
    val ink = Immersive.Text
    val page = Immersive.Page
    val accent = Immersive.Accent
    val ground = Immersive.GlassGround
    return drawWithCache {
        val u = size.width / 100f
        val foot = size.height / u
        val covers = listOf(
            Color(0xFF235BB5) to Color(0xFF48C2DF), Color(0xFF99352C) to Color(0xFFE0B76B),
            Color(0xFF49927D) to Color(0xFFE6E0BD), Color(0xFF582344) to Color(0xFFF4CFB4),
            Color(0xFF42285E) to Color(0xFFEAB9AA), Color(0xFF272332) to Color(0xFFFFBE89),
        )
        fun DrawScope.cover(i: Int, x: Float, y: Float, w: Float, h: Float, corner: Float = 5f) {
            val (a, b) = covers[i % covers.size]
            drawRoundRect(
                Brush.linearGradient(listOf(a, b), Offset(x * u, y * u), Offset((x + w) * u, (y + h) * u)),
                Offset(x * u, y * u), Size(w * u, h * u), CornerRadius(corner * u),
            )
        }
        fun DrawScope.bar(color: Color, x: Float, y: Float, w: Float, h: Float, corner: Float = h / 2f) =
            drawRoundRect(color, Offset(x * u, y * u), Size(w * u, h * u), CornerRadius(corner * u))
        onDrawBehind {
            val quiet = ink.copy(alpha = .45f)
            val plate = lerp(page, ink, .10f)
            when {
                parts.studio -> {
                    cover(4, 8f, 26f, 84f, 74f, 8f)
                    bar(ink, 8f, 108f, 46f, 5f)
                    bar(quiet, 8f, 117f, 30f, 3f)
                    repeat(3) { cover(it, 8f + it * 29f, 126f, 26f, 26f) }
                }
                parts.home == HomeLayout.APERTURE -> {
                    cover(0, 0f, 0f, 100f, 108f, 0f)
                    drawRect(Brush.verticalGradient(0f to Color.Transparent, 1f to page, startY = 60f * u, endY = 108f * u), size = Size(100f * u, 109f * u))
                    bar(ink, 8f, 98f, 52f, 5f)
                    repeat(3) { cover(it + 1, 8f + it * 32f, 114f, 29f, 29f) }
                }
                parts.home == HomeLayout.RECORD_DESK -> repeat(6) {
                    val x = 8f + (it % 2) * 43f
                    val y = 28f + (it / 2) * 21f
                    bar(plate, x, y, 41f, 18f, 4f)
                    cover(it, x, y, 18f, 18f, 4f)
                    bar(quiet, x + 21f, y + 7.5f, 16f, 3f)
                }
                else -> {
                    repeat(4) { bar(if (it == 0) accent else plate, 8f + it * 22f, 26f, 19f, 8f) }
                    cover(3, 8f, 41f, 62f, 56f, 6f)
                    cover(1, 74f, 41f, 40f, 56f, 6f)
                    repeat(3) { cover(it + 2, 8f + it * 36f, 108f, 32f, 32f) }
                }
            }
            // The top bar.
            bar(ink, 8f, 12f, if (parts.header == HomeHeader.SINGLE_ROW) 20f else 30f, 5f)
            drawCircle(accent, 4.5f * u, Offset(88f * u, 14.5f * u))
            if (parts.header == HomeHeader.UNDERLINE) bar(accent, 8f, 20f, 12f, 2f)
            // The dock, in its material.
            val body = when (parts.material) {
                Transparency.GLASS -> ground.copy(alpha = .62f)
                Transparency.FROSTED -> ground.copy(alpha = .86f)
                Transparency.SOLID -> lerp(ground, ink, .06f)
            }
            val dock = foot - 42f
            bar(body, 7f, dock, 86f, 15f)
            cover(0, 11f, dock + 3f, 9f, 9f, 2.5f)
            bar(ink, 24f, dock + 4f, 30f, 3f)
            bar(quiet, 24f, dock + 9f, 20f, 2f)
            bar(body, 7f, dock + 19f, 66f, 17f)
            bar(body, 76f, dock + 19f, 17f, 17f)
            repeat(3) { drawCircle(if (it == 0) accent else quiet, 3f * u, Offset((19f + it * 21f) * u, (dock + 27.5f) * u)) }
            drawCircle(quiet, 3f * u, Offset(84.5f * u, (dock + 27.5f) * u))
            if (parts.material == Transparency.GLASS) {
                bar(Color.White.copy(alpha = .35f), 14f, dock + .3f, 72f, .8f)
                bar(Color.White.copy(alpha = .35f), 14f, dock + 19.3f, 52f, .8f)
            }
        }
    }
}
