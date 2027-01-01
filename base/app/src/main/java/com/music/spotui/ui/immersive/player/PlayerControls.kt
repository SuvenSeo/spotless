/*
 * Adapted from BitChord (https://github.com/kushagrasinghx/BitChord), GPL-3.0-or-later,
 * sharedUi/src/jvmSharedMain/kotlin/com/music/bitchord/ui/player/PlayerControls.kt and
 * sharedUi/src/jvmSharedMain/kotlin/com/music/bitchord/ui/theme/ArtworkPalette.kt at edc1e6f.
 * Modified for Myspoti, 2026-10.
 *
 * Changes: the scrubber, the transport, the volume and the row at the foot. Quality badges,
 * Automix, lossless, the output/party capsule and the autoplay toggle are left out; the glyphs
 * are Material Icons Rounded; the pale player tint is read from the cover colours the mesh
 * backdrop already extracted, and the part of the palette code made of colours published by a
 * streaming service is dropped. 2.9.1: the glass plate and the capsule of segments are gone — the
 * page is the sleeve and the controls lie on its own fade, so nothing is boxed at all.
 */
package com.music.spotui.ui.immersive.player

import com.music.spotui.ui.components.wideClickable
import com.music.spotui.ui.components.zoneOn
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.setProgress
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.MutableFloatState
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.ColorUtils
import app.myspoti.engine.R
import com.music.spotui.ui.components.playerClock
import com.music.spotui.ui.components.rememberFrameClock
import com.music.spotui.ui.immersive.shell.GlassHold
import com.music.spotui.ui.immersive.shell.glassRim
import com.music.spotui.ui.look.MeshPalette
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.VolumeDown
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.runtime.remember
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import com.music.spotui.di.Haptics
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.look.ThinSlider
import com.music.spotui.ui.components.RepeatIcons
import kotlin.math.roundToInt

/**
 * The colour every secondary line and glyph in the player is set in: the cover's own colour
 * lifted pale rather than a translucent white. White wherever nothing provides it. The title and
 * the controls stay white on purpose.
 *
 * A [State], not a colour: the players animate it (the cover's own tint comes in over
 * [com.music.spotui.ui.immersive.motion.ImmersiveMotion.TINT_MS]), and a colour here would
 * recompose everything under the provider on every frame of that fade. Provided once, the
 * provider never changes; only what reads [State.value] follows, and a [Modifier.drawBehind]
 * reader follows without recomposing at all.
 */
internal val LocalPlayerTint = staticCompositionLocalOf<State<Color>> { NoTint }
internal val PlayerControlPress = com.music.spotui.ui.components.PressScaleIndication(0.86f) {
    com.music.spotui.ui.immersive.motion.ImmersiveMotion.pressSpring()
}

private val NoTint = mutableStateOf(Color.White)

/**
 * The player's tint as a fill, painted from [LocalPlayerTint] while drawing: a tint fade redraws
 * the plate without recomposing the row of controls it lies under.
 */
@Composable
internal fun tintBackground(alpha: Float): Modifier {
    val tint = LocalPlayerTint.current
    return Modifier.drawBehind { drawRect(tint.value.copy(alpha = alpha)) }
}

/** The pale tint's lightness in dark; in light a deep one, since the words over it are near-black. */
private val PLAYER_TINT_LIGHTNESS: Float get() = if (Immersive.light) 0.32f else 0.88f
private const val PLAYER_TINT_MAX_SATURATION = 0.40f

/** Below this a swatch is black, white or grey to the eye, whatever hue HSL assigns it. */
private const val TINT_MIN_CHROMA = 0.08f

/** The player's side margin, under the sleeve's words and controls. */
internal val PLAYER_GUTTER = 24.dp

/**
 * How wide the player's content is ever allowed to get: a volume slider stretched across a
 * tablet isn't a bigger player, just a coarser one.
 */
internal val PLAYER_MAX_WIDTH = 560.dp

/**
 * The pale tint of [palette]'s first colour that is actually visible (real chroma), or white for
 * a cover with no colour worth echoing: a near-black with a trace of red is "pink" at full
 * saturation in HSL, and lifting it pale would put a pink on the player that is nowhere on the cover.
 */
internal fun playerTintOf(palette: MeshPalette): Color {
    val source = palette.colors.firstOrNull { maxOf(it.red, it.green, it.blue) - minOf(it.red, it.green, it.blue) >= TINT_MIN_CHROMA }
        ?: return Immersive.OnArtwork
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(source.toArgb(), hsl)
    hsl[1] = hsl[1].coerceIn(0.18f, PLAYER_TINT_MAX_SATURATION)
    hsl[2] = PLAYER_TINT_LIGHTNESS
    return Color(ColorUtils.HSLToColor(hsl))
}

/**
 * The seek bar and its two clocks: elapsed on the left, what is left on the right. The playhead is
 * read per tick, in the bar's draw and in the two times, so a tick redraws the bar and recomposes
 * only the times, not the player the bar sits in.
 */
@Composable
internal fun PlayerScrubber(
    state: ImmersivePlayerState,
    onSeek: (Long) -> Unit,
    /** h:mm:ss for an episode, m:ss for a song. */
    format: (Long) -> String = ::playerClock,
) {
    val scrub = rememberPlayerScrub(state.occurrenceKey, state.positionMs, state.durationMs)
    // As many ticks as the bar has pixels to move, as the Classic player's: ~5 a second on a long song.
    // Covered by a sheet: nothing of the bar is on screen, and the page is not the glass's source
    // while one is up (see GlassHold), so the clock stops until the sheet goes.
    val frame = rememberFrameClock(state.playing && !state.buffering && !GlassHold.held, fps = 15)
    // A crossfade: the times go from the outgoing song to the new one half way, with the
    // credits, dimmed through the switch rather than jumping at full strength.
    Column(
        Modifier
            .fillMaxWidth()
            .graphicsLayer { alpha = state.blend?.let { 0.3f + 0.7f * it.wordsAlpha() } ?: 1f },
    ) {
        PlayerSeekBar(
            owner = scrub,
            durationMs = state.durationMs,
            format = format,
            value = {
                frame.value // redraw each frame
                scrub.shown(state.positionMs(), state.durationMs)
            },
            onDrag = scrub::drag,
            onCancel = scrub::cancel,
            onRelease = { scrub.release { onSeek((it * (state.seekLengthMs?.invoke() ?: state.durationMs)).toLong()) } },
            loading = state.buffering && !scrub.scrubbing,
            // AutoMix: the mix's stretch in the accent from the moment it is planned, beating while it plays.
            mixZone = { state.mixCue?.zoneOn(state.durationMs, incomingShown = state.blend?.outgoingWords == false) },
            mixColor = com.music.spotui.ui.immersive.Immersive.Accent,
        )
        // The clocks at this player's own size (the look's caption), not a smaller one.
        PlayerScrubTimes(scrub, state, frame, format, Immersive.Caption.copy(fontSize = 12.sp, lineHeight = 13.sp), LocalPlayerQuiet.current)
    }
    TintedSpeedNote(Modifier.fillMaxWidth().wrapContentWidth(Alignment.CenterHorizontally))
}

/**
 * The speed note under the bar, reading the page's tint in a scope of its own: a tint fade then
 * recomposes this line alone, not the bar and its two clocks with it.
 */
@Composable
private fun TintedSpeedNote(modifier: Modifier = Modifier) {
    com.music.spotui.ui.components.PlaybackSpeedNote(
        LocalPlayerTint.current.value.copy(alpha = 0.8f),
        com.music.spotui.ui.immersive.Immersive.AccentInk,
        modifier,
    )
}

/**
 * The bar on its own, for the players that set their clocks themselves. [value] is read in the
 * draw of the bar, as ThinSlider has it; the ends of the track are marked by a tick at either end.
 */
@Composable
internal fun PlayerSeekBar(
    owner: PlayerScrub,
    durationMs: Long,
    format: (Long) -> String,
    value: () -> Float,
    onDrag: (Float) -> Unit,
    onRelease: () -> Unit,
    onCancel: () -> Unit,
    loading: Boolean,
    modifier: Modifier = Modifier,
    mixZone: () -> ClosedFloatingPointRange<Float>? = { null },
    mixColor: Color = Immersive.OnArtwork,
    trackInk: Color = Immersive.OnArtwork,
) {
    val seekDescription = stringResource(R.string.playback_seek_description)
    // TalkBack reads a rounded value, not the frame's: one update a percent, not sixty a second.
    val readValue = remember(value) {
        androidx.compose.runtime.derivedStateOf {
            val f = value()
            if (f.isFinite()) (f.coerceIn(0f, 1f) * 100f).roundToInt() / 100f else 0f
        }
    }
    val flick = rememberScrubFlick(owner, durationMs, onRelease)
    Box(modifier.fillMaxWidth()) {
        ThinSlider(
            value = value,
            onGrab = flick.grab,
            onFling = flick.fling,
            holding = owner.scrubbing,
            onValueChange = onDrag,
            onValueChangeFinished = onRelease,
            onValueChangeCancelled = onCancel,
            gestureKey = owner,
            loading = loading,
            // Restore the 13.0.1 pressed size without reducing the touch band or
            // moving the clocks, changing the gesture owner, or affecting TalkBack.
            idleHeight = 8.dp,
            activeHeight = if (com.music.spotui.data.preferences.Spotless13LookPref.on) 12.dp else 16.dp,
            touchHeight = 34.dp,
            activeColor = trackInk,
            inactiveColor = trackInk.copy(alpha = 0.30f),
            mixZone = mixZone,
            mixColor = mixColor,
            modifier = Modifier
                .fillMaxWidth()
                .semantics {
                    contentDescription = seekDescription
                    progressBarRangeInfo = androidx.compose.ui.semantics.ProgressBarRangeInfo(readValue.value, 0f..1f)
                    setProgress { requested ->
                        if (!requested.isFinite()) return@setProgress false
                        onDrag(requested.coerceIn(0f, 1f))
                        onRelease()
                        true
                    }
                },
        )
        // The two ends of the track, as Apple Music marks them: a hairline sitting on the bar's own
        // ends, thin enough that the capsule's shape is still the capsule's. Drawn over the bar, in
        // the bar's own white: on the unfilled end it reads, under the fill it all but disappears.
        val tint = LocalPlayerTint.current
        // matchParentSize, not fillMaxSize: the box is as tall as the slider, and a child that
        // fills the *offered* size made it as tall as the rest of the player (the whole controls
        // column collapsed to nothing and the cover became the header's thumbnail).
        Canvas(Modifier.matchParentSize()) {
            // Read at the draw: the tint's own fade redraws the ticks without recomposing the bar.
            val tick = tint.value.copy(alpha = 0.55f)
            val tickWidth = 2.dp.toPx()
            val tickHeight = 3.dp.toPx()
            val inset = 3.dp.toPx()
            val middle = size.height / 2f
            val corner = androidx.compose.ui.geometry.CornerRadius(tickHeight / 2f)
            drawRoundRect(
                color = tick,
                topLeft = androidx.compose.ui.geometry.Offset(inset, middle - tickHeight / 2f),
                size = androidx.compose.ui.geometry.Size(tickWidth, tickHeight),
                cornerRadius = corner,
            )
            drawRoundRect(
                color = tick,
                topLeft = androidx.compose.ui.geometry.Offset(size.width - inset - tickWidth, middle - tickHeight / 2f),
                size = androidx.compose.ui.geometry.Size(tickWidth, tickHeight),
                cornerRadius = corner,
            )
        }
        if (durationMs > 0L) GlassSliderLens(
            held = owner.scrubbing, value = { owner.value }, ink = trackInk,
            trackHeight = if (com.music.spotui.data.preferences.Spotless13LookPref.on) 12.dp else 16.dp,
        )
        if (com.music.spotui.ui.look.rememberFluidMotion() && durationMs > 0L) {
            androidx.compose.runtime.key(owner) { FluidSeekHint(owner, durationMs, format) }
        }
    }
}

/**
 * The elapsed and remaining times under the bar, read per tick of [frame]. While the bar is held
 * they follow the thumb — the left one where it is, the right one what is left from there — and the
 * song's own pair comes back when it is let go. Both are set in tabular figures: a proportional face
 * makes each second a little wider or narrower than the last, and the line shivers at every tick.
 */
@Composable
private fun PlayerScrubTimes(
    scrub: PlayerScrub,
    state: ImmersivePlayerState,
    frame: State<Long>,
    format: (Long) -> String,
    style: androidx.compose.ui.text.TextStyle,
    alpha: Float,
    lift: Dp = 8.dp,
    centerLabel: (@Composable () -> Unit)? = null,
) {
    // The tick runs at the bar's rate (~15 a second) and this is read on every one of them; the
    // two labels change only when a second turns over (or under a held thumb). The state carries
    // the second itself and the words are built from it, so a tick that moved no second compared
    // two numbers instead of formatting two clocks, a formatter and a buffer each.
    val shownSeconds = remember(scrub, state) {
        derivedStateOf {
            frame.value
            val duration = state.durationMs.coerceAtLeast(0L)
            val elapsed = (scrub.shown(state.positionMs(), duration) * duration).toLong()
            elapsed / 1000L to (duration - elapsed).coerceAtLeast(0L) / 1000L
        }
    }
    val (elapsed, remaining) = shownSeconds.value
    val (elapsedText, remainingText) = remember(elapsed, remaining, format) {
        format(elapsed * 1000L) to "-" + format(remaining * 1000L)
    }
    val tint = LocalPlayerTint.current
    // Under a held thumb the clocks come up to full strength: they are what you are reading then.
    val color = remember(tint, alpha, scrub) { ColorProducer { tint.value.copy(alpha = if (scrub.scrubbing) 1f else alpha) } }
    // ThinSlider deliberately keeps media time left-to-right; the translated digits follow
    // the same axis, rather than mirrored labels that contradict the touch direction.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                // The slider's touch band is taller than its bar: the clocks sit back up under it.
                .offset(y = -lift),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (centerLabel == null) {
                ClockText(elapsedText, style, color)
                ClockText(remainingText, style, color)
            } else {
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) { ClockText(elapsedText, style, color) }
                Box(Modifier.weight(2f), contentAlignment = Alignment.Center) { centerLabel() }
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) { ClockText(remainingText, style, color) }
            }
        }
    }
}

/** One clock, in the tabular figures that keep it from shivering as the seconds change. */
@Composable
private fun ClockText(text: String, style: androidx.compose.ui.text.TextStyle, color: ColorProducer) {
    Text(text = text, style = style.copy(fontFeatureSettings = "tnum"), color = color)
}

/**
 * Scrubber, transport, volume, the row at the foot and the extensions' buttons: the controls under
 * the credits. Nothing is boxed here — the sleeve's own fade is the ground a control needs.
 */
@Composable
internal fun PlayerControlsBlock(
    state: ImmersivePlayerState,
    actions: ImmersivePlayerActions,
    volume: PlayerVolume,
    lyricsOpen: Boolean,
    queueOpen: Boolean,
    showVolume: Boolean,
    onToggleLyrics: () -> Unit,
    onToggleQueue: () -> Unit,
    onOpenDevices: () -> Unit,
    compact: Boolean = false,
    showFooter: Boolean = true,
    showTransport: Boolean = true,
) {
    Column(Modifier.fillMaxWidth()) {
        PlayerScrubber(state = state, onSeek = actions.seekTo)
        if (showTransport) PlayerControlsTransport(state, actions, compact)
        if (showVolume) {
            OriginalVolumeRow(volume, Modifier.fillMaxWidth().padding(horizontal = 4.dp), compact = true)
        }
        if (showFooter) PlayerControlsFooter(volume, lyricsOpen, queueOpen, onToggleLyrics, onToggleQueue,
            onOpenDevices, compact)
        // Buttons from extensions (player.buttons), under the player's own controls.
        val extTrack = androidx.compose.runtime.remember(state.title, state.artist) { com.music.spotui.extensions.Extensions.currentTrack() }
        com.music.spotui.extensions.MirrorIndicator()
        com.music.spotui.extensions.ExtensionPlayerButtons(extTrack)
        Spacer(Modifier.height(if (compact) 4.dp else 10.dp))
    }
}

/** The same transport is pinned above the footer in a short, wide window. */
@Composable
internal fun PlayerControlsTransport(state: ImmersivePlayerState, actions: ImmersivePlayerActions, compact: Boolean = false) {
    Box(Modifier.fillMaxWidth().padding(top = if (compact) 0.dp else 6.dp, bottom = if (compact) 4.dp else 10.dp)) {
        OriginalTransportRow(
            isPlaying = state.playing,
            isLoading = state.buffering,
            playbackRequested = state.playbackRequested,
            onPrevious = actions.previous,
            onPlayPause = actions.playPause,
            onNext = actions.next,
            hold = rememberPlayerHoldSeek(state, actions.seekTo),
            compact = compact,
        )
    }
}

/** Keep the same three accessible actions fixed at the foot on a short window. */
@Composable
internal fun PlayerControlsFooter(
    volume: PlayerVolume,
    lyricsOpen: Boolean,
    queueOpen: Boolean,
    onToggleLyrics: () -> Unit,
    onToggleQueue: () -> Unit,
    onOpenDevices: () -> Unit,
    compact: Boolean = false,
) {
    FullBleedFooter(
        lyricsOpen = lyricsOpen,
        queueOpen = queueOpen,
        output = rememberOutputGlyph(muted = rememberMuted(volume)),
        onLyrics = onToggleLyrics,
        onOutput = onOpenDevices,
        onQueue = onToggleQueue,
        modifier = Modifier.padding(top = if (compact) 0.dp else 4.dp),
    )
}

/*
 * The Original player's controls (Settings > Display, Player style > Original): the scrubber with
 * its two clocks, the transport row, the volume row and the compact row at the foot, as the
 * Immersive look had them before 2.9 — the round glyphs and the capsule of segments included.
 */

/** m:ss. */
internal fun originalFormatTime(ms: Long): String {
    val total = (ms.coerceAtLeast(0L) / 1000L).toInt()
    return "%d:%02d".format(total / 60, total % 60)
}

/**
 * The seek bar, with elapsed and remaining either side under it. The playhead is read per tick,
 * in the bar's draw and in the two times, so a tick redraws the bar and recomposes only the times,
 * not the player the bar sits in.
 */
@Composable
internal fun OriginalScrubber(
    state: ImmersivePlayerState,
    onSeek: (Long) -> Unit,
    centerLabel: (@Composable () -> Unit)? = null,
    cinematic: Boolean = false,
    /** h:mm:ss for an episode, m:ss for a song. */
    format: (Long) -> String = ::originalFormatTime,
) {
    val scrub = rememberPlayerScrub(state.occurrenceKey, state.positionMs, state.durationMs)
    // As many ticks as the bar has pixels to move, as the Classic player's: ~5 a second on a long song.
    // Covered by a sheet: nothing of the bar is on screen, and the page is not the glass's source
    // while one is up (see GlassHold), so the clock stops until the sheet goes.
    val frame = rememberFrameClock(state.playing && !state.buffering && !GlassHold.held, fps = 15)
    // A crossfade: the times go from the outgoing song to the new one half way, with the
    // credits, dimmed through the switch rather than jumping at full strength.
    Column(Modifier.fillMaxWidth().graphicsLayer { alpha = state.blend?.let { 0.3f + 0.7f * it.wordsAlpha() } ?: 1f }) {
        PlayerSeekBar(
            owner = scrub,
            durationMs = state.durationMs,
            format = format,
            value = { frame.value; scrub.shown(state.positionMs(), state.durationMs) },
            onDrag = scrub::drag,
            onCancel = scrub::cancel,
            onRelease = { scrub.release { onSeek((it * (state.seekLengthMs?.invoke() ?: state.durationMs)).toLong()) } },
            loading = state.buffering && !scrub.scrubbing,
            // AutoMix: the mix's stretch in the accent from the moment it is planned, beating while it plays.
            mixZone = { state.mixCue?.zoneOn(state.durationMs, incomingShown = state.blend?.outgoingWords == false) },
            mixColor = com.music.spotui.ui.immersive.Immersive.Accent,
            trackInk = Immersive.OnArtwork,
        )
        OriginalScrubTimes(frame, scrub, state, centerLabel, cinematic, format)
        TintedSpeedNote(Modifier.align(Alignment.CenterHorizontally).offset(y = (-4).dp))
    }
}

/** The elapsed and remaining times under the seek bar, in tabular figures. */
@Composable
private fun OriginalScrubTimes(
    frame: State<Long>,
    scrub: PlayerScrub,
    state: ImmersivePlayerState,
    centerLabel: (@Composable () -> Unit)?,
    cinematic: Boolean = false,
    format: (Long) -> String = ::originalFormatTime,
) {
    val quiet = LocalPlayerQuiet.current
    PlayerScrubTimes(
        scrub, state, frame, format, Immersive.Caption, if (cinematic) maxOf(.84f, quiet) else quiet,
        lift = if (centerLabel == null) 9.dp else 3.dp,
        centerLabel = centerLabel,
    )
}

/** Keep the control available even while the source is changing. The short caption
 * describes the decoder input, not a provider's promise or a bit-perfect output. */
@Composable
internal fun playerQualityCaption(state: ImmersivePlayerState): String {
    val uri = com.music.spotui.di.SongPlayer.nowPlaying.value.uri
    val routing = com.music.spotui.di.SongPlayer.routing
    if (state.song == null && uri.isBlank() && !routing && !state.buffering) return ""
    val fallback = stringResource(R.string.quality_sheet_title)
    if (routing || !state.playing || state.buffering || state.deviceName != null || state.blend != null) return fallback
    if (!com.music.spotui.di.LocalPlayer.active.value) {
        return androidx.compose.runtime.key(uri) {
            com.music.spotui.ui.components.playingSourceLabel()
        }.ifBlank { fallback }
    }
    val format = com.music.spotui.ui.components.currentLocalInput() ?: return fallback
    val mime = format.sampleMimeType?.takeIf { it.isNotBlank() } ?: return fallback
    val codec = if (mime == "audio/raw") "PCM" else com.music.spotui.ui.components.codecName(mime)
    return if (format.sampleRate > 0) stringResource(R.string.lossless_sheet_file, codec, com.music.spotui.audio.BitPerfect.khz(format.sampleRate))
        else codec
}

/**
 * Translucent circular button used for the track menu and the like control. [active] brightens
 * the disc rather than only the glyph: it sits on artwork of any colour, and a white icon on a
 * white-ish sleeve has no tint change left to make.
 */
@Composable
internal fun CircleGlyph(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    active: Boolean = false,
    feedback: Boolean = true,
) {
    val fluid = com.music.spotui.ui.look.rememberFluidMotion()
    val reduce = com.music.spotui.ui.look.rememberReduceMotion()
    val emphasis = if (fluid) animateFloatAsState(
        if (active) 1.08f else 1f,
        com.music.spotui.ui.immersive.motion.ImmersiveMotion.releaseSpring(),
        label = "playerFavorite",
    ) else null
    val discAlpha = animateFloatAsState(
        targetValue = if (active) 0.34f else 0.18f,
        animationSpec = if (reduce) androidx.compose.animation.core.snap() else tween(180),
        label = "glyphDisc",
    )
    val glyphInteraction = remember { MutableInteractionSource() }
    val tint = LocalPlayerTint.current
    Box(
        modifier = Modifier
            .size(34.dp)
            .wideClickable(horizontal = 7.dp, vertical = 7.dp, interactionSource = glyphInteraction, onClick = {
                if (feedback) Haptics.click()
                onClick()
            })
            // The plate itself answers the finger, glyph and all. Outside the clip, so it can grow.
            .glassSwell(com.music.spotui.ui.immersive.shell.rememberGlassPress(glyphInteraction))
            .glassRim(CircleShape)
            .clip(CircleShape)
            // Rounded by the existing clip; the fade only repaints the disc.
            .drawBehind {
                drawRect(tint.value.copy(alpha = discAlpha.value))
                drawControlSheen()
            },
        contentAlignment = Alignment.Center,
    ) {
        // The star fills with the same little spring as every other glyph that changes state.
        com.music.spotui.ui.components.GlyphSwap(icon) { glyph ->
            Icon(
                imageVector = glyph,
                contentDescription = contentDescription,
                tint = tint.value,
                modifier = Modifier.size(19.dp).then(if (emphasis == null) Modifier else Modifier.graphicsLayer {
                    scaleX = emphasis.value
                    scaleY = emphasis.value
                }),
            )
        }
    }
}

/** While the engine is starting a requested song, its spinner remains a Pause target. */
@Composable
internal fun BufferingTransportTarget(
    requested: Boolean,
    onPause: () -> Unit,
    modifier: Modifier,
    tint: Color,
    indicatorSize: Dp,
    strokeWidth: Dp,
) {
    val pauseLabel = stringResource(R.string.immersive_player_pause)
    val bufferingLabel = stringResource(R.string.immersive_player_buffering)
    Box(
        modifier = modifier.then(if (requested) Modifier
            .clickable(role = Role.Button, onClick = onPause)
            .clearAndSetSemantics {
                // Do not announce the spinner as another control inside the named button.
                contentDescription = pauseLabel
                stateDescription = bufferingLabel
                role = Role.Button
                onClick { onPause(); true }
            } else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        CircularProgressIndicator(color = tint, strokeWidth = strokeWidth, modifier = Modifier.size(indicatorSize))
    }
}

/** The skip glyphs' touch box, beside the larger play button. */
private val ORIGINAL_SKIP_TOUCH_SIZE = 64.dp

/**
 * The skip glyphs are drawn a little flatter than they are wide, so the pair reads lower and
 * longer next to the play button without losing any width.
 */
private const val ORIGINAL_SKIP_HEIGHT_SCALE = 0.85f

/** Previous, play/pause, next: bare glyphs, no backgrounds. */
@Composable
internal fun OriginalTransportRow(
    isPlaying: Boolean,
    /** While the stream resolves and buffers, the play glyph would be a lie. */
    isLoading: Boolean,
    playbackRequested: Boolean,
    onPrevious: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    /** The press-and-hold on the skip glyphs: a tap still skips, a hold winds the song. */
    hold: PlayerHoldSeek? = null,
    appleSkipIcons: Boolean = false,
    compact: Boolean = false,
    cinematic: Boolean = false,
) {
    val playSize = if (cinematic) (if (compact) 34.dp else 49.dp) else if (compact) 68.dp else 88.dp
    val playTouch = if (cinematic) (if (compact) 52.dp else 68.dp) else if (compact) 72.dp else 92.dp
    val skipTouch = if (cinematic) 48.dp else if (compact) 56.dp else ORIGINAL_SKIP_TOUCH_SIZE
    val skipSize = if (cinematic) (if (compact) 25.dp else 34.dp) else skipTouch
    Row(
        modifier = Modifier.fillMaxWidth(),
        // SpaceAround, not SpaceEvenly: the outer margins take half a gap.
        horizontalArrangement = Arrangement.SpaceAround,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OriginalTransportGlyph(
            icon = if (appleSkipIcons) Icons.Rounded.FastRewind else Icons.Rounded.SkipPrevious,
            contentDescription = stringResource(R.string.immersive_player_previous),
            size = skipSize,
            touchSize = skipTouch,
            heightScale = ORIGINAL_SKIP_HEIGHT_SCALE,
            onClick = onPrevious,
            hold = hold,
            direction = -1,
            keyboard = cinematic,
        )
        // The spinner and the button hand over in a short fade, not in one frame.
        com.music.spotui.ui.components.LoadedFade(isLoading) { loading ->
        if (loading) {
            // Same footprint as the play/pause target: a smaller box would shunt everything below it.
            BufferingTransportTarget(
                requested = isLoading && playbackRequested,
                onPause = onPlayPause,
                modifier = Modifier.size(playTouch),
                tint = Immersive.OnArtwork,
                indicatorSize = 38.dp,
                strokeWidth = 3.dp,
            )
        } else {
            OriginalTransportGlyph(
                icon = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = stringResource(if (isPlaying) R.string.immersive_player_pause else R.string.immersive_player_play),
                size = playSize,
                touchSize = playTouch,
                onClick = onPlayPause,
            )
        }
        }
        OriginalTransportGlyph(
            icon = if (appleSkipIcons) Icons.Rounded.FastForward else Icons.Rounded.SkipNext,
            contentDescription = stringResource(R.string.immersive_player_next),
            size = skipSize,
            touchSize = skipTouch,
            heightScale = ORIGINAL_SKIP_HEIGHT_SCALE,
            onClick = onNext,
            hold = hold,
            direction = 1,
            keyboard = cinematic,
        )
    }
}

/**
 * Transport glyph. The circular clip belongs on the touch target, never on the [Icon]: clipping
 * the icon itself shaves the corners off wide glyphs.
 *
 * A skip glyph given a [hold] and a [direction] takes the press itself: released before
 * [HOLD_SEEK_DELAY_MS] it is the tap it always was, held longer it winds the song that way and
 * lands where the finger lifts, as Apple Music's does.
 */
@Composable
internal fun OriginalTransportGlyph(
    icon: ImageVector,
    contentDescription: String,
    size: Dp,
    touchSize: Dp = size,
    onClick: () -> Unit,
    heightScale: Float = 1f,
    hold: PlayerHoldSeek? = null,
    direction: Int = 0,
    keyboard: Boolean = false,
) {
    Box(
        modifier = Modifier
            .size(touchSize)
            // A transport button answers the finger: it shrinks under it and springs back, as every
            // other control of this look does. No ripple.
            .transportPress(hold = hold, direction = direction, label = contentDescription, onClick = onClick, keyboard = keyboard),
        contentAlignment = Alignment.Center,
    ) {
        // Play and pause swap as in the Classic player (the skip glyphs never change).
        com.music.spotui.ui.components.GlyphSwap(icon) { glyph ->
            Icon(
                imageVector = glyph,
                // The cinematic hold-skip glyph's label is on the full focus/touch target,
                // not this smaller icon, so TalkBack and keyboard agree about its geometry.
                contentDescription = if (keyboard) null else contentDescription,
                tint = Immersive.OnArtwork,
                modifier = Modifier
                    .size(size)
                    .then(if (heightScale != 1f) Modifier.graphicsLayer { scaleY = heightScale } else Modifier),
            )
        }
    }
}

/** How far a pressed glyph shrinks, as every press in this look does. */
private const val TRANSPORT_PRESS_SCALE = 0.88f
private val TransportPress = com.music.spotui.ui.components.PressScaleIndication(TRANSPORT_PRESS_SCALE) {
    com.music.spotui.ui.immersive.motion.ImmersiveMotion.pressSpring()
}

/**
 * The press of a transport glyph: a snap shrink and spring back over a disc of glass. With a
 * [hold] the same press stretches — the glyph stays shrunk while the song winds, and letting go
 * springs it back without the tap. Nothing is consumed until the hold is certain, so a tap, a
 * scroll or a drag of the sheet keeps working.
 */
@Composable
private fun Modifier.transportPress(
    hold: PlayerHoldSeek?,
    direction: Int,
    label: String,
    onClick: () -> Unit,
    keyboard: Boolean = false,
): Modifier {
    if (hold == null) {
        val source = remember { MutableInteractionSource() }
        return this
            .glassTouchDisc(com.music.spotui.ui.immersive.shell.rememberGlassPress(source))
            .clickable(interactionSource = source, indication = TransportPress, role = Role.Button, onClick = onClick)
    }
    val still = com.music.spotui.ui.look.rememberReduceMotion()
    val calm by rememberUpdatedState(still)
    val tap by rememberUpdatedState(onClick)
    // 1 under the finger, 0 at rest. Not keyed on the hold: that one belongs to the song, and a tap on
    // Next changes the song while the glyph is still springing back.
    val touch = remember { androidx.compose.animation.core.Animatable(0f) }
    val scope = rememberCoroutineScope()
    val press = remember(touch) { { touch.value } }
    return this
        .glassTouchDisc(if (still) null else press)
        .graphicsLayer {
            val scale = if (still) 1f else 1f - (1f - TRANSPORT_PRESS_SCALE) * touch.value
            scaleX = scale
            scaleY = scale
        }
        .pointerInput(hold, direction) {
            awaitEachGesture {
                val down = awaitFirstDown()
                down.consume()
                scope.launch { touch.snapTo(1f) }
                try {
                    // Either the finger lifts inside the delay — a tap, which is the button's own — or it
                    // is still there and the hold is ours, or it slid: a drag of the sheet, not a press.
                    val pressed = withTimeoutOrNull(HOLD_SEEK_DELAY_MS) { awaitPressOrDrag(down.id, down.position) }
                    when (pressed) {
                        true -> tap()
                        null -> {
                            hold.start(direction)
                            try { awaitHeldLift(down.id) } finally { hold.stop() }
                        }
                        // Another gesture has the finger: the glyph springs back and does nothing.
                        else -> Unit
                    }
                } finally {
                    // Also when a new song takes the gesture away mid-hold, or the glyph stayed small.
                    scope.launch {
                        if (calm) touch.snapTo(0f)
                        else touch.animateTo(0f, com.music.spotui.ui.immersive.motion.ImmersiveMotion.pressSpring())
                    }
                }
            }
        }
        .then(if (!keyboard) Modifier else Modifier
            .onKeyEvent { event ->
                if (event.key != Key.Enter && event.key != Key.Spacebar && event.key != Key.DirectionCenter)
                    false
                else {
                    if (event.type == KeyEventType.KeyUp) onClick()
                    true
                }
            }.focusable())
        .semantics(mergeDescendants = keyboard) {
            if (keyboard) contentDescription = label
            role = Role.Button
            onClick(label = label) {
                onClick()
                true
            }
        }
}

/**
 * Waits for the finger under [id] to lift — true, a press — or to slide past the touch slop —
 * false, a drag of the sheet or a swipe, which is no press at all.
 */
private suspend fun androidx.compose.ui.input.pointer.AwaitPointerEventScope.awaitPressOrDrag(
    id: androidx.compose.ui.input.pointer.PointerId,
    from: androidx.compose.ui.geometry.Offset,
): Boolean {
    while (true) {
        val event = awaitPointerEvent()
        val change = event.changes.firstOrNull { it.id == id } ?: return true
        if (!change.pressed) return true
        if ((change.position - from).getDistance() > viewConfiguration.touchSlop) return false
    }
}

/**
 * Waits for the finger under [id] to lift once the hold has it, consuming its moves: the hold owns
 * the gesture, so the sheet does not also start dragging and the glyph's own click does not fire.
 */
private suspend fun androidx.compose.ui.input.pointer.AwaitPointerEventScope.awaitHeldLift(
    id: androidx.compose.ui.input.pointer.PointerId,
) {
    while (true) {
        val event = awaitPointerEvent()
        val change = event.changes.firstOrNull { it.id == id } ?: return
        change.consume()
        if (!change.pressed) return
    }
}

/** A skip glyph of the shared transport (34 dp in a 34 + 24 dp target). */
private val SHARED_SKIP_SIZE = 34.dp

/** The play target of the shared transport, bare (NowPlayingTransport's playFootprint). */
private val SHARED_PLAY_TOUCH = 76.dp

/** The gap NowPlayingTransport leaves either side of the play target. */
private val SHARED_TRANSPORT_GAP = 28.dp

/**
 * The shared [com.music.spotui.ui.components.NowPlayingTransport] with Apple Music's hold. The row
 * belongs to the components folder and its glyphs cannot take a gesture of their own, so the hold
 * is read from the row's own geometry — the two skip targets sit a gap either side of the play
 * target, all of it centred — and the skip that follows a release is dropped: the song already
 * moved under the hold.
 */
@Composable
internal fun ImmersiveTransportRow(
    state: ImmersivePlayerState,
    actions: ImmersivePlayerActions,
    modifier: Modifier = Modifier,
    skipSize: Dp = SHARED_SKIP_SIZE,
    playSize: Dp = 40.dp,
) {
    val hold = rememberPlayerHoldSeek(state, actions.seekTo)
    // A plain holder, not state: nothing here is composed from it.
    val jumped = remember { booleanArrayOf(false) }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val skipTouch = with(density) { (skipSize + 24.dp).toPx() }
    val playTouch = with(density) { SHARED_PLAY_TOUCH.toPx() }
    val gap = with(density) { SHARED_TRANSPORT_GAP.toPx() }
    Box(
        modifier.fillMaxWidth().pointerInput(hold) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                jumped[0] = false
                val fromMiddle = down.position.x - size.width / 2f
                val past = playTouch / 2f + 2f
                val direction = when {
                    fromMiddle < -past && fromMiddle > -past - gap - skipTouch -> -1
                    fromMiddle > past && fromMiddle < past + gap + skipTouch -> 1
                    else -> 0
                }
                if (direction == 0) return@awaitEachGesture
                val pressed = withTimeoutOrNull(HOLD_SEEK_DELAY_MS) { awaitPressOrDrag(down.id, down.position) }
                if (pressed == null) {
                    jumped[0] = true
                    hold.start(direction)
                    try { awaitHeldLift(down.id) } finally { hold.stop() }
                }
            }
        },
    ) {
        com.music.spotui.ui.components.NowPlayingTransport(
            isPlaying = state.playing,
            isLoading = state.buffering,
            onPrevious = { if (!jumped[0]) actions.previous() },
            onPlayPause = actions.playPause,
            onNext = { if (!jumped[0]) actions.next() },
            modifier = Modifier.fillMaxWidth(),
            skipSize = skipSize,
            playSize = playSize,
        )
    }
}

/** The volume bar between its two speaker glyphs. */
@Composable
internal fun OriginalVolumeRow(volume: PlayerVolume, modifier: Modifier = Modifier, compact: Boolean = false) {
    val label = stringResource(R.string.immersive_player_volume)
    val speakerTint = LocalPlayerTint.current.value.copy(alpha = LocalPlayerQuiet.current)
    val speakerSize = if (compact) 15.dp else 20.dp
    val gap = if (compact) 12.dp else 10.dp
    val readValue = remember(volume) {
        androidx.compose.runtime.derivedStateOf { (volume.level.value.coerceIn(0f, 1f) * 100).roundToInt() / 100f }
    }
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.AutoMirrored.Rounded.VolumeDown, null, tint = speakerTint, modifier = Modifier.size(speakerSize))
        Spacer(Modifier.width(gap))
        Box(Modifier.weight(1f)) {
        ThinSlider(
            value = { volume.level.value },
            onValueChange = volume::drag,
            onValueChangeFinished = volume::release,
            onValueChangeCancelled = volume::release,
            idleHeight = if (compact) 4.dp else 6.dp,
            activeHeight = if (compact) 7.dp else 10.dp,
            // The player's own ink, near-black in light: the slider's own white was not there at all.
            activeColor = Immersive.OnArtwork,
            inactiveColor = Immersive.OnArtwork.copy(alpha = 0.30f),
            modifier = Modifier.semantics {
                contentDescription = label
                progressBarRangeInfo = androidx.compose.ui.semantics.ProgressBarRangeInfo(readValue.value, 0f..1f)
                setProgress { requested ->
                    if (!requested.isFinite()) return@setProgress false
                    volume.drag(requested.coerceIn(0f, 1f))
                    volume.release()
                    true
                }
            },
        )
        GlassSliderLens(
            held = volume.dragging, value = { volume.level.value }, ink = Immersive.OnArtwork,
            trackHeight = if (compact) 7.dp else 10.dp,
        )
        }
        Spacer(Modifier.width(gap))
        Icon(Icons.AutoMirrored.Rounded.VolumeUp, null, tint = speakerTint, modifier = Modifier.size(speakerSize))
    }
}

private val ORIGINAL_BOTTOM_ACTION_SIZE = 44.dp
// Three segments (shuffle, repeat, devices) have to fit between the glyphs on a 320dp screen.
private val ORIGINAL_PILL_SEGMENT_WIDTH = 56.dp
private val ORIGINAL_PILL_ICON_SIZE = 24.dp

/** How long the capsule takes to cross from the middle of the row to the lyrics glyph's place as the queue opens, and back. */
private const val ORIGINAL_PILL_SLIDE_MS = com.music.spotui.ui.immersive.motion.ImmersiveMotion.MEDIUM_MS

/** How wide a capsule of [segments] comes out, dividers included. */
private fun originalPillWidth(segments: Int): Dp = ORIGINAL_PILL_SEGMENT_WIDTH * segments + 1.dp * (segments - 1)

/**
 * A row of controls joined into one capsule. The join is a hairline rather than a gap, which is
 * what makes several controls read as a single object.
 */
@Composable
private fun OriginalPill(content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    Row(
        modifier = Modifier
            .height(ORIGINAL_BOTTOM_ACTION_SIZE)
            .glassRim(CircleShape)
            .clip(CircleShape)
            .then(tintBackground(alpha = 0.14f))
            .drawBehind { drawControlSheen() }
            .animateContentSize(
                animationSpec = com.music.spotui.ui.immersive.motion.ImmersiveMotion.chromeSpring(
                    com.music.spotui.ui.look.rememberReduceMotion(),
                ),
            ),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

@Composable
private fun OriginalPillDivider() {
    Box(
        Modifier
            .width(1.dp)
            .fillMaxHeight()
            .background(LocalPlayerTint.current.value.copy(alpha = 0.20f)),
    )
}

@Composable
private fun OriginalPillSegment(
    contentDescription: String,
    onClick: () -> Unit,
    icon: ImageVector,
    highlighted: Boolean = false,
    width: Dp = ORIGINAL_PILL_SEGMENT_WIDTH,
) {
    val fill = LocalPlayerTint.current
    val lit = rememberLit(highlighted)
    Box(
        modifier = Modifier
            .width(width)
            .height(ORIGINAL_BOTTOM_ACTION_SIZE)
            .drawBehind { if (lit.value > 0f) drawRect(fill.value.copy(alpha = 0.18f * lit.value.coerceAtMost(1f))) }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = PlayerControlPress,
                role = Role.Button,
            ) {
                Haptics.click()
                onClick()
            }
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        val tint = LocalPlayerTint.current.value.copy(alpha = if (highlighted) 1f else 0.75f)
        com.music.spotui.ui.components.GlyphSwap(icon) { current ->
            Icon(imageVector = current, contentDescription = null, tint = tint, modifier = Modifier.size(ORIGINAL_PILL_ICON_SIZE))
        }
    }
}

/** One of the bottom row's round glyphs (lyrics, queue); lit while its panel is up. */
@Composable
internal fun OriginalBottomGlyph(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    highlighted: Boolean = false,
) {
    val source = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .size(ORIGINAL_BOTTOM_ACTION_SIZE)
            .glassToggleDisc(source, rememberLit(highlighted))
            .clickable(interactionSource = source, indication = com.music.spotui.ui.components.FocusOnlyIndication, role = Role.Button) {
                Haptics.click()
                onClick()
            }
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = LocalPlayerTint.current.value.copy(alpha = if (highlighted) 1f else 0.75f),
            modifier = Modifier.size(26.dp),
        )
    }
}

/**
 * Lyrics, the capsule, and the queue: the row the player ends on.
 *
 * The capsule holds shuffle, repeat and devices, so the playback modes are in reach whatever is
 * up; with "Shuffle and repeat in the player" off it holds devices alone, as in 2.1.0 (the
 * queue panel keeps the modes). With the queue up the lyrics glyph steps aside and the capsule
 * slides over into its place, leaving the queue glyph, lit, as the way back.
 */
@Composable
internal fun OriginalActionRow(
    lyricsOpen: Boolean,
    queueOpen: Boolean,
    shuffleEnabled: Boolean,
    smartEnabled: Boolean,
    repeatMode: Int,
    deviceActive: Boolean,
    /** The output glyph for the devices segment: where the sound goes, or that it is muted. */
    output: OutputGlyph? = null,
    onToggleLyrics: () -> Unit,
    onToggleQueue: () -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onOpenDevices: () -> Unit,
    /** Written with how far the capsule stands from the middle, for the line that names the output under it. */
    capsuleShift: MutableFloatState? = null,
) {
    val modes = com.music.spotui.data.preferences.PlayerModesPref.on
    val capsule = com.music.spotui.data.preferences.PlayerCapsulePref.shown
    // "Show lyrics and queue buttons in the player": off, the two glyphs leave this row too (the
    // menu has the same two actions), so the setting means the same thing in both styles.
    val buttons = com.music.spotui.data.preferences.PlayerButtonsPref.on
    val reduce = com.music.spotui.ui.look.rememberReduceMotion()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val widestRow = ORIGINAL_BOTTOM_ACTION_SIZE * 2 + originalPillWidth(if (modes) 3 else 2)
        val edgeInset = if (buttons) ((maxWidth - widestRow) / 4).coerceAtLeast(0.dp) else 0.dp
        // 0 with the capsule centred between lyrics and queue, 1 with it moved over to where the
        // lyrics glyph sits. Read only while placing, so the slide relays out the row and recomposes nothing.
        val toStart = animateFloatAsState(
            targetValue = if (queueOpen && buttons) 1f else 0f,
            animationSpec = if (reduce) androidx.compose.animation.core.snap() else tween(ORIGINAL_PILL_SLIDE_MS, easing = FastOutSlowInEasing),
            label = "playerBottomPillSlide",
        )
        Box(
            modifier = Modifier.fillMaxWidth().padding(horizontal = edgeInset),
            contentAlignment = Alignment.CenterStart,
        ) {
            // Gone while the queue is up: the capsule slides over into its place.
            AnimatedVisibility(
                visible = buttons && !queueOpen,
                enter = if (reduce) androidx.compose.animation.EnterTransition.None else fadeIn(tween(180, delayMillis = 120)),
                exit = if (reduce) androidx.compose.animation.ExitTransition.None else fadeOut(tween(120)),
                modifier = Modifier.align(Alignment.CenterStart),
            ) {
                OriginalBottomGlyph(
                    icon = Icons.Rounded.Lyrics,
                    contentDescription = stringResource(if (lyricsOpen) R.string.immersive_player_lyrics_close else R.string.immersive_player_lyrics),
                    // Lyrics and the queue are two things to show in one place, so opening either
                    // closes the other; lit to say which is up.
                    onClick = onToggleLyrics,
                    highlighted = lyricsOpen,
                )
            }
            if (!capsule && capsuleShift != null) SideEffect { capsuleShift.floatValue = 0f }
            // Laid out across the whole row and placed by hand: centred at 0, flush with the
            // lyrics glyph's left edge at 1. Not there at all with "Capsule in the player" off.
            if (capsule) Box(
                Modifier.layout { measurable, constraints ->
                    val placeable = measurable.measure(constraints.copy(minWidth = 0))
                    layout(constraints.maxWidth, placeable.height) {
                        val centred = (constraints.maxWidth - placeable.width) / 2f
                        placeable.place((centred * (1f - toStart.value)).roundToInt(), 0)
                        capsuleShift?.floatValue = -centred * toStart.value
                    }
                },
            ) {
                OriginalPill {
                    if (modes) {
                        OriginalPillSegment(
                            icon = if (smartEnabled) Icons.Rounded.AutoAwesome else Icons.Rounded.Shuffle,
                            contentDescription = stringResource(
                                when {
                                    smartEnabled -> R.string.smart_shuffle_title
                                    shuffleEnabled -> R.string.immersive_player_shuffle_on
                                    else -> R.string.immersive_player_shuffle_off
                                },
                            ),
                            onClick = onToggleShuffle,
                            highlighted = shuffleEnabled,
                        )
                        OriginalPillDivider()
                        OriginalPillSegment(
                            icon = when (repeatMode) {
                                ImmersiveRepeat.ONE -> Icons.Rounded.RepeatOne
                                ImmersiveRepeat.ONCE -> RepeatIcons.once
                                else -> Icons.Rounded.Repeat
                            },
                            contentDescription = when (repeatMode) {
                                ImmersiveRepeat.ONE -> stringResource(R.string.immersive_player_repeat_one)
                                ImmersiveRepeat.ONCE -> stringResource(R.string.immersive_player_repeat_once)
                                ImmersiveRepeat.ALL -> stringResource(R.string.immersive_player_repeat_all)
                                else -> stringResource(R.string.immersive_player_repeat_off)
                            },
                            onClick = onCycleRepeat,
                            highlighted = repeatMode != ImmersiveRepeat.OFF,
                        )
                        OriginalPillDivider()
                    }
                    OriginalPillSegment(
                        icon = output?.icon ?: Icons.Rounded.Devices,
                        contentDescription = output?.description ?: stringResource(R.string.immersive_player_devices),
                        onClick = onOpenDevices,
                        highlighted = deviceActive,
                        // Devices alone fills the width of two, as in 2.1.0.
                        width = if (modes) ORIGINAL_PILL_SEGMENT_WIDTH else originalPillWidth(2),
                    )
                }
            }
            if (buttons) Box(Modifier.align(Alignment.CenterEnd)) {
                OriginalBottomGlyph(
                    icon = Icons.AutoMirrored.Rounded.QueueMusic,
                    contentDescription = stringResource(if (queueOpen) R.string.immersive_player_queue_close else R.string.immersive_player_queue),
                    onClick = onToggleQueue,
                    highlighted = queueOpen,
                )
            }
        }
    }
}

