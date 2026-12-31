package com.music.spotui.ui.immersive.launch

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import app.myspoti.engine.R
import com.music.spotui.data.api.SupportReminder
import com.music.spotui.ui.immersive.Immersive
import kotlin.math.roundToInt

/** Observe, never consume, so the same gesture can reach the real Home below. */
internal fun Modifier.dismissLaunchOnTouch(onPress: () -> Unit = {}, onDismiss: () -> Unit): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        // Reveal the app immediately, even through a long press or drag.
        onPress()
        // Leave the ancestor in the hit path until Home has received the final pointer up.
        // Do not wait for an *unconsumed* up: a Home clickable legitimately consumes it.
        do {
            val event = awaitPointerEvent(PointerEventPass.Final)
        } while (event.changes.any { it.pressed })
        onDismiss()
    }
}

/** A decorative layer over the real Home, never a window, player, network request or startup gate. */
@Composable
internal fun EmeraldLaunch(onFinished: () -> Unit, backdrop: ImageBitmap? = null) {
    val plate = backdrop ?: com.music.spotui.ui.components.rememberArrivalArtwork(R.drawable.emerald_launch_plate).value
    val state = remember { mutableStateOf(EmeraldLaunchMotion().frame(0L)) }
    val finish = rememberUpdatedState(onFinished)
    LaunchedEffect(Unit) {
        val motion = EmeraldLaunchMotion()
        val start = withFrameNanos { it }
        while (true) {
            val frame = withFrameNanos { motion.frame((it - start) / 1_000_000L) }
            if (frame.finished) break
            state.value = frame
        }
        finish.value()
    }
    EmeraldLaunchArtwork(plate) { state.value }
}

/** The original M outline and the hand-drawn centerline are independent paths. */
@Composable
internal fun EmeraldLaunchArtwork(backdrop: ImageBitmap?, frame: () -> EmeraldFrame) {
    val silhouette = remember { PathParser().parsePathString(MARK).toPath() }
    val pen = remember {
        val path = PathParser().parsePathString(CENTERLINE).toPath()
        PathMeasure().apply { setPath(path, forceClosed = false) }
    }
    val trace = remember { Path() }
    // Light: the page's own colour and a deeper green, so nothing turns black on the way to a white Home.
    val light = Immersive.light
    val green = Immersive.inkOf(SupportReminder.Accent.MYSPOTI_GREEN.color)
    val ground = if (light) Immersive.Page else Color.Black
    Canvas(Modifier.fillMaxSize()) {
        val current = frame()
        if (current.finished) return@Canvas
        if (current.surface > 0f) {
            drawRect(ground, alpha = current.surface)
            if (backdrop != null && !light) {
                val crop = maxOf(size.width / backdrop.width, size.height / backdrop.height)
                val camera = crop * (1.0f + 0.08f * (1f - current.surface))
                val w = (backdrop.width * camera).roundToInt()
                val h = (backdrop.height * camera).roundToInt()
                drawImage(
                    backdrop,
                    dstOffset = IntOffset(((size.width - w) / 2).roundToInt(), ((size.height - h) / 2).roundToInt()),
                    dstSize = IntSize(w.coerceAtLeast(1), h.coerceAtLeast(1)),
                    alpha = current.surface * (0.45f + 0.55f * current.light),
                    filterQuality = FilterQuality.Low,
                )
            }
        }
        if (current.ink <= 0f || current.stroke <= 0f) return@Canvas
        val scale = (size.width * 0.18f / 693f) * current.zoom
        withTransform({
            translate(size.width / 2, size.height / 2)
            scale(scale, scale, pivot = Offset.Zero)
            translate(-626.5f, -517.85f)
        }) {
            if (current.stroke >= 0.995f) {
                drawPath(silhouette, green, alpha = current.ink)
            } else {
                trace.rewind()
                pen.getSegment(0f, pen.length * current.stroke, trace, startWithMoveTo = true)
                clipPath(silhouette) {
                    drawPath(trace, green, alpha = current.ink, style = Stroke(140f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
            }
        }
    }
}

private const val MARK = "M280,621 C280,535 320,444 385,391 C436,347 492,319 557,319 C631,319 683,366 683,432 C683,477 656,522 667,527 C674,531 684,516 700,497 C736,451 779,413 825,413 C866,413 895.5,443.5 895.5,483 C895.5,519 875,558 874,584 C873,599 880,604 892,600 C911,594 921,576 937,573.7 C958,570 973,586.8 973,607.5 C973,657 917,716.7 857,716.7 C808,716.7 777,682 777,636 C777,607 787.2,579 795.6,551 C803,527 799.4,512 784.4,512 C764,512 750,534 731,562 C683,635 655,707.3 599,707.3 C559,707.3 535,674 535,633 C535,581 584,512 584,471 C584,448 569,432.6 542,432.6 C466,432.6 368.8,545 368.8,665 C369,692.5 355.5,711 336,711 C306,711 280,674 280,621 Z"
private const val CENTERLINE = "M325,664 C316,540 408,403 526,378 C644,353 655,425 608,543 C566,651 593,704 682,565 C761,435 854,412 846,516 C837,599 812,707 899,653 C919,642 931,622 942,611"
