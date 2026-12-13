/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.screens

import android.graphics.Bitmap
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import app.myspoti.engine.R
import com.music.spotui.data.entity.HomeItem
import com.music.spotui.data.entity.HomeSection
import com.music.spotui.data.local.ListenHistory
import com.music.spotui.data.preferences.HomeLayout
import com.music.spotui.data.preferences.SolidSurfacesPref
import com.music.spotui.ui.components.GlyphSwap
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.components.immersiveClickable
import com.music.spotui.ui.look.rememberReduceMotion

internal const val EDITION_KEY = "home:edition"

/** Shared state for the editorial rows only. The player, tabs, filters and library stay native. */
internal class HomeEdition(
    val plan: HomeEditionPlan,
    val library: HomeEditionLibrary,
    val session: FrontRowSession?,
    val plays: List<ListenHistory.Listen>,
    val actions: HomeEditionActions,
    val reduced: Boolean,
    val light: MutableState<String?>,
    val arrival: State<Float>,
)

@Composable
internal fun rememberHomeEdition(
    layout: HomeLayout, parent: String, nav: NavController,
    shortcuts: List<HomeItem>, shelves: List<HomeSection>, session: FrontRowSession?,
    playing: State<String>, library: HomeEditionLibrary?,
): HomeEdition? {
    if (!layout.appliesTo(parent)) return null
    return key(layout, parent) {
        val local = library ?: rememberHomeEditionLibrary(layout, session)
        val plays = remember(local.listens, layout) { editionPlays(local.listens, layout) }
        val plan = remember(layout, shortcuts, shelves, session != null, plays.isNotEmpty()) {
            homeEditionPlan(layout, shortcuts, shelves, hasResume = session != null || plays.isNotEmpty())
        }
        if (plan.feature.isEmpty() && plan.shortcuts.isEmpty() && plays.isEmpty() &&
            !(layout == HomeLayout.REWIND && session != null)) {
            null
        } else {
            val reduced = rememberReduceMotion()
            // A single bounded timeline for the whole layout. Recycling a child during a fling
            // never restarts its animation. The clock is not read from composition on every frame.
            val arrival = remember(reduced) { Animatable(if (reduced) 1f else 0f) }
            LaunchedEffect(arrival) {
                if (!reduced) arrival.animateTo(1f, tween(620, easing = LinearEasing))
            }
            HomeEdition(
                plan, local, session, plays, rememberHomeEditionActions(nav, playing),
                reduced, remember { mutableStateOf(null) }, arrival.asState(),
            )
        }
    }
}

internal fun Modifier.editionArrival(edition: HomeEdition, step: Int = 0): Modifier {
    if (edition.reduced) return this
    return graphicsLayer {
        val fraction = ((edition.arrival.value - .055f * step.coerceIn(0, 7)) / .60f).coerceIn(0f, 1f)
        val left = 1f - fraction
        alpha = 1f - left * left
        translationY = 15.dp.toPx() * left * left * left
    }
}

/** Only the sharp image fetches a cover. The background reads its 12x12 cache-only sample. */
@Composable
internal fun EditionArtwork(edition: HomeEdition, cover: String, modifier: Modifier, focused: Boolean = false) {
    var ready by remember(cover) { mutableStateOf(false) }
    LaunchedEffect(focused, ready, cover) { if (focused && ready) edition.light.value = cover }
    FrontRowSharpArtwork(cover, { ready = true }, modifier.background(Immersive.Raised))
}

/** Transition between the actual sleeves' colors, without a second full-size decode or live blur. */
@Composable
internal fun HomeEditionLight(edition: HomeEdition, sample: Bitmap?, modifier: Modifier = Modifier) {
    if (SolidSurfacesPref.on || edition.plan.fullBleed) return
    val page = Immersive.Page
    val color = remember(sample, page) {
        if (sample == null || sample.isRecycled) null else
            Color(sample.getPixel(2, 4)) to Color(sample.getPixel(9, 7))
    }
    val strength = if (Immersive.light) .17f else .36f
    val left = animateColorAsState(lerp(page, color?.first ?: SpotlessHomeGreen, if (color == null) .07f else strength),
        if (edition.reduced) snap() else tween(440), label = "sleeve edge")
    val right = animateColorAsState(lerp(page, color?.second ?: Immersive.Raised, strength),
        if (edition.reduced) snap() else tween(520), label = "sleeve light")
    Box(modifier.drawBehind {
        drawRect(Brush.horizontalGradient(listOf(left.value, right.value)))
        drawRect(Brush.verticalGradient(0f to Color.Transparent, .44f to page.copy(alpha = .19f), 1f to page))
    })
}

@Composable
internal fun HomeEditionLead(edition: HomeEdition, nav: NavController, header: Dp) {
    val plan = edition.plan
    val played = edition.actions.playing
    @Composable fun shortcuts() {
        if (plan.shortcuts.isNotEmpty()) Box(Modifier.editionArrival(edition, 3)) {
            HomeShortcutRail(nav, plan.shortcuts, played)
        }
    }
    Column(Modifier.fillMaxWidth()) {
        when (plan.layout) {
            HomeLayout.APERTURE -> {
                if (plan.fullBleed) Aperture(edition, header)
                shortcuts()
                EditionSongList(edition, R.string.home_edition_repeat)
            }
            HomeLayout.RECORD_DESK -> {
                if (plan.shortcuts.isNotEmpty()) RecordDesk(edition)
                if (plan.feature.isNotEmpty()) EditionPicks(edition, portrait = false)
                EditionSongList(edition, R.string.aa_recent)
            }
            HomeLayout.REWIND -> {
                Rewind(edition)
                shortcuts()
            }
            HomeLayout.PRISM -> {
                if (plan.feature.isNotEmpty()) EditionPicks(edition, portrait = true)
                plan.remaining.firstOrNull()?.let {
                    Box(Modifier.editionArrival(edition, 4)) { ShelfSection(nav, it, played, compact = true) }
                }
                EditionSongList(edition, R.string.aa_recent)
                shortcuts()
            }
            HomeLayout.LISTENING_ROOM -> {
                if (plan.feature.isNotEmpty()) ListeningRoom(edition)
                EditionSongList(edition, R.string.home_edition_quick)
                shortcuts()
            }
            else -> Unit
        }
    }
}

@Composable
internal fun EditionHeading(
    text: String, modifier: Modifier = Modifier, trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier.fillMaxWidth().padding(horizontal = Immersive.Gutter).heightIn(min = 43.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(text, Modifier.weight(1f).semantics { heading() }, style = Immersive.Title.homeDisplay(),
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        trailing?.invoke()
    }
}

@Composable
internal fun EditionTextButton(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(modifier.heightIn(min = 48.dp).immersiveClickable(onClick).padding(start = 8.dp),
        contentAlignment = Alignment.CenterEnd) {
        Text(label, style = Immersive.Caption.homeText().copy(fontSize = 13.sp, fontWeight = FontWeight.Bold,
            color = Immersive.inkOf(SpotlessHomeGreen)))
    }
}

@Composable
internal fun EditionPlay(
    edition: HomeEdition, item: HomeItem, size: Dp, modifier: Modifier = Modifier, solid: Boolean = false,
) {
    val uri = item.playUri
    val playing = rememberHomeCardPlaying(uri, edition.actions.playing).value
    val pending = edition.actions.pending == uri
    val color = if (solid) Color.Black else Immersive.OnArtwork
    val icon = when { pending -> Icons.Rounded.Close; playing -> Icons.Rounded.Pause; else -> Icons.Rounded.PlayArrow }
    val action = stringResource(when {
        pending -> R.string.home_edition_cancel
        playing -> R.string.immersive_player_pause
        else -> R.string.immersive_player_play
    })
    Box(modifier.size(size.coerceAtLeast(48.dp)).testTag("home_edition_play_$uri")
        .immersiveClickable({ edition.actions.play(item) }, pressedScale = if (edition.reduced) 1f else .9f),
        contentAlignment = Alignment.Center) {
        val plate = if (solid) Modifier.clip(CircleShape).background(SpotlessHomeGreen)
            else Modifier.background(Immersive.Scrim.copy(alpha = .38f), CircleShape).frontRowGlass(CircleShape, selected = true)
        Box(Modifier.size(size).then(plate), contentAlignment = Alignment.Center) {
            if (pending && !edition.reduced) CircularProgressIndicator(Modifier.size(size - 4.dp), color = color, strokeWidth = 1.5.dp)
            GlyphSwap(icon) {
                Icon(it, contentDescription = "$action · " + item.name, tint = color, modifier = Modifier.size(size * .55f))
            }
        }
    }
}
