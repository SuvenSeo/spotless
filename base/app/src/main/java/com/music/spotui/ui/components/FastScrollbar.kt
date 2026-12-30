package com.music.spotui.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.music.spotui.ui.theme.AppText
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/** Read only from placement or the frame consumer; never recompose the bar on each scroll sample. */
private inline fun <T> LazyListState.measureThumb(
    read: (first: Int, fraction: Float, last: Int, hiddenLast: Float, rowSize: Int) -> T,
): T {
    val info = layoutInfo
    val first = firstVisibleItemIndex
    val row = info.visibleItemsInfo.firstOrNull { it.index == first }
    val last = info.visibleItemsInfo.lastOrNull()
    val size = (row?.size ?: 1).coerceAtLeast(1)
    val fraction = (firstVisibleItemScrollOffset.toFloat() / size).coerceIn(0f, 1f)
    val hidden = if (last == null) 0f else {
        val end = info.viewportEndOffset - info.afterContentPadding
        ((last.offset + last.size - end).toFloat() / last.size.coerceAtLeast(1)).coerceIn(0f, 1f)
    }
    return read(first, fraction, last?.index ?: first, hidden, size)
}

/** A draggable thumb for long lists. One pending seek at most, regardless of pointer sample rate. */
@Composable
fun FastScrollbar(state: LazyListState, modifier: Modifier = Modifier, minItems: Int = 30) {
    val total by remember(state) { derivedStateOf { state.layoutInfo.totalItemsCount } }
    if (total <= minItems) return
    val thumbPx = with(LocalDensity.current) { 56.dp.toPx() }
    val requests = remember(state, total, thumbPx) { Channel<Float>(Channel.CONFLATED) }
    var finger by remember(requests) { mutableFloatStateOf(-1f) }
    val dragging by remember(requests) { derivedStateOf { finger >= 0f } }
    var visible by remember(state) { mutableStateOf(false) }
    val scrolling = state.isScrollInProgress
    LaunchedEffect(scrolling, dragging) {
        if (scrolling || dragging) visible = true else { delay(1200); visible = false }
    }
    val opacity = animateFloatAsState(if (visible) 1f else 0f, label = "scrollbar")
    val drawn by remember(opacity) { derivedStateOf { opacity.value > 0f } }
    if (!drawn) return

    LaunchedEffect(requests) {
        for (request in requests) {
            withFrameNanos { }
            val fraction = requests.tryReceive().getOrNull() ?: request
            if (!fraction.isFinite() || state.layoutInfo.totalItemsCount != total) continue
            state.measureThumb { first, hidden, last, tail, rowSize ->
                val span = last - first + 1f - hidden - tail
                val position = scrubPosition(total, fraction, span)
                val index = position.toInt()
                state.requestScrollToItem(index, ((position - index) * rowSize).roundToInt())
            }
        }
    }
    // On long lists many rows fit into a single thumb pixel. Observe the final, rounded
    // position in placement, leaving the finger and seek calculations at full precision.
    val thumbY = remember(requests) {
        derivedStateOf(structuralEqualityPolicy()) {
            val travel = (state.layoutInfo.viewportSize.height - thumbPx).coerceAtLeast(0f)
            val fraction = if (finger >= 0f) finger else state.measureThumb { first, hidden, last, tail, _ ->
                thumbProgress(total, first, hidden, last, tail, state.canScrollBackward, state.canScrollForward)
            }
            (fraction * travel).roundToInt()
        }
    }
    Box(modifier.fillMaxHeight().width(28.dp).graphicsLayer { alpha = opacity.value }) {
        Box(
            Modifier
                .align(androidx.compose.ui.Alignment.TopEnd)
                .offset { IntOffset(0, thumbY.value) }
                .padding(end = 3.dp)
                .size(width = 5.dp, height = 56.dp)
                .background(AppText.copy(alpha = if (dragging) 0.8f else 0.5f), RoundedCornerShape(50))
        )
        Box(
            Modifier.fillMaxHeight().width(28.dp).pointerInput(requests) {
                fun scrub(y: Float) {
                    val travel = (size.height - thumbPx).coerceAtLeast(1f)
                    finger = ((y - thumbPx / 2f) / travel).coerceIn(0f, 1f)
                    requests.trySend(finger)
                }
                try {
                    detectVerticalDragGestures(
                        onDragStart = { scrub(it.y) },
                        onDragEnd = { finger = -1f },
                        onDragCancel = {
                            finger = -1f
                            requests.trySend(Float.NaN)
                        },
                    ) { change, _ ->
                        change.consume()
                        scrub(change.position.y)
                    }
                } finally { finger = -1f }
            }
        )
    }
}
