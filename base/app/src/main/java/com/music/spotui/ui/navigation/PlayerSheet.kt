package com.music.spotui.ui.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.navigation.NavController
import app.myspoti.FrameSurface
import com.music.spotui.di.HapticLanding
import com.music.spotui.di.Haptics
import com.music.spotui.ui.screens.PlayerScreen
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first

/**
 * The full player, shown over the pages instead of being one of them, like the official
 * app: pulled down, it uncovers the page it was opened from, with the mini player and the
 * tabs already in place, and closing it leaves them there.
 */
object PlayerSheet {
    val open = mutableStateOf(false)

    /**
     * The player is open and at rest over the pages: TalkBack reads only the player, not the
     * pages and tabs under it (they are hidden from accessibility until the close starts).
     */
    val covering = mutableStateOf(false)

    private val landingCue = HapticLanding()

    /**
     * While the Immersive player is open: it rests half way up, the song and the queue on it,
     * instead of over the whole page. Kept through a close, which starts from there.
     */
    internal val half = mutableStateOf(false)

    /** The half stop's top edge (px), or 0 where the window has no room for one. */
    internal var halfPx by mutableFloatStateOf(0f)

    /** A change of stop asked for without a drag, while the player is already open. */
    internal var moves by mutableIntStateOf(0)
        private set

    fun show() = showWhole(deliberate = false)
    fun close() = changeOpen(target = false, deliberate = false)
    internal fun showFromGesture() = showWhole(deliberate = true)
    internal fun closeFromGesture() = changeOpen(target = false, deliberate = true)

    /** A finger caught the player as it closed: open again, on its way to the stop it had. */
    internal fun resumeFromGesture() = changeOpen(target = true, deliberate = true)

    /** The half stop, from the mini player or from the whole one. */
    internal fun showHalf() {
        if (half.value && open.value) return
        half.value = true
        if (open.value) move(deliberate = true) else changeOpen(target = true, deliberate = true)
    }

    private fun showWhole(deliberate: Boolean) {
        val rises = open.value && half.value
        half.value = false
        if (rises) move(deliberate) else changeOpen(target = true, deliberate = deliberate)
    }

    private fun move(deliberate: Boolean) {
        landingCue.request(open = true, deliberate = deliberate)
        moves++
    }

    /** A drag let go between two stops of the open player: the landing there is felt once. */
    internal fun landAt(half: Boolean) {
        if (this.half.value != half) landingCue.request(open = true, deliberate = true)
        this.half.value = half
    }

    private fun changeOpen(target: Boolean, deliberate: Boolean) {
        if (open.value == target) return
        landingCue.request(target, deliberate)
        open.value = target
    }

    /** A mini pull begins visually before its release decides whether it was deliberate. */
    internal fun acceptOpenPull() {
        if (!open.value) return
        landingCue.request(open = true, deliberate = true)
        if (covering.value) landed(open = true)
    }

    internal fun landed(open: Boolean) {
        if (this.open.value == open && landingCue.take(open)) Haptics.settle()
    }

    internal fun clearLandingCue() = landingCue.request(open.value, deliberate = false)

    /** The mini player's top edge in the window (px), where the player rises from and goes back to. */
    var miniTop by mutableFloatStateOf(0f)

    /**
     * How far down the player already is when a pull closed it (px). The close starts from here
     * instead of from the top, so the sheet carries on from the finger rather than jumping.
     */
    var pullDown by mutableFloatStateOf(0f)

    /**
     * The place the sheet comes to rest when it closes (px down). Worked out once, when the player
     * opens: the mini player's edge if it is on screen, else the foot of the window. Closing
     * returns to that same place, so opening and closing are one movement.
     */
    var restPx by mutableFloatStateOf(0f)
}

/**
 * Keeps [PlayerSheet.miniTop] on the mini player's own top edge while it is composed, and clears
 * it when the bar leaves the screen: a close must never sink into a bar that is no longer there.
 */
fun Modifier.miniPlayerAnchor(): Modifier = this then MiniPlayerAnchorElement

private object MiniPlayerAnchorElement : androidx.compose.ui.node.ModifierNodeElement<MiniPlayerAnchorNode>() {
    override fun create() = MiniPlayerAnchorNode()
    override fun update(node: MiniPlayerAnchorNode) {}
    override fun equals(other: Any?): Boolean = other === this
    override fun hashCode(): Int = System.identityHashCode(this)
    override fun androidx.compose.ui.platform.InspectorInfo.inspectableProperties() {
        name = "miniPlayerAnchor"
    }
}

private class MiniPlayerAnchorNode : Modifier.Node(), androidx.compose.ui.node.GlobalPositionAwareModifierNode {
    override fun onGloballyPositioned(coordinates: androidx.compose.ui.layout.LayoutCoordinates) {
        if (coordinates.isAttached) PlayerSheet.miniTop = coordinates.boundsInWindow().top
    }
    override fun onDetach() {
        PlayerSheet.miniTop = 0f
    }
}

/**
 * How far the player's content has come in while it opens (0 .. 1), read in draw lambdas: the
 * cover, the titles and the controls fade in once the sheet is under way, after its background.
 */
val LocalPlayerReveal = androidx.compose.runtime.staticCompositionLocalOf<() -> Float> { { 1f } }

/*
 * Opening, as the official app: the player grows out of the mini player. Its background rises
 * from the mini player's top edge and fades in over the first part of the way, then the cover,
 * titles and controls fade in and settle a few dp up. Closing plays it backwards: the content
 * fades first, then the sheet sinks into the mini player and fades into it. No dimming of the
 * page behind: darker than the player's own background, it made the screen blink dark then light
 * on the first and last frames (measured on a recording, reported).
 *
 * It replaces a cover flown between the two players (a copy that ran out of step with the real
 * one: a ghost square during the slide, a lone cover crossing the page on the way down) and a
 * slide whose clock started on the frame that built the whole player (its first frames lost
 * to that work: the "jump" at the start).
 */
private const val OPEN_MS = 380
private const val CLOSE_MS = 300
/** The sheet's background is fully there by this share of the way. */
private const val SHEET_FADE = 0.3f
private val CloseEasing = CubicBezierEasing(0.4f, 0f, 0.2f, 1f)

@Composable
fun PlayerOverlay(navController: NavController) {
    // Any navigation from the player (album, artist, playlist…) lands on that page.
    LaunchedEffect(navController) {
        navController.currentBackStackEntryFlow.drop(1).collect { PlayerSheet.close() }
    }
    val open = PlayerSheet.open.value
    val progress = remember { Animatable(0f) }
    var shown by remember { mutableStateOf(false) }
    val settled = remember { mutableStateOf(false) }
    var heightPx by remember { mutableIntStateOf(0) }
    // "Remove animations": the player is there, or gone, at once.
    val reduce = com.music.spotui.ui.look.rememberReduceMotion()
    LaunchedEffect(open, reduce) {
        if (open) {
            val wasShown = shown
            shown = true
            settled.value = false
            if (!wasShown) {
                // Laid out first: the rest place is the mini player's edge, known only once the
                // window has a height. Snapped here and kept, so closing returns to the same place
                // even if the bar moves or disappears in between.
                snapshotFlow { heightPx }.first { it > 0 }
                PlayerSheet.restPx = PlayerSheet.miniTop.takeIf { it > 0f && it < heightPx } ?: heightPx.toFloat()
                PlayerSheet.pullDown = 0f
                progress.snapTo(0f)
                withFrameNanos { }
            }
            if (reduce) progress.snapTo(1f) else progress.animateTo(1f, tween(OPEN_MS, easing = Decelerate))
            settled.value = true
            PlayerSheet.landed(open = true)
        } else if (shown) {
            settled.value = false
            // A pull that closed the player: the sheet continues from where the finger let go
            // rather than snapping back to the top first.
            val rest = PlayerSheet.restPx
            val pulled = PlayerSheet.pullDown
            PlayerSheet.pullDown = 0f
            if (rest > 0f && pulled > 0f) progress.snapTo((1f - pulled / rest).coerceIn(0f, 1f))
            if (reduce) progress.snapTo(0f) else progress.animateTo(0f, tween(CLOSE_MS, easing = CloseEasing))
            // A closed sheet is exactly closed, whatever a cancelled animation left behind.
            progress.snapTo(0f)
            shown = false
            PlayerSheet.landed(open = false)
        }
    }
    DisposableEffect(Unit) { onDispose { PlayerSheet.clearLandingCue() } }
    RecordPlayerOverlayFrames(when {
        !open && !shown -> null
        !open -> FrameSurface.PLAYER_CLOSE
        !settled.value -> FrameSurface.PLAYER_OPEN
        else -> FrameSurface.PLAYER
    })
    BackHandler(enabled = open || shown) {
        if (PlayerSheet.open.value) PlayerSheet.closeFromGesture()
    }
    if (!shown) return
    val reveal = remember { { ((progress.value - 0.25f) / 0.6f).coerceIn(0f, 1f) } }
    Box(
        Modifier.fillMaxSize().onSizeChanged { heightPx = it.height }.graphicsLayer {
            val p = progress.value
            val from = PlayerSheet.restPx.takeIf { it > 0f } ?: heightPx.toFloat()
            translationY = (1f - p) * from
            // A layer alpha only over the first part of the way: the open player draws plain.
            alpha = (p / SHEET_FADE).coerceIn(0f, 1f)
        },
    ) {
        CompositionLocalProvider(LocalPageSettled provides settled, LocalPlayerReveal provides reveal, LocalInsidePlayerOverlay provides true) {
            // A podcast episode gets the podcast player (±15 s, speed, sleep timer, no shuffle);
            // everything else keeps the music player.
            // The player's bare texts use the body style as it is (no app-wide letter spacing).
            androidx.compose.material3.ProvideTextStyle(com.music.spotui.ui.theme.Typography.bodyLarge) {
                if (com.music.spotui.di.SongPlayer.isEpisode) {
                    com.music.spotui.ui.screens.PodcastPlayerScreen(navController)
                } else {
                    PlayerScreen(navController)
                }
            }
        }
    }
}
