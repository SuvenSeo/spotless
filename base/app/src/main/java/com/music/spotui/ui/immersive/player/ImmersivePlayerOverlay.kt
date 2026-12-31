/*
 * Adapted from BitChord (https://github.com/kushagrasinghx/BitChord), GPL-3.0-or-later,
 * app/src/main/java/com/music/bitchord/ui/player/PlayerSheetMotion.kt and
 * sharedUi/src/jvmSharedMain/kotlin/com/music/bitchord/ui/player/PlayerDock.kt at edc1e6f.
 * Modified for Myspoti, 2026-10.
 *
 * Changes: only the sheet's motion is kept: it opens and closes on one critically damped spring
 * (stiffness 195) and a pull down carries the finger's speed into it. The Material sheet window,
 * the window animations and the cover docking into the mini player are left out.
 */
package com.music.spotui.ui.immersive.player

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import app.myspoti.FrameSurface
import com.music.spotui.di.SongPlayer
import com.music.spotui.ui.immersive.studioMusicPlayerActive
import com.music.spotui.ui.immersive.shell.LocalImmersiveBackdrop
import com.music.spotui.ui.immersive.shell.LocalImmersiveFrostPage
import com.music.spotui.ui.immersive.shell.backdrop.backdrops.LocalBackdropSourceAlpha
import com.music.spotui.ui.immersive.shell.backdrop.backdrops.layerBackdrop
import com.music.spotui.ui.immersive.shell.backdrop.backdrops.rememberLayerBackdrop
import com.music.spotui.ui.navigation.LocalPageSettled
import com.music.spotui.ui.navigation.PlayerSheet
import com.music.spotui.ui.navigation.LocalInsidePlayerOverlay
import com.music.spotui.ui.navigation.RecordPlayerOverlayFrames
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.filterNotNull

/** How far toward the bar a full back swipe pulls the player before it is let go. */
private const val PREDICTIVE_BACK_SHARE = 0.33f

/** A release faster than this (px/s) decides the sheet on its own, either way. */
private const val FLING_VELOCITY = 1_000f

/** How long the half stop's card takes to come in over the player it lies on. */
private const val HALF_CARD_MS = 220

private val PlayerCardShape = androidx.compose.foundation.shape.RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)

private fun slideSpec(reduce: Boolean) = com.music.spotui.ui.immersive.motion.ImmersiveMotion.slideSpring(reduce)

/**
 * The Immersive look's player over the pages, a drop-in for [com.music.spotui.ui.navigation.PlayerOverlay]:
 * driven by [PlayerSheet] (`open`, `show()`, `close()`), it rises from the mini when opened, follows
 * a pull down and closes with the finger's speed, closes on the back button and on any navigation.
 * A podcast episode gets [ImmersivePodcastPlayer].
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun ImmersivePlayerOverlay(navController: NavController) {
    // Any navigation from the player (album, artist, playlist…) lands on that page.
    LaunchedEffect(navController) {
        navController.currentBackStackEntryFlow.drop(1).collect { PlayerSheet.close() }
    }
    val open = PlayerSheet.open.value
    val reduce = com.music.spotui.ui.look.rememberReduceMotion()
    val fluid = com.music.spotui.ui.look.rememberFluidMotion()
    val reduceNow by rememberUpdatedState(reduce)
    val studioActive = studioMusicPlayerActive()
    // Every player drawn over a phone's page grows out of the mini player: Original, Full bleed,
    // Studio and episodes alike. Two panes have no capsule-to-page path of their own.
    val continuity = fluid && !reduce && !com.music.spotui.ui.components.windowSize().twoPane
    val widthLeads = !studioActive && immersiveFullBleedPlayer
    var heightPx by remember { mutableIntStateOf(0) }
    var widthPx by remember { mutableIntStateOf(0) }
    // How far down the sheet is (px): 0 open, the rest place away when it is down.
    val offset = remember { Animatable(0f) }
    // Fix the destination for the duration of each gesture. At full expansion the dock
    // can safely remeasure the return seat, e.g. if the bar folded during entry.
    fun restPx(): Float = PlayerSheet.restPx.takeIf { it > 0f } ?: heightPx.toFloat()
    var shown by remember { mutableStateOf(false) }
    // Invisible until it has been put under the capsule: no frame of it at rest before the rise.
    var primed by remember { mutableStateOf(false) }
    // The finger's hold on the sheet, or NaN when it has none.
    var held by remember { mutableFloatStateOf(Float.NaN) }
    var backOwner by remember { mutableStateOf<Any?>(null) }
    var releaseVelocity by remember { mutableFloatStateOf(0f) }
    var releaseId by remember { mutableIntStateOf(0) }
    // A finger has caught the player on its way down and still holds it.
    var caught by remember { mutableStateOf(false) }
    val settled = remember { mutableStateOf(false) }
    var entering by remember { mutableStateOf<FluidMiniAnchor.MiniPull?>(null) }
    fun sheetY(): Float {
        if (!held.isNaN()) return held
        val pull = entering ?: return offset.value
        return (restPx() - pull.distance).coerceIn(0f, restPx())
    }
    // The half stop: the song and the queue on a card half way up. The card comes in over the
    // player once that stop is chosen, and is let go of when the player rests at either end.
    val halfFits = rememberPlayerHalfFits()
    val halfIn = remember { Animatable(0f) }
    var halfShown by remember { mutableStateOf(false) }
    fun opened(): Float = 1f - sheetY() / restPx().coerceAtLeast(1f)
    fun halfAt(): Float = 1f - PlayerSheet.halfPx / restPx().coerceAtLeast(1f)
    fun halfCard(): Float = if (halfShown) halfIn.value * halfCardShare(opened(), halfAt()) else 0f
    fun halfFrame(): Float = if (halfShown) halfIn.value * halfFrameShare(opened(), halfAt()) else 0f
    fun measureHalf() {
        PlayerSheet.halfPx = if (halfFits) playerHalfTop(heightPx.toFloat(), restPx()) else 0f
        if (PlayerSheet.halfPx <= 0f) PlayerSheet.half.value = false
    }
    val dock = if (fluid) remember(continuity, widthLeads, widthPx > heightPx) {
        FluidPlayerDock(continuity && widthPx <= heightPx, widthLeads = widthLeads) { 1f - sheetY() / restPx().coerceAtLeast(1f) }
            .also { it.halfFrame = { halfFrame() } }
    } else null
    androidx.compose.runtime.DisposableEffect(dock) { onDispose { dock?.endHandoff() } }

    // While the player was open, the chrome may have finished folding, the phone may
    // have rotated, or the old capsule may have disappeared. Reacquire only at the fully
    // open endpoint: never retarget an in-flight sheet or one under a finger.
    fun refreshReturnSeat() {
        if (dock == null || !primed || !settled.value || heightPx <= 0 ||
            !held.isNaN() || entering != null || offset.value != 0f) return
        PlayerSheet.restPx = PlayerSheet.miniTop.takeIf { it > 0f && it < heightPx } ?: heightPx.toFloat()
        dock.capture(restPx(), heightPx, widthPx)
        dock.beginHandoff()
    }

    suspend fun land(target: Float, velocity: Float) {
        if (!fluid || reduce) {
            offset.animateTo(target, slideSpec(reduce), initialVelocity = velocity)
            return
        }
        val landing = FluidPlayerLanding(offset.value, target, restPx(), velocity)
        if (landing.millis == 0) offset.snapTo(target)
        else offset.animateTo(target, tween(landing.millis, easing = Easing(landing::at)))
    }

    // One owner for every landing, including a cancelled back or a drag during entry. A
    // second animateTo could cancel opening before it hid the underlying tabs from TalkBack.
    fun releaseSheet(velocity: Float, close: Boolean) {
        if (!PlayerSheet.open.value) return
        releaseVelocity = velocity
        releaseId++
        if (close) PlayerSheet.closeFromGesture()
    }
    val toHalf = PlayerSheet.half.value
    LaunchedEffect(toHalf, reduce) {
        if (!toHalf) return@LaunchedEffect
        // Asked for after the phone was turned: the stop is measured for the window as it is now, and
        // with no room for it the whole player stays as it is.
        if (primed && PlayerSheet.halfPx <= 0f) {
            refreshReturnSeat()
            measureHalf()
            if (!PlayerSheet.half.value) return@LaunchedEffect
        }
        halfShown = true
        if (reduce) halfIn.snapTo(1f) else halfIn.animateTo(1f, tween(HALF_CARD_MS))
    }
    // The window changed under the open player: the stop moves with it, or is gone on a phone turned
    // on its side, and the whole player takes over.
    LaunchedEffect(halfFits, heightPx) {
        if (heightPx <= 0 || !primed) return@LaunchedEffect
        val was = PlayerSheet.half.value
        refreshReturnSeat()
        measureHalf()
        if (was && PlayerSheet.open.value && settled.value && held.isNaN()) releaseId++
    }
    LaunchedEffect(open, releaseId, PlayerSheet.moves, reduce, fluid) {
        // Caught while closing: the finger owns the sheet until it lifts, and its release lands it.
        if (open && caught && primed) return@LaunchedEffect
        if (!open) {
            if (shown) refreshReturnSeat()
            backOwner = null
        }
        var velocity = releaseVelocity
        releaseVelocity = 0f
        if (!held.isNaN() || entering != null) {
            // The mini's pull may have been let go before this ran: its speed still counts.
            entering?.velocity?.let { velocity = it.coerceIn(-12f * restPx(), 12f * restPx()) }
            offset.snapTo(sheetY())
            entering = null
            held = Float.NaN
        }
        if (open) {
            shown = true
            if (!primed) {
                val pull = if (fluid) FluidMiniAnchor.current?.opening else null
                settled.value = false
                snapshotFlow { heightPx }.first { it > 0 }
                PlayerSheet.restPx = PlayerSheet.miniTop.takeIf { it > 0f && it < heightPx } ?: heightPx.toFloat()
                measureHalf()
                dock?.capture(restPx(), heightPx, widthPx)
                offset.snapTo(restPx())
                dock?.beginHandoff()
                entering = pull
                primed = true
                if (pull != null) {
                    // The mini still owns this exact pointer. Follow it at draw time; do not start
                    // an opening animation behind the user's finger. Closing cancels this wait.
                    val speed = snapshotFlow { pull.velocity }.filterNotNull().first()
                    offset.snapTo(sheetY())
                    entering = null
                    velocity = speed.coerceIn(-12f * offset.value, 0f)
                }
            }
            land(if (PlayerSheet.half.value) PlayerSheet.halfPx else 0f, velocity)
            if (PlayerSheet.open.value && held.isNaN()) {
                if (!PlayerSheet.half.value) {
                    halfShown = false
                    halfIn.snapTo(0f)
                }
                settled.value = true
                PlayerSheet.covering.value = true
                PlayerSheet.landed(open = true)
            }
        } else if (shown) {
            settled.value = false
            if (dock?.usingContinuity() != true) PlayerSheet.covering.value = false
            land(restPx(), velocity.coerceAtLeast(0f))
            // Caught on its very last frame: it is open again, and not put away.
            if (PlayerSheet.open.value) return@LaunchedEffect
            // A closed sheet is exactly closed, whatever a finger or a cancelled animation left.
            offset.snapTo(restPx())
            dock?.endHandoff()
            PlayerSheet.covering.value = false
            shown = false
            primed = false
            held = Float.NaN
            halfShown = false
            PlayerSheet.half.value = false
            halfIn.snapTo(0f)
            PlayerSheet.landed(open = false)
        }
    }
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose {
            PlayerSheet.covering.value = false
            PlayerSheet.half.value = false
            PlayerSheet.halfPx = 0f
            PlayerSheet.clearLandingCue()
        }
    }
    RecordPlayerOverlayFrames(when {
        !open && !shown -> null
        !open -> FrameSurface.PLAYER_CLOSE
        backOwner != null -> FrameSurface.PLAYER_BACK
        !settled.value -> FrameSurface.PLAYER_OPEN
        else -> FrameSurface.PLAYER
    })
    // The visible overlay owns Back even on its last frame and even without enhanced
    // motion. A second Back must not leak to the route that is still underneath it.
    androidx.activity.compose.PredictiveBackHandler(enabled = open || shown) { progress ->
        if (!PlayerSheet.open.value) {
            progress.collect { }
            return@PredictiveBackHandler
        }
        val owner = Any()
        backOwner = owner
        var moved = false
        try {
            refreshReturnSeat()
            val start = sheetY().coerceIn(0f, restPx())
            progress.collect { event ->
                if (!reduceNow && backOwner === owner && PlayerSheet.open.value) {
                    val share = if (dock?.usingContinuity() == true) 0.62f else PREDICTIVE_BACK_SHARE
                    held = start + (restPx() - start) * share * event.progress.coerceIn(0f, 1f)
                    moved = true
                }
            }
            if (backOwner === owner) releaseSheet(0f, close = true)
        } catch (cancelled: kotlin.coroutines.cancellation.CancellationException) {
            if (backOwner === owner && moved && !held.isNaN()) releaseSheet(0f, close = false)
            throw cancelled
        } finally {
            if (backOwner === owner) backOwner = null
        }
    }
    if (!shown) return
    // Compose's clickable asks the view for the system "click" sound on every tap; the Classic player
    // is silent, so the window's sound effects are off while this player is up (haptics are separate).
    val view = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.DisposableEffect(view) {
        val was = view.isSoundEffectsEnabled
        view.isSoundEffectsEnabled = false
        onDispose { view.isSoundEffectsEnabled = was }
    }

    val sheetDrag = remember(fluid, dock) {
        object : PlayerSheetDrag {
            override fun drag(delta: Float) {
                if (!PlayerSheet.open.value) return
                // A new real touch takes over from exactly the current predictive pose.
                backOwner = null
                if (held.isNaN()) {
                    refreshReturnSeat()
                    held = sheetY()
                }
                // Down to the capsule and no further: past it the player would leave the bar behind.
                held = (held + delta).coerceIn(0f, restPx())
            }

            override fun cancel() {
                if (!held.isNaN()) releaseSheet(0f, close = false)
            }

            override fun release(velocity: Float) {
                if (held.isNaN()) return
                val from = held
                val half = PlayerSheet.halfPx
                val close: Boolean
                if (half > 0f) {
                    val at = if (PlayerSheet.half.value) PlayerStop.HALF else PlayerStop.FULL
                    val stop = playerStopFor(at, from, velocity, restPx(), half)
                    close = stop == PlayerStop.MINI
                    if (!close) PlayerSheet.landAt(half = stop == PlayerStop.HALF)
                } else close = when {
                    fluid -> playerPullCloses(from, velocity, restPx())
                    velocity >= FLING_VELOCITY -> true
                    velocity <= -FLING_VELOCITY -> false
                    else -> from > restPx() / 2f
                }
                // Avoid a large fling overshooting the sheet and rebounding at the endpoint.
                val speed = if (fluid) velocity.coerceIn(-12f * from, 12f * (restPx() - from).coerceAtLeast(0f)) else velocity
                releaseSheet(speed, close)
            }
        }
    }

    val nowPlaying = androidx.compose.ui.res.stringResource(app.myspoti.engine.R.string.immersive_shell_now_playing)
    if (halfShown) HalfPlayerScrim { halfIn.value * halfScrimShare(opened(), halfAt()) }
    Box(
        Modifier
            .fillMaxSize()
            .onSizeChanged {
                widthPx = it.width
                heightPx = it.height
            }
            .graphicsLayer {
                val y = sheetY()
                translationY = if (fluid) y.coerceIn(0f, restPx()) else y
                if (dock != null && primed && dock.clipSheet(this)) return@graphicsLayer
                // The player rises as a card with rounded top corners, square once it is home.
                if (y > 0.5f) {
                    clip = true
                    shape = PlayerCardShape
                }
                // Gone by the time it reaches the bar: the last quarter of the slide dissolves
                // into the page and the capsule, instead of a strip of sleeve being cut off there.
                val rest = restPx().coerceAtLeast(1f)
                alpha = if (!primed) 0f else (1f - (y / rest - 0.75f) / 0.25f).coerceIn(0f, 1f)
            }
            // This detector lives *inside* the translated and clipped layer. A new press on
            // moving pixels catches the closing player in every mode: it stops under the finger,
            // follows it, and lands where the release sends it. A press outside hits the real page.
            .pointerInput(sheetDrag) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    if (PlayerSheet.open.value || !primed) return@awaitEachGesture
                    down.consume()
                    caught = true
                    held = sheetY()
                    PlayerSheet.resumeFromGesture()
                    val tracker = VelocityTracker()
                    tracker.addPointerInputChange(down)
                    var travelled = 0f
                    var lifted = false
                    try {
                        while (true) {
                            val change = awaitPointerEvent(PointerEventPass.Initial).changes
                                .firstOrNull { it.id == down.id } ?: break
                            tracker.addPointerInputChange(change)
                            val dy = change.positionChange().y
                            change.consume()
                            if (dy != 0f) {
                                travelled += kotlin.math.abs(dy)
                                sheetDrag.drag(dy)
                            }
                            if (!change.pressed) {
                                lifted = true
                                break
                            }
                        }
                    } finally {
                        caught = false
                        // A plain touch brings it back up; a pull decides by its place and speed.
                        if (lifted && travelled > viewConfiguration.touchSlop) sheetDrag.release(tracker.calculateVelocity().y)
                        else sheetDrag.cancel()
                    }
                }
            }
            .playerTouchShield()
            .semantics {
                testTagsAsResourceId = true
                paneTitle = nowPlaying
                isTraversalGroup = true
            }
            .testTag("spotless_player"),
    ) {
        // The glass sheets opened from the player (sound quality, devices…) sample the player, not
        // the page under it: the player records itself and stands in for the page recording.
        // Nothing recorded while neither Liquid Glass nor the recorded frost reads it.
        val outerGlass = LocalImmersiveBackdrop.current
        val outerFrost = LocalImmersiveFrostPage.current
        val playerPage = if (outerGlass != null || outerFrost != null) rememberLayerBackdrop() else null
        CompositionLocalProvider(
            LocalPageSettled provides settled,
            LocalInsidePlayerOverlay provides true,
            LocalPlayerSheetDrag provides sheetDrag,
            LocalFluidPlayerDock provides dock,
            LocalImmersiveBackdrop provides outerGlass?.let { playerPage },
            LocalImmersiveFrostPage provides outerFrost?.let { playerPage },
            // Hidden until primed, like the player itself: no frame of it at rest in the glass.
            LocalBackdropSourceAlpha provides { if (primed) 1f else 0f },
        ) {
            Box(Modifier.fillMaxSize().then(if (playerPage != null) Modifier.layerBackdrop(playerPage) else Modifier)) {
                // Under the half stop's card the whole player is neither seen nor read out.
                Box(Modifier.fillMaxSize().then(if (halfShown) Modifier.clearAndSetSemantics {} else Modifier)) {
                // A podcast episode gets the podcast player (15 s skips, speed); everything else the music one.
                if (SongPlayer.isEpisode) {
                    ImmersivePodcastPlayer(navController)
                } else {
                    val bridge = rememberImmersivePlayer(navController)
                    ImmersivePlayer(bridge.state, bridge.actions, navController = navController, studioActive = studioActive)
                }
                }
                if (halfShown) HalfPlayer(
                    navController, sheetDrag,
                    height = with(LocalDensity.current) { (heightPx - PlayerSheet.halfPx).coerceAtLeast(1f).toDp() },
                    share = { halfCard() },
                )
            }
        }
    }
}

/**
 * A hit-test target keeps touch on this player instead of the sibling page below it.
 * Do not consume its events: the queue, lyrics and drag handles need the pointer
 * sequence intact while they wait for touch slop. This adds no accessibility action.
 */
internal fun Modifier.playerTouchShield() = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) awaitPointerEvent()
    }
}
