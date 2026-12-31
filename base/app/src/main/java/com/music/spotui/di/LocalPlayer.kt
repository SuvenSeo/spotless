package com.music.spotui.di

import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import androidx.compose.runtime.mutableStateOf
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.music.spotui.data.local.LocalTrack
import com.music.spotui.extensions.SourceFailure
import com.music.spotui.radio.RadioBrowserApi
import com.music.spotui.radio.RadioPlayer
import com.music.spotui.data.preferences.CrossfadePref
import com.music.spotui.data.preferences.GaplessPref
import com.music.spotui.data.preferences.StrictLosslessPref
import com.music.spotui.cast.CastPlayback
import com.music.spotui.automix.MixPreparation
import com.music.spotui.automix.AutoMix
import com.music.spotui.automix.SmoothTransitions
import com.music.spotui.data.preferences.TransitionPref
import app.myspoti.automix.TransitionPolicy

/**
 * Plays the device's own audio files (Local Files). While it plays, the Spotify engine is
 * paused and SongPlayer routes the controls here (player, mini player, notification);
 * playing anything from Spotify again hands back to the engine.
 */
object LocalPlayer {
    /** Local playback is the current source. */
    val active = mutableStateOf(false)
    /** The play order, kept in step with the player's items (shuffle reorders it, see [setShuffle]). */
    private val tracks = mutableListOf<LocalTrack>()
    private var queueOwner = Any()
    /** The order before shuffle, to go back to. */
    private var unshuffled: List<LocalTrack>? = null
    /**
     * The songs the user queued ("Play next", "Add to queue"), kept right after the current one
     * as Spotify's queue is (see [LocalQueueOrder]); a song leaves it when it starts.
     */
    private val queued: MutableSet<LocalTrack> = java.util.Collections.newSetFromMap(java.util.IdentityHashMap())
    private val isQueued: (LocalTrack) -> Boolean = { it in queued }
    /** The queued song playing now (the player then says it plays from the queue). */
    private var playingQueued: LocalTrack? = null
    /** Where the queue comes from (Local Files, Downloaded…). */
    private var listName: String = ""
    /** The one document the user picked in Files, if that is what is playing. Its grant is
     * temporary, so it is never saved as a restorable session. */
    private var pickedOriginal: LocalTrack? = null
    internal fun isPickedOriginal(track: LocalTrack?): Boolean = track != null && track === pickedOriginal
    /** The songs of the song radio added after the list (see continueIfLast), and its name. */
    private val radioSongs: MutableSet<LocalTrack> = java.util.Collections.newSetFromMap(java.util.IdentityHashMap())
    private var radioName: String = ""
    /** The song playing was added by the song radio, after the list was over. */
    internal fun playsRadioSong(): Boolean = current()?.let { it in radioSongs } == true
    /** Where the song playing comes from, shown in the player: the list, or the song radio that goes on after it. */
    val contextName: String get() = if (current()?.let { it in radioSongs } == true) radioName else listName
    /** The Spotify list the queue was taken from ("" for Local Files and the Downloaded list, and in its song radio). */
    val contextUri: String get() = if (current()?.let { it in radioSongs } == true) "" else listUri
    private var listUri: String = ""
    private var exo: ExoPlayer? = null
    private val errors = StreamErrors()
    private val flacQueue = FlacQueueSkip<LocalTrack>()
    private val losslessRecovery = com.music.spotui.extensions.LosslessRoutePolicy.Recovery()
    private var streamRetry: kotlinx.coroutines.Job? = null
    /** The decoder may be intentionally paused while a replacement source is pending. */
    internal fun awaitingExtensionRecovery(): Boolean = streamRetry != null
    private var streamSteady: Runnable? = null
    private var streamStartDeadline: Runnable? = null

    private fun clearStreamStartDeadline() {
        streamStartDeadline?.let(handler::removeCallbacks)
        streamStartDeadline = null
    }

    /**
     * A queued item enters through Media3, not the foreground source picker. Give a hung
     * first open the same deadline after consent. Never switch a recording already heard,
     * a paused/suppressed player, a different row, a radio or an episode.
     */
    private fun watchStreamStart(p: ExoPlayer) {
        if (exo !== p) return
        if (errors.started || p.isPlaying || (!p.playWhenReady && streamRetry == null)) {
            clearStreamStartDeadline()
            return
        }
        if (streamStartDeadline != null || !active.value || !SongPlayer.canContinueOnSpotify()) return
        if (p.playbackState != Player.STATE_BUFFERING && streamRetry == null) return
        val track = current() ?: return
        if (track.isRadio || track.speech || track.uri.scheme != com.music.spotui.extensions.ExtensionAudio.SCHEME) return
        val generation = errors.generation
        val owner = queueOwner
        val revision = SongPlayer.spotifyRecoveryRevision
        val deadline = object : Runnable {
            override fun run() {
                if (streamStartDeadline !== this) return
                streamStartDeadline = null
                if (exo !== p || !active.value || queueOwner !== owner || current() !== track ||
                    !errors.accepts(generation) || errors.started || p.isPlaying ||
                    p.playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE ||
                    (!p.playWhenReady && streamRetry == null) ||
                    (p.playbackState != Player.STATE_BUFFERING && streamRetry == null) ||
                    p.currentMediaItem?.localConfiguration?.uri != track.uri ||
                    revision != SongPlayer.spotifyRecoveryRevision || !SongPlayer.canContinueOnSpotify()) return
                log("FLAC start deadline: trying the approved Spotify backup")
                SongPlayer.playUnavailableOnSpotify(track, p.currentPosition, SourceFailure.TIMEOUT)
            }
        }
        streamStartDeadline = deadline
        handler.postDelayed(deadline, LosslessFallbackSession.START_BUDGET_MS)
    }
    private const val STREAM_STEADY_MS = 10_000L

    private fun cancelStreamWork() {
        clearStreamStartDeadline()
        streamRetry?.cancel(); streamRetry = null
        streamSteady?.let(handler::removeCallbacks); streamSteady = null
    }

    private fun invalidateStreamRetry(clearQueueIntent: Boolean = true) {
        forgetRadio()
        if (clearQueueIntent) flacQueue.reset()
        errors.invalidate()
        cancelStreamWork()
    }

    private fun resetStreamErrors() {
        forgetRadio()
        flacQueue.reset()
        errors.reset()
        losslessRecovery.reset()
        cancelStreamWork()
    }

    private fun watchSteadyPlayback(p: ExoPlayer) {
        streamSteady?.let(handler::removeCallbacks); streamSteady = null
        if (exo !== p || !p.isPlaying) return
        val generation = errors.generation
        val item = p.currentMediaItem
        // A short successful read between failures must not reset the failure streak.
        streamSteady = Runnable {
            if (exo === p && errors.accepts(generation) && p.currentMediaItem === item && p.isPlaying) {
                errors.played()
                flacQueue.reset() // An interruption mid-song is not a failed start.
            }
        }.also { handler.postDelayed(it, STREAM_STEADY_MS) }
    }

    private val audioAttributes = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build()

    /**
     * An extension mirrors the song in the Web Player, unheard: that page asks Android for the audio
     * focus too, and took it from this player (it paused 3 s into every mirror, which ended the
     * mirror). While the mirror lasts this player keeps playing whoever asks; calls and other apps
     * pause it again when it ends.
     */
    @Volatile private var mirrorActive = false
    /** This player answers calls by itself through the audio focus. */
    val holdsFocus: Boolean get() = active.value && !mirrorActive
    fun setMirrorFocus(on: Boolean) {
        mirrorActive = on
        android.os.Handler(android.os.Looper.getMainLooper()).post { exo?.setAudioAttributes(audioAttributes, !on) }
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    /** Each player's automation stage, set as its renderers are built (see [AudioRenderers]). */
    private val segueStages = java.util.WeakHashMap<ExoPlayer, com.music.spotui.automix.SegueProcessor>()
    private var lastSegueStage: com.music.spotui.automix.SegueProcessor? = null
    /** Each player's loudness stage, likewise: it follows the song that player has (see [followLoudness]). */
    private val loudnessStages = java.util.WeakHashMap<ExoPlayer, LoudnessProcessor>()
    private var lastLoudnessStage: LoudnessProcessor? = null
    /** Each player's Hi-Res sink, likewise: it tells what the song playing reaches the speaker as. */
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    private val hiResSinks = java.util.WeakHashMap<ExoPlayer, com.music.spotui.audio.HiResSink>()
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    private var lastHiResSink: com.music.spotui.audio.HiResSink? = null
    /** The song whose analysis this player last asked for itself (an extension's or a phone file, AutoMix off). */
    private var loudnessAsked = ""

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    private fun build(main: Boolean, deck: Boolean = false): ExoPlayer = ExoPlayer.Builder(Graph.app, if (deck) DeckRenderers else Renderers)
        // Explicit load control, tuned for music that skips often: a larger
        // minimum buffer than the default, a smaller buffer to resume after
        // a seek or rebuffer, so a skip to a song not yet prefetched waits
        // less on network and decode. Skip latency was not measured in this
        // build: no device with audio was attached to measure it on.
        .setLoadControl(
            androidx.media3.exoplayer.DefaultLoadControl.Builder()
                .setBufferDurationsMs(30_000, 60_000, 1_500, 5_000)
                .build()
        )
        // The fading-out copy of a crossfade owns neither the audio focus nor the noisy-audio pause:
        // the main player has them and the fade follows its play state.
        .setAudioAttributes(audioAttributes, main && !mirrorActive)
        .setHandleAudioBecomingNoisy(main)
        .setWakeMode(androidx.media3.common.C.WAKE_MODE_LOCAL)
        // Downloaded songs are encrypted files: the player reads them through the decrypting source.
        // An extension's songs go through the media cache (see ExtStreamCache).
        .setMediaSourceFactory(androidx.media3.exoplayer.source.DefaultMediaSourceFactory(
            com.music.spotui.data.offline.ExtStreamCache.Factory(Graph.app)).setLoadErrorHandlingPolicy(NoAudioNotRetried))
        .build()
        // The speed and the silence skipping of the settings (the fading-out copy too: both are heard).
        .also(::tune)
        .also { p -> lastSegueStage?.let { segueStages[p] = it }; lastLoudnessStage?.let { loudnessStages[p] = it }; lastHiResSink?.let { hiResSinks[p] = it } }

    /**
     * The default renderers, with the equalizer and the spatial stage after it in the audio chain
     * (each player its own, see EqualizerProcessor and SpatialProcessor), ahead of the silence
     * skipping and the speed the sink adds after them. The spatial stage is last of the two: its
     * limiter is what keeps a widened peak under full scale. The segue stage comes first: it passes
     * the audio as it came unless a plan is armed, and it must see the buffers whole to know their place.
     * The loudness stage comes right after it, ahead of the equalizer, whose curve then acts on the
     * leveled song (see LoudnessProcessor). The crossfeed stage comes after the equalizer's, ahead
     * of the spatial one, whose limiter stays last (see CrossfeedProcessor).
     */
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    private open class AudioRenderers : androidx.media3.exoplayer.DefaultRenderersFactory(Graph.app) {
        init {
            // Hi-Res stays Hi-Res: decoders hand over float and the sink writes float, every bit
            // of a 24-bit song kept (see HiResSink, which runs the stages below on float audio).
            setEnableAudioFloatOutput(true)
            // The speed is the AudioTrack's own (set while it plays, at once and without a break),
            // not the sink's Sonic, which drains and starts over at each change (a click, heard on
            // some phones), is heard only after the whole buffer, and doesn't run on float audio.
            setEnableAudioTrackPlaybackParams(true)
            // Skip Samsung's c2.sec.flac.decoder for FLAC so float PCM timestamps don't drift
            // (workaround inspired by TeamBitChord/BitChord, GPL-3.0).
            setMediaCodecSelector { mimeType, requiresSecureDecoder, requiresTunnelingDecoder ->
                val list = androidx.media3.exoplayer.mediacodec.MediaCodecSelector.DEFAULT
                    .getDecoderInfos(mimeType, requiresSecureDecoder, requiresTunnelingDecoder)
                if (mimeType.equals(androidx.media3.common.MimeTypes.AUDIO_FLAC, ignoreCase = true)) {
                    list.filterNot { it.name.equals("c2.sec.flac.decoder", ignoreCase = true) }
                        .ifEmpty { list }
                } else list
            }
        }

        override fun buildAudioSink(context: android.content.Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): androidx.media3.exoplayer.audio.AudioSink {
            val builder = androidx.media3.exoplayer.audio.DefaultAudioSink.Builder(context)
                .setEnableFloatOutput(enableFloatOutput)
                .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
            val stage = com.music.spotui.automix.SegueProcessor()
            lastSegueStage = stage
            val loudness = LoudnessProcessor()
            lastLoudnessStage = loudness
            val stages = arrayOf<androidx.media3.common.audio.AudioProcessor>(stage, loudness, EqualizerProcessor(),
                com.music.spotui.audio.karaoke.VocalFaderProcessor(), CrossfeedProcessor(), SpatialProcessor())
            // Silence skipping shortens the audio, which the float way can't: while it is on,
            // songs take the 16-bit way, with its stages run in the sink's own chain.
            val hiRes = com.music.spotui.audio.HiResSink(builder.setAudioProcessors(stages).build(), stages) {
                val pref = com.music.spotui.data.preferences.EqualizerPref
                com.music.spotui.data.preferences.LocalAudioCompatibility.allowFloat(pref.compatibleOutputForSession, pref.skipSilence)
            }
            lastHiResSink = hiRes
            return com.music.spotui.automix.SegueSink(hiRes, stage)
        }
    }
    private object Renderers : AudioRenderers()

    /** An AutoMix deck's renderers: the same as the player's (its speed, too, is the AudioTrack's). */
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    private object DeckRenderers : AudioRenderers()

    private fun tune(p: ExoPlayer) {
        val pref = com.music.spotui.data.preferences.EqualizerPref
        // A beat-matched deck can still have shifted pitch even at the requested speed.
        val requested = androidx.media3.common.PlaybackParameters(pref.speed)
        if (p.playbackParameters != requested) p.playbackParameters = requested
        if (p.skipSilenceEnabled != pref.skipSilence) p.skipSilenceEnabled = pref.skipSilence
    }

    /** The speed or the silence skipping changed in the settings: the song playing (and a fade) takes it now. */
    fun applyPlayback() {
        if (mix?.smoothPair != null) endFade()
        exo?.let(::tune); outgoing?.let(::tune)
        // A deck in a mix takes its own speed again at the next step.
        mix?.lastSpeed = 0f
        log("speed ${rate()}×, skip silences ${if (com.music.spotui.data.preferences.EqualizerPref.skipSilence) "on" else "off"}")
    }

    /** How the song playing reaches the speaker (its encoding, rate and whether as float), null when unknown. */
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun outputPath(): com.music.spotui.audio.HiResSink.Path? = exo?.let { hiResSinks[it]?.path }

    /** The speed the local player plays at (the settings', 1 by default). */
    fun rate(): Float = com.music.spotui.data.preferences.EqualizerPref.speed

    /**
     * The loudness the song playing measured (LUFS), null while none has been (or Spotify plays it,
     * where the app has no sound to measure). Read by "Stats for nerds" and the equalizer's pages.
     */
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun currentLufs(): Float? = exo?.let { loudnessStages[it]?.measuredLufs() }

    /** The gain loudness normalisation applies to the song playing now, dB (0 when it is off or unmeasured). */
    fun currentLoudnessGainDb(): Float {
        val pref = com.music.spotui.data.preferences.EqualizerPref
        if (!pref.loudness) return 0f
        return com.music.spotui.di.Loudness.gainDb(currentLufs(), pref.loudnessLevel)
    }

    /** The loudness setting changed in the settings: what is playing takes it now (see [followLoudness]). */
    fun applyLoudness() {
        exo?.let { followLoudness(it, it.currentMediaItem?.localConfiguration?.uri) }
        outgoing?.let { followLoudness(it, it.currentMediaItem?.localConfiguration?.uri) }
    }

    /**
     * Tells [p]'s loudness stage what the song at [uri] measured (see LoudnessProcessor): null
     * until an analysis exists, and a song nobody has analysed yet plays as it came.
     *
     * AutoMix analyses the songs it is about to mix; with it off nothing else would, so this asks
     * for the one playing on AutoMix's worker. A late result is saved for a future playback;
     * it must not change the level of a song already audible.
     */
    private fun followLoudness(p: ExoPlayer, uri: android.net.Uri?) {
        val stage = loudnessStages[p] ?: return
        if (!com.music.spotui.data.preferences.EqualizerPref.loudness || uri == null) { stage.follow(null); return }
        val lufs = com.music.spotui.automix.AutoMix.analysis(uri)?.lufs?.takeUnless { it.isNaN() }?.toFloat()
        stage.follow(lufs)
        if (lufs != null || TransitionPref.active || CastPlayback.active) return
        // A station is a live stream with no length and no master: nothing to measure, nothing to level.
        if (current()?.isRadio == true) return
        if (loudnessAsked == uri.toString()) return
        loudnessAsked = uri.toString()
        com.music.spotui.automix.AutoMix.request(listOf(uri)) {}
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    private fun player(): ExoPlayer = exo ?: build(true).also { p ->
            mainListener = listenerFor(p).also(p::addListener)
            exo = p
            deckEq = if (!TransitionPref.singleSwitch && AutoMix.on && AutoMix.djEq) com.music.spotui.automix.DeckEq.attach(p.audioSessionId) else null
            // A new local session takes the repeat the player shows (it started off).
            setRepeatMode(SongPlayer.repeatMode.value)
        }

    /** The main player's listener: it moves to the deck that takes over at an AutoMix (see [takeOver]). */
    private var mainListener: Player.Listener? = null

    private fun listenerFor(p: ExoPlayer): Player.Listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            if (exo !== p) return
            // Gapless transitions need not produce a fresh onIsPlayingChanged. The aggregate
            // callback observes the final item after decoder validation and transition events.
            if (p.isPlaying && !errors.started && !CastPlayback.active &&
                current()?.uri?.scheme == com.music.spotui.extensions.ExtensionAudio.SCHEME &&
                !hasNonFlacTrack(p, p.currentTracks)) errors.markStarted()
            watchStreamStart(p)
            // Fades change deck gain every ~20 ms. Gain isn't part of our notification,
            // widgets or session state. A batch with any other event must still publish.
            if (events.size() == 1 && events.contains(Player.EVENT_VOLUME_CHANGED)) return
            publish(includeQueue = events.containsAny(
                Player.EVENT_TIMELINE_CHANGED, Player.EVENT_MEDIA_ITEM_TRANSITION,
            ))
        }
        override fun onAudioSessionIdChanged(audioSessionId: Int) {
            if (exo !== p || TransitionPref.singleSwitch || !AutoMix.on || !AutoMix.djEq) return
            deckEq?.release()
            deckEq = com.music.spotui.automix.DeckEq.attach(audioSessionId)
            mix?.takeIf { it.deck === p }?.eq = deckEq
        }

        // Each change of what the player does, one line each, so a song that never starts says why.
        override fun onPlaybackStateChanged(state: Int) {
            log("state ${stateName(state)} at ${p.currentPosition} ms, item ${p.currentMediaItemIndex + 1}/${p.mediaItemCount}")
            // Casting: this player keeps the queue only, stopped; the song plays on the device.
            if (CastPlayback.active && state != Player.STATE_IDLE) { p.stop(); return }
            if (state == Player.STATE_READY) {
                if (rejectNonFlac(p, p.currentTracks)) return
                checkLength(p)
            }
            // A station's server that closes the stream: a drop like any other, never "the end".
            val station = current()?.takeIf { it.isRadio }
            if (state == Player.STATE_ENDED && station != null) { reconnectRadio(p, station); return }
            if (state == Player.STATE_ENDED && !playAgain(p)) atEnd(p)
        }
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            log("playWhenReady $playWhenReady (${PLAY_WHEN_READY_REASONS.getOrElse(reason - 1) { "reason $reason" }})")
            // A song on repeat paused at its end (see LocalRepeat): it starts again at 0:00.
            if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM && playAgain(p)) return
            // A pause (or a lost focus) during a fade stops the fading-out song too.
            outgoing?.playWhenReady = playWhenReady
            // A level ramp stops with the music, at the level the songs are heard at.
            // pause() clears the user's intent directly. Our own FLAC error pause must stay
            // distinguishable so a later Next can start the next track without an extra Play.
            if (!playWhenReady && exo === p) {
                val playerRequest = reason == Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST
                // The decoder is held silent while we look for a playable representation.
                // Explicit Pause invalidates directly, even if the player is already silent.
                if (!errors.consumeValidationPause(playerRequest)) invalidateStreamRetry(clearQueueIntent = !playerRequest)
            }
            if (!playWhenReady) cancelLevel()
            if (!playWhenReady) {
                if (mix?.smoothPair != null) endFade() else mixPaused()
            }
            if (playWhenReady && CastPlayback.active) { p.pause(); CastPlayback.play() }
        }
        // Moves the player makes by itself (not a seek, not a song's end): logged, so a song
        // jumping elsewhere shows where it went and why.
        override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) {
            if (reason == Player.DISCONTINUITY_REASON_SEEK) { mixMoved(); return }
            if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION) return
            log("moved by the player from ${old.positionMs} to ${new.positionMs} ms (reason $reason), item ${new.mediaItemIndex + 1}")
        }
        // The queue grew or shrank: a queue of one song repeated loops it as repeat one does.
        override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) = applyRepeat(p)
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            val params: androidx.media3.common.PlaybackParameters? = p.playbackParameters
            log("isPlaying $isPlaying at ${p.currentPosition} ms, speed=${params?.speed}× pitch=${params?.pitch}, " +
                "compatible output=${com.music.spotui.data.preferences.EqualizerPref.compatibleOutputForSession}, silence-skip=${p.skipSilenceEnabled}")
            if (exo === p) watchSteadyPlayback(p)
            if (isPlaying) { tick.run(); if (exo === p) prefetchNext(p) }
            // A station that plays on for a while has its reconnect tries back (see reconnectRadio).
            handler.removeCallbacks(radioSteady)
            if (isPlaying && current()?.isRadio == true) handler.postDelayed(radioSteady, RADIO_STEADY_MS)
        }
        override fun onTracksChanged(tracks: androidx.media3.common.Tracks) {
            rejectNonFlac(p, tracks)
        }

        override fun onPlaybackSuppressionReasonChanged(reason: Int) =
            log("suppressed: ${if (reason == Player.PLAYBACK_SUPPRESSION_REASON_NONE) "no" else "reason $reason"}")

        // The next song an extension streams is asked for as soon as this one starts: it then
        // starts at once instead of waiting for the extension when this one ends.
        // The last one starting asks what goes on after it (see continueIfLast).
        override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) {
            if (exo === p) flacQueue.transition(current(), reason, StrictLosslessPref.skipUnavailable)
            if (exo === p && reason != Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) {
                cancelStreamWork()
                errors.newItem()
                losslessRecovery.reset()
                watchSteadyPlayback(p)
            }
            // A pair that cannot overlap: its ramp out carries into the song coming on, which comes
            // up from silence over the same short window.
            if (levelOut > 0 && reason != Player.MEDIA_ITEM_TRANSITION_REASON_SEEK) startLevel(p)
            // Anything but the transition the fade itself makes (a skip, a tap in the queue) ends the fade.
            if (!startingFade) endFade()
            planned = null; preparationFailures = 0; planningPair = null; segueWork = null
            // From a station to a song or back: a station's repeat is off (see applyRepeat).
            applyRepeat(p)
            // The song kept from fading out is left behind: the next one fades as usual.
            if (p.currentMediaItemIndex != noFadeFor) noFadeFor = -1
            // A song to play again that the player went past by itself: put back, never followed.
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO && wentPastRepeat(p, p.previousMediaItemIndex)) return
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO || reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) startsAtZero(p)
            followLoudness(p, p.currentMediaItem?.localConfiguration?.uri)
            if (skipHidden(p, reason)) return
            prefetchNext(p); continueIfLast(p)
        }

        // A song whose audio an extension did not give or that would not play (audio-source
        // hook) is never skipped silently: asked again once if the stream itself failed,
        // then Spotify plays it, where it was, and goes on; a queue that keeps failing stops.
        override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
            if (exo !== p || !active.value || CastPlayback.active) return
            if (mix?.smoothPair != null) endFade()
            log("error ${error.errorCodeName}: ${generic(error.cause?.toString() ?: error.message.orEmpty())}")
            val station = current()?.takeIf { it.isRadio }
            if (station != null) { radioError(p, station, error); return }
            val item = p.currentMediaItem?.localConfiguration?.uri ?: return
            if (item.scheme == com.music.spotui.extensions.ExtensionAudio.SCHEME) com.music.spotui.extensions.Extensions.noteAttempt(item.lastPathSegment) { it.copy(error = "${error.errorCodeName}: ${error.cause ?: error.message.orEmpty()}") }
            // A file that is gone (a download deleted while the queue played): never left stopped on it.
            if (item.scheme != com.music.spotui.extensions.ExtensionAudio.SCHEME && DeletedDownloads.isMissingFile(error.errorCode, error.cause)) return fileGone(p, item)
            if (item.scheme != com.music.spotui.extensions.ExtensionAudio.SCHEME) {
                // A picked document can lose its grant or fail to decode after preflight.
                // Say so instead of stopping silently; never substitute another recording.
                if (isPickedOriginal(current())) {
                    p.pause()
                    com.music.spotui.ui.feedback.Feedback.show(Graph.app,
                        Graph.app.getString(app.myspoti.engine.R.string.local_original_not_opened), long = true)
                }
                return
            }
            if (!p.playWhenReady) return
            val t = current() ?: return
            val lookupFailure = com.music.spotui.extensions.AudioRoute.failureOf(error)
            // A lookup without usable audio already applied its own bounded recovery policy.
            if (streamRetry != null) return
            if (errors.started) {
                interruptRecording(p, t)
                return
            }
            if (lookupFailure != null && !StrictLosslessPref.on)
                errors.alreadyRetried(item.toString()) // The resolver already made the ordinary source attempt.
            if (lookupFailure == null && canRecoverExtension(item, error)) {
                recoverExtension(p, t, item, error, wrongFormat = false)
                return
            }
            finishStreamError(p, t, item, reason = lookupFailure ?: SourceFailure.STREAM_FAILED)
        }
    }

    private fun isFlacExtensionRoute(item: android.net.Uri): Boolean =
        com.music.spotui.extensions.LosslessRoutePolicy.requiresFlac(
            com.music.spotui.data.preferences.StrictLosslessPref.on,
            com.music.spotui.extensions.ExtensionAudio.providerOf(item.lastPathSegment.orEmpty()),
        )

    private fun canRecoverExtension(item: android.net.Uri, error: androidx.media3.common.PlaybackException? = null): Boolean {
        if (errors.started) return false
        if (!isFlacExtensionRoute(item)) return !errors.alreadyRetried(item.toString())
        val transientConnection = error?.errorCode == androidx.media3.common.PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
            error?.errorCode == androidx.media3.common.PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT
        // A dropped connection does not prove a recording is unusable. HTTP refusal, unsupported
        // formats and decoder errors still exclude the provider; do not re-ask it to get around an error.
        val hasHttpRejection = generateSequence<Throwable>(error) { it.cause }.take(8).any {
            it is androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException
        }
        return losslessRecovery.failed(
            com.music.spotui.extensions.ExtensionAudio.providerOf(item.lastPathSegment.orEmpty()),
            transientConnection = transientConnection && !hasHttpRejection,
        )
    }

    /** A retry follows this exact player, queue entry and transport generation. */
    private fun recoverExtension(
        p: ExoPlayer, t: LocalTrack, item: android.net.Uri,
        error: androidx.media3.common.PlaybackException?, wrongFormat: Boolean,
    ) {
        if (streamRetry != null) return
        val flacRoute = isFlacExtensionRoute(item)
        val excluded = if (flacRoute) losslessRecovery.excluded() else emptySet()
        log("${t.title}: retrying ${if (flacRoute) "FLAC playback" else "the extension stream"}")
        val at = p.currentPosition
        val generation = errors.generation
        val refused = !wrongFormat && generateSequence<Throwable>(error) { it.cause }.take(8).any {
            (it as? androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException)?.responseCode in setOf(401, 403, 404, 410)
        }
        if (wrongFormat && p.playWhenReady) {
            errors.holdForValidation()
            p.pause() // Never let a rejected decoder play during the lookup.
        }
        streamRetry = prefetch.launch {
            val reopened = try {
                kotlinx.coroutines.withTimeoutOrNull(com.music.spotui.extensions.LosslessRoutePolicy.RECOVERY_TIMEOUT_MS) {
                    kotlinx.coroutines.runInterruptible {
                        com.music.spotui.extensions.ExtensionAudio.resolve(item, again = true, excludedProviders = excluded, refreshRefusedUrl = refused)
                    }
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            if (!isActive) return@launch
            handler.post {
                if (!errors.accepts(generation) || exo !== p || current() !== t) return@post
                errors.releaseValidation()
                streamRetry = null
                if (!active.value || CastPlayback.active || (!wrongFormat && (!p.playWhenReady || p.playerError !== error))) return@post
                if (reopened == null) finishStreamError(p, t, item, playbackRequested = wrongFormat || p.playWhenReady)
                else {
                    p.stop() // Rebuild the media period, dropping the failed, pinned representation.
                    p.seekTo(at)
                    p.prepare()
                    p.play() // A newer pause would invalidate this generation.
                }
            }
        }
        watchStreamStart(p)
        publish(includeQueue = false)
    }

    /** The declared extension format is checked again once Media3 has a selected audio track. */
    private fun hasNonFlacTrack(p: ExoPlayer, tracks: androidx.media3.common.Tracks, track: LocalTrack? = current()): Boolean {
        val uri = p.currentMediaItem?.localConfiguration?.uri
        if (uri == null || track?.let { it.speech || it.isRadio } != false) return false
        val extension = uri.scheme == com.music.spotui.extensions.ExtensionAudio.SCHEME
        val pref = com.music.spotui.data.preferences.StrictLosslessPref
        if (!extension && !pref.onlyOn) return false
        val provider = if (extension) com.music.spotui.extensions.ExtensionAudio.providerOf(uri.lastPathSegment.orEmpty()) else null
        if (!com.music.spotui.extensions.LosslessRoutePolicy.requiresFlac(pref.on, provider)) return false
        return tracks.groups.asSequence().filter { it.type == C.TRACK_TYPE_AUDIO }.any { group ->
            (0 until group.length).any { i ->
                val mime = group.getTrackFormat(i).sampleMimeType
                group.isTrackSelected(i) && !mime.isNullOrBlank() && !mime.equals("audio/flac", ignoreCase = true) &&
                    !mime.equals("audio/x-flac", ignoreCase = true)
            }
        }
    }

    private fun rejectNonFlac(p: ExoPlayer, tracks: androidx.media3.common.Tracks): Boolean {
        if (exo !== p || CastPlayback.active || !hasNonFlacTrack(p, tracks)) return false
        if (p.playWhenReady && streamRetry == null) {
            val t = current() ?: return true
            val item = p.currentMediaItem?.localConfiguration?.uri ?: return true
            log("rejected: the selected audio is not FLAC")
            if (item.scheme != com.music.spotui.extensions.ExtensionAudio.SCHEME) pauseUnavailableLossless(p)
            else if (canRecoverExtension(item)) recoverExtension(p, t, item, p.playerError, wrongFormat = true)
            else finishStreamError(p, t, item)
        }
        return true
    }

    private fun pauseUnavailableLossless(p: ExoPlayer) {
        p.pause()
        com.music.spotui.ui.feedback.Feedback.show(Graph.app, Graph.app.getString(app.myspoti.engine.R.string.strict_lossless_unavailable), long = true)
    }

    /** Only a physical successor already in this music queue, never wrap or start song radio. */
    private fun nextMusic(p: ExoPlayer, from: LocalTrack): LocalTrack? {
        if (exo !== p || !active.value || CastPlayback.active || current() !== from ||
            from.isRadio || from.speech || from in radioSongs) return null
        val next = p.nextMediaItemIndex
        if (next != p.currentMediaItemIndex + 1) return null
        return tracks.getOrNull(next)?.takeUnless { it.isRadio || it.speech || it in radioSongs }
    }

    /**
     * Media3 already retries a failed read against the pinned stream in ExtStreamCache.
     * A fresh extension resolution or Spotify fallback could silently change recordings.
     * Keep the item and position for Play (explicit retry) or a manual source selection.
     */
    private fun interruptRecording(p: ExoPlayer, t: LocalTrack) {
        log("stream interrupted after playback started: keeping the current recording")
        com.music.spotui.extensions.Extensions.noteAttempt(t.uri.lastPathSegment) {
            it.copy(fallback = "No automatic source change after playback started")
        }
        invalidateStreamRetry()
        p.pause()
        publish(includeQueue = false)
        SongPlayer.showInterruptedPlayback(t, p.currentPosition)
    }

    /** An explicit retry reuses the pinned item and position; never chooses a different source. */
    internal fun retryInterrupted(track: LocalTrack, positionMs: Long) {
        val p = exo ?: return
        if (!active.value || current() !== track || CastPlayback.active || p.playWhenReady) return
        invalidateStreamRetry()
        if (p.currentPosition != positionMs) p.seekTo(positionMs.coerceAtLeast(0L))
        resume()
    }

    private fun finishStreamError(
        p: ExoPlayer, t: LocalTrack, item: android.net.Uri,
        playbackRequested: Boolean = p.playWhenReady, reason: SourceFailure = SourceFailure.STREAM_FAILED,
    ) {
        if (errors.started) return interruptRecording(p, t)
        val preferred = com.music.spotui.data.preferences.StrictLosslessPref.on
        val selected = com.music.spotui.extensions.Extensions.sessionSource.value
        val announce = com.music.spotui.extensions.LosslessRoutePolicy.requiresFlac(preferred, selected)
        val mayPlay = playbackRequested && p.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE
        if (mayPlay && SongPlayer.playUnavailableOnSpotify(t, p.currentPosition, reason)) {
            if (announce && !SongPlayer.canContinueOnSpotify()) com.music.spotui.ui.feedback.Feedback.show(Graph.app, app.myspoti.engine.R.string.source_flac_playback_failed_fallback, long = true)
            return
        }
        if (announce) {
            val mayAdvance = StrictLosslessPref.skipUnavailable && mayPlay && !t.isRadio && !t.speech
            // A temporary outage or an unverified stream is not a missing recording.
            val next = if (mayAdvance && reason.confirmsFlacUnavailable) nextMusic(p, t) else null
            if (next != null && flacQueue.claim(t, next, repeat, playbackRequested)) {
                log("skipped ${t.title}: FLAC did not start; moving to the next queue entry")
                com.music.spotui.ui.feedback.Feedback.show(Graph.app,
                    Graph.app.getString(app.myspoti.engine.R.string.song_unavailable_skipped, t.title))
                endFade()
                p.seekToNextMediaItem()
                p.prepare()
                if (!p.playWhenReady && exo === p && current() === next) p.play()
                return
            }
            log("stopped on ${t.title}: " + reason.label + "; queue kept")
            if (mayPlay && !t.isRadio && !t.speech) {
                p.pause()
                SongPlayer.showQueuedFlacRecovery(t, p.currentPosition, reason)
            } else pauseUnavailableLossless(p)
            if (mayPlay && !t.isRadio && !t.speech) flacQueue.stoppedOn(t)
            return
        }
        when (errors.failed(item.toString(), p.hasNextMediaItem())) {
            StreamErrors.Step.SKIP -> {
                log("skipped ${t.title}: no extension had it and Spotify cannot play it now")
                com.music.spotui.ui.feedback.Feedback.show(Graph.app, Graph.app.getString(app.myspoti.engine.R.string.song_unavailable_skipped, t.title))
                p.seekToNextMediaItem()
                p.prepare()
            }
            else -> {
                p.pause()
                log("stopped on ${t.title}: it cannot be played, and the songs after it failed too or none follows")
                com.music.spotui.ui.feedback.Feedback.show(Graph.app, Graph.app.getString(app.myspoti.engine.R.string.song_unavailable, t.title), long = true)
            }
        }
    }

    /**
     * The player's load errors: a song no extension gave usable audio for fails at once (each
     * retry would ask the extensions again, five asks in two seconds were seen); others as usual.
     */
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    private object NoAudioNotRetried : androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy() {
        override fun getRetryDelayMsFor(info: androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.LoadErrorInfo): Long =
            if (com.music.spotui.extensions.AudioRoute.isNoAudio(info.exception)) C.TIME_UNSET else super.getRetryDelayMsFor(info)
    }

    private val prefetch = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO)

    private var ahead: kotlinx.coroutines.Job? = null
    private var aheadUri: android.net.Uri? = null

    private fun cancelPrefetch() {
        ahead?.cancel()
        ahead = null
        aheadUri = null
    }

    /** Resolve and warm a small prefix of the next item, only while this local queue plays. */
    private fun prefetchNext(p: ExoPlayer) {
        val i = p.nextMediaItemIndex
        val uri = if (i == C.INDEX_UNSET) null else p.getMediaItemAt(i).localConfiguration?.uri
        if (!p.playWhenReady || uri?.scheme != com.music.spotui.extensions.ExtensionAudio.SCHEME) {
            cancelPrefetch()
            return
        }
        if (aheadUri == uri && ahead != null) return
        cancelPrefetch()
        aheadUri = uri
        ahead = prefetch.launch {
            kotlinx.coroutines.delay(AHEAD_DELAY_MS)
            fun onUnmetered() = !com.music.spotui.data.DataSaver.metered && !com.music.spotui.data.DataSaver.active
            if (!onUnmetered()) return@launch
            try {
                kotlinx.coroutines.runInterruptible {
                    com.music.spotui.extensions.ExtensionAudio.resolve(uri, ahead = true)
                } ?: return@launch
                if (isActive && onUnmetered())
                    kotlinx.coroutines.runInterruptible {
                        com.music.spotui.data.offline.ExtStreamCache.cacheAhead(Graph.app, uri, { isActive && onUnmetered() }, capBytes = 4L * 1024 * 1024)
                    }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                log("next track cache skipped: ${e.javaClass.simpleName}")
            }
        }
    }

    private const val AHEAD_DELAY_MS = 10_000L

    /**
     * The audio-source extensions changed (see SongPlayer.audioSourcesChanged): the next song is
     * asked again ahead, and a song the queue stopped on for want of a source is tried again.
     */
    fun sourcesChanged() {
        val p = exo ?: return
        if (CastPlayback.active) return
        val locked = errors.started
        resetStreamErrors()
        if (locked) errors.markStarted()
        val item = p.currentMediaItem?.localConfiguration?.uri
        if (p.playWhenReady && p.playerError != null && item?.scheme == com.music.spotui.extensions.ExtensionAudio.SCHEME) {
            log("${current()?.title}: the audio sources changed, asked again")
            p.prepare()
        }
        com.music.spotui.automix.AutoMix.sourcesChanged()
        autoMixSettingsChanged()
        prefetchNext(p)
    }

    /**
     * The song playing opened again where it is: its audio is read anew from the answer kept for it
     * (another source was picked for it in the player, see SongPlayer.switchSource). The queue, the
     * shuffle, the repeat and play or pause stay. False: nothing an extension streams plays here.
     */
    fun reopen(): Boolean {
        val p = exo ?: return false
        if (CastPlayback.active || !active.value) return false
        if (p.currentMediaItem?.localConfiguration?.uri?.scheme != com.music.spotui.extensions.ExtensionAudio.SCHEME) return false
        if (outgoing != null) endFade()
        autoMixSettingsChanged()
        val at = p.currentPosition
        log("${current()?.title}: another source picked, opened again at $at ms")
        resetStreamErrors()
        p.stop()
        p.seekTo(p.currentMediaItemIndex, at)
        p.prepare()
        return true
    }

    /** The downloads deleted during this session, by file: the song each one is (see [downloadsDeleted]). */
    private val deletedDownloads = HashMap<String, com.music.spotui.data.entity.SongsModel>()

    /**
     * Downloads were deleted ([gone]: the song of each file, see OfflineStore.remove, removeAll): the
     * songs of the queue that played from those files play from their source, as the list's songs
     * never downloaded do (the extensions, else Spotify), or are left out offline (see
     * [DeletedDownloads]). The song playing keeps its open file and ends as usual. On the main thread.
     */
    fun downloadsDeleted(gone: Map<String, com.music.spotui.data.entity.SongsModel>) {
        val p = exo ?: return
        if (!active.value || tracks.isEmpty()) return
        deletedDownloads.putAll(gone)
        val cur = p.currentMediaItemIndex
        val plan = DeletedDownloads.plan(tracks.map { t -> gone[t.uri.toString()]?.spotifyTrackId }, cur,
            com.music.spotui.data.offline.OfflineStore.isOnline(Graph.app))
        if (plan.all { it == DeletedDownloads.Fix.KEEP }) return
        var streamed = 0; var dropped = 0; var droppedBefore = 0
        for (i in plan.indices.reversed()) when (plan[i]) {
            DeletedDownloads.Fix.STREAM -> { swap(p, i, com.music.spotui.extensions.ExtensionAudio.localTrack(gone.getValue(tracks[i].uri.toString()))); streamed++ }
            DeletedDownloads.Fix.DROP -> {
                p.removeMediaItem(i)
                val t = tracks.removeAt(i)
                queued -= t; radioSongs -= t
                unshuffled = unshuffled?.filterNot { it === t }
                dropped++; if (i < cur) droppedBefore++
            }
            DeletedDownloads.Fix.KEEP -> Unit
        }
        if (noFadeFor >= 0) noFadeFor -= droppedBefore
        log("downloads deleted while playing: $streamed songs of the queue play from their source, $dropped left out (offline or no id); ${current()?.title} ends from its open file")
        prefetchNext(p); continueIfLast(p)
        publish()
    }

    /** Puts [t] at [index] of the queue in place of the song there (same place in the queue, the shuffle and the radio). */
    private fun swap(p: ExoPlayer, index: Int, t: LocalTrack) {
        val old = tracks[index]
        p.replaceMediaItem(index, item(t))
        tracks[index] = t
        if (queued.remove(old)) queued += t
        if (radioSongs.remove(old)) radioSongs += t
        if (playingQueued === old) playingQueued = t
        unshuffled = unshuffled?.map { if (it === old) t else it }
    }

    /**
     * The file of the song the player is on is gone ([uri]: a download deleted while the queue
     * played, or a file that left the phone): never left stopped there. A deleted download plays
     * from its source (see [downloadsDeleted]); any other file is skipped, the queue stopping only
     * when the songs after it fail too (see StreamErrors).
     */
    private fun fileGone(p: ExoPlayer, uri: android.net.Uri) {
        val i = p.currentMediaItemIndex
        val t = tracks.getOrNull(i) ?: return
        val song = deletedDownloads[uri.toString()]
            ?.takeIf { it.spotifyTrackId.isNotBlank() && com.music.spotui.data.offline.OfflineStore.isOnline(Graph.app) }
        if (song != null) {
            log("${t.title}: its download was deleted, it plays from its source")
            // From where it was (a seek into a song whose file went reopens it).
            val at = p.currentPosition
            swap(p, i, com.music.spotui.extensions.ExtensionAudio.localTrack(song))
            p.seekTo(i, at); p.prepare(); p.play()
            return
        }
        // No retry: a file that is not there will not be on a second open.
        errors.alreadyRetried(uri.toString())
        when (errors.failed(uri.toString(), p.hasNextMediaItem())) {
            StreamErrors.Step.SKIP -> {
                log("skipped ${t.title}: its file is gone")
                com.music.spotui.ui.feedback.Feedback.show(Graph.app, Graph.app.getString(app.myspoti.engine.R.string.song_unavailable_skipped, t.title))
                p.seekToNextMediaItem(); p.prepare(); p.play()
            }
            else -> {
                log("stopped on ${t.title}: its file is gone, and the songs after it failed too or none follows")
                com.music.spotui.ui.feedback.Feedback.show(Graph.app, Graph.app.getString(app.myspoti.engine.R.string.song_unavailable, t.title), long = true)
            }
        }
    }

    /** The most a song's start read ahead is kept (less when its address expires sooner). */
    private const val HEAD_KEEP_MS = 10 * 60_000L

    /**
     * [startMs]: where the song at [index] starts (a resume). [continues]: the extensions play the
     * queue, it goes on after its last song as Spotify's does (see continueIfLast). [paused]: the song
     * is put there paused (another source picked for it while it was paused), the user's play starts it.
     */
    internal data class SavedOrder(val manualIndices: Set<Int>, val unshuffledIndices: List<Int>?)

    internal fun originalQueueOrder(): List<LocalTrack>? = unshuffled

    fun play(list: List<LocalTrack>, index: Int, shuffle: Boolean = false, context: String? = null, contextUri: String = "",
        startMs: Long = 0L, continues: Boolean = false, paused: Boolean = false) {
        pickedOriginal = null
        play(list, index, shuffle, context, contextUri, startMs, continues, paused, savedOrder = null)
    }

    /** Explicit file selection: never import an account queue or find a replacement recording. */
    internal fun playPickedOriginal(track: LocalTrack) {
        if (track.uri.scheme != android.content.ContentResolver.SCHEME_CONTENT) return
        pickedOriginal = track
        play(listOf(track), 0, savedOrder = SavedOrder(emptySet(), null))
    }

    /** Immutable item descriptors can be built off the player looper. Identity, not a track id,
     * keeps repeated occurrences safe through queue adoption, shuffle and restore. */
    internal suspend fun prepareItems(list: List<LocalTrack>): Map<LocalTrack, MediaItem> {
        val context = kotlinx.coroutines.currentCoroutineContext()
        val prepared = java.util.IdentityHashMap<LocalTrack, MediaItem>(list.size)
        for (track in list) {
            context.ensureActive()
            prepared[track] = item(track)
        }
        return prepared
    }

    internal fun play(list: List<LocalTrack>, index: Int, shuffle: Boolean = false, context: String? = null,
        contextUri: String = "", startMs: Long = 0L, continues: Boolean = false, paused: Boolean = false, savedOrder: SavedOrder?,
        preparedItems: Map<LocalTrack, MediaItem>? = null) {
        if (list.isEmpty()) return
        resetStreamErrors()
        // Another song picked: repeat once was for the song left.
        val shown = SongPlayer.nowPlaying.value.uri.substringAfterLast(':')
        val picked = list.getOrNull(index.coerceIn(0, list.lastIndex))?.let(::spotifyId).orEmpty()
        if (SongPlayer.repeatMode.value == LocalRepeat.ONCE && (picked.isBlank() || picked != shown)) {
            log("repeat once: cancelled (another song picked), back to off")
            SongPlayer.setRepeatMode(LocalRepeat.OFF)
        }
        SongPlayer.pauseEngineForLocal()
        forgetRadio(); this.continues = continues
        // A station is a queue of its own: no Spotify songs after it, and its reconnect tries start afresh.
        val isStation = list.singleOrNull()?.isRadio == true
        radioRetries = 0; handler.removeCallbacks(radioSteady)
        // Spotify's queued songs (the account's: maybe queued on another device or install) play first.
        val (all, fromSpotify) = if (isStation || savedOrder != null) list to emptyList<LocalTrack>() else QueueSync.withSpotifyQueue(list, index.coerceIn(0, list.lastIndex))
        queueOwner = Any()
        tracks.clear(); tracks.addAll(all); unshuffled = null
        // An index kept from fading belonged to the list before: this one fades from its first song.
        noFadeFor = -1
        queued.clear(); playingQueued = null; radioSongs.clear()
        queued += fromSpotify
        if (savedOrder != null) {
            savedOrder.manualIndices.mapNotNull(list::getOrNull).forEach { queued += it }
            unshuffled = savedOrder.unshuffledIndices?.mapNotNull(list::getOrNull)
        }
        // Shuffle on: the picked song, then every other song of the list shuffled, those above it
        // too, as Spotify's shuffle does. Shuffling only the songs after the pick left the rest of
        // the list out (B6: 5 to 10 songs of a 40-song playlist queued, the shuffle button picks
        // a random song first). The list's order is kept for shuffle off.
        val start = index.coerceIn(0, list.lastIndex)
        val whole = savedOrder == null && shuffle && !isStation && all.size > 1
        val order = if (whole) LocalQueueOrder.shuffledWhole(all, start, isQueued) { it.shuffled() } else all
        if (whole) { tracks.clear(); tracks.addAll(order); unshuffled = all.filterNot(isQueued) }
        listName = context ?: Graph.app.getString(app.myspoti.engine.R.string.local_files_title)
        listUri = contextUri
        // Out of the Spotify page into these songs: the two engines cannot overlap (the page is one
        // media element), so only their levels can move. The page ramps its own side; this player
        // comes up over the same short window, when a crossfade is set.
        val fromPage = !TransitionPref.singleSwitch && !active.value && CrossfadePref.seconds > 0 && SongPlayer.isPlaying()
        active.value = true
        endFade()
        cancelLevel()
        val p = player()
        p.shuffleModeEnabled = false
        // A new session takes the repeat the player shows (changed on a Spotify song meanwhile).
        replaying = null
        repeat = SongPlayer.repeatMode.value
        applyRepeat(p)
        // Paused before it loads: a player left playing by a song before never starts this one.
        if (paused) p.pause()
        // Timed (on the main thread, as Media3 wants): a long list's timeline is built here, the
        // hotspot of a 2.3.0 ANR (an audit asked for the measure before any change to it).
        val built = android.os.SystemClock.elapsedRealtime()
        // A stream address can make ExoPlayer fail while building the MediaSource (a playlist format
        // the build has no module for): that throw is on this thread and used to reach the process.
        runCatching {
            val media = order.map { track -> preparedItems?.get(track) ?: item(track) }
            p.setMediaItems(media, if (whole) 0 else start, startMs.coerceAtLeast(0L))
        }.onFailure {
            log("setMediaItems failed: ${it::class.simpleName}: ${it.message}")
            app.myspoti.host.android.Logbook.log("player: setMediaItems failed for ${order.getOrNull(start)?.uri}: ${it::class.simpleName}: ${it.message}")
            return
        }
        val took = android.os.SystemClock.elapsedRealtime() - built
        if (took >= 50) log("setMediaItems: ${order.size} songs in $took ms")
        p.prepare()
        if (savedOrder == null && shuffle && !whole) setShuffle(true)
        if (!paused) p.play()
        if (fromPage) { levelTo = 1f; p.volume = 0f; startLevel(p) }
        continueIfLast(p)
    }

    /** Back to Spotify: stop and forget the local queue. */
    fun stop() {
        cancelPrefetch()
        if (!active.value) return
        resetStreamErrors()
        CastPlayback.stop(back = false)
        endFade()
        cancelLevel()
        active.value = false
        com.music.spotui.automix.AutoMix.cancelRequests()
        // A page left muted by an extension's mirror must not stay silent once Spotify plays again.
        SongPlayer.unmuteMirror()
        forgetRadio(); continues = false; deletedDownloads.clear()
        handler.removeCallbacks(radioSteady)
        exo?.let { it.stop(); it.clearMediaItems() }
        tracks.clear(); unshuffled = null; pickedOriginal = null
        queued.clear(); playingQueued = null; radioSongs.clear()
        SongPlayer.restoreEngineQueue()
    }


    // ── AutoMix (see com.music.spotui.automix.AutoMix) ──
    // Two decks, no song ever handed from one player to another: the next song is prepared on a
    // second player (the deck) at its entry point, started muted a little before the mix and brought
    // in step with the song playing by nudging its speed (a phase-locked loop on both positions).
    // When the mix starts the deck becomes the main player (queue, listener, audio focus: see
    // [takeOver]) and the old one plays out the mix as the crossfade's outgoing player, then stops.
    // Gains are the players' volumes, the bass swap and filters the decks' DynamicsProcessing: both
    // act on what is heard now. The deck's speed goes back to the song's own after the mix.

    enum class MixState { PREPARING, READY, PREROLL, MIXING, RESTORING }

    private class MixRun(
        var plan: app.myspoti.automix.MixPlan,
        val toIndex: Int,
        val toId: String,
        val deck: ExoPlayer,
        var eq: com.music.spotui.automix.DeckEq?,
        /** Where the deck starts (B's time, ms): the entry point less the muted run-up. */
        var startMs: Long,
        /** A mix for Next: started from A's next downbeat once the deck is ready (see [mixOnSkip]). */
        val skip: Boolean = false,
    ) {
        var smoothPair: SmoothPair? = null
        var smoothComplete = false
        val warmupSession = SmoothTransitions.WarmupSession()
        var warmupListener: Player.Listener? = null
        val createdAt = android.os.SystemClock.uptimeMillis()
        /** The run-up, in the outgoing song's ms: only as long as B has audio before its entry point. */
        val runUpA get() = (plan.entryB * 1000 - startMs) / plan.speedB
        var firstLocked = false
        var moves = 0
        var startedAt = 0L
        var lastTickAt = 0L
        /** The deck's position moved by the speed nudges since its start (ms of B). */
        var corrected = 0.0
        var state = MixState.PREPARING
        var a: ExoPlayer? = null
        var eqA: com.music.spotui.automix.DeckEq? = null
        var lastSpeed = 0f
        val errors = ArrayDeque<Double>()
        var locked = false
        var worstMs = 0.0
        var loggedAt = 0L
        var bufferedHold = false
        var recoveryGainA = 1f
        var recoveryStartedAt = 0L
        /** A data plan's outgoing lanes are armed and the deck's volume up: its automation decides what is heard. */
        var go = false
        private var incomingLevel: app.myspoti.automix.segue.LaneCurve? = null
        /** The incoming song's gain in a data plan at [x] of the window. */
        fun segueGainB(x: Double): Double {
            val p = plan.segue ?: return 1.0
            val c = incomingLevel ?: p.lanes.firstOrNull { it.side == app.myspoti.automix.segue.LaneSide.INCOMING && it.target == app.myspoti.automix.segue.Target.LEVEL }
                ?.let { app.myspoti.automix.segue.LaneCurve(it) }?.also { incomingLevel = it } ?: return 1.0
            val u = x * app.myspoti.automix.segue.SegueFormat.T_MAX
            return if (c.isNull(u)) 0.0 else Math.pow(10.0, c.value(u) / 20)
        }
        /** Progress of the mix from the outgoing song's position (1 once it ended). */
        fun progress(): Double = a?.let {
            if (it.playbackState == Player.STATE_ENDED || it.playbackState == Player.STATE_IDLE) 1.0
            else ((it.currentPosition / 1000.0) - plan.exitA) / plan.length
        } ?: 1.0
    }

    /** The plan for the song playing → the next one, once both are analysed. */
    private class Planned(
        val fromIndex: Int, val toId: String, val plan: app.myspoti.automix.MixPlan,
        val analysisA: app.myspoti.automix.TrackAnalysis? = null,
        val analysisB: app.myspoti.automix.TrackAnalysis? = null,
    ) { val provisional get() = analysisA == null || analysisB == null }
    @Volatile private var planned: Planned? = null
    private var mix: MixRun? = null
    /** The main player's EQ (a deck's once it took over). */
    private var deckEq: com.music.spotui.automix.DeckEq? = null
    private var asking: String? = null
    private var planningPair: Pair<Int, String>? = null
    private var preparationFailures = 0
    private var retryDeckAt = 0L
    private var askedAt = 0L
    /** The analyses for which the policy chose plain playback: no need to ask again every tick. */
    private var noMixFor: Pair<app.myspoti.automix.TrackAnalysis, app.myspoti.automix.TrackAnalysis>? = null

    private const val PREPARE_LEAD_MS = 15_000L
    /**
     * How long a deck takes from play to sound (ms), learned at each start (about a second in, once
     * the AudioTrack's timestamps hold) and kept: the deck is started that much earlier.
     */
    // Older restores could write an integer. Treat invalid or out-of-range calibration as unset.
    private var startLead = (Graph.app.getSharedPreferences("myspoti_prefs", 0).all["automix_start_lead"] as? Number)
        ?.toDouble()?.takeIf { it.isFinite() && it in 0.0..500.0 } ?: 120.0
    private const val RUN_UP_MS = 2_500L

    // ── Smooth transitions: one safe policy for the Immersive player ──

    /** Ownership is by the two *occurrences*, not by song id. Two copies in the queue can share an id. */
    private class SmoothPair(val owner: Any, val from: LocalTrack, val to: LocalTrack)

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    private fun smoothPairValid(p: ExoPlayer, pair: SmoothPair): Boolean {
        val a = pair.from
        val b = pair.to
        return active.value && exo === p && p.isPlaying && p.playWhenReady && !CastPlayback.active &&
            TransitionPref.singleSwitch && TransitionPref.smooth && queueOwner === pair.owner &&
            current() === a && nextMusic(p, a) === b && !LocalRepeat.loopsSong(repeat, p.mediaItemCount) &&
            !p.isCurrentMediaItemLive && !p.isPlayingAd && !p.isCurrentMediaItemDynamic &&
            rate() == 1f && p.playbackParameters == androidx.media3.common.PlaybackParameters.DEFAULT &&
            !p.skipSilenceEnabled && p.volume >= 0.999f && !com.music.spotui.audio.BitPerfect.armed &&
            !com.music.spotui.data.preferences.HiddenSongs.isHidden(spotifyIdOf(b)) &&
            isStream(a) == isStream(b) && (!isStream(b) || !com.music.spotui.data.DataSaver.active) &&
            !followsOnAlbum(a, b, protect = true) && a.uri != b.uri &&
            p.currentMediaItem?.localConfiguration?.uri == a.uri &&
            p.getMediaItemAt(p.nextMediaItemIndex).localConfiguration?.uri == b.uri
    }

    /**
     * Use the quiet head/tail measured by AutoMix to time a short overlap. Never run the deck
     * muted, beat-lock, filter, trim, stretch, or arm a segue lane. A cache miss on a stream
     * uses the plain fade rather than downloading that stream a second time for analysis.
     */
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    private fun smoothStep(p: ExoPlayer): Boolean {
        val run = mix
        if (run != null && run.state == MixState.MIXING) return smoothLevels(run)
        if (!p.isPlaying || !active.value || CastPlayback.active || !TransitionPref.smooth) {
            if (run != null) cancelMix("transition cancelled", again = true)
            return false
        }
        val index = p.currentMediaItemIndex
        val left = p.duration.takeIf { it >= SmoothTransitions.MIN_TRACK_MS }?.minus(p.currentPosition)
        if (left == null || left < SmoothTransitions.MIN_MS || index == noFadeFor) {
            if (run != null) cancelMix("no safe overlap left", again = true)
            planned = null
            return true
        }
        if (run != null) {
            val pair = run.smoothPair
            if (pair == null || !smoothPairValid(p, pair) || run.toIndex != p.nextMediaItemIndex ||
                run.toId != p.getMediaItemAt(run.toIndex).mediaId) {
                cancelMix("queue or playback changed", again = true)
                return true
            }
            if (left > (run.plan.length * 1000).toLong()) return true
            // One attempt only. The main queue has not been touched, so an unavailable B
            // still takes the normal FLAC-only recovery/skip route when A ends.
            if (run.state != MixState.READY || !run.warmupSession.matches(run.deck.audioSessionId) ||
                !smoothReady(p, run.deck, pair, left)) {
                noFadeFor = index
                cancelMix("no verified, buffered overlap; normal playback", again = true)
                return true
            }
            // Rebase a late tick to the actual remaining audio; B always starts at zero.
            run.plan = smoothPlan(p.duration, left, run.plan.note)
            val initial = SmoothTransitions.incomingGain(0.0)
            run.deck.volume = initial
            p.volume = 1f - initial
            try {
                run.deck.play()
            } catch (e: IllegalStateException) {
                // Losing the speculative deck must not interrupt the primary queue.
                if (mix === run) cancelMix("deck refused start", again = false)
                return true
            }
            if (mix !== run) return true
            if (!run.deck.isPlaying || !p.isPlaying) {
                noFadeFor = index
                cancelMix("audio unavailable at the cue", again = true)
                return true
            }
            takeOver(run, p)
            if (mix === run && run.state == MixState.MIXING) return smoothLevels(run)
            if (mix === run) cancelMix("deck could not take over", again = true)
            return true
        }
        val a = current() ?: return true
        val b = nextMusic(p, a)
        if (b == null || b.durationMs < SmoothTransitions.MIN_TRACK_MS) {
            whyNot(if (a.speech || tracks.getOrNull(p.nextMediaItemIndex)?.speech == true) AutoMix.Reason.Podcast else null)
            return true
        }
        val pair = SmoothPair(queueOwner, a, b)
        if (!smoothPairValid(p, pair)) {
            whyNot(if (followsOnAlbum(a, b, protect = true)) AutoMix.Reason.Album else null)
            return true
        }
        whyNot(null)
        val key = "$index|${a.uri}|${b.uri}"
        if (asking != key) {
            asking = key
            AutoMix.request(listOf(a.uri, b.uri), cachedStreamsOnly = true) {
                handler.post { if (asking == key) cuePair = "" }
            }
        }
        if (left > SmoothTransitions.PREPARE_MS) return true
        val first = AutoMix.analysis(a.uri)
        val second = AutoMix.analysis(b.uri)
        val tail = SmoothTransitions.silenceMs(p.duration, first?.duration, first?.let { it.duration - it.contentEnd })
        val head = SmoothTransitions.silenceMs(b.durationMs, second?.duration, second?.contentStart)
        val window = SmoothTransitions.overlapMs(tail, head)
        if (window == 0L || left <= window + MixPreparation.MIN_LEAD_MS) {
            noFadeFor = index
            return true
        }
        val next = p.nextMediaItemIndex
        val id = p.getMediaItemAt(next).mediaId
        val note = if (tail != null && head != null) "smooth: quiet edges" else "smooth: short fade"
        val plan = smoothPlan(p.duration, window, note)
        planned = Planned(index, id, plan, first, second)
        AutoMix.journal("planned $note, ${window}ms, intro=0ms, speed=1, pitch=1")
        try {
            prepareDeck(p, next, id, plan, smoothPair = pair)
        } catch (e: RuntimeException) {
            noFadeFor = index
            planned = null
            cancelMix("deck unavailable: ${e.javaClass.simpleName}", again = true)
        }
        return true
    }

    private fun smoothPlan(durationMs: Long, lengthMs: Long, note: String) =
        app.myspoti.automix.MixPlan(app.myspoti.automix.MixPlan.Style.FADE,
            (durationMs - lengthMs) / 1000.0, 0.0, lengthMs / 1000.0, 1.0, 0, 0.5, 0.1, 1.0, 0.0, note)

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    private fun smoothReady(a: ExoPlayer, b: ExoPlayer, pair: SmoothPair, left: Long): Boolean {
        if (!SmoothTransitions.ready(
                left, a.totalBufferedDuration, b.totalBufferedDuration, b.currentPosition, b.duration,
                !b.playWhenReady && b.playbackState == Player.STATE_READY && b.playerError == null &&
                    !b.isCurrentMediaItemLive && !b.isCurrentMediaItemDynamic && !b.isPlayingAd &&
                    b.currentMediaItem?.localConfiguration?.uri == pair.to.uri &&
                    b.playbackParameters == androidx.media3.common.PlaybackParameters.DEFAULT && !b.skipSilenceEnabled,
            )) return false
        val first = a.audioFormat ?: return false
        val second = b.audioFormat ?: return false
        if (!SmoothTransitions.compatible(first.sampleRate, first.channelCount, second.sampleRate, second.channelCount)) return false
        fun requiresFlac(t: LocalTrack) = if (isStream(t)) isFlacExtensionRoute(t.uri) else StrictLosslessPref.onlyOn
        return SmoothTransitions.verifiedCodec(first.sampleMimeType, requiresFlac(pair.from)) &&
            SmoothTransitions.verifiedCodec(second.sampleMimeType, requiresFlac(pair.to)) &&
            !hasNonFlacTrack(b, b.currentTracks, pair.to)
    }

    /** During an overlap the only changes allowed are gains; a stall must never restart B or hide its first samples. */
    private fun smoothLevels(run: MixRun): Boolean {
        val d = run.deck
        val a = run.a
        if (d !== exo || a == null || !TransitionPref.smooth || !d.playWhenReady || !a.isPlaying ||
            run.progress() >= 1.0 || d.playerError != null || d.playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE) {
            run.smoothComplete = exo === d && d.playWhenReady && d.playerError == null && a != null &&
                (a.playbackState == Player.STATE_ENDED || a.currentPosition >= a.duration && a.duration > 0)
            endFade()
            return false
        }
        if (!d.isPlaying) {
            // Keep A audible while B cannot advance. B retains its last nonzero gain on restart.
            a.volume = 1f
            return true
        }
        val incoming = SmoothTransitions.incomingGain(run.progress())
        a.volume = 1f - incoming
        d.volume = incoming
        return true
    }

    /** One AutoMix step (every 200 ms, every 20 ms around a mix). False: no more ticks. */
    private fun mixTick(p: ExoPlayer): Boolean = mixStep(p).also { updateCue() }

    private fun mixStep(p: ExoPlayer): Boolean {
        if (TransitionPref.singleSwitch) return smoothStep(p)
        val m = mix
        if (m != null && m.state >= MixState.MIXING) return mixing(m)
        if (!p.isPlaying) return false
        val next = p.nextMediaItemIndex
        val canMix = next != C.INDEX_UNSET && !LocalRepeat.loopsSong(repeat, p.mediaItemCount) && p.playWhenReady
        if (!canMix) { if (m != null) cancelMix("no next song"); whyNot(null); return true }
        val nextId = p.getMediaItemAt(next).mediaId
        // The next song changed (queue edited): the deck prepared for another one goes.
        if (m != null && (m.toIndex != next || m.toId != nextId)) cancelMix("the next song changed")
        val pos = p.currentPosition
        val run = mix
        if (run != null && !run.skip && run.state < MixState.PREROLL && planned?.provisional == true) upgradePreparedFallback(run, p, next, nextId)
        if (run == null) {
            val plan = planFor(p, next, nextId) ?: return true
            val exitMs = (plan.exitA * 1000).toLong()
            if (preparationFailures < 3 && android.os.SystemClock.uptimeMillis() >= retryDeckAt && pos >= exitMs - RUN_UP_MS - PREPARE_LEAD_MS && pos < exitMs - MixPreparation.MIN_LEAD_MS) prepareDeck(p, next, nextId, plan)
            return true
        }
        val exitMs = (run.plan.exitA * 1000).toLong()
        val startAt = exitMs - run.runUpA - startLead
        when (run.state) {
            MixState.PREPARING -> {
                // A late natural deck replans a future cue; a skip keeps its short overall deadline.
                if (run.skip && android.os.SystemClock.uptimeMillis() - run.createdAt > SKIP_WAIT_MS) {
                    cancelMix("not ready in time for the skip"); p.seekToNextMediaItem()
                } else if (!run.skip && pos > exitMs - MixPreparation.MIN_LEAD_MS) cancelMix("the next song was not ready in time; replanning")
            }
            MixState.READY -> {
                // A skip's deck ready later than its plan: the mix moves to A's next downbeat.
                if (run.skip && pos > startAt + 20) {
                    // Never more than twice: a Next always leaves the song within a few seconds.
                    if (++run.moves > 2) { cancelMix("the skip could not start"); p.seekToNextMediaItem(); return true }
                    run.plan = skipPlan(p, next, pos)
                    com.music.spotui.automix.AutoMix.journal("skip moved: ${run.plan}")
                } else if (!run.skip && pos > exitMs + 250) cancelMix("cue passed before run-up; replanning")
                else {
                    segueGo(run, p, pos, exitMs)
                    if (mix === run && pos >= startAt) startRunUp(run)
                }
            }
            MixState.PREROLL -> {
                lock(run, p, preroll = true)
                segueGo(run, p, pos, exitMs)
                if (mix !== run) return true
                if (run.plan.segue != null) {
                    if (pos >= exitMs) {
                        if (run.go && run.deck.isPlaying) takeOver(run, p)
                        else if (pos > exitMs + 1_500) cancelMix("deck not playing at the cue; replanning")
                    }
                } else if (pos >= exitMs) {
                    val d = run.deck
                    val remaining = (d.duration.takeIf { it > 0 } ?: Long.MAX_VALUE) - d.currentPosition
                    if (MixPreparation.readyToTakeOver(d.isPlaying, d.totalBufferedDuration, remaining, run.errors.lastOrNull(), run.plan.synced)) takeOver(run, p)
                    else if (pos > exitMs + 1_500) cancelMix("deck not buffered or aligned at the cue; replanning")
                }
            }
            else -> Unit
        }
        return true
    }

    /**
     * The next AutoMix step: every 20 ms from the deck's readiness (its start and the lock depend on
     * it), 200 ms around the mix, once a second while it is far (the deck is prepared 15 s ahead,
     * and a queue edit is still seen within a second): no 5 wakes a second through a whole song.
     */
    private fun mixTickDelay(p: ExoPlayer): Long {
        mix?.let {
            if (it.smoothPair != null && it.state < MixState.MIXING &&
                p.duration - p.currentPosition > it.plan.length * 1000 + 500) return 200
            return if (it.state >= MixState.READY) 20 else 200
        }
        val exit = planned?.takeIf { it.fromIndex == p.currentMediaItemIndex }?.let { (it.plan.exitA * 1000).toLong() }
            ?: p.duration.takeIf { it > 0 } ?: return 200
        return if (exit - p.currentPosition > PREPARE_LEAD_MS + RUN_UP_MS + 3_000) 1_000 else 200
    }

    /** Why the next pair is not mixed, for the screens (see AutoMix.whyNot). */
    private fun whyNot(r: com.music.spotui.automix.AutoMix.Reason?) {
        if (com.music.spotui.automix.AutoMix.pairReason.value != r) com.music.spotui.automix.AutoMix.pairReason.value = r
    }

    /** A podcast episode or an audiobook at either end, with "Mix podcasts" off: the two are not mixed. */
    private fun spoken(a: LocalTrack?, b: LocalTrack?): Boolean =
        !com.music.spotui.automix.AutoMix.mixPodcasts && (a?.speech == true || b?.speech == true)

    /** The plan for this pair: the analysed one, else (once the end is near) a fade on the songs' lengths. */
    private fun planFor(p: ExoPlayer, next: Int, nextId: String): app.myspoti.automix.MixPlan? {
        val cur = p.currentMediaItemIndex
        val a = tracks.getOrNull(cur) ?: return null
        val b = tracks.getOrNull(next) ?: return null
        val pair = cur to nextId
        if (planningPair != pair) {
            planningPair = pair; planned = null; preparationFailures = 0; retryDeckAt = 0; noMixFor = null
        }
        // Policies are checked before a cached plan: a setting must apply immediately.
        if (spoken(a, b)) { planned = null; whyNot(com.music.spotui.automix.AutoMix.Reason.Podcast); return null }
        if (followsOnAlbum(a, b)) { planned = null; whyNot(com.music.spotui.automix.AutoMix.Reason.Album); return null }
        val ahead = "$cur|$nextId|${a.uri}|${b.uri}|${if (next + 1 < p.mediaItemCount) p.getMediaItemAt(next + 1).mediaId else ""}"
        val now = android.os.SystemClock.uptimeMillis()
        if (asking != ahead || now - askedAt >= 5_000) {
            asking = ahead; askedAt = now
            com.music.spotui.automix.AutoMix.request(listOfNotNull(a.uri, b.uri, tracks.getOrNull(next + 1)?.uri)) {
                handler.post {
                    if (active.value && com.music.spotui.automix.AutoMix.on) {
                        cuePair = ""
                        if (exo?.isPlaying == true) { handler.removeCallbacks(tick); handler.post(tick) }
                    }
                }
            }
        }
        val ra = com.music.spotui.automix.AutoMix.analysis(a.uri)
        val rb = com.music.spotui.automix.AutoMix.analysis(b.uri)
        val old = planned?.takeIf { it.fromIndex == cur && it.toId == nextId }
        val enoughLead = old != null && old.plan.exitA * 1000 > p.currentPosition + MixPreparation.MIN_LEAD_MS
        val upgraded = preparationFailures < 2 && old != null && MixPreparation.mayReplacePlan(mix?.state?.let { it >= MixState.PREROLL } == true, old.provisional, ra != null && rb != null)
        if (enoughLead && !upgraded && (old!!.provisional || old.analysisA === ra && old.analysisB === rb)) return old.plan
        val refused = (if (ra == null) com.music.spotui.automix.AutoMix.missing(a.uri) else null) ?: (if (rb == null) com.music.spotui.automix.AutoMix.missing(b.uri) else null)
        whyNot(refused)
        val segue = com.music.spotui.automix.AutoMix.segueActive
        if (segue && ra != null && rb != null && preparationFailures < 2 && noMixFor?.first === ra && noMixFor?.second === rb) return null
        if (ra != null && rb != null && preparationFailures < 2) {
            val earliest = (p.currentPosition + RUN_UP_MS + startLead + 500) / 1000.0
            if (!segueDecided(a, b, ra, rb, earliest)) return null
            choosePlan(ra, rb, earliest).also { if (it == null && segue) { noMixFor = ra to rb; planned = null; whyNot(null); return null } }?.let { plan ->
                planned = Planned(cur, nextId, plan, ra, rb)
                whyNot(null)
                com.music.spotui.automix.AutoMix.journal("plan ${a.title} → ${b.title}: $plan")
                return plan
            }
        }
        val dur = p.duration.takeIf { it > 0 } ?: return null
        if (dur - p.currentPosition > PREPARE_LEAD_MS + RUN_UP_MS + 1000 && preparationFailures < 2) return null
        val settings = com.music.spotui.automix.AutoMix.settings()
        val wantedLength = if (settings.style == app.myspoti.automix.MixPlan.Style.FADE) settings.smoothSec else 6.0
        val exit = maxOf(dur / 1000.0 - wantedLength, (p.currentPosition + MixPreparation.MIN_LEAD_MS + 300) / 1000.0)
        val length = minOf(wantedLength, dur / 1000.0 - exit)
        if (length < 0.35) { planned = null; return null }
        val plan = app.myspoti.automix.MixPlan(app.myspoti.automix.MixPlan.Style.FADE, exit, rb?.contentStart ?: 0.0, length, 1.0, 0, 0.5, 0.1, 1.0, 0.0,
            if (preparationFailures > 0) "fade: recovering a late deck" else "fade: analysis pending")
        planned = Planned(cur, nextId, plan)
        whyNot(refused ?: if (com.music.spotui.automix.AutoMix.frugal()) com.music.spotui.automix.AutoMix.Reason.Frugal else com.music.spotui.automix.AutoMix.Reason.NotAnalyzed)
        com.music.spotui.automix.AutoMix.journal("provisional plan ${a.title} → ${b.title}: $plan")
        return plan
    }

    /** A data plan being worked out away from the main thread: weighing the candidates takes long enough to be felt there. */
    private class SegueWork(val ra: app.myspoti.automix.TrackAnalysis, val rb: app.myspoti.automix.TrackAnalysis) {
        @Volatile var done = false
        var plan: app.myspoti.automix.MixPlan? = null
        var note = ""
    }
    private val segueWorker by lazy { java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "segue-plan").apply { isDaemon = true } } }
    private var segueWork: SegueWork? = null

    /** Whether [choosePlan] has its answer for this pair; asked for the first time, it starts the work. */
    private fun segueDecided(a: LocalTrack, b: LocalTrack, ra: app.myspoti.automix.TrackAnalysis, rb: app.myspoti.automix.TrackAnalysis, earliest: Double): Boolean {
        if (!com.music.spotui.automix.AutoMix.segueActive) return true
        segueWork?.takeIf { it.ra === ra && it.rb === rb }?.let { return it.done }
        val album = a.album.trim()
        val sameAlbum = com.music.spotui.automix.AutoMix.albumOrder && album.isNotEmpty() && !album.equals("<unknown>", true) && album.equals(b.album.trim(), true)
        // Its lanes must be armed before the audio chain, ahead of the player, reaches the cue.
        val chainAheadMs = exo?.let { p -> segueStages[p]?.takeIf { it.marked }?.let { (it.positionUs / 1000 - p.currentPosition).coerceAtLeast(0) } } ?: 0L
        val from = earliest + (chainAheadMs + MixPreparation.SEGUE_ARM_LEAD_MS) / 1000.0
        val listener = rate()
        val work = SegueWork(ra, rb)
        segueWork = work
        segueWorker.execute {
            runCatching {
                val sungA = sung(a, ra); val sungB = sung(b, rb)
                val d = com.music.spotui.automix.AutoMix.decide(sungA, sungB, from, sameAlbum, listener)
                val voices = "voices ${if (sungA.voiceKnown) "lyrics" else "estimate"}/${if (sungB.voiceKnown) "lyrics" else "estimate"}"
                work.note = "segue ${d.level} ${d.shape ?: ""} ${d.fingerprint?.take(12) ?: ""} $voices${if (d.attempts.isEmpty()) "" else ": ${d.why}"}"
                work.plan = app.myspoti.automix.segue.SeguePolicy.timing(d)
            }.onFailure { work.note = "segue failed: $it"; work.plan = null }
            work.done = true
        }
        return false
    }

    /**
     * A plan's speed as player parameters. Keeping the pitch costs artefacts on music; a change this small
     * is below what is heard as out of tune, so it goes by resampling alone.
     */
    private fun mixParameters(plan: app.myspoti.automix.MixPlan, speed: Float): androidx.media3.common.PlaybackParameters {
        val tiny = plan.segue != null && kotlin.math.abs(plan.speedB - 1) <= 0.01
        return if (tiny) androidx.media3.common.PlaybackParameters(speed, speed / rate()) else androidx.media3.common.PlaybackParameters(speed)
    }

    /** [analysis] with its voices from the song's timed lyrics, when they are already here. On the plan's thread. */
    private fun sung(t: LocalTrack, analysis: app.myspoti.automix.TrackAnalysis): app.myspoti.automix.TrackAnalysis {
        val lyrics = com.music.spotui.data.api.LyricsApi.known(com.music.spotui.data.api.LyricsApi.Track(spotifyId(t), t.title, t.artist, t.album, t.durationMs)) ?: return analysis.withLearnedVoices()
        val lines = lyrics.lines.map { l ->
            app.myspoti.automix.SungSpans.Line(l.timeMs, l.words?.lastOrNull()?.endMs?.takeIf { it > 0 }, l.text.isNotBlank())
        }
        return app.myspoti.automix.SungSpans.of(lines, analysis.duration)?.let(analysis::withSung) ?: analysis.withLearnedVoices()
    }

    /** The plan for two analysed songs, once [segueDecided]. With the data plans on, null means the policy chose plain playback. */
    private fun choosePlan(ra: app.myspoti.automix.TrackAnalysis, rb: app.myspoti.automix.TrackAnalysis, earliest: Double): app.myspoti.automix.MixPlan? {
        if (!com.music.spotui.automix.AutoMix.segueActive) return com.music.spotui.automix.AutoMix.planAfter(ra, rb, earliest)
        val work = segueWork ?: return null
        segueWork = null
        com.music.spotui.automix.AutoMix.journal(work.note)
        return work.plan
    }

    /**
     * A data plan's last check ahead of its cue: both songs placed and buffered. The outgoing lanes are
     * armed before the audio chain reaches the cue. Refused, the deck goes while the song is still
     * whole, and a late failure falls back on the plain fade as any other deck.
     */
    private fun segueGo(run: MixRun, p: ExoPlayer, pos: Long, exitMs: Long) {
        val plan = run.plan.segue ?: return
        if (run.go) return
        val d = run.deck
        val stageA = segueStages[p]; val stageB = segueStages[d]
        val lead = if (stageA?.marked == true) MixPreparation.chainLeadMs(plan.outgoing.anchorUs, stageA.positionUs) else exitMs - pos
        if (lead > MixPreparation.SEGUE_ARM_LEAD_MS) return
        val remaining = (d.duration.takeIf { it > 0 } ?: Long.MAX_VALUE) - d.currentPosition
        val ready = stageA != null && stageB != null && stageA.marked && stageB.marked &&
            MixPreparation.segueReady(d.playbackState == Player.STATE_READY, d.totalBufferedDuration, remaining,
                MixPreparation.placed(stageA.positionUs, pos), MixPreparation.placed(stageB.positionUs, d.currentPosition),
                if (run.state == MixState.PREROLL && run.plan.synced) run.errors.lastOrNull() else null)
        if (ready) {
            stageA!!.arm(plan, app.myspoti.automix.segue.LaneSide.OUTGOING)
            d.volume = 1f
            run.go = true
            com.music.spotui.automix.AutoMix.journal("segue armed: the chain is $lead ms before the cue and ${stageA.positionUs / 1000 - pos} ms ahead of the player, the cue ${exitMs - pos} ms away")
        } else if (lead < MixPreparation.SEGUE_ARM_MIN_MS) {
            cancelMix("segue not ready $lead ms before the cue (chain ${stageA?.marked}/${stageB?.marked}, buffered ${d.totalBufferedDuration} ms); replanning")
        }
    }

    /** A prepared but silent fallback can still become a real mix when its analysis finishes. */
    private fun upgradePreparedFallback(run: MixRun, p: ExoPlayer, next: Int, nextId: String) {
        if (preparationFailures >= 2) return
        val a = tracks.getOrNull(p.currentMediaItemIndex)?.let { com.music.spotui.automix.AutoMix.analysis(it.uri) } ?: return
        val b = tracks.getOrNull(next)?.let { com.music.spotui.automix.AutoMix.analysis(it.uri) } ?: return
        val trackA = tracks.getOrNull(p.currentMediaItemIndex) ?: return
        val trackB = tracks.getOrNull(next) ?: return
        val earliest = (p.currentPosition + RUN_UP_MS + startLead + 500) / 1000.0
        if (!segueDecided(trackA, trackB, a, b, earliest)) return
        // Once per completed analysis pair, including pairs with no future musical cue.
        planned = Planned(p.currentMediaItemIndex, nextId, run.plan, a, b)
        val plan = choosePlan(a, b, earliest)
        if (plan == null) {
            // The policy says no effect: the prepared fade goes too.
            if (com.music.spotui.automix.AutoMix.segueActive) { noMixFor = a to b; cancelMix("no mix for this pair", again = true) }
            return
        }
        run.plan = plan
        plan.segue?.let { s -> run.eq?.neutral(); segueStages[run.deck]?.arm(s, app.myspoti.automix.segue.LaneSide.INCOMING) }
        run.startMs = (plan.entryB * 1000 - minOf(plan.entryB * 1000, RUN_UP_MS * plan.speedB)).toLong().coerceAtLeast(0L)
        run.deck.playbackParameters = mixParameters(plan, (plan.speedB * rate()).toFloat())
        run.lastSpeed = run.deck.playbackParameters.speed
        run.deck.seekTo(run.startMs)
        run.state = if (run.deck.playbackState == Player.STATE_READY) MixState.READY else MixState.PREPARING
        planned = Planned(p.currentMediaItemIndex, nextId, plan, a, b)
        com.music.spotui.automix.AutoMix.journal("analysis ready: prepared fallback upgraded to $plan")
    }

    /**
     * [b] is the song after [a] on their album: by the files' track numbers (the next track, or the
     * first of the next disc); without numbers (streams, downloads), when the album itself is the
     * list and [b] follows [a] in its own order (the shuffle aside). Two songs of one album that do
     * not follow each other there are mixed as any others.
     */
    private fun followsOnAlbum(a: LocalTrack, b: LocalTrack, protect: Boolean = AutoMix.albumOrder): Boolean {
        if (!protect) return false
        val x = a.album.trim(); val y = b.album.trim()
        if (x.isEmpty() || x.equals("<unknown>", true) || !x.equals(y, ignoreCase = true)) return false
        if (a.trackNo > 0 && b.trackNo > 0) {
            val da = a.trackNo / 1000; val ta = a.trackNo % 1000; val db = b.trackNo / 1000; val tb = b.trackNo % 1000
            return (db == da && tb == ta + 1) || (db == da + 1 && tb == 1)
        }
        if (!listUri.startsWith("spotify:album:")) return false
        val order = unshuffled ?: tracks
        val i = exo?.currentMediaItemIndex?.takeIf { order.getOrNull(it) === a }
            ?: order.indexOfFirst { it === a }
        return i >= 0 && order.getOrNull(i + 1) === b
    }

    private const val SKIP_WAIT_MS = 2500L
    /** How long a skip waits from the deck's readiness to the mix (the run-up). */
    private const val SKIP_RUN_UP_MS = 600L

    /** The skip mix from A's time [posMs] (ms), on what is analysed of both songs. */
    private fun skipPlan(p: ExoPlayer, next: Int, posMs: Long): app.myspoti.automix.MixPlan {
        val a = tracks.getOrNull(p.currentMediaItemIndex)?.let { com.music.spotui.automix.AutoMix.analysis(it.uri) }
        val b = tracks.getOrNull(next)?.let { com.music.spotui.automix.AutoMix.analysis(it.uri) }
        // A skip may stretch more than a natural mix (12 %): it is short, and B is back to its tempo soon after.
        val s = com.music.spotui.automix.AutoMix.settings().let { app.myspoti.automix.MixPlanner.Settings(maxStretch = maxOf(it.maxStretch, 0.12), lengthBias = it.lengthBias, style = it.style) }
        val lead = (SKIP_RUN_UP_MS + startLead) / 1000.0
        if (com.music.spotui.automix.AutoMix.nextStyle == 2) app.myspoti.automix.MixPlanner.planSkipFull(a, b, posMs / 1000.0, lead, s)?.let { return it }
        return app.myspoti.automix.MixPlanner.planSkip(a, b, posMs / 1000.0, lead, s)
    }

    /**
     * Next with AutoMix on: the next song is prepared on the deck and mixed in from A's next
     * downbeat (a short beat-matched blend, a cut on the beat, or a quick fade). False: a plain skip
     * (nothing to mix into, casting, a mix already playing). A second Next skips at once.
     */
    private fun mixOnSkip(): Boolean {
        if (TransitionPref.singleSwitch) return false
        val p = exo ?: return false
        if (!com.music.spotui.automix.AutoMix.on || !com.music.spotui.automix.AutoMix.mixOnNext || CastPlayback.active || !p.isPlaying || outgoing != null) return false
        mix?.let { if (it.skip || it.state >= MixState.PREROLL) return false }
        val next = p.nextMediaItemIndex
        if (next == C.INDEX_UNSET || LocalRepeat.loopsSong(repeat, p.mediaItemCount)) return false
        if (spoken(tracks.getOrNull(p.currentMediaItemIndex), tracks.getOrNull(next))) return false
        cancelMix("skip", again = true)
        val plan = skipPlan(p, next, p.currentPosition)
        com.music.spotui.automix.AutoMix.journal("skip: $plan")
        prepareDeck(p, next, p.getMediaItemAt(next).mediaId, plan, skip = true)
        handler.removeCallbacks(tick); handler.post(tick)
        return true
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    private fun prepareDeck(p: ExoPlayer, next: Int, nextId: String, plan: app.myspoti.automix.MixPlan,
                            skip: Boolean = false, smoothPair: SmoothPair? = null) {
        val t = tracks.getOrNull(next) ?: return
        val deck = build(false, deck = true)
        deck.volume = 0f
        deck.skipSilenceEnabled = false
        deck.playbackParameters = mixParameters(plan, (plan.speedB * rate()).toFloat())
        val runUpB = minOf(plan.entryB * 1000, (if (skip) SKIP_RUN_UP_MS else RUN_UP_MS) * plan.speedB)
        val start = (plan.entryB * 1000 - runUpB).toLong().coerceAtLeast(0L)
        // A data plan's lanes play in the audio chain, on no effect of the player's session.
        val run = MixRun(plan, next, nextId, deck, (if (smoothPair == null && plan.segue == null && AutoMix.djEq) com.music.spotui.automix.DeckEq.attach(deck.audioSessionId) else null), start, skip)
        run.smoothPair = smoothPair
        plan.segue?.let { segueStages[deck]?.arm(it, app.myspoti.automix.segue.LaneSide.INCOMING) }
        run.eq?.set(app.myspoti.automix.MixPlan.KILL, 0.0)
        run.lastSpeed = deck.playbackParameters.speed
        run.a = p; run.eqA = deckEq
        mix = run

        fun prepare() {
            deck.setMediaItem(item(t), start)
            followLoudness(deck, t.uri)
            deck.prepare()
            AutoMix.journal("deck preparing ${t.title} from $start ms")
        }

        // A fresh AudioTrack would lose any audio already queued for an older session. Let
        // Media3 assign the session first. Never block the current player or seek B to recover.
        fun sessionReady(id: Int) {
            if (smoothPair == null || mix !== run || run.state >= MixState.MIXING) return
            when (run.warmupSession.observe(id)) {
                SmoothTransitions.WarmupSession.Action.WAIT -> Unit
                SmoothTransitions.WarmupSession.Action.DISCARD -> cancelMix("audio session changed during warmup")
                SmoothTransitions.WarmupSession.Action.PREPARE -> {
                    if (!smoothPairValid(p, smoothPair) || p.duration - p.currentPosition <= plan.length * 1000) {
                        return cancelMix("transition no longer eligible", again = true)
                    }
                    try {
                        prepare()
                    } catch (e: RuntimeException) {
                        cancelMix("deck unavailable: ${e.javaClass.simpleName}")
                    }
                }
            }
        }

        run.warmupListener = object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                if (smoothPair != null) return sessionReady(audioSessionId)
                if (mix !== run || run.state >= MixState.MIXING || !AutoMix.djEq || run.plan.segue != null) return
                run.eq?.release()
                run.eq = com.music.spotui.automix.DeckEq.attach(audioSessionId)
                run.eq?.set(app.myspoti.automix.MixPlan.KILL, 0.0)
            }
            override fun onPlaybackStateChanged(state: Int) {
                if (mix === run && state == Player.STATE_READY && run.state == MixState.PREPARING) {
                    if (hasNonFlacTrack(deck, deck.currentTracks, t)) {
                        cancelMix("deck source is not FLAC")
                        return
                    }
                    run.state = MixState.READY
                    com.music.spotui.automix.AutoMix.journal("deck ready on ${t.title} at $start ms")
                }
            }
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                if (mix === run && run.state < MixState.MIXING) cancelMix("deck error ${error.errorCodeName}")
            }
        }.also(deck::addListener)
        if (smoothPair == null) prepare() else sessionReady(deck.audioSessionId)
    }

    private fun startRunUp(run: MixRun) {
        run.state = MixState.PREROLL
        run.errors.clear(); run.locked = false
        run.deck.play()
        run.startedAt = android.os.SystemClock.uptimeMillis()
        com.music.spotui.automix.AutoMix.journal(String.format("run-up started (%.0f ms, start lead %.0f ms)", run.runUpA, startLead))
    }

    /**
     * Keeps the deck on its place in the mix: its position against where the outgoing song's says it
     * should be, corrected by a speed nudge (a seek when far off during the muted run-up).
     */
    private fun lock(run: MixRun, a: ExoPlayer, preroll: Boolean, quiet: Boolean = false) {
        val plan = run.plan
        if (!plan.synced && !preroll) return
        // A cut between tempos too far apart: B's first downbeat on A's is all there is to hold; after
        // it the two run apart anyway (A is gone within two beats), so B is left at its own pace.
        if (!preroll && plan.style == app.myspoti.automix.MixPlan.Style.CUT && plan.restoreSec == 0.0) return
        val d = run.deck
        if (!d.isPlaying) return
        val aPos = a.currentPosition; val bPos = d.currentPosition
        val target = plan.entryB * 1000 + (aPos - plan.exitA * 1000) * plan.speedB
        // Started well before its time (a pause and play moved the outgoing song back): wait for it again.
        // (Started early by the start delay on purpose: up to that much before its start is expected.)
        if (preroll && target < run.startMs - startLead * plan.speedB - 300) { d.pause(); d.seekTo(run.startMs); run.state = MixState.READY; run.errors.clear(); return }
        val err = bPos - target
        // Five readings: a player's position moves in steps of 10–20 ms, three let that noise through.
        run.errors.addLast(err); while (run.errors.size > 5) run.errors.removeFirst()
        val e = run.errors.sorted()[run.errors.size / 2]
        val base = plan.speedB * rate()
        // A second after the start, the deck's distance says how late it sounded: the next starts that much earlier.
        val sinceStart = android.os.SystemClock.uptimeMillis() - run.startedAt
        if (!run.firstLocked && run.startedAt > 0 && sinceStart in 900..1600 && run.errors.size == 3) {
            run.firstLocked = true
            // The correction already made by the speed since the start counts too.
            startLead = (startLead - 0.6 * (e - run.corrected) / plan.speedB).coerceIn(0.0, 500.0)
            Graph.app.getSharedPreferences("myspoti_prefs", 0).edit().putFloat("automix_start_lead", startLead.toFloat()).apply()
        }
        if (preroll && kotlin.math.abs(e) > 400 && run.errors.size == 3) {
            d.seekTo((target + 120).toLong().coerceAtLeast(0L)); run.errors.clear(); return
        }
        run.locked = kotlin.math.abs(e) < 15
        if (!preroll) run.worstMs = maxOf(run.worstMs, kotlin.math.abs(e))
        // Muted: fast and strong. Heard, even low in the mix, gentle: up to 5 % within 300 ms there
        // made B's tempo sway between 1.04 and 1.11 every second over a 9 % stretch (reported as a mess),
        // for gaps of 5–20 ms that are mostly the positions' own noise.
        val dead = if (preroll) 2.0 else 12.0
        val horizon = if (preroll) 300.0 else if (quiet) 800.0 else 2000.0
        val limit = if (preroll) 0.08 else if (quiet) 0.015 else 0.008
        val nudge = if (kotlin.math.abs(e) <= dead) 0.0 else (-e / horizon).coerceIn(-limit, limit)
        val speed = (base * (1 + nudge)).toFloat()
        // What the nudges moved the deck by so far (ms of B), for the start delay learnt above.
        if (run.lastTickAt > 0 && run.lastSpeed > 0) run.corrected += (run.lastSpeed / base - 1) * (android.os.SystemClock.uptimeMillis() - run.lastTickAt) * plan.speedB
        run.lastTickAt = android.os.SystemClock.uptimeMillis()
        if (kotlin.math.abs(speed - run.lastSpeed) > 0.0005f) {
            d.playbackParameters = mixParameters(run.plan, speed)
            run.lastSpeed = speed
        }
        // Once a second in the journal: how far the deck is from its place.
        val now = android.os.SystemClock.uptimeMillis()
        if (now - run.loggedAt >= 1000) {
            run.loggedAt = now
            com.music.spotui.automix.AutoMix.journal(String.format("%s: deck %+.0f ms, speed %.4f", if (preroll) "run-up" else "mix", e, speed))
        }
    }

    /**
     * The mix starts: the deck becomes the main player (the queue around its song, the listener, the
     * audio focus), the old main player plays the mix out as the outgoing one.
     */
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    private fun takeOver(run: MixRun, a: ExoPlayer) {
        val d = run.deck
        if (!d.isPlaying || d.playbackState != Player.STATE_READY) return
        if (run.toIndex !in 0 until a.mediaItemCount) return cancelMix("the queue moved")
        if (a.getMediaItemAt(run.toIndex).mediaId != run.toId) return cancelMix("the queue moved")
        val err = run.errors.lastOrNull() ?: 0.0
        run.warmupListener?.let(d::removeListener)
        run.warmupListener = null
        val items = (0 until a.mediaItemCount).map(a::getMediaItemAt)
        if (run.toIndex > 0) d.addMediaItems(0, items.subList(0, run.toIndex))
        if (run.toIndex + 1 < items.size) d.addMediaItems(items.subList(run.toIndex + 1, items.size))
        d.repeatMode = a.repeatMode
        d.shuffleModeEnabled = false
        mainListener?.let(a::removeListener)
        // The old player keeps its own song alone: at its end it stops there (with the queue it went
        // on to the next song, the one the deck plays, from 0:00, heard at full volume).
        val own = a.currentMediaItemIndex
        if (own + 1 < a.mediaItemCount) a.removeMediaItems(own + 1, a.mediaItemCount)
        if (own > 0) a.removeMediaItems(0, own)
        a.repeatMode = Player.REPEAT_MODE_OFF
        // The focus moves with the main role: given up by the old player first, so it does not pause.
        a.setAudioAttributes(audioAttributes, false); a.setHandleAudioBecomingNoisy(false)
        d.setAudioAttributes(audioAttributes, !mirrorActive); d.setHandleAudioBecomingNoisy(true)
        mainListener = listenerFor(d).also(d::addListener)
        exo = d
        flacQueue.reset() // A deck only takes over once the new song is already playing.
        cancelStreamWork()
        errors.newItem()
        errors.markStarted()
        losslessRecovery.reset()
        watchSteadyPlayback(d)
        outgoing = a
        run.eqA = deckEq
        // A later plain plan still needs the main player's EQ.
        deckEq = run.eq ?: if (run.plan.segue != null && com.music.spotui.automix.AutoMix.djEq) com.music.spotui.automix.DeckEq.attach(d.audioSessionId) else null
        run.state = MixState.MIXING
        SongPlayer.onLocalFade(true)
        if (run.smoothPair != null) {
            AutoMix.journal("smooth: volume only, ${(run.plan.length * 1000).toLong()} ms, start=0 ms, speed=1, pitch=1")
        } else AutoMix.journal(String.format("mix started (%s), deck %+.0f ms from its place%s", run.plan.style, err, if (run.locked) ", locked" else ""))
        // What a transition of the main player does (not the move to 0:00: the deck starts where the plan says).
        if (skipHidden(d, Player.MEDIA_ITEM_TRANSITION_REASON_AUTO)) return
        prefetchNext(d); continueIfLast(d)
        publish()
    }

    /** During and after the mix: gains, EQ, the lock, then the deck's speed and gain back to its own. */
    private fun mixing(run: MixRun): Boolean {
        val d = run.deck
        if (exo !== d) { endMix(); return false }
        var plan = run.plan
        val a = run.a
        if (run.state == MixState.MIXING && a != null) {
            if (d.playWhenReady && MixPreparation.preserveOutgoing(d.isPlaying, a.isPlaying)) {
                if (!run.bufferedHold) com.music.spotui.automix.AutoMix.journal("incoming deck buffering: keeping the outgoing song")
                run.bufferedHold = true
                a.volume = (a.volume + 0.04f).coerceAtMost(1f); d.volume = 0f
                run.eqA?.neutral()
                segueStages[a]?.release()
                return true
            }
            if (run.bufferedHold && d.isPlaying) {
                run.bufferedHold = false
                val left = (a.duration.takeIf { it > 0 } ?: a.currentPosition) - a.currentPosition
                if (left > 500 && a.isPlaying) {
                    // Re-enter gently from the audio actually heard; do not chase an obsolete grid after a stall.
                    segueStages[a]?.disarm(); segueStages[d]?.disarm()
                    plan = app.myspoti.automix.MixPlan(app.myspoti.automix.MixPlan.Style.FADE, a.currentPosition / 1000.0,
                        d.currentPosition / 1000.0, minOf(4.0, left / 1000.0), 1.0, 0, 0.5, 0.1, run.plan.matchB, 0.0, "fade: incoming buffer recovered")
                    run.plan = plan; run.lastSpeed = 0f
                    run.recoveryGainA = a.volume; run.recoveryStartedAt = android.os.SystemClock.uptimeMillis()
                    d.playbackParameters = androidx.media3.common.PlaybackParameters(rate())
                    com.music.spotui.automix.AutoMix.journal("incoming deck recovered: gentle fade")
                }
            }
            val x = run.progress()
            val tail = plan.segue?.let { app.myspoti.automix.segue.SegueDeck.tailUs(it) / (plan.length * 1e6) } ?: 0.0
            if (x >= 1.0 + tail || a.playbackState == Player.STATE_ENDED || a.playbackState == Player.STATE_IDLE) {
                // A is gone.
                com.music.spotui.automix.AutoMix.journal(String.format("mix done, largest gap %.0f ms", run.worstMs))
                handler.removeCallbacks(tick)
                outgoing?.let { it.stop(); it.release() }
                outgoing = null
                SongPlayer.onLocalFade(false)
                run.eqA?.release(); run.eqA = null; run.a = null
                // Its lanes end neutral: the song plays on as it came.
                segueStages[d]?.disarm()
                run.state = MixState.RESTORING
            } else if (plan.segue != null) {
                // The lanes play in the audio chain; the players stay at full volume and hold the beat.
                a.volume = 1f; d.volume = 1f
                if (a.isPlaying) lock(run, a, preroll = false, quiet = run.segueGainB(x) < 0.35 || plan.style == app.myspoti.automix.MixPlan.Style.CUT)
                return d.playWhenReady
            } else {
                val lv = plan.levels(x)
                val recovery = if (run.recoveryStartedAt == 0L) 1f else ((android.os.SystemClock.uptimeMillis() - run.recoveryStartedAt) / 400f).coerceIn(0f, 1f)
                a.volume = lv.gainA.toFloat() * (run.recoveryGainA + (1f - run.recoveryGainA) * recovery)
                d.volume = lv.gainB.toFloat()
                if (com.music.spotui.automix.AutoMix.djEq) { run.eqA?.set(lv.lowA, lv.highA); run.eq?.set(lv.lowB, lv.highB) }
                // B low in the mix, or a cut (B whole at once, A out within two beats): corrected fast.
                if (a.isPlaying) lock(run, a, preroll = false, quiet = lv.gainB < 0.35 || plan.style == app.myspoti.automix.MixPlan.Style.CUT)
                // Paused: the ticks start again with the play (onIsPlayingChanged).
                return d.playWhenReady
            }
        }
        // Restoring: the song's own speed and full gain.
        val tB = d.currentPosition / 1000.0
        run.eq?.set(0.0, 0.0)
        d.volume = plan.gainAfter(tB).toFloat()
        val speed = (plan.speedAfter(tB) * rate()).toFloat()
        if (kotlin.math.abs(speed - run.lastSpeed) > 0.0005f) { d.playbackParameters = mixParameters(run.plan, speed); run.lastSpeed = speed }
        if (plan.speedAfter(tB) == 1.0 && plan.gainAfter(tB) >= 0.999) {
            mix = null
            d.volume = 1f
            tune(d)
            com.music.spotui.automix.AutoMix.journal("back to the song's own speed")
            return d.isPlaying
        }
        return true
    }

    /** A pause before the mix: the run-up starts again when the song plays on. */
    private fun mixPaused() {
        val run = mix ?: return
        if (run.state == MixState.PREROLL) {
            run.deck.pause(); run.deck.seekTo(run.startMs); run.state = MixState.READY
        }
        if (run.state < MixState.MIXING && run.go) {
            run.go = false; run.deck.volume = 0f
            run.a?.let { segueStages[it]?.release() }
        }
    }

    /** The user moved in the song before the mix: the deck goes (prepared again if the end is still ahead). */
    private fun mixMoved() {
        planned = null; preparationFailures = 0; retryDeckAt = 0; noMixFor = null; segueWork = null
        val run = mix ?: return
        if (run.state < MixState.MIXING) cancelMix("seek", again = true)
    }

    private fun cancelMix(why: String, again: Boolean = false) {
        val run = mix ?: return
        if (run.state >= MixState.MIXING) return
        mix = null
        planned = null
        if (run.smoothPair != null) {
            cueState.value = null
            // B may have refused play after the initial gain change. Restore A, but never
            // override a user volume ramp that cancelled a still-paused preparation.
            if (run.deck.volume > 0f && run.a === exo) run.a?.volume = 1f
        }
        if (!again) {
            if (run.smoothPair != null && exo === run.a && current() === run.smoothPair?.from) {
                // A speculative failure must not cause repeated extension requests or queue skips.
                noFadeFor = run.a?.currentMediaItemIndex ?: -1
            }
            preparationFailures++; retryDeckAt = android.os.SystemClock.uptimeMillis() + 500
        }
        // Retry a future cue; after two failures a plain fade is prepared instead. Three attempts at most.
        if (run.go) run.a?.let { segueStages[it]?.release() }
        run.eq?.release()
        run.deck.release()
        com.music.spotui.automix.AutoMix.journal("deck dropped: $why")
    }

    /** A user action (skip, seek, stop) during or after the mix: the deck plays on as the song, at its own speed. */
    private fun endMix() {
        val run = mix ?: return
        // Before the mix the pair stays open: a seek comes through here first (seekTo → endFade), and
        // marking it dropped (as a failed deck is) left the song to end on a plain fade, no mix and no
        // animation (log 04/11 18:31: two seeks in "Nuit et jour", "deck dropped: stopped", then
        // "crossfade: 2.991s out"). Prepared again from the new place if the end is still ahead.
        if (run.state < MixState.MIXING) return cancelMix("stopped", again = true)
        mix = null
        run.eqA?.release()
        run.eq?.neutral()
        segueStages[run.deck]?.release()
        if (run.plan.segue != null) run.deck.volume = 1f
        if (exo === run.deck) tune(run.deck)
        AutoMix.journal(when {
            run.smoothComplete -> "smooth: complete"
            run.smoothPair != null -> "smooth: stopped, normal volume restored"
            else -> "mix ended early"
        })
    }

    /** Switching looks also changes which transition controls apply; discard the previous cue. */
    fun transitionPolicyChanged() {
        if (exo == null) return
        cancelLevel()
        if (mix != null || outgoing != null || fadeCopy != null) endFade()
        deckEq?.release(); deckEq = null
        AutoMix.cancelRequests()
        autoMixSettingsChanged()
        autoMixChanged(TransitionPref.active)
    }

    /** AutoMix turned on or off in the settings. */
    fun autoMixChanged(on: Boolean) {
        val p = exo ?: return
        if (on && !TransitionPref.singleSwitch && deckEq == null && AutoMix.djEq) deckEq = com.music.spotui.automix.DeckEq.attach(p.audioSessionId)
        if (!on) {
            // An already audible mix is not handled by cancelMix (it only drops a prepared deck).
            // End that overlap and restore native pitch and gain before playing the current song on.
            val run = mix
            if (run != null && run.state >= MixState.MIXING) endFade() else cancelMix("AutoMix off")
            planned = null; asking = null
            updateCue()
        }
        if (p.isPlaying) { handler.removeCallbacks(tick); handler.post(tick) }
    }

    /** A planner setting changed (length, tempo range): the next mix is planned again unless it already started. */
    fun autoMixSettingsChanged() {
        if (mix?.state?.let { it < MixState.MIXING } == true) cancelMix("settings changed", again = true)
        if (mix == null) {
            planned = null; asking = null; preparationFailures = 0; retryDeckAt = 0; noMixFor = null
            updateCue()
            if (exo?.isPlaying == true) { handler.removeCallbacks(tick); handler.post(tick) }
        }
    }

    fun autoMixEqChanged() {
        if (TransitionPref.singleSwitch || !AutoMix.djEq) {
            deckEq?.neutral(); mix?.eqA?.neutral(); mix?.eq?.neutral()
        } else {
            exo?.let { if (deckEq == null) deckEq = com.music.spotui.automix.DeckEq.attach(it.audioSessionId) }
            mix?.let { run ->
                if (run.deck === exo) run.eq = deckEq
                else if (run.eq == null) run.eq = com.music.spotui.automix.DeckEq.attach(run.deck.audioSessionId)
                if (run.a !== exo && run.eqA == null) run.a?.let { run.eqA = com.music.spotui.automix.DeckEq.attach(it.audioSessionId) }
            }
        }
    }

    /** For the command line: where the mix stands. */
    fun autoMixState(): String {
        val run = mix
        val p = exo
        return "AutoMix ${if (TransitionPref.active) "on" else "off"}, " +
            (if (run == null) "no deck" else "deck ${run.state} ${run.plan.style}, progress ${"%.2f".format(run.progress())}") +
            (planned?.let { ", plan ${it.plan}" } ?: "") + (p?.let { ", at ${it.currentPosition} ms of ${it.duration}" } ?: "")
    }

    // ── AutoMix on the screens ──
    // The players mark where the mix sits on the seek bar from the moment it is planned, and pulse
    // with the music around it: on each beat the analysis found, as strong as the bar is loud and
    // heavy in bass (a downbeat more), weighed by what each song's gain lets through of it.

    /**
     * A planned or running mix as the screens show it. Times in ms: the mix on the song going out
     * ([exitMs] to [endMs]) and on the one coming in ([entryMs] to [resumeMs]).
     */
    @androidx.compose.runtime.Immutable
    data class MixCue(
        val exitMs: Long,
        val endMs: Long,
        val entryMs: Long,
        val resumeMs: Long,
        val style: app.myspoti.automix.MixPlan.Style,
        /** The mix is heard (the deck took over); before it, only planned or being prepared. */
        val mixing: Boolean,
        /** A mix for Next rather than at the song's end. */
        val skip: Boolean,
    )

    private val cueState = mutableStateOf<MixCue?>(null)
    /** The mix ahead of the song playing, or running; null with none (AutoMix off, Spotify songs, no next song). */
    val mixCue: androidx.compose.runtime.State<MixCue?> get() = cueState
    /** Both songs' analyses for the pulse, kept with the cue (looked up when the pair changes only). */
    private var cueSongs: Pair<app.myspoti.automix.TrackAnalysis?, app.myspoti.automix.TrackAnalysis?> = null to null
    private var cuePair = ""

    private fun updateCue() {
        val p = exo
        val run = mix?.takeIf { it.state <= MixState.MIXING }
        val plan: app.myspoti.automix.MixPlan?
        val from: Int; val to: Int
        if (p == null || !active.value || !TransitionPref.active && run == null) { cueState.value = null; return }
        if (run != null) {
            plan = run.plan; to = run.toIndex
            from = if (run.state == MixState.MIXING) (to - 1).coerceAtLeast(0) else p.currentMediaItemIndex
        } else {
            val pl = planned?.takeIf { it.fromIndex == p.currentMediaItemIndex && p.nextMediaItemIndex != C.INDEX_UNSET && it.toId == p.getMediaItemAt(p.nextMediaItemIndex).mediaId }
            plan = pl?.plan; from = p.currentMediaItemIndex; to = p.nextMediaItemIndex
        }
        if (plan == null) { cueState.value = null; return }
        val a = tracks.getOrNull(from); val b = tracks.getOrNull(to)
        val pair = "${a?.uri}|${b?.uri}"
        if (pair != cuePair) {
            cuePair = pair
            cueSongs = a?.let { com.music.spotui.automix.AutoMix.analysis(it.uri) } to b?.let { com.music.spotui.automix.AutoMix.analysis(it.uri) }
        }
        val cue = MixCue(
            (plan.exitA * 1000).toLong(), (plan.endA * 1000).toLong(), (plan.entryB * 1000).toLong(), (plan.resumeB * 1000).toLong(),
            plan.style, run?.state == MixState.MIXING, run?.skip == true,
        )
        if (cueState.value != cue) cueState.value = cue
    }

    /**
     * The mix's pulse now, 0 (still) to 1 (a loud downbeat): read every frame by the players while
     * a [mixCue] shows. It grows in over the 8 s before the mix and follows both songs during it.
     */
    fun mixPulse(): Float {
        val cue = cueState.value ?: return 0f
        val p = exo ?: return 0f
        val (ra, rb) = cueSongs
        if (!cue.mixing) {
            val t = p.currentPosition
            val ahead = ((t - (cue.exitMs - PULSE_LEAD_MS)) / PULSE_LEAD_MS.toFloat()).coerceIn(0f, 1f)
            if (ahead <= 0f) return 0f
            return ahead * ahead * beatPulse(ra, t / 1000.0)
        }
        val run = mix ?: return 0f
        val lv = run.plan.levels(run.progress())
        val pa = run.a?.let { beatPulse(ra, it.currentPosition / 1000.0) } ?: 0f
        val pb = beatPulse(rb, p.currentPosition / 1000.0)
        return (lv.gainA.toFloat() * pa + lv.gainB.toFloat() * pb).coerceIn(0f, 1f)
    }

    private const val PULSE_LEAD_MS = 8_000L
    private val pulseNorms = java.util.WeakHashMap<app.myspoti.automix.TrackAnalysis, FloatArray>()

    /** One song's beat at its time [t] (s): a 25-ms attack, then a decay over a third of the beat. */
    private fun beatPulse(an: app.myspoti.automix.TrackAnalysis?, t: Double): Float {
        // Not analysed (a fade on the lengths): a slow breath, at the pace of a slow song.
        if (an == null || an.beats.isEmpty()) return 0.35f + 0.25f * kotlin.math.sin(t * Math.PI * 2 / 1.6).toFloat()
        val beats = an.beats
        var lo = 0; var hi = beats.size - 1; var i = -1
        while (lo <= hi) { val m = (lo + hi) ushr 1; if (beats[m] <= t) { i = m; lo = m + 1 } else hi = m - 1 }
        if (i < 0) return 0f
        val period = if (i + 1 < beats.size) beats[i + 1] - beats[i] else 60.0 / an.bpm.coerceAtLeast(40.0)
        val dt = t - beats[i]
        if (dt > period * 1.5) return 0f
        val env = if (dt < 0.025) dt / 0.025 else kotlin.math.exp(-(dt - 0.025) / (period / 3))
        val bar = an.barAt(beats[i])
        if (bar < 0) return (0.5 * env).toFloat()
        // The bar's level and bass between the song's quiet and loud bars (10th and 95th percentiles).
        val n = pulseNorms.getOrPut(an) {
            fun range(v: FloatArray): Pair<Float, Float> = v.sorted().let { s -> if (s.isEmpty()) 0f to 1f else s[s.size / 10] to s[(s.size * 95 / 100).coerceAtMost(s.size - 1)] }
            val (l0, l1) = range(an.barDb); val (b0, b1) = range(an.barLowDb)
            floatArrayOf(l0, l1, b0, b1)
        }
        fun norm(v: Float, a: Float, b: Float) = if (b - a < 0.5f) 0.6f else ((v - a) / (b - a)).coerceIn(0f, 1f)
        val loud = 0.5f * norm(an.barDb[bar], n[0], n[1]) + 0.5f * norm(an.barLowDb[bar], n[2], n[3])
        val down = kotlin.math.abs(an.barStarts[bar] - beats[i]) < period / 4
        return ((0.3f + 0.7f * loud) * (if (down) 1f else 0.7f) * env).toFloat()
    }

    // ── Crossfade (real overlap: every song of this player is a local-player one) ──
    // Near the end of a song, a second player takes over its last seconds (fading out) while the
    // main player moves on to the next item at once (fading in). The main player thus sees an
    // ordinary track change: session, notification, queue and play counting are untouched. A user
    // skip gets the same fade on a short fixed window; a pair whose audio cannot be overlapped gets
    // a level ramp instead (see endKind).
    private var outgoing: ExoPlayer? = null
    private var fadeMs = 0L
    private var startingFade = false
    private var preparingFade = false
    /** The copy a fade is preparing still (a skip's, before it starts), dropped if another comes. */
    private var fadeCopy: ExoPlayer? = null
    /** The fade running is a skip's: short and fixed, and a second Next there is the song after it. */
    private var fadeIsSkip = false
    /** The item index whose end must not fade (the user sought into its tail, or the fade failed). */
    private var noFadeFor = -1
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())

    // A level ramp: for a pair that cannot overlap (its audio differs, see endKind) only one player
    // is heard, so the level goes down over what is left of the song and up into the next one.
    private var levelOut = 0L
    private var levelOutAt = 0L
    private var levelIn = 0L
    private var levelInAt = 0L
    /** The level the songs are heard at, which a ramp goes from and back to. */
    private var levelTo = 1f

    private const val RAMP_STEP_MS = 20L
    /** A ramp armed at the end of a song waits this long for the item change, then gives up its silence. */
    private const val LEVEL_FAILSAFE_MS = 500L

    private val tick: Runnable = object : Runnable {
        override fun run() {
            handler.removeCallbacks(this)
            val p = exo ?: return
            if (stepLevel(p)) { handler.postDelayed(this, RAMP_STEP_MS); return }
            if (outgoing != null && mix == null) {
                val t = CrossfadeRamp.progress(p.currentPosition, fadeMs)
                p.volume = CrossfadeRamp.incomingGain(t)
                outgoing?.volume = CrossfadeRamp.outgoingGain(t)
                if (t >= 1f) endFade() else handler.postDelayed(this, 40)
                return
            }
            if (mix != null || (TransitionPref.active && !CastPlayback.active)) {
                if (mixTick(p)) handler.postDelayed(this, mixTickDelay(p))
                return
            }
            if (!p.isPlaying || TransitionPref.singleSwitch) return
            // What this song's audio is, for the next pair's format check (see formatsDiffer): read
            // while it plays, since the decoder still reports the song before it at the item change.
            rememberFormat(p)
            if (!preparingFade && p.currentMediaItemIndex != noFadeFor && canFade(p)) {
                val length = p.duration.takeIf { it > 0 } ?: 0L
                val left = (length - p.currentPosition).coerceAtLeast(0)
                when (endKind(p)) {
                    // Both songs overlap: the setting's length, never more than half the song.
                    TransitionPolicy.Kind.OVERLAP -> if (CrossfadeRamp.shouldStart(CrossfadePref.seconds, length, p.currentPosition)) {
                        val fade = minOf(CrossfadeRamp.fadeMs(CrossfadePref.seconds, length), left)
                        beginFade(p, fade, { main ->
                            if (StrictLosslessPref.skipUnavailable)
                                tracks.getOrNull(main.nextMediaItemIndex)?.let(flacQueue::expectNext)
                            main.seekToNextMediaItem()
                        })
                    }
                    // One stream at a time: down over what is left of this song, up into the next.
                    TransitionPolicy.Kind.LEVEL -> if (left in 1..TransitionPolicy.MIXED_FORMAT_FADE_MS) armLevel(p, left)
                    else -> Unit
                }
            }
            handler.postDelayed(this, 200)
        }
    }

    private fun canFade(p: ExoPlayer): Boolean =
        CrossfadePref.seconds > 0 && !LocalRepeat.loopsSong(repeat, p.mediaItemCount) && p.nextMediaItemIndex != C.INDEX_UNSET &&
            p.currentMediaItem != null && p.playWhenReady && !CastPlayback.active

    /**
     * What the end of this song does, from the settings and the pair (see TransitionPolicy): the
     * crossfade's overlap, a level ramp when the two songs' audio cannot be overlapped, or nothing
     * when gapless leaves the pair to run on as it was.
     */
    private fun endKind(p: ExoPlayer): TransitionPolicy.Kind {
        val a = current() ?: return TransitionPolicy.Kind.NONE
        val b = tracks.getOrNull(p.nextMediaItemIndex) ?: return TransitionPolicy.Kind.NONE
        return TransitionPolicy.endOfSong(CrossfadePref.seconds, GaplessPref.on, runsOn(a, b), !formatsDiffer(a, b))
    }

    /** AutoMix's own album guard's limit: no more silence than this on both sides of a junction (s). */
    private const val GAPLESS_SILENCE_S = 0.3

    /**
     * The pair runs on as the album means it to: the next song follows this one on the same album
     * (AutoMix's own rule, so the two agree on it) or neither leaves silence at the junction, as
     * AutoMix's analysis of both measures it (only analysed songs can tell).
     */
    private fun runsOn(a: LocalTrack, b: LocalTrack): Boolean {
        if (followsOnAlbum(a, b)) return true
        val an = com.music.spotui.automix.AutoMix.analysis(a.uri) ?: return false
        val bn = com.music.spotui.automix.AutoMix.analysis(b.uri) ?: return false
        return an.duration - an.contentEnd <= GAPLESS_SILENCE_S && bn.contentStart <= GAPLESS_SILENCE_S
    }

    /** The audio format each song was last heard in, by song id: the next song's is known once it played. */
    private val formats = HashMap<Long, androidx.media3.common.Format>()

    private fun rememberFormat(p: ExoPlayer) {
        val id = current()?.id ?: return
        val f = p.audioFormat ?: return
        if (formats.size > 400) formats.clear()
        formats[id] = f
    }

    /**
     * The two songs' audio is known to differ in sample rate, channels or where it comes from (an
     * extension's stream, a file of the phone). The next song's format is only known once it has
     * played in this session, so this answers "differ" only when it is sure: a guess would cost the
     * crossfade on every pair.
     */
    private fun formatsDiffer(a: LocalTrack, b: LocalTrack): Boolean {
        if (isStream(a) != isStream(b)) return true
        val fa = formats[a.id] ?: return false
        val fb = formats[b.id] ?: return false
        val rateDiffers = fa.sampleRate > 0 && fb.sampleRate > 0 && fa.sampleRate != fb.sampleRate
        val channelsDiffer = fa.channelCount > 0 && fb.channelCount > 0 && fa.channelCount != fb.channelCount
        return rateDiffers || channelsDiffer
    }

    private fun isStream(t: LocalTrack) = t.uri.scheme == com.music.spotui.extensions.ExtensionAudio.SCHEME

    /** How long a crossfade's copy of the song may take to be ready, on Wi-Fi and on a metered network. */
    private const val FADE_READY_MS = 1_500L
    private const val FADE_READY_METERED_MS = 4_000L
    /** How long a skip waits for its copy before it skips plainly: a skip that felt late is no skip. */
    private const val SKIP_READY_MS = 450L
    /** How far ahead of the main player a skip's copy is asked for (it is heard from there). */
    private const val SKIP_LEAD_MS = 120L
    /** Shorter than this is no fade: two clicks rather than a fade. */
    private const val MIN_FADE_MS = 500L

    /**
     * The song playing goes on on a second player ([out]) while the main one moves on at once
     * ([move]). The main player's volume is set to 0 *before* the move, so the item change is never
     * heard, and the two volumes then cross over [fade] ms. A skip comes through here too ([skip]),
     * with its own short window: the same machinery, so nothing clicks, and the skip still happens
     * if the copy cannot be readied (see the timeout below).
     */
    private fun beginFade(p: ExoPlayer, fade: Long, move: (ExoPlayer) -> Unit, skip: Boolean = false) {
        if (fade < MIN_FADE_MS) return
        val item = p.currentMediaItem ?: return
        // A fade sets the volume itself: a level ramp of another transition goes first.
        cancelLevel()
        val index = p.currentMediaItemIndex
        preparingFade = true
        val out = build(false)
        out.volume = 1f
        // The copy starts a little ahead of the main player: it is heard once it is ready. It plays
        // the same song as the main player, so it takes the same level.
        out.setMediaItem(item, p.currentPosition + if (skip) SKIP_LEAD_MS else 300)
        loudnessStages[out]?.follow(loudnessStages[p]?.measuredLufs())
        fadeCopy = out
        out.addListener(object : Player.Listener {
            private var aligned = false
            override fun onPlaybackStateChanged(state: Int) {
                if (state != Player.STATE_READY || exo == null) return
                // Dropped meanwhile (another skip, a seek): nothing to start.
                if (fadeCopy !== out) { out.removeListener(this); return }
                val main = exo ?: return
                // Ready later than its lead (an extension's stream opened at an offset can take a
                // second): started there, the copy would play again what was just heard. Moved
                // once to where the main player is, inside what it has loaded, then started.
                if (!aligned && main.currentMediaItemIndex == index && main.currentPosition + 50 > out.currentPosition) {
                    aligned = true
                    out.seekTo(main.currentPosition + if (skip) 40 else 100)
                    return
                }
                out.removeListener(this)
                preparingFade = false
                fadeCopy = null
                if (!active.value || main.currentMediaItemIndex != index || !main.playWhenReady) return out.release()
                if (!skip && !canFade(main)) return out.release()
                // What is left of the song now, not when the copy was asked for: a longer fade would
                // run past the copy's end, the next song not yet at full volume. A skip's window is
                // fixed, and checked against what is left before its copy is asked for.
                val length = if (skip) fade else minOf(fade, (main.duration - main.currentPosition).coerceAtLeast(0))
                if (length < MIN_FADE_MS) { noFadeFor = index; return out.release() }
                outgoing = out; fadeMs = length; fadeIsSkip = skip
                out.play()
                startingFade = true
                main.volume = 0f
                move(main)
                startingFade = false
                // After the switch, synchronously: the screens' state still shows the song fading out.
                SongPlayer.onLocalFade(true)
                log(if (skip) "skip fade $length ms" else "crossfade $length ms")
                tick.run()
            }
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                // Stale error from a cancelled copy must not disturb a newer fade or double-skip.
                if (fadeCopy !== out) { out.removeListener(this); return }
                out.removeListener(this)
                fadeTimeout?.let(handler::removeCallbacks); fadeTimeout = null
                // Could not start the copy: the song ends as usual, or a skip skips plainly.
                preparingFade = false; fadeCopy = null; noFadeFor = index; out.release()
                val main = exo
                if (skip && main != null && active.value && main.currentMediaItemIndex == index) move(main)
            }
        })
        out.prepare()
        // Not ready in time: no fade for this song. The copy is a second connection to the song's
        // stream, seeked: on mobile data it can take longer than 1.5 s, and the fade was then never
        // heard there ("crossfade only works on Wi-Fi", B12). Longer on a metered network (the fade
        // starts later and is shorter, see its length above), and said in the log. A skip waits less,
        // and then happens plainly: the user asked for it.
        val ready = when {
            skip -> SKIP_READY_MS
            com.music.spotui.data.DataSaver.metered -> FADE_READY_METERED_MS
            else -> FADE_READY_MS
        }
        fadeTimeout?.let(handler::removeCallbacks)
        val timeout = Runnable {
            if (preparingFade && outgoing == null && fadeCopy === out) {
                log("${if (skip) "skip" else "crossfade"}: the copy not ready in $ready ms, no fade")
                preparingFade = false; fadeCopy = null; noFadeFor = index; fadeTimeout = null; out.release()
                val main = exo
                if (skip && main != null && active.value && main.currentMediaItemIndex == index) move(main)
            }
        }
        fadeTimeout = timeout
        handler.postDelayed(timeout, ready)
    }

    private var fadeTimeout: Runnable? = null

    /**
     * A user skip with a crossfade set: the song going out is copied onto the second player and
     * fades over the short fixed [TransitionPolicy.SKIP_FADE_MS] while the main player moves on at
     * once ([move]) — the end-of-song fade's machinery on a shorter window, so the skip is felt at
     * once. False: nothing to fade there, and the caller skips plainly.
     */
    private fun startSkipFade(p: ExoPlayer, move: (ExoPlayer) -> Unit): Boolean {
        if (TransitionPref.singleSwitch || TransitionPolicy.skip(CrossfadePref.seconds) != TransitionPolicy.Kind.SKIP) return false
        if (CastPlayback.active || !p.playWhenReady || p.playbackState == Player.STATE_IDLE) return false
        // A station's stream is not seekable: a copy of it would play from its live edge, not its place.
        if (current()?.isRadio == true) return false
        val left = (p.duration - p.currentPosition).coerceAtLeast(0)
        // Less of the song left than the fade takes: there is nothing to fade out.
        if (left in 1 until TransitionPolicy.SKIP_FADE_MS) return false
        beginFade(p, TransitionPolicy.SKIP_FADE_MS, move, skip = true)
        return preparingFade
    }

    /** Ends a fade (done, or interrupted by a skip/seek/stop): the copy goes, the main player is at full volume. */
    private fun endFade() {
        handler.removeCallbacks(tick)
        fadeTimeout?.let(handler::removeCallbacks); fadeTimeout = null
        outgoing?.let { it.stop(); it.release() }
        if (outgoing != null) SongPlayer.onLocalFade(false)
        outgoing = null
        fadeIsSkip = false
        // A copy still being prepared (another skip came before it was ready) goes too.
        fadeCopy?.let { fadeCopy = null; preparingFade = false; it.release() }
        endMix()
        planned = null
        updateCue()
        exo?.let { p ->
            // A level ramp of its own keeps the level it is on (see armLevel).
            if (levelOut == 0L && levelIn == 0L) p.volume = 1f
            if (p.isPlaying) handler.postDelayed(tick, if (levelOut > 0 || levelIn > 0) RAMP_STEP_MS else 200)
        }
    }

    /**
     * Starts the ramp down of a pair that cannot overlap: over what is left of the song, so it
     * reaches silence as the next one starts (the item change then ramps it up, see [startLevel]).
     */
    private fun armLevel(p: ExoPlayer, leftMs: Long) {
        levelOut = leftMs.coerceAtLeast(1)
        levelOutAt = android.os.SystemClock.uptimeMillis()
        levelTo = p.volume
        handler.removeCallbacks(tick); handler.postDelayed(tick, RAMP_STEP_MS)
    }

    /** The song coming on after a level ramp: from silence up to the level the songs are heard at. */
    private fun startLevel(p: ExoPlayer) {
        levelOut = 0
        levelIn = TransitionPolicy.MIXED_FORMAT_FADE_MS
        levelInAt = android.os.SystemClock.uptimeMillis()
        p.volume = 0f
        handler.removeCallbacks(tick); handler.postDelayed(tick, RAMP_STEP_MS)
    }

    /** Ends a level ramp where it is: the level goes to what the songs are heard at. */
    private fun cancelLevel() {
        if (levelOut == 0L && levelIn == 0L) return
        levelOut = 0; levelIn = 0
        exo?.let { it.volume = levelTo }
    }

    /** Steps a level ramp; true while one runs. */
    private fun stepLevel(p: ExoPlayer): Boolean {
        val now = android.os.SystemClock.uptimeMillis()
        if (levelOut > 0) {
            val t = ((now - levelOutAt).toFloat() / levelOut).coerceIn(0f, 1f)
            p.volume = levelTo * (1f - t)
            // The item change did not come when it should have: the ramp gives up its silence.
            if (t >= 1f && now - levelOutAt > levelOut + LEVEL_FAILSAFE_MS) { levelOut = 0; p.volume = levelTo; return false }
            return true
        }
        if (levelIn > 0) {
            val t = ((now - levelInAt).toFloat() / levelIn).coerceIn(0f, 1f)
            p.volume = levelTo * t
            if (t >= 1f) { levelIn = 0; p.volume = levelTo; return false }
            return true
        }
        return false
    }

    /**
     * How far the fade is, 0 (the song going out alone) to 1 (the next one alone); 1 with no fade.
     * Follows the incoming song's own position, as the volumes do: a stall holds it.
     */
    fun fadeProgress(): Float {
        val p = exo ?: return 1f
        mix?.takeIf { it.state == MixState.MIXING }?.let { m -> return m.progress().toFloat().coerceIn(0f, 1f) }
        return if (outgoing == null) 1f else CrossfadeRamp.progress(p.currentPosition, fadeMs)
    }
    /** Where the song fading out is (0 with no fade). */
    fun fadeOutPosition(): Long = outgoing?.currentPosition ?: 0L

    internal fun enforceFlacOnly() {
        val p = exo ?: return
        if (mix?.smoothPair != null) endFade()
        rejectNonFlac(p, p.currentTracks)
    }

    /** A player stopped by an error (idle) is prepared again first: a play alone does nothing there. */
    fun resume() {
        invalidateStreamRetry()
        if (CastPlayback.active) return CastPlayback.play()
        val p = exo ?: return
        if (p.playbackState == Player.STATE_READY && hasNonFlacTrack(p, p.currentTracks)) {
            val t = current() ?: return
            val item = p.currentMediaItem?.localConfiguration?.uri ?: return
            if (item.scheme != com.music.spotui.extensions.ExtensionAudio.SCHEME) pauseUnavailableLossless(p)
            else if (canRecoverExtension(item)) recoverExtension(p, t, item, p.playerError, wrongFormat = true)
            else finishStreamError(p, t, item)
            return
        }
        if (p.playbackState == Player.STATE_IDLE && p.mediaItemCount > 0) { log("resume after an error: preparing again"); p.prepare() }
        p.play()
    }
    /** A sleep timer fade or DJ voice takes precedence over a speculative or audible smooth overlap. */
    fun setGain(gain: Float) {
        if (gain < 1f && mix?.smoothPair != null) endFade()
        if (outgoing == null && mix == null && levelOut == 0L && levelIn == 0L) exo?.volume = gain
    }

    fun setDjDuck(level: Float) = setGain(level)
    fun pause() {
        cancelPrefetch()
        invalidateStreamRetry()
        if (CastPlayback.active) CastPlayback.pause() else exo?.pause()
    }
    fun next() {
        val resumeMiss = flacQueue.resumeOnNext(current())
        cancelPrefetch()
        invalidateStreamRetry()
        // In the first half of a crossfade the main player is on the next song already, while the
        // screens (and the ear) are still on the one going out: a skip there went two songs on.
        // It lands on the song coming in, at full volume. A skip's own fade is short: a second Next
        // in it is the user asking for the song after that one.
        if (outgoing != null && !fadeIsSkip && fadeProgress() < 0.5f) {
            com.music.spotui.extensions.Extensions.skipAsked("forward")
            log("skip during the crossfade: the song coming in plays")
            return endFade()
        }
        // Explicit Next can leave an error pause, unlike a user's Pause. Also send Next to
        // the real queue when skipping is enabled (not a speculative AutoMix deck).
        val main = exo
        if (main != null && (resumeMiss || (StrictLosslessPref.skipUnavailable && main.playWhenReady))) {
            val target = current()?.let { nextMusic(main, it) }
            if (target != null && (resumeMiss || target.uri.scheme == com.music.spotui.extensions.ExtensionAudio.SCHEME)) {
                endFade()
                cancelOnce("next")
                com.music.spotui.extensions.Extensions.skipAsked("forward")
                flacQueue.expectNext(target)
                main.seekToNextMediaItem()
                if (main.playbackState == Player.STATE_IDLE) main.prepare()
                if (resumeMiss) main.play()
                return
            }
        }
        if (mixOnSkip()) {
            cancelOnce("next")
            com.music.spotui.extensions.Extensions.skipAsked("forward")
            return
        }
        // A skip whose short fade is still being readied: this press skips at once (the copy goes
        // with endFade), rather than wait for a fade the user has already asked past.
        val pendingSkip = fadeIsSkip && fadeCopy != null
        endFade()
        cancelOnce("next")
        exo?.let { p ->
            // A crossfade set: the skip fades the song going out over its short fixed window.
            when {
                p.hasNextMediaItem() -> {
                    com.music.spotui.extensions.Extensions.skipAsked("forward")
                    if (pendingSkip || !startSkipFade(p) { it.seekToNextMediaItem() }) {
                        p.seekToNextMediaItem()
                        if (p.playbackState == Player.STATE_IDLE && p.playWhenReady) p.prepare()
                    }
                }
                // A queue of one song repeated (see LocalRepeat): Next plays it again, as the queue's wrap would.
                repeat == LocalRepeat.ALL -> {
                    com.music.spotui.extensions.Extensions.skipAsked("forward")
                    if (!startSkipFade(p) { it.seekTo(0, 0L) }) {
                        p.seekTo(0, 0L)
                        if (p.playbackState == Player.STATE_IDLE && p.playWhenReady) p.prepare()
                    }
                }
                else -> if (atEnd(p)) com.music.spotui.extensions.Extensions.skipAsked("forward")
            }
        }
    }
    fun previous() {
        cancelPrefetch()
        invalidateStreamRetry()
        // As in next(): a skip already being readied makes this press skip at once.
        val pendingSkip = fadeIsSkip && fadeCopy != null
        endFade()
        cancelOnce("previous")
        exo?.let { p ->
            // A restart of this song (past its first seconds) is not a jump to another one: no fade.
            if (position() > 3000 || !p.hasPreviousMediaItem()) seekTo(0)
            else {
                com.music.spotui.extensions.Extensions.skipAsked("backward")
                if (pendingSkip || !startSkipFade(p) { it.seekToPreviousMediaItem() }) {
                    p.seekToPreviousMediaItem()
                    if (p.playbackState == Player.STATE_IDLE && p.playWhenReady) p.prepare()
                }
            }
        }
    }
    /** Back to the song before the current one, wherever this one is (a previous asked on another device). */
    fun previousItem() {
        invalidateStreamRetry()
        endFade()
        cancelOnce("previous")
        exo?.let { if (it.hasPreviousMediaItem()) { com.music.spotui.extensions.Extensions.skipAsked("backward"); it.seekToPreviousMediaItem() } }
    }

    /** The Spotify ids of the songs before and after the current one ("" when none or no id). */
    fun neighbourIds(): Pair<String, String> {
        val i = exo?.currentMediaItemIndex ?: return "" to ""
        return spotifyId(tracks.getOrNull(i - 1)) to spotifyId(tracks.getOrNull(i + 1))
    }

    fun seekTo(ms: Long) {
        invalidateStreamRetry()
        endFade()
        cancelLevel()
        exo?.let { p ->
            // A seek into the tail of a song is the user's choice: that song then ends as usual.
            if (TransitionPref.singleSwitch) {
                noFadeFor = if (duration() - ms <= SmoothTransitions.MAX_MS) p.currentMediaItemIndex else -1
            } else if (CrossfadeRamp.shouldStart(CrossfadePref.seconds, duration(), ms)) noFadeFor = p.currentMediaItemIndex
            if (CastPlayback.active) { CastPlayback.seek(ms); p.seekTo(ms); return }
            val known = knownLength()
            // To the song's end: it ended, and plays again as its repeat says (never the next song then).
            if (LocalRepeat.seekEnds(ms, known) && playAgain(p, seekAt = ms)) return
            // Within the length the player knows: Spotify's (or an extension's) is not the audio's.
            val to = LocalRepeat.seekTarget(ms, known)
            if (to != ms) log("seek to $ms ms kept within the audio's $known ms")
            p.seekTo(to)
            if (p.playbackState == Player.STATE_IDLE && p.playWhenReady) p.prepare()
        }
    }
    /**
     * Shuffle reorders the songs after the current one (and off puts the list's order back),
     * so the queue shown is the order that really plays and can be edited like any list.
     */
    fun setShuffle(on: Boolean) {
        val p = exo ?: return
        if (on == (unshuffled != null) || tracks.isEmpty()) return
        val cur = p.currentMediaItemIndex.coerceIn(0, tracks.lastIndex)
        if (on) {
            unshuffled = tracks.filterNot(isQueued)
            arrange(LocalQueueOrder.shuffled(tracks.toList(), cur, isQueued) { it.shuffled() })
        } else {
            val before = unshuffled.orEmpty()
            unshuffled = null
            arrange(LocalQueueOrder.unshuffled(tracks.toList(), cur, before, isQueued))
        }
    }

    val shuffled get() = unshuffled != null

    /** The songs after the current one, in play order, with their index in the list. */
    fun upcoming(): List<Pair<Int, LocalTrack>> {
        val i = exo?.currentMediaItemIndex ?: return emptyList()
        return (i + 1 until tracks.size).map { it to tracks[it] }
    }

    /** How many of [upcoming] the user queued (they come first). */
    fun queuedCount(): Int = exo?.let { LocalQueueOrder.queuedAfter(tracks, it.currentMediaItemIndex, isQueued) } ?: 0

    /** The Spotify uris of the queued songs after the current one, in order (a device file has none: left out). */
    fun queuedUris(): List<String> {
        val i = exo?.currentMediaItemIndex ?: return emptyList()
        val from = (i + 1).coerceAtMost(tracks.size)
        return tracks.subList(from, (from + queuedCount()).coerceAtMost(tracks.size)).map(::spotifyId).filter { it.isNotBlank() }.map { "spotify:track:$it" }
    }

    /** The current song is one the user queued ("Playing from the queue"). */
    fun fromQueue(): Boolean = playingQueued?.let { it === current() } == true

    /** A tap on the song at [index] of the queue: it plays at once; the songs queued before it stay queued. */
    fun skipTo(index: Int) {
        val p = exo ?: return
        if (index !in tracks.indices) return
        cancelPrefetch()
        invalidateStreamRetry()
        endFade()
        cancelLevel()
        if (index != p.currentMediaItemIndex) cancelOnce("another song picked in the queue")
        val (order, at) = LocalQueueOrder.skip(tracks.toList(), p.currentMediaItemIndex, index, isQueued)
        if (order.indices.any { order[it] !== tracks[it] }) arrange(order)
        p.seekTo(at, 0L)
        if (p.playbackState == Player.STATE_IDLE) p.prepare()
        p.play()
    }

    /**
     * Moves the song at [from] before or [after] the one at [target], into [target]'s part of the
     * queue (queued, or the list's songs), as a drag in the queue does.
     */
    fun moveBeside(from: Int, target: Int, after: Boolean) {
        val p = exo ?: return
        val (order, toQueue) = LocalQueueOrder.moveBeside(tracks.toList(), p.currentMediaItemIndex, from, target, after, isQueued) ?: return
        val t = tracks[from]
        if (toQueue) queued += t else queued -= t
        arrange(order)
    }

    /** Moves the song at [from] into the queued songs: first ([target] null), else beside [target]. */
    fun moveIntoQueue(from: Int, target: Int?, after: Boolean) {
        val p = exo ?: return
        if (target != null) return moveBeside(from, target, after)
        val order = LocalQueueOrder.moveToFront(tracks.toList(), p.currentMediaItemIndex, from) ?: return
        queued += tracks[from]
        arrange(order)
    }

    /**
     * "Play next" / "Add to queue": [t] joins the queued songs, first ([next]) or after those
     * queued before it, ahead of the list's own next songs (as in Spotify's queue).
     */
    fun enqueue(t: LocalTrack, next: Boolean): Boolean {
        val p = exo?.takeIf { active.value } ?: return false
        forgetRadio()
        val at = LocalQueueOrder.insertIndex(tracks, p.currentMediaItemIndex, next, isQueued)
        p.addMediaItem(at, item(t))
        queued += t
        tracks.add(at, t)
        publish()
        return true
    }

    internal fun identityOfQueue(): Any = queueOwner

    internal fun undoEnqueue(t: LocalTrack): () -> Unit {
        val owner = queueOwner
        return {
            if (active.value && queueOwner === owner) {
                val index = upcoming().firstOrNull { it.second === t }?.first
                if (index != null) remove(index)
            }
        }
    }

    /**
     * [enqueue] for a whole list, in the list's order: one insertion and one report (a long list
     * added song by song re-published the queue for each). Copies, so a song twice in [list] is two
     * queue rows ([queued] holds items by identity).
     */
    fun enqueueAll(list: List<LocalTrack>, next: Boolean): Int {
        val p = exo?.takeIf { active.value } ?: return 0
        if (list.isEmpty()) return 0
        forgetRadio()
        val songs = list.map { it.copy() }
        val at = LocalQueueOrder.insertIndex(tracks, p.currentMediaItemIndex, next, isQueued)
        p.addMediaItems(at, songs.map(::item))
        queued += songs
        tracks.addAll(at, songs)
        publish()
        return songs.size
    }

    /** "Clear queue": the songs the user queued go; the list's own stay. */
    fun clearQueued() {
        val p = exo ?: return
        val ranges = LocalQueueOrder.clearRanges(tracks, p.currentMediaItemIndex, isQueued)
        if (ranges.isEmpty()) return
        forgetRadio()
        arranging = true
        try {
            unshuffled = unshuffled?.filterNot(isQueued)
            for (range in ranges) {
                p.removeMediaItems(range.first, range.last + 1)
                val block = tracks.subList(range.first, range.last + 1)
                block.forEach { queued.remove(it) }
                block.clear()
            }
        } finally { arranging = false }
        publish()
    }

    /** Preserve the removed occurrence, including its actual file/stream, instead of resolving by title or id. */
    internal fun removeForUndo(index: Int): (() -> Unit)? {
        val p = exo ?: return null
        if (index !in tracks.indices || index <= p.currentMediaItemIndex) return null
        val owner = queueOwner
        val removed = tracks[index]
        val manual = isQueued(removed)
        val preceding = tracks.getOrNull(index - 1)
        val following = tracks.getOrNull(index + 1)
        val original = unshuffled?.indexOfFirst { it === removed } ?: -1
        remove(index)
        return undo@{
            val live = exo ?: return@undo
            if (!active.value || queueOwner !== owner || tracks.any { it === removed }) return@undo
            val at = LocalQueueOrder.restoreIndex(tracks, live.currentMediaItemIndex, manual, preceding, following, isQueued)
            forgetRadio()
            arranging = true
            try {
                live.addMediaItem(at, item(removed))
                tracks.add(at, removed)
                if (manual) queued += removed
                if (original >= 0) unshuffled = unshuffled?.toMutableList()?.apply { add(original.coerceAtMost(size), removed) }
            } finally { arranging = false }
            publish()
        }
    }

    fun remove(index: Int) {
        val p = exo ?: return
        if (index !in tracks.indices || index == p.currentMediaItemIndex) return
        forgetRadio()
        arranging = true
        try {
            p.removeMediaItem(index)
            val t = tracks.removeAt(index)
            queued -= t
            unshuffled = unshuffled?.filterNot { it === t }
        } finally { arranging = false }
        publish()
    }

    /** Puts the player's items in [target]'s order with moves only, so the current song keeps playing. */
    private fun arrange(target: List<LocalTrack>) {
        val p = exo ?: return
        forgetRadio()
        // The player reports each single move: the queue shown would flicker through half-moved orders.
        arranging = true
        try {
            val cur = p.currentMediaItemIndex
            val playing = tracks.getOrNull(cur)
            val at = target.indexOfFirst { it === playing }
            val moved = target.indices.count { k -> tracks.getOrNull(k) !== target[k] }
            if (moved > FEW_MOVES && playing != null && at >= 0 && target.size == tracks.size && p.mediaItemCount == tracks.size) {
                // A whole list reordered (shuffle on or off): every move rebuilt the player's whole
                // timeline, thousands of them on the main thread for a long list, until the GC held
                // it past the ANR (2.3.0, retraced: setShuffle > arrange > moveMediaItem >
                // PlaylistTimeline). The songs around the one playing go and come back in their
                // new order instead: four changes, the song playing untouched.
                if (cur + 1 < p.mediaItemCount) p.removeMediaItems(cur + 1, p.mediaItemCount)
                if (cur > 0) p.removeMediaItems(0, cur)
                if (at > 0) p.addMediaItems(0, target.subList(0, at).map(::item))
                if (at + 1 < target.size) p.addMediaItems(at + 1, target.subList(at + 1, target.size).map(::item))
                tracks.clear(); tracks.addAll(target)
            } else {
                // A few songs moved (a reorder in the queue): moved one by one, the next song's
                // buffer kept.
                for (k in target.indices) {
                    val j = (k until tracks.size).firstOrNull { tracks[it] === target[k] } ?: continue
                    if (j != k) { p.moveMediaItem(j, k); tracks.add(k, tracks.removeAt(j)) }
                }
            }
        } finally { arranging = false }
        publish()
    }

    /** Up to this many songs out of place, a reorder moves them one by one (see [arrange]). */
    private const val FEW_MOVES = 16

    // ── After the last song ──
    /** The extensions play the queue: it goes on after its last song (files of the device never do). */
    private var continues = false
    /** Ownership is by occurrence and request, not by song id. */
    private val radioOwner = QueueContinuation<LocalTrack>()
    private var radio: kotlinx.coroutines.Job? = null
    /** Its song radio gave nothing: Spotify goes on after it. */
    private var radioEmpty = false
    /** The song ended (or Next) while its song radio was asked: the radio plays as soon as it comes. */
    private var moveOnWhenReady = false

    private fun forgetRadio() { radio?.cancel(); radio = null; radioOwner.cancel(); radioEmpty = false; moveOnWhenReady = false }

    /** The Spotify id of a song an extension streams or of a downloaded one, "" for a file of the device. */
    private fun spotifyId(t: LocalTrack?): String = t?.let(::spotifyIdOf).orEmpty()

    /**
     * The last song of a queue the extensions play started: its song radio (what Spotify's autoplay
     * goes on with) is asked now, in the background, and added after it, each song asked to the
     * extensions when it plays as any other, so the queue goes on as Spotify's would.
     */
    private fun continueIfLast(p: ExoPlayer) {
        if (p.mediaItemCount == 0 || p.currentMediaItemIndex != p.mediaItemCount - 1) return
        if (p !== exo || repeat != LocalRepeat.OFF || (!p.playWhenReady && !CastPlayback.active)) return
        val seed = current() ?: return
        val id = spotifyId(seed)
        if (radioOwner.owns(seed) || !com.music.spotui.extensions.AudioRoute.continues(continues, id,
                repeatAll = false, autoplay = com.music.spotui.data.preferences.AutoplayPref.on)) return
        forgetRadio()
        val ticket = radioOwner.start(seed)
        radio = prefetch.launch {
            val songs = runCatching { Graph.api.getRecommendations(listOf(id)) }.getOrDefault(emptyList())
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { radioCame(p, ticket, songs) }
        }
    }

    private fun radioCame(p: ExoPlayer, ticket: QueueContinuation.Ticket<LocalTrack>, songs: List<com.music.spotui.data.entity.SongsModel>) {
        if (!radioOwner.isCurrent(ticket)) return
        val allowed = active.value && p === exo && continues && repeat == LocalRepeat.OFF &&
            com.music.spotui.data.preferences.AutoplayPref.on && (p.playWhenReady || CastPlayback.active)
        if (!radioOwner.accepts(ticket, current(), tracks.lastOrNull(), allowed)) { forgetRadio(); return }
        val id = spotifyId(ticket.seed)
        val more = com.music.spotui.queue.TasteTuner.tune(com.music.spotui.extensions.AudioRoute.continuation(songs, tracks.map(::spotifyId)))
        if (more.isEmpty()) {
            radioEmpty = true
            if (moveOnWhenReady) spotifyContinues()
            return
        }
        val added = more.map(com.music.spotui.extensions.ExtensionAudio::localTrack).let { if (shuffled) it.shuffled() else it }
        val from = tracks.size
        // Named after the song it goes on from, as Spotify's song radio is.
        radioName = Graph.app.getString(app.myspoti.engine.R.string.song_radio_name, tracks.lastOrNull { spotifyId(it) == id }?.title ?: current()?.title.orEmpty())
        radioSongs += added
        tracks.addAll(added)
        p.addMediaItems(added.map(::item))
        log("queue ended, continuing with ${added.size} songs (song radio)")
        if (moveOnWhenReady) { moveOnWhenReady = false; skipTo(from) } else prefetchNext(p)
        publish()
    }

    /**
     * No song after the current one (it ended, or Next): its song radio plays, now or when it
     * comes, or Spotify goes on when it had none. False: the queue just ends (see AudioRoute.continues).
     */
    private fun atEnd(p: ExoPlayer): Boolean {
        if (p !== exo || repeat != LocalRepeat.OFF || !com.music.spotui.data.preferences.AutoplayPref.on ||
            (!p.playWhenReady && !CastPlayback.active)) return false
        continueIfLast(p)
        if (!radioOwner.owns(current())) return false
        if (radioEmpty) spotifyContinues() else moveOnWhenReady = true
        return true
    }

    private fun spotifyContinues() {
        moveOnWhenReady = false
        if (com.music.spotui.data.preferences.StrictLosslessPref.on) return
        val t = current() ?: return
        SongPlayer.continueOnSpotify(t, spotifyId(t))
    }

    private fun item(t: LocalTrack) = MediaItem.Builder().setUri(t.uri).setMediaId(t.id.toString())
        .setMediaMetadata(MediaMetadata.Builder().setTitle(t.title).setArtist(t.artist).setAlbumTitle(t.album)
            .setArtworkUri(android.net.Uri.parse(app.myspoti.host.android.Covers.large(t.artUri.toString()))).setDurationMs(t.durationMs.takeIf { it > 0 }).build()).build()
    /** SongPlayer.repeatMode as this player has it (0 off, 1 the queue, 2 the song for good, 3 the song once; see LocalRepeat). */
    private var repeat = LocalRepeat.OFF

    fun setRepeatMode(mode: Int) {
        if (repeat != mode) forgetRadio()
        repeat = mode
        // Repeat once tapped again, or another mode: its replay to come is cancelled.
        if (mode != LocalRepeat.ONCE) replaying = null
        exo?.let { applyRepeat(it); if (active.value) continueIfLast(it) }
    }

    /** The song whose one replay (repeat once) plays; null: none yet. */
    private var replaying: LocalTrack? = null

    /** The current song plays again at its end (repeat once still to replay it, a one-song queue repeated). */
    fun repeatsCurrent(): Boolean = exo?.let { p ->
        active.value && !CastPlayback.active && LocalRepeat.atEnd(repeat, p.mediaItemCount, replayedNow()) == LocalRepeat.End.REPLAY
    } == true

    private fun replayedNow(): Boolean = replaying != null && replaying === current()

    /** Manual moves (next, previous, a pick) cancel repeat once: it was for the song left. */
    private fun cancelOnce(why: String) {
        if (repeat != LocalRepeat.ONCE) return
        log("repeat once: cancelled ($why), back to off")
        SongPlayer.setRepeatMode(LocalRepeat.OFF)
    }

    /** Repeat once played its song again: off now (the buttons show it), the queue goes on. */
    private fun onceDone() {
        log("repeat once: ${current()?.title} replayed, back to off")
        replaying = null
        SongPlayer.setRepeatMode(LocalRepeat.OFF)
    }

    /**
     * The player went on to the next song by itself ([left]: the item it left, the one before) while that one was
     * to play again: put back on it at 0:00 as its end would (the player's end must never decide
     * past a repeat). After repeat once's replay, going on is right: the mode goes off.
     */
    private fun wentPastRepeat(p: ExoPlayer, left: Int): Boolean {
        val t = tracks.getOrNull(left) ?: return false
        if (CastPlayback.active || !active.value || left == p.currentMediaItemIndex) return false
        when (LocalRepeat.atEnd(repeat, p.mediaItemCount, replaying === t)) {
            LocalRepeat.End.NEXT -> return false
            LocalRepeat.End.ONCE_DONE -> { log("repeat once: ${t.title} replayed, back to off"); replaying = null; SongPlayer.setRepeatMode(LocalRepeat.OFF); return false }
            LocalRepeat.End.REPLAY -> {}
        }
        log("the player went on to item ${p.currentMediaItemIndex + 1} by itself while ${t.title} is to play again: put back on it, not followed")
        replay(p, left, p.currentPosition)
        return true
    }

    /**
     * ExoPlayer repeats a queue of several songs itself; a song that follows itself (repeat one or once, a
     * queue of one song repeated) pauses at its end and is played again by [playAgain].
     */
    private fun applyRepeat(p: ExoPlayer) {
        // A station never loops: its stream ending is a drop, reconnected with its tries (see reconnectRadio).
        val mode = if (current()?.isRadio == true) LocalRepeat.OFF else repeat
        p.repeatMode = LocalRepeat.playerMode(mode, p.mediaItemCount)
        p.pauseAtEndOfMediaItems = LocalRepeat.loopsSong(mode, p.mediaItemCount)
    }

    /**
     * A song on repeat that reached its end plays again from 0:00, and the Connect mirror's copy
     * plays it anew (a new play, as Spotify's repeat counts one). False: the song does not loop.
     */
    private fun playAgain(p: ExoPlayer, seekAt: Long? = null): Boolean {
        if (CastPlayback.active || !active.value) return false
        val end = LocalRepeat.atEnd(repeat, p.mediaItemCount, replayedNow())
        if (end == LocalRepeat.End.NEXT) return false
        // Already played again: the pause at the end and the end of the last song come together.
        if (seekAt == null && p.playWhenReady && p.playbackState != Player.STATE_ENDED) return true
        if (end == LocalRepeat.End.ONCE_DONE) {
            onceDone()
            // A seek to the end: the song ends there now, as with repeat off.
            if (seekAt != null) return false
            if (p.hasNextMediaItem()) { endFade(); p.seekToNextMediaItem(); p.play(); return true }
            // The last song: its end goes on as the queue's end (see atEnd), once the player is there.
            if (p.playbackState == Player.STATE_ENDED) return false
            p.play()
            return true
        }
        if (seekAt != null) log("seek to the end of ${current()?.title} ($seekAt ms): it ended, and plays again")
        replay(p, p.currentMediaItemIndex, seekAt ?: p.currentPosition)
        return true
    }

    /** The song at [index] plays again from 0:00, and the Connect mirror's copy plays it anew (a new play, as Spotify's repeat counts one). */
    private fun replay(p: ExoPlayer, index: Int, endedAt: Long) {
        endFade()
        if (repeat == LocalRepeat.ONCE) replaying = tracks.getOrNull(index)
        p.seekTo(index, 0L)
        p.play()
        log("repeat: ${current()?.title} plays again from ${p.currentPosition} ms (it ended at $endedAt ms)")
        ConnectMirror.onLocalRepeat()
    }

    /**
     * A song the player moved to by itself (the next one, or the queue starting again on repeat)
     * starts at 0:00: put back there if the player put it elsewhere. The queue starting again is logged.
     */
    private fun startsAtZero(p: ExoPlayer) {
        val at = p.currentPosition
        if (p.currentMediaItemIndex == 0 && p.mediaItemCount > 1 && repeat == LocalRepeat.ALL)
            log("repeat: the queue plays again from ${current()?.title} at $at ms")
        if (!LocalRepeat.startedLate(at)) return
        log("${current()?.title} started at $at ms, not at its start: moved to 0 ms")
        p.seekTo(0L)
    }
    /** The hidden songs ("Not interested") skipped in a row; a pick by hand starts no run. */
    private var hiddenRun = 0

    /**
     * A hidden song the queue comes to by itself (or right after another one skipped) is skipped;
     * a queue of only hidden songs is gone through once, then the last one plays. True: skipped.
     */
    private fun skipHidden(p: ExoPlayer, reason: Int): Boolean {
        val t = current()
        val hidden = t != null && com.music.spotui.data.preferences.HiddenSongs.isHidden(spotifyIdOf(t))
        val ours = reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO || (hiddenRun > 0 && reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK)
        if (!hidden || !ours || hiddenRun >= tracks.size || !p.hasNextMediaItem()) { hiddenRun = 0; return false }
        hiddenRun++
        log("skipped ${t?.title}: hidden (not interested)")
        next()
        return true
    }

    /** The Spotify id of [t]: a downloaded song's, or the song an extension streams; "" for the phone's own files. */
    fun spotifyIdOf(t: LocalTrack): String = when (t.uri.scheme) {
        com.music.spotui.extensions.ExtensionAudio.SCHEME -> t.uri.lastPathSegment.orEmpty()
        "file" -> com.music.spotui.data.offline.OfflineStore.byLocalId(t.id)?.trackId.orEmpty()
        else -> ""
    }

    /**
     * A live stream drops often (a weak connection, the server's own hiccup): reconnected instead
     * of left stopped, a few times with a growing pause between tries. The tries come back only
     * once a reconnect has played [RADIO_STEADY_MS] in a row ([radioSteady]): a stream that starts
     * and drops at once gives up after [RADIO_TRIES] instead of retrying every second for good.
     */
    private var radioRetries = 0
    private const val RADIO_TRIES = 5
    private const val RADIO_STEADY_MS = 30_000L
    private val radioSteady = Runnable { radioRetries = 0 }

    /**
     * Only a network failure is worth a reconnect (a stream the player cannot read stays as it is
     * the next time), and a stream the station's server no longer has at all (404, 410) is worth a
     * new address (see [relocateRadio]).
     */
    private fun radioError(p: ExoPlayer, t: LocalTrack, error: androidx.media3.common.PlaybackException) {
        val status = (error.cause as? androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException)?.responseCode
        // Retrying the same address would only get the same answer: a station's address moves.
        if (status == 404 || status == 410) return relocateRadio(p, t)
        val network = when (error.errorCode) {
            androidx.media3.common.PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            androidx.media3.common.PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
            androidx.media3.common.PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
            androidx.media3.common.PlaybackException.ERROR_CODE_TIMEOUT -> true
            // The station's server busy or restarting (5xx), not a stream that is gone (404).
            androidx.media3.common.PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> status != null && status >= 500
            else -> false
        }
        if (network) return reconnectRadio(p, t)
        radioRetries = 0
        log("${t.title}: not reconnected, the stream itself failed (${error.errorCodeName})")
        radioUnavailable(t)
    }

    /**
     * The station's server no longer has the stream at the address it had (404, 410): stations move
     * their stream constantly, so the directory's current address is asked for and the stream starts
     * over from it, once per station per session (RadioPlayer.claimRelocation). Only a station the
     * directory has no other address for stops with the usual message.
     */
    private fun relocateRadio(p: ExoPlayer, t: LocalTrack) {
        radioRetries = 0
        val request = RadioPlayer.requestFor(t.id) ?: return radioUnavailable(t)
        if (!RadioPlayer.claimRelocation(t.id)) return radioUnavailable(t)
        log("${t.title}: the stream is gone, asking the radio directory for its current address")
        prefetch.launch {
            val moved = runCatching { RadioBrowserApi.byUuid(request.station.stationUuid) }.getOrNull()
            handler.post {
                // Check the play, not just the id: the user may have picked A, then B, then A again.
                if (exo !== p || current()?.id != t.id || RadioPlayer.requestFor(t.id) !== request) return@post
                if (moved == null || !RadioPlayer.acceptMove(request, moved)) {
                    log("${t.title}: the directory has no other address for the station")
                    return@post radioUnavailable(t)
                }
                val i = p.currentMediaItemIndex
                val live = (current() ?: t).copy(uri = android.net.Uri.parse(moved.streamUrl))
                // The station keeps its place in the player (its id and its one-item queue): only the address changes.
                p.replaceMediaItem(i, item(live))
                tracks[i] = live
                log("${t.title}: moved to the address the directory has now, starting over")
                p.prepare()
            }
        }
    }

    /** A station that cannot play and has no other address: the message every unavailable song gets, once. */
    private fun radioUnavailable(t: LocalTrack) {
        com.music.spotui.ui.feedback.Feedback.show(Graph.app, Graph.app.getString(app.myspoti.engine.R.string.song_unavailable, t.title), long = true)
    }

    private fun reconnectRadio(p: ExoPlayer, t: LocalTrack) {
        if (radioRetries >= RADIO_TRIES) {
            radioRetries = 0
            log("${t.title}: gave up reconnecting after repeated failures")
            com.music.spotui.ui.feedback.Feedback.show(Graph.app, Graph.app.getString(app.myspoti.engine.R.string.song_unavailable, t.title), long = true)
            return
        }
        val request = RadioPlayer.requestFor(t.id)
        radioRetries++
        val delayMs = (1000L shl (radioRetries - 1)).coerceAtMost(16_000L)
        log("${t.title}: stream dropped, reconnecting in ${delayMs}ms (try $radioRetries/$RADIO_TRIES)")
        handler.postDelayed({
            // Paused meanwhile: it reconnects when the user plays it again, not by itself. Loaded
            // again where it is: songs queued after it stay in the player as in [tracks].
            if (exo === p && current()?.id == t.id && RadioPlayer.requestFor(t.id) === request && p.playWhenReady) {
                p.seekTo(p.currentMediaItemIndex, 0L)
                p.prepare()
                p.play()
            }
        }, delayMs)
    }

    /**
     * The station's own metadata says what it plays now (see RadioPlayer's ICY watch): the song
     * replaces the station's name on the player card, the notification and the lock screen. The
     * player's item and stream are left exactly as they are, so nothing heard is interrupted.
     */
    internal fun radioNowPlaying(title: String, artist: String) {
        // Read off the player's thread (the metadata loop runs on IO): the player is only touched on the main one.
        if (android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) {
            handler.post { radioNowPlaying(title, artist) }
            return
        }
        if (!active.value || CastPlayback.active) return
        val p = exo ?: return
        val i = p.currentMediaItemIndex
        val t = tracks.getOrNull(i) ?: return
        if (!t.isRadio || (t.title == title && t.artist == artist)) return
        val live = t.copy(title = title, artist = artist)
        tracks[i] = live
        // The places that hold the song by identity hold it still (see swap).
        if (queued.remove(t)) queued += live
        if (radioSongs.remove(t)) radioSongs += live
        if (playingQueued === t) playingQueued = live
        unshuffled = unshuffled?.map { if (it === t) live else it }
        publish()
    }

    fun isPlaying() = if (CastPlayback.active) CastPlayback.isPlaying() else exo?.isPlaying == true
    /** Waiting for audio (a stream that does not keep up, a seek still loading). */
    fun isBuffering() = if (CastPlayback.active) CastPlayback.isBuffering() else exo?.playbackState == Player.STATE_BUFFERING
    /** For the diagnostic (`status`): whether it is to play, and its state (idle, buffering, ready, ended). */
    fun playWhenReady() = if (CastPlayback.active) CastPlayback.playWhenReady() else exo?.playWhenReady == true
    fun playbackState(): String = if (CastPlayback.active) CastPlayback.state() else exo?.let { stateName(it.playbackState) } ?: "none"
    fun position() = if (CastPlayback.active) CastPlayback.position() else exo?.currentPosition ?: 0L
    fun duration() = exo?.duration?.takeIf { it > 0 } ?: current()?.durationMs ?: 0L
    /** The format the decoder reports for the song playing (its input; Android may resample), or null. */
    /** The currently selected INPUT for this exact item, not a decoder format left over on a skip. */
    internal fun selectedInput(track: LocalTrack): androidx.media3.common.Format? {
        val p = exo ?: return null
        if (CastPlayback.active || current() !== track || !p.isPlaying) return null
        val item = p.currentMediaItem ?: return null
        if (item.mediaId != track.id.toString() || item.localConfiguration?.uri != track.uri) return null
        val decoder = p.audioFormat ?: return null
        val matches = p.currentTracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }.flatMap { group ->
            (0 until group.length).filter { group.isTrackSelected(it) }.map { group.getTrackFormat(it) }
        }
        return matches.singleOrNull()?.takeIf { f ->
            !f.sampleMimeType.isNullOrBlank() && f.sampleMimeType.equals(decoder.sampleMimeType, ignoreCase = true) &&
                (f.sampleRate <= 0 || decoder.sampleRate <= 0 || f.sampleRate == decoder.sampleRate) &&
                (f.channelCount <= 0 || decoder.channelCount <= 0 || f.channelCount == decoder.channelCount)
        }
    }

    fun audioFormat(): androidx.media3.common.Format? = if (CastPlayback.active) null else exo?.audioFormat
    /** The length the player knows of the audio itself (null: not known), never Spotify's. */
    fun knownLength(): Long? = if (CastPlayback.active) null else exo?.duration?.takeIf { it != C.TIME_UNSET && it > 0 }
    /** How far ahead of the position the song is loaded, ms (null: nothing playing here); read by "Stats for nerds" only. */
    fun bufferedAheadMs(): Long? = if (CastPlayback.active) null else exo?.let { (it.bufferedPosition - it.currentPosition).coerceAtLeast(0L) }
    fun current(): LocalTrack? = exo?.currentMediaItemIndex?.let { tracks.getOrNull(it) }

    /**
     * For the diagnostic: what plays (an extension and how it streams, a download, a file), whether
     * its source can seek (a source that cannot plays a seek from the start), its state, and its
     * length against the song's (Spotify's, for a stream or a download).
     */
    fun describe(): String {
        val t = current() ?: return "nothing"
        val p = exo ?: return "no player"
        val id = t.uri.lastPathSegment.orEmpty()
        val what = when {
            t.uri.scheme == com.music.spotui.extensions.ExtensionAudio.SCHEME ->
                "extension ${com.music.spotui.extensions.ExtensionAudio.providerOf(id) ?: "?"} (${com.music.spotui.extensions.ExtensionAudio.deliveryOf(id) ?: "not answered"})"
            com.music.spotui.data.offline.OfflineStore.byLocalId(t.id) != null -> "download"
            else -> "file"
        }
        val seek = when {
            CastPlayback.active -> "casting"
            p.isCurrentMediaItemSeekable -> "seekable"
            else -> "NOT seekable"
        }
        return "$what, $seek, ${playbackState()}, ${p.duration.takeIf { it > 0 } ?: "unknown"} ms long (song ${t.durationMs} ms)"
    }

    /** The song whose length was compared with its audio's (see [checkLength]). */
    private var lengthChecked: LocalTrack? = null

    /**
     * Once per song, when its audio is ready: an audio longer or shorter than the song (another
     * cut, an intro) puts synced lyrics, timed on Spotify's, off by the difference. Logged only.
     */
    private fun checkLength(p: ExoPlayer) {
        val t = current() ?: return
        if (lengthChecked === t) return
        lengthChecked = t
        // The three lengths, once: the audio's as the player knows it (what seeks and ends go by),
        // the one the extension announced, and Spotify's.
        val audio = p.duration.takeIf { it != C.TIME_UNSET && it > 0 }
        val announced = t.uri.takeIf { it.scheme == com.music.spotui.extensions.ExtensionAudio.SCHEME }?.lastPathSegment
            ?.let(com.music.spotui.extensions.ExtensionAudio::announcedLengthOf)
        log("${t.title}: lengths player ${audio ?: "unknown"} ms, extension ${announced?.let { "$it ms" } ?: "none"}, Spotify ${t.durationMs} ms" +
            if (p.isCurrentMediaItemSeekable) "" else ", NOT seekable")
        audio ?: return
        if (t.durationMs > 0 && kotlin.math.abs(audio - t.durationMs) > LENGTH_GAP_MS)
            log("${t.title}: the audio lasts $audio ms, the song ${t.durationMs} ms (synced lyrics may be off by the difference)")
    }

    private const val LENGTH_GAP_MS = 2_000L

    private fun log(line: String) = app.myspoti.host.android.Logbook.log("local: $line")

    /** An error's text without the addresses it may carry. */
    private fun generic(text: String) = text.replace(Regex("\\b\\w+://\\S+"), "<address>").take(200)

    private fun stateName(state: Int) = when (state) {
        Player.STATE_IDLE -> "idle"; Player.STATE_BUFFERING -> "buffering"
        Player.STATE_READY -> "ready"; Player.STATE_ENDED -> "ended"; else -> "state $state"
    }

    /** Player.PLAY_WHEN_READY_CHANGE_REASON_*, from 1. */
    private val PLAY_WHEN_READY_REASONS = listOf("asked", "audio focus lost", "audio becoming noisy", "remote", "end of item", "suppressed too long")

    // ── Cast (see CastPlayback): this player keeps the queue, the device plays ──

    /** A Cast device takes the songs: this player stops where it was and the device goes on from there. */
    internal fun castStarted() {
        val p = exo ?: return
        invalidateStreamRetry()
        endFade()
        cancelLevel()
        val at = p.currentPosition
        val playing = p.playWhenReady
        p.pause(); p.stop()
        log("casting from ${at / 1000} s")
        CastPlayback.follow(current(), at, playing)
        publish()
    }

    /** Back from the Cast device: this player goes on at [atMs], playing if the device was. */
    internal fun castEnded(atMs: Long, playing: Boolean) {
        val p = exo ?: return
        if (!active.value || p.mediaItemCount == 0) return
        log("back from casting at ${atMs / 1000} s")
        p.seekTo(atMs.coerceAtLeast(0))
        p.prepare()
        p.playWhenReady = playing
        publish()
    }

    /** The Cast device finished the song: the next one, as this player's own end would. */
    internal fun castFinished() {
        val p = exo ?: return
        val end = LocalRepeat.atEnd(repeat, p.mediaItemCount, replayedNow())
        if (end == LocalRepeat.End.ONCE_DONE) onceDone()
        when {
            end == LocalRepeat.End.REPLAY -> { if (repeat == LocalRepeat.ONCE) replaying = current(); CastPlayback.replay() }
            p.hasNextMediaItem() -> {
                val before = current()
                p.seekToNextMediaItem()
                // A list of one song on repeat: the same song again.
                if (current() === before) CastPlayback.replay()
            }
            else -> atEnd(p)
        }
    }

    /** The Cast device's state changed (position, play/pause): the screens follow. */
    internal fun castChanged() = publish()

    private var arranging = false

    private fun publish(includeQueue: Boolean = true) {
        if (!active.value || arranging) return
        val t = current() ?: return
        // The vocal fader follows the track: its remembered amount, or the default (see VocalFaderPref).
        com.music.spotui.data.preferences.VocalFaderPref.follow(t.uri.toString())
        // A queued song that started (or was skipped past) leaves the queue: it plays from there now.
        if (includeQueue) {
            if (t in queued) playingQueued = t
            exo?.currentMediaItemIndex?.let { cur -> for (i in 0..minOf(cur, tracks.lastIndex)) queued -= tracks[i] }
        }
        if (CastPlayback.active) CastPlayback.follow(t, exo?.currentPosition ?: 0L)
        SongPlayer.onLocalState(t, playWhenReady(), position(), duration(),
            buffering = (isBuffering() && playWhenReady()) || awaitingExtensionRecovery())
        if (includeQueue) {
            exo?.let(::prefetchNext)
            SongPlayer.onLocalQueue(t, upcoming(), queuedCount())
            QueueSync.localChanged(queuedUris())
        }
        updateCue()
    }
}
