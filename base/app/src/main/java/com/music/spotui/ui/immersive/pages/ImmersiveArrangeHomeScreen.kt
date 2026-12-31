/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.pages

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.navigation.NavController
import app.myspoti.engine.R
import com.music.spotui.data.home.HomeArrangement
import com.music.spotui.data.home.HomeArrangementPref
import com.music.spotui.data.home.HomeShelfRef
import com.music.spotui.data.mix.LivingMix
import com.music.spotui.data.preferences.HomeLayout
import com.music.spotui.data.preferences.HomeLayoutPref
import com.music.spotui.di.rememberSpotlessHapticFeedback
import com.music.spotui.ui.components.reorderSpeed
import com.music.spotui.ui.components.scrollWhileHeld
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.components.ImmersiveButton
import com.music.spotui.ui.immersive.components.ImmersiveCover
import com.music.spotui.ui.immersive.components.ImmersiveMessageState
import com.music.spotui.ui.immersive.components.immersiveClickable
import com.music.spotui.ui.immersive.screens.HomeShelfBoard
import com.music.spotui.ui.immersive.screens.HomeShelfPreview
import com.music.spotui.ui.immersive.screens.rememberLivingMixes
import com.music.spotui.ui.look.rememberReduceMotion
import com.music.spotui.ui.navigation.LivingMixesRoute

private const val ROW = "arrange:"

/**
 * Arrange Home: every shelf as a strip with its own covers, in the order Home shows them. A strip
 * moves by its handle, the minus puts it away and the plus brings it back to the place it had. Each
 * change is on Home at once, so there is nothing to save.
 */
@Composable
internal fun ImmersiveArrangeHomeScreen(navController: NavController) {
    val context = LocalContext.current
    val board by HomeShelfBoard.shelves.collectAsState()
    val arrangement = HomeArrangementPref.current
    // A mix is named by its own account: one put away in another account is not listed here.
    val mixes = rememberLivingMixes()
    val away = remember(arrangement, mixes) {
        val mine = mixes.mapTo(HashSet()) { it.shelfKey }
        arrangement.putAway.filter { !it.key.startsWith(LivingMix.SHELF) || it.key in mine }
    }
    // What Home showed, and what was away when the page opened: Home does not build those, and one
    // brought back must be listed at once. Opened before Home was drawn, the shelves as last known.
    val known = remember(board, mixes) {
        val mine = mixes.mapTo(HashSet()) { it.shelfKey }
        val here = board.mapTo(HashSet()) { it.key }
        board + arrangement.slots.filter { (it.hidden || board.isEmpty()) && it.key !in here &&
            (!it.key.startsWith(LivingMix.SHELF) || it.key in mine) }.map { HomeShelfPreview(it.key, it.title) }
    }
    val shown = remember(known, arrangement) {
        val byKey = known.associateBy { it.key }
        arrangement.visible(known.map { it.ref }).mapNotNull { byKey[it.key] }
    }
    val covers = remember(known) { known.associate { it.key to it.covers } }
    // What "Back to Spotify's order" replaced, so the same button can bring it back.
    var replaced by remember { mutableStateOf<HomeArrangement?>(null) }

    val listState = rememberLazyListState()
    val haptic = rememberSpotlessHapticFeedback()
    val drag = remember(listState) { ShelfDrag(listState, haptic) }
    drag.shown = shown
    drag.onDrop = { rows ->
        replaced = null
        HomeArrangementPref.set(context, HomeArrangementPref.current.withOrder(rows.map { it.ref }))
    }
    val density = LocalDensity.current.density
    LaunchedEffect(drag, drag.held, density) { drag.scrollAtEdges(density) }
    val rows = drag.rows ?: shown
    val reduce = rememberReduceMotion()

    fun hide(shelf: HomeShelfRef, hidden: Boolean) {
        replaced = null
        haptic.performHapticFeedback(if (hidden) HapticFeedbackType.ToggleOff else HapticFeedbackType.ToggleOn)
        HomeArrangementPref.set(context, HomeArrangementPref.current.withHidden(shelf.key, hidden, shown.map { it.ref }))
    }

    val opening = HomeLayoutPref.current.takeIf { it != HomeLayout.CURRENT && it != HomeLayout.PREVIOUS }
    val note = if (opening == null) stringResource(R.string.home_arrange_note)
        else stringResource(R.string.home_arrange_note_layout, stringResource(opening.homeTitleRes))

    ImmersivePage(
        title = stringResource(R.string.home_arrange_title),
        subtitle = note,
        onBack = { navController.navigateUp() },
        listState = listState,
    ) {
        if (rows.isEmpty() && away.isEmpty()) {
            item(key = "arrange-empty") {
                ImmersiveMessageState(
                    stringResource(R.string.home_arrange_empty),
                    actionLabel = stringResource(R.string.home_arrange_open_home),
                    onAction = { navController.navigateUp() },
                )
            }
            return@ImmersivePage
        }
        itemsIndexed(rows, key = { _, shelf -> ROW + shelf.key }, contentType = { _, _ -> "shelf" }) { index, shelf ->
            val held = drag.held == shelf.key
            ShelfStrip(
                title = shelf.title,
                covers = shelf.covers,
                modifier = Modifier
                    // The same chain held or not, or the handle's own gesture would be rebuilt under the finger.
                    .animateItem(
                        fadeInSpec = null, fadeOutSpec = null,
                        placementSpec = if (held || reduce) null else spring(
                            stiffness = Spring.StiffnessMediumLow, visibilityThreshold = IntOffset.VisibilityThreshold),
                    )
                    .zIndex(if (held) 1f else 0f)
                    .graphicsLayer { translationY = if (held) drag.offset else 0f }
                    .background(if (held) Immersive.Raised else Color.Transparent)
                    .shelfMoves(index, rows, drag),
            ) {
                StripButton(Icons.Rounded.Remove, stringResource(R.string.home_arrange_hide, shelf.title)) { hide(shelf.ref, true) }
                Box(
                    Modifier.size(48.dp).then(drag.handle(shelf.key)),
                    contentAlignment = Alignment.Center,
                ) {
                    // Moving by hand; the strip's own actions say it to TalkBack.
                    Icon(Icons.Rounded.DragHandle, contentDescription = null, tint = Immersive.TextTertiary, modifier = Modifier.size(24.dp))
                }
            }
        }
        if (away.isNotEmpty()) {
            item(key = "arrange-away") {
                Text(
                    stringResource(R.string.home_arrange_away),
                    style = Immersive.Title,
                    modifier = Modifier.padding(horizontal = Immersive.Gutter).padding(top = 30.dp, bottom = 6.dp),
                )
            }
            items(away, key = { "away:" + it.key }, contentType = { "shelf" }) { shelf ->
                ShelfStrip(shelf.title, covers[shelf.key].orEmpty(), away = true) {
                    StripButton(Icons.Rounded.Add, stringResource(R.string.home_arrange_show, shelf.title)) { hide(shelf, false) }
                    Spacer(Modifier.width(48.dp))
                }
            }
        }
        item(key = "arrange-foot") {
            Column(Modifier.fillMaxWidth().padding(horizontal = Immersive.Gutter).padding(top = 28.dp)) {
                ImmersiveButton(
                    text = stringResource(R.string.mix_make_a_shelf),
                    onClick = { navController.navigate(LivingMixesRoute.route) { launchSingleTop = true } },
                    icon = Icons.Rounded.Add,
                    modifier = Modifier.fillMaxWidth(),
                )
                val undo = replaced
                if (undo != null || arrangement.active) {
                    Box(
                        Modifier.fillMaxWidth().padding(top = 8.dp).heightIn(min = 48.dp).immersiveClickable(onClick = {
                            replaced = if (undo == null) arrangement else null
                            HomeArrangementPref.set(context, undo ?: HomeArrangement())
                        }),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            stringResource(if (undo != null) R.string.home_arrange_undo else R.string.home_arrange_reset),
                            style = Immersive.Body.copy(color = Immersive.AccentInk),
                        )
                    }
                }
            }
        }
    }
}

/** The way in, at the foot of Home's shelves. */
@Composable
internal fun ArrangeHomeEntry(onClick: () -> Unit) {
    Box(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 18.dp), contentAlignment = Alignment.Center) {
        ImmersiveButton(stringResource(R.string.home_arrange_title), onClick, icon = Icons.Rounded.SwapVert)
    }
}

/** A shelf in small: up to three of its covers, one behind the other, its name, and what can be done with it. */
@Composable
private fun ShelfStrip(
    title: String,
    covers: List<String>,
    modifier: Modifier = Modifier,
    away: Boolean = false,
    controls: @Composable () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.fillMaxWidth().heightIn(min = 76.dp)
            .padding(start = Immersive.Gutter, end = Immersive.Gutter - 12.dp, top = 8.dp, bottom = 8.dp),
    ) {
        Box(Modifier.width(92.dp).graphicsLayer { alpha = if (away) .45f else 1f }) {
            if (covers.isEmpty()) ImmersiveCover(null, Modifier.size(56.dp), Immersive.CoverSmall)
            // The first cover in front and whole, the next two looking out from behind it.
            covers.take(3).withIndex().reversed().forEach { (i, cover) ->
                ImmersiveCover(
                    cover,
                    Modifier.offset(x = (18 * i).dp).size(56.dp)
                        .graphicsLayer { scaleX = 1f - .1f * i; scaleY = scaleX },
                    Immersive.CoverSmall,
                )
            }
        }
        Text(
            title,
            style = Immersive.Headline.copy(color = if (away) Immersive.TextSecondary else Immersive.Text),
            maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
        )
        controls()
    }
}

@Composable
private fun StripButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Box(Modifier.size(48.dp).immersiveClickable(onClick = onClick, pressedScale = .9f), contentAlignment = Alignment.Center) {
        Box(
            Modifier.size(28.dp).background(Immersive.PressedFill, androidx.compose.foundation.shape.CircleShape),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, contentDescription = label, tint = Immersive.Text, modifier = Modifier.size(18.dp)) }
    }
}

/** Moving a strip without a drag: TalkBack's own actions, one place up or down. */
@Composable
private fun Modifier.shelfMoves(index: Int, rows: List<HomeShelfPreview>, drag: ShelfDrag): Modifier {
    val earlier = stringResource(R.string.immersive_queue_move_earlier)
    val later = stringResource(R.string.immersive_queue_move_later)
    fun move(to: Int): Boolean {
        if (drag.held != null || to !in rows.indices) return false
        drag.onDrop(rows.toMutableList().apply { add(to, removeAt(index)) })
        return true
    }
    return semantics(mergeDescendants = true) {
        customActions = if (drag.held != null) emptyList() else buildList {
            if (index > 0) add(CustomAccessibilityAction(earlier) { move(index - 1) })
            if (index < rows.lastIndex) add(CustomAccessibilityAction(later) { move(index + 1) })
        }
    }
}

/** The strip being moved: the order as it stands under the finger, given to [onDrop] when it lifts. */
private class ShelfDrag(private val list: LazyListState, private val haptic: HapticFeedback) {
    /** The strips while one moves; null the rest of the time, when [shown] is what is drawn. */
    var rows by mutableStateOf<List<HomeShelfPreview>?>(null)
        private set
    var held by mutableStateOf<String?>(null)
        private set
    var offset by mutableFloatStateOf(0f)
        private set
    /** Set at every composition. */
    var shown: List<HomeShelfPreview> = emptyList()
    var onDrop: (List<HomeShelfPreview>) -> Unit = {}

    private fun begin(key: String) {
        rows = shown
        held = key
        offset = 0f
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
    }

    private fun follow() {
        val key = held ?: return
        val order = rows ?: return
        val visible = list.layoutInfo.visibleItemsInfo
        val item = visible.firstOrNull { it.key == ROW + key } ?: return
        val centre = (item.offset + offset + item.size / 2f).toInt()
        val target = visible.firstOrNull {
            it.key != item.key && (it.key as? String)?.startsWith(ROW) == true && centre in it.offset until it.offset + it.size
        } ?: return
        val from = order.indexOfFirst { it.key == key }
        val to = order.indexOfFirst { ROW + it.key == target.key }
        // Another move may arrive before the last one was laid out: wait for it.
        if (from < 0 || to < 0 || to - from != target.index - item.index) return
        // Keeps the list still when its first row is one of the two.
        if (list.firstVisibleItemIndex == item.index || list.firstVisibleItemIndex == target.index)
            list.requestScrollToItem(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset)
        rows = order.toMutableList().apply { add(to, removeAt(from)) }
        // Strips differ in height once a name wraps: going down, the two end at the same line.
        offset += item.offset - if (to > from) target.offset + target.size - item.size else target.offset
        haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
    }

    private fun end(dropped: Boolean) {
        if (held == null) return
        val order = rows
        held = null
        offset = 0f
        rows = null
        if (dropped && order != null && order.map { it.key } != shown.map { it.key }) onDrop(order)
    }

    fun handle(key: String): Modifier = Modifier.pointerInput(this, key) {
        try {
            detectDragGestures(
                onDragStart = { begin(key) },
                onDragEnd = { end(dropped = true) },
                onDragCancel = { end(dropped = false) },
            ) { change, amount -> change.consume(); offset += amount.y; follow() }
        } finally {
            if (held == key) end(dropped = false)
        }
    }

    suspend fun scrollAtEdges(density: Float) {
        val key = held ?: return
        scrollWhileHeld(
            active = { held == key },
            speed = speed@{
                val info = list.layoutInfo
                val item = info.visibleItemsInfo.firstOrNull { it.key == ROW + key } ?: return@speed 0f
                reorderSpeed(density, item.offset + offset, item.size, info.viewportStartOffset, info.viewportEndOffset,
                    list.canScrollBackward, list.canScrollForward)
            },
        ) { step ->
            val moved = list.scrollBy(step)
            if (moved != 0f && held == key) {
                offset += moved
                follow()
            }
        }
    }
}
