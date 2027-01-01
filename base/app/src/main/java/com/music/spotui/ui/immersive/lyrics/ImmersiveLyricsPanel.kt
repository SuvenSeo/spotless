/*
 * Adapted from BitChord (https://github.com/kushagrasinghx/BitChord), GPL-3.0-or-later,
 * sharedUi/src/jvmSharedMain/kotlin/com/music/bitchord/ui/player/PlayerLyrics.kt at edc1e6f.
 * Modified for Myspoti, 2026-10.
 *
 * Changes: LyricsPanel's list, PanelVoice, the gap dots, the loading skeleton and the
 * scroll lead, fed by Myspoti's LyricsViewModel. Myspoti's lyrics are mostly
 * line-synced, so a line lights whole (BitChord's line-level path) and the word sweep runs
 * only where a line has words. Particles and the player-controls hand-off are left out for now.
 * A line's backing vocals, romanization and translation (the Classic look's, from the same
 * LyricsViewModel) are smaller, dimmer lines under it; the second singer of a duet sits at the end of the row.
 */
package com.music.spotui.ui.immersive.lyrics

import androidx.compose.material.icons.rounded.Abc
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.Mic
import com.music.spotui.ui.components.secondaryClick
import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableLongState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.lifecycle.viewmodel.compose.viewModel
import app.myspoti.engine.R
import com.music.spotui.data.entity.LyricLine
import com.music.spotui.data.entity.Lyrics
import com.music.spotui.data.preferences.GeniusMeaningsPref
import com.music.spotui.data.preferences.KaraokePref
import com.music.spotui.data.preferences.LyricsRomanizationPref
import com.music.spotui.di.Graph
import com.music.spotui.di.Haptics
import com.music.spotui.di.SongPlayer
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.look.GLOW_ALPHA
import com.music.spotui.ui.look.GLOW_ROOM
import com.music.spotui.ui.look.INACTIVE_SCALE
import com.music.spotui.ui.look.LINE_FALLOFF_ALPHA
import com.music.spotui.ui.look.LINE_FALLOFF_BLUR
import com.music.spotui.ui.look.LYRIC_EASING
import com.music.spotui.ui.look.LYRIC_SETTLE_MS
import com.music.spotui.ui.look.SweptLine
import com.music.spotui.ui.look.SweptLyricLine
import com.music.spotui.ui.look.UNSUNG_ALPHA
import com.music.spotui.ui.look.rememberReduceMotion
import com.music.spotui.ui.look.lastPress
import com.music.spotui.ui.look.tapTime
import com.music.spotui.ui.look.toSourceTimedSweep
import com.music.spotui.ui.viewmodel.LyricsViewModel
import kotlinx.coroutines.flow.first
import kotlin.math.abs
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import com.music.spotui.ui.immersive.components.ImmersiveButton
import com.music.spotui.ui.immersive.components.ImmersiveToggleChip
import com.music.spotui.ui.immersive.components.immersiveClickable
import com.music.spotui.ui.immersive.sheets.LyricsTranslateDisplay
import com.music.spotui.ui.immersive.shell.immersiveGlassPlate
import com.music.spotui.ui.immersive.shell.immersiveGlassSurface
import com.music.spotui.ui.components.shareLyricLines

/** Only the landscape theater extends the lyric ramp; all timing and interaction are shared. */
internal val LocalCinematicLyrics = androidx.compose.runtime.compositionLocalOf {
    androidx.compose.ui.unit.TextUnit.Unspecified
}

/**
 * The lyrics of the playing track, inside the player: big tight type, the playing line crisp
 * and everything else falling out of focus the further it is from it. Blur needs API 31+, so
 * alpha carries the same hierarchy on older devices.
 *
 * Scrolling by hand clears the blur and suspends the auto-follow, so you can read ahead; a
 * tap on the return control resumes following. Tapping a line seeks to it; holding one that Genius explains opens the note,
 * holding any other (or "Share lyrics" in the song options) picks lines to share as text: taps then
 * select instead of seeking, and the follow waits.
 *
 * The list brings its own side gutter and top margin; [contentPadding] is the extra room the
 * list keeps clear of whatever the player draws over it.
 */
@Composable
fun ImmersiveLyricsPanel(
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(),
    // The player, title and lyrics use one frame source. A standalone TV panel owns its clock.
    blend: com.music.spotui.ui.components.SongBlend? = com.music.spotui.ui.components.rememberSongBlend(),
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val vm: LyricsViewModel = viewModel()
    val song = Graph.currentSongState
    // An AutoMix mix or a crossfade: the words of the song going out until half way, at its own
    // position, as the title and the cover (SongBlend). Switched at the start, the new song's words
    // ran over the old song still heard for the whole mix (reported, worst with long mixes).
    val hold = blend?.outgoingWords == true
    val title = song.title.value
    val artist = song.singer.value
    // currentTrackId is plain data, not Compose state: a skip whose title and artist are the same
    // (or that reports its id after them) would never re-run this. The playing item's uri is state.
    val playingUri = SongPlayer.nowPlaying.value.uri
    // Loaded as the Classic look does: read again when the lyrics extensions changed (they finish
    // starting after the app: the song not found by then stayed so until the panel was reopened).
    val state = com.music.spotui.ui.screens.rememberLyricsState(vm, title, artist, hold)
    com.music.spotui.ui.screens.KeepScreenOnForLyrics(Graph.currentSongState.playingState.value && state is LyricsViewModel.State.Loaded)
    val liveKey = "$playingUri|${SongPlayer.currentTrackId}|$title|$artist"
    // A plain holder (not state): the key of the words shown before the mix began.
    val heldKey = androidx.compose.runtime.remember { arrayOf(liveKey) }
    if (!hold) heldKey[0] = liveKey
    val trackKey = if (hold) heldKey[0] else liveKey
    val readPosition = remember(hold, blend) {
        if (hold && blend != null) blend::positionMs else currentLyricsPosition
    }
    val selecting by vm.selecting.collectAsState()
    val picked by vm.picked.collectAsState()
    // Back and closing the panel end the picking before anything else.
    val activePane = com.music.spotui.ui.immersive.player.LocalPlayerPanelActive.current
    com.music.spotui.ui.navigation.RecordPlayerPanelFrames(app.myspoti.FrameSurface.LYRICS, activePane)
    androidx.activity.compose.BackHandler(enabled = activePane && selecting) { vm.stopSelecting() }
    // The old list remains composed for the exit fade. Release its selection at handoff,
    // not at eventual disposal (which may be after a fresh selection in the new pane).
    DisposableEffect(vm, activePane) { onDispose { if (activePane) vm.stopSelecting() } }

    val still = rememberReduceMotion()
    // A plain holder: the placeholder was on screen just before.
    val waited = remember { booleanArrayOf(false) }
    when (val current = state) {
        is LyricsViewModel.State.Loading -> {
            SideEffect { waited[0] = true }
            LyricsSkeleton(modifier.padding(contentPadding).padding(horizontal = Immersive.Gutter))
        }
        is LyricsViewModel.State.NotFound -> Box(
            modifier.padding(contentPadding).padding(horizontal = Immersive.Gutter),
            contentAlignment = Alignment.Center,
        ) {
            if (KaraokePref.on) {
                // Nothing fetched: the karaoke stage's empty state, where a lyric can be written
                // by hand and timed — it is the only way to sing along to a song nobody timed.
                KaraokePanel(
                    com.music.spotui.data.entity.Lyrics(emptyList(), synced = true),
                    trackKey, title, artist, Modifier.fillMaxSize(), contentPadding, readPosition,
                )
            } else {
                val missing by vm.missing.collectAsState()
                LyricsMissing(missing) { SongPlayer.currentLyricsTrack()?.let { vm.load(it, force = true) } }
            }
        }
        is LyricsViewModel.State.Loaded -> {
            // A later provider, timing correction or romanization can replace the lyrics
            // object while someone is reading. Keep the browse state for this track only.
            // Karaoke's timing editor still belongs to its exact set of lines.
            key(trackKey, if (KaraokePref.on) System.identityHashCode(current.lyrics) else null) {
                // Words that had to be waited for come up over their placeholder's place; words that
                // were there from the start are simply there.
                val arrival = remember { Animatable(if (waited[0] && !still) 0f else 1f) }
                LaunchedEffect(arrival) {
                    waited[0] = false
                    arrival.animateTo(1f, tween(LYRICS_ARRIVE_MS))
                }
                Box(modifier.graphicsLayer { alpha = arrival.value }) {
                    val canKaraoke = current.lyrics.synced && current.lyrics.lines.any { it.timeMs > 0L }
                    // The translation the song options sheet turned on, line for line with the source's.
                    if (KaraokePref.on) {
                        KaraokePanel(
                            current.lyrics, trackKey, title, artist,
                            Modifier.fillMaxSize(), contentPadding, readPosition,
                        )
                    } else {
                        LyricsList(
                            current.lyrics, trackKey, Modifier.fillMaxSize(), contentPadding, vm, readPosition,
                            translations = current.translations.takeIf { current.showTranslation },
                            romanizing = LyricsRomanizationPref.on && current.lyrics.hasRomanization,
                        )
                    }
                    // The romanization, when the lyrics have one, then the Classic screen's translation,
                    // with its language setting and its service: the lyrics are only sent when it is
                    // tapped. Not offered for a song already in that language.
                    val target = com.music.spotui.ui.components.readerLanguage()
                    val canRomanize = current.lyrics.hasRomanization
                    val canTranslate = !LyricsViewModel.sameLanguage(current.sourceLanguage, target)
                    if (!selecting && (canRomanize || canTranslate || canKaraoke || KaraokePref.on)) {
                        val layoutDirection = LocalLayoutDirection.current
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(
                                    top = contentPadding.calculateTopPadding(),
                                    end = Immersive.Gutter + contentPadding.calculateEndPadding(layoutDirection),
                                ),
                        ) {
                            if (canKaraoke || KaraokePref.on) ImmersiveToggleChip(
                                icon = Icons.Rounded.Mic,
                                contentDescription = stringResource(R.string.karaoke_mode_description),
                                on = KaraokePref.on,
                                onClick = { Haptics.toggle(!KaraokePref.on); KaraokePref.set(context, !KaraokePref.on) },
                            )
                            if (canRomanize) ImmersiveToggleChip(
                                icon = Icons.Rounded.Abc,
                                contentDescription = stringResource(R.string.lyrics_romanize),
                                on = LyricsRomanizationPref.on,
                                onClick = { Haptics.toggle(!LyricsRomanizationPref.on); LyricsRomanizationPref.set(context, !LyricsRomanizationPref.on) },
                            )
                            if (canTranslate) ImmersiveToggleChip(
                                icon = Icons.Rounded.Translate,
                                contentDescription = stringResource(R.string.lyrics_fullscreen_chip_label_translate),
                                on = current.showTranslation,
                                loading = current.translating && current.translationRequested,
                                onClick = { Haptics.toggle(!current.showTranslation); vm.toggleTranslation(target) },
                            )
                        }
                    }
                    AnimatedVisibility(
                        visible = selecting,
                        modifier = Modifier.align(Alignment.BottomCenter),
                        enter = footBarEnter(still),
                        exit = footBarExit(still),
                    ) {
                        ShareBar(
                            canShare = picked != null,
                            onCancel = { vm.stopSelecting() },
                            onShare = { picked?.let { shareLyricLines(context, current.lyrics, it, title, artist); vm.stopSelecting() } },
                            modifier = Modifier.padding(contentPadding).padding(horizontal = Immersive.Gutter),
                        )
                    }
                }
            }
        }
    }
}

/** Nothing to show, and why: no one has the words, there is no connection, or no one answered. */
@Composable
private fun LyricsMissing(why: LyricsViewModel.Missing, onRetry: () -> Unit) {
    val (title, detail) = when (why) {
        LyricsViewModel.Missing.NONE -> R.string.immersive_lyrics_none to null
        LyricsViewModel.Missing.OFFLINE -> R.string.player_lyrics_offline_title to R.string.player_lyrics_offline_detail
        LyricsViewModel.Missing.FAILED -> R.string.player_lyrics_failed_title to R.string.player_lyrics_failed_detail
    }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Text(
            text = stringResource(title),
            style = Immersive.Headline,
            color = if (detail == null) Immersive.TextSecondary else Immersive.Text,
            textAlign = TextAlign.Center,
        )
        if (detail != null) {
            Text(
                text = stringResource(detail),
                style = Immersive.Body,
                color = Immersive.TextSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 6.dp, bottom = 18.dp),
            )
            ImmersiveButton(text = stringResource(R.string.retry_button), onClick = onRetry, shape = CircleShape)
        }
    }
}

// ─── Rows ────────────────────────────────────────────────────────────────────────────────

/**
 * One row of the panel: a line of the song, or the break counted out between two of them.
 * [swept] carries the word timings where the source has them.
 */
private class PanelLine(
    val timeMs: Long,
    val text: String,
    val isGap: Boolean,
    /** Where a break ends; unused for a sung line. */
    val untilMs: Long,
    val swept: SweptLine,
    /** The line's place in the source's lines (the translation's), or -1 for a break of the panel's own. */
    val sourceIndex: Int = -1,
    /** Who sings it (1, 2...; 0 together), null when the source does not say. */
    val voice: Int? = null,
    /** The backing vocals sung over the line, and their word timings where the source has them. */
    val background: String? = null,
    val backgroundSwept: SweptLine? = null,
    val romanization: String? = null,
) {
    val isWordSynced: Boolean get() = !isGap && swept.isWordSynced

    /** When the line stops being sung, as far as the source says. */
    val endMs: Long get() = if (isGap) untilMs else swept.endMs
}

private fun isGapText(text: String): Boolean = text.isBlank() || text.trim() == "♪"

/** Breaks shorter than this before the first line are not worth counting out. */
private const val INTRO_GAP_MIN_MS = 3_000L

/** How long a break at the very end is counted over. */
private const val TRAILING_GAP_MS = 5_000L

private fun panelLines(lyrics: Lyrics, synced: Boolean, wordSync: Boolean): List<PanelLine> {
    val source = lyrics.lines
    val out = ArrayList<PanelLine>(source.size + 1)
    if (synced) {
        // An intro: the panel counts it out rather than sitting on nothing.
        val firstSung = source.firstOrNull { !isGapText(it.text) }
        if (firstSung != null && firstSung.timeMs >= INTRO_GAP_MIN_MS && source.first().timeMs > 0L) {
            out += PanelLine(0L, "", true, firstSung.timeMs, SweptLine(0L, ""))
        }
    }
    source.forEachIndexed { index, line ->
        val next = source.getOrNull(index + 1)?.timeMs
        if (synced && isGapText(line.text)) {
            out += PanelLine(line.timeMs, "", true, next ?: (line.timeMs + TRAILING_GAP_MS), SweptLine(line.timeMs, ""), index)
        } else {
            val background = line.background?.trim()?.takeIf { it.isNotEmpty() }
            val romanization = line.romanization?.trim()?.takeIf { it.isNotEmpty() && !it.equals(line.text.trim(), ignoreCase = true) }
            out += PanelLine(
                line.timeMs, line.text, false, 0L, line.toSourceTimedSweep(synced && wordSync), index,
                voice = line.voice, background = background,
                backgroundSwept = if (synced && wordSync && background != null) backgroundSwept(line) else null,
                romanization = romanization,
            )
        }
    }
    return out
}

/** The backing vocals of [line] as the sweep draws them, brackets off the words; null when they are not timed. */
private fun backgroundSwept(line: LyricLine): SweptLine? {
    val words = line.backgroundWords.orEmpty()
        .map { it.copy(text = it.text.replace("(", "").replace(")", "")) }
        .filter { it.text.isNotBlank() }
    if (words.isEmpty()) return null
    val text = words.joinToString("") { it.text }.trim()
    return LyricLine(words.first().startMs, text, words).toSourceTimedSweep(enabled = true).takeIf { it.isWordSynced }
}

/**
 * Which end of the row a line sits at in a duet: true the end (the second singer), false the
 * start (the first), null for lines sung together, and for every line when the song is no duet,
 * which then go by their text's direction.
 */
private fun endLane(row: PanelLine, duet: Boolean): Boolean? =
    if (duet && (row.voice == 1 || row.voice == 2)) row.voice == 2 else null

// ─── Constants (BitChord's, at its sizes) ───────────────────────────────────────────────

/** How tall a break stands while it is playing; nothing when it is not. */
private val GAP_ROW_HEIGHT = 40.dp
private val GAP_ROW_SPACING = 16.dp

/** What a line reads at while the list is being scrolled by hand. */
private const val BROWSING_ALPHA = 0.8f

/** A line under a finger dips, the way a button does. */
private const val PRESSED_SCALE = 0.96f

/** The break between verses, counted out rather than marked. */
private const val GAP_DOTS = 3
private val GAP_DOT_SIZE = 13.dp
private val GAP_DOT_GAP = 5.dp
private const val GAP_DOT_REST = 0.25f
private const val GAP_REST_SCALE = 0.76f
private const val GAP_RUNNING = -1f

/** How long the panel takes to settle on a new line, and how far ahead it starts. */
private const val SCROLL_LEAD_MIN_MS = 350L
private const val SCROLL_LEAD_MAX_MS = 500L

/**
 * How long before a line lands the panel starts moving to it — and how long the move then
 * takes, which is the same number: the silence between the last word of the line being sung
 * and the first of the next, bounded either side.
 */
private fun scrollLead(rows: List<PanelLine>, current: Int): Long {
    if (current < 0) return SCROLL_LEAD_MIN_MS
    val next = rows.getOrNull(current + 1) ?: return SCROLL_LEAD_MIN_MS
    val gap = next.timeMs - rows[current].endMs
    return gap.coerceIn(SCROLL_LEAD_MIN_MS, SCROLL_LEAD_MAX_MS)
}

// ─── The list ────────────────────────────────────────────────────────────────────────────

@Composable
private fun BoxScope.LyricsList(
    lyrics: Lyrics,
    trackKey: String,
    modifier: Modifier,
    contentPadding: PaddingValues,
    vm: LyricsViewModel,
    readPosition: () -> Long,
    /** The lines translated, in the source's order; null while no translation is shown. */
    translations: List<String>? = null,
    /** Shows the lines' romanization under them. */
    romanizing: Boolean = false,
) {
    // Lines picked to share (see ImmersiveLyricsPanel): taps select, the follow waits.
    val selecting by vm.selecting.collectAsState()
    val picked by vm.picked.collectAsState()
    val context = androidx.compose.ui.platform.LocalContext.current
    val isSynced = remember(lyrics) { lyrics.synced && lyrics.lines.any { it.timeMs > 0L } }
    // The same persisted setting that changes provider ordering also governs the rendering of
    // cached, manually chosen and extension lyrics. Opening a panel always reads the latest value.
    val wordSync = remember(context) { com.music.spotui.data.preferences.isLyricsWordSync(context) }
    val rows = remember(lyrics, isSynced, wordSync) { panelLines(lyrics, isSynced, wordSync) }
    val duet = remember(lyrics) { lyrics.hasDuet }
    val playing = Graph.currentSongState.playingState.value
    val reduceMotion = rememberReduceMotion()
    val timeline = remember(rows) { LyricTimeline(LongArray(rows.size) { rows[it].timeMs }) }
    val schedule: (Long) -> Long = remember(rows, timeline, reduceMotion) {
        // Timed backing vocals can straddle rows. Do not throttle a source with word timing.
        val hasWords = rows.any { it.isWordSynced || it.backgroundSwept != null }
        return@remember { now: Long ->
            if (hasWords) 0L else {
                val index = timeline.indexAt(now)
                val row = rows.getOrNull(index)
                if (row != null && row.isGap && now < row.untilMs) 0L
                else timeline.nextSampleMs(index, now, if (reduceMotion) 0L else scrollLead(rows, index))
            }
        }
    }
    val clock = rememberLyricsPlayhead(
        trackKey, playing, readPosition, enabled = isSynced, nextSampleMs = schedule,
    ).clock

    // Genius's notes on the lines, read in the background when the song started (App.kt) and kept
    // by track id. A line it explains sits on a soft pill with a small quote mark after its last
    // word; the mark opens the note, and so does a long press anywhere on the line. Tap still seeks.
    val trackId = SongPlayer.nowPlaying.value.uri.substringAfterLast(':')
    val genTitle = Graph.currentSongState.title.value
    val genArtist = Graph.currentSongState.singer.value
    val genLang = com.music.spotui.ui.components.readerLanguage()
    // Off (Settings > Lyrics): no meaning at all, so no pill, quote mark or note on the lines.
    val genius = GeniusMeaningsPref.on
    val meaning = com.music.spotui.data.api.GeniusMeaning.current.value?.takeIf { it.first == trackId }?.second?.takeIf { genius }
    // Keyed on the setting too: turned on while open, the song on screen is looked up at once.
    LaunchedEffect(trackId, genTitle, genArtist, genius) {
        if (genius && meaning == null) com.music.spotui.data.api.GeniusMeaning.prefetch(trackId, genTitle, genArtist, genLang)
    }
    val notes = remember(rows, meaning) {
        meaning?.let { com.music.spotui.ui.components.notesByLine(it, rows.map { r -> r.text }) }.orEmpty()
    }
    var noteOpen by remember(trackKey) { mutableStateOf<Int?>(null) }
    val haptics = com.music.spotui.di.rememberSpotlessHapticFeedback()
    noteOpen?.let { n ->
        com.music.spotui.ui.immersive.sheets.ImmersiveMeaningSheet(
            trackId, genTitle, genArtist, n, coverUrl = Graph.currentSongState.coverUri.value,
        ) { noteOpen = null }
    }
    val noteMeasurer = rememberTextMeasurer(cacheSize = 16)

    val activeRow by remember(rows, isSynced, clock) {
        derivedStateOf { if (!isSynced) -1 else timeline.indexAt(clock.longValue) }
    }
    // Where the panel is heading, which is a beat ahead of where the singing is. Movement that
    // starts on the downbeat arrives after it; started during the run-up, the words are under
    // your eye when they land. Kept apart from [activeRow] on purpose: this leads, and the
    // brightness and the sweep must not.
    val leadLine by remember(rows, isSynced, clock, reduceMotion) {
        derivedStateOf {
            if (!isSynced) {
                -1
            } else {
                val now = clock.longValue
                if (reduceMotion) activeRow else timeline.indexAt(now + scrollLead(rows, activeRow))
            }
        }
    }
    // A lead is for the travel time of animated scrolling. A reduced-motion snap has no
    // travel time and must wait for the line's actual onset.
    val focusLine = LyricsListeningFocus.scrollTarget(activeRow, leadLine, reduceMotion)

    // Each sung line's place in the song, for TalkBack ("line 4 of 38"): breaks are not lines of
    // it, so they are left out of both the count and the numbering.
    val lineOrdinals = remember(rows) {
        var n = 0
        rows.map { row -> if (row.isGap) 0 else ++n }
    }
    val lineCount = remember(lineOrdinals) { lineOrdinals.maxOrNull() ?: 0 }

    val listState = rememberLazyListState()
    // LayoutInfo changes on every scroll frame. Observe only height here so the entire lyrics
    // list is not recomposed for every scrolling pixel.
    val viewportHeight by remember(listState) {
        derivedStateOf { listState.layoutInfo.viewportSize.height }
    }
    val keepScroll = remember(listState) { keepScrollInList(listState) }
    var browsing by remember { mutableStateOf(false) }

    val listeningFocus = LyricsListeningFocus.applies(
        edition = !com.music.spotui.data.preferences.Spotless13LookPref.on,
        synced = isSynced,
        browsing = browsing || selecting,
    )
    val blurOk = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !reduceMotion

    LaunchedEffect(listState) {
        listState.interactionSource.interactions.collect { interaction ->
            // Suspends the panel's own following, and nothing more.
            if (interaction is DragInteraction.Start) browsing = true
        }
    }

    // Manual browsing lasts until the reader explicitly returns or seeks to a line.
    // The regular listening treatment never used stagger; the list owns the only animation.
    var placed by remember { mutableStateOf(false) }
    // A newer line replaces an unfinished automatic scroll. Only a user's browsing gesture
    // should suspend following, not our own animation.
    LaunchedEffect(rows, focusLine, browsing, selecting, reduceMotion) {
        if (isSynced && !browsing && !selecting && focusLine >= 0 && focusLine in rows.indices) {
            snapshotFlow { listState.layoutInfo.viewportSize.height }.first { it > 0 }
            val visible = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == focusLine }
            when {
                !placed || reduceMotion -> {
                    listState.scrollToItem(focusLine, scrollOffset = 0)
                    placed = true
                }
                // Already on screen, which is the ordinary case of handing over to the next
                // line: its distance is known, so the move can be given the run-up's own
                // duration and curve instead of the list's default spring.
                visible != null -> {
                    val span = scrollLead(rows, activeRow).toInt()
                    listState.animateScrollBy(
                        value = visible.offset.toFloat(),
                        animationSpec = tween(durationMillis = span, easing = LYRIC_EASING),
                    )
                }
                // Somewhere off screen — after a seek, or a long instrumental scrolled past.
                else -> listState.animateScrollToItem(focusLine, scrollOffset = 0)
            }
        }
    }

    val layoutDirection = LocalLayoutDirection.current
    val density = LocalDensity.current
    LazyColumn(
        state = listState,
        modifier = modifier
            .nestedScroll(keepScroll)
            .fadingEdges(),
        // Each row carries GLOW_ROOM of its own inset for the halo, so the list hands that
        // much back — otherwise the lines would sit a glow's width further apart and further in.
        contentPadding = PaddingValues(
            start = (Immersive.Gutter + contentPadding.calculateStartPadding(layoutDirection) - GLOW_ROOM)
                .coerceAtLeast(0.dp),
            top = contentPadding.calculateTopPadding() + 40.dp - GLOW_ROOM,
            end = (Immersive.Gutter + contentPadding.calculateEndPadding(layoutDirection) - GLOW_ROOM)
                .coerceAtLeast(0.dp),
            bottom = contentPadding.calculateBottomPadding() +
                if (isSynced) with(density) { viewportHeight.toDp() } * 0.8f else 40.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(0.dp),
    ) {
        // Keep the same source line anchored if synced lyrics insert an intro gap.
        itemsIndexed(
            rows,
            key = { _, row -> row.sourceIndex },
            contentType = { _, row -> if (row.isGap) "lyric:gap" else "lyric:line" },
        ) { index, row ->
            PanelRow(
                index = index,
                row = row,
                synced = isSynced,
                activeRow = activeRow,
                focusLine = focusLine,
                // Reading to pick lines flattens the stack the way reading by hand does.
                browsing = browsing || selecting,
                reduceMotion = reduceMotion,
                listeningFocus = listeningFocus,
                blurOk = blurOk,
                glowing = blurOk,
                clock = clock,
                noteMeasurer = noteMeasurer,
                translation = translations?.getOrNull(row.sourceIndex)?.trim()?.takeIf { it.isNotEmpty() && !it.equals(row.text.trim(), ignoreCase = true) },
                romanizing = romanizing,
                duet = duet,
                lineNumber = lineOrdinals.getOrElse(index) { 0 },
                lineCount = lineCount,
                onNote = notes[index]?.let { n -> { noteOpen = n } },
                // A line Genius explains opens its note; any other starts picking lines to share.
                onHold = if (selecting) null else notes[index]?.let { n ->
                    {
                        haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                        noteOpen = n
                    }
                } ?: row.sourceIndex.takeIf { it >= 0 && !row.isGap }?.let { line ->
                    {
                        haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                        vm.startSelecting(line)
                    }
                },
                selected = picked?.let { row.sourceIndex in it } == true,
                onPick = if (selecting && !row.isGap && row.sourceIndex >= 0) ({
                    if (!vm.pick(row.sourceIndex)) com.music.spotui.ui.feedback.Feedback.show(context, context.getString(R.string.lyrics_select_max, LyricsViewModel.MAX_SHARED_LINES))
                }) else null,
                onSeek = { timeMs ->
                    if (selecting) return@PanelRow
                    browsing = false
                    SongPlayer.logLyricJump(timeMs)
                    SongPlayer.seekTo(timeMs)
                    SongPlayer.play()
                },
            )
        }
    }
    AnimatedVisibility(
        visible = isSynced && browsing && !selecting,
        modifier = Modifier.align(Alignment.BottomCenter),
        enter = footBarEnter(reduceMotion),
        exit = footBarExit(reduceMotion),
    ) {
        ImmersiveButton(
            text = stringResource(R.string.player_lyrics_resume),
            onClick = { Haptics.click(); browsing = false },
            shape = CircleShape,
            modifier = Modifier.padding(contentPadding).padding(horizontal = Immersive.Gutter, vertical = 8.dp),
        )
    }
}

private const val BLUR_SWITCH_MS = 200

/** Lyrics coming up in place of their placeholder. */
private const val LYRICS_ARRIVE_MS = 240

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PanelRow(
    index: Int,
    row: PanelLine,
    synced: Boolean,
    activeRow: Int,
    focusLine: Int,
    browsing: Boolean,
    reduceMotion: Boolean,
    listeningFocus: Boolean,
    blurOk: Boolean,
    glowing: Boolean,
    clock: MutableLongState,
    noteMeasurer: TextMeasurer,
    /** The line in the reader's language, shown small under it; null when there is none. */
    translation: String?,
    /** The romanization under the line is shown (the row has one to show: see [PanelLine.romanization]). */
    romanizing: Boolean,
    /** The song has two singers: see [endLane]. */
    duet: Boolean,
    /** This line's place among the song's sung lines (1-based), and how many there are; 0 for a break. */
    lineNumber: Int,
    lineCount: Int,
    /** Opens the Genius note on this line; null when Genius has none. */
    onNote: (() -> Unit)?,
    onHold: (() -> Unit)?,
    /** Picked to be shared: the row sits on a soft pill. */
    selected: Boolean,
    /** Set while lines are being picked: a tap selects this row instead of seeking. */
    onPick: (() -> Unit)?,
    onSeek: (Long) -> Unit,
) {
    if (!synced && row.isGap) {
        Spacer(Modifier.height(14.dp))
        return
    }

    // Off the line being sung, not off the line the panel is heading for. Brightness is what
    // says "these are the words right now", so it cannot run ahead of them.
    val offset = if (activeRow < 0) 0 else index - activeRow
    val isActive = synced && index == activeRow
    // Symmetric either side of the playing line, and shallow: the two rows around it stay
    // readable, and everything past that recedes to the same floor rather than fading to nothing.
    val step = abs(offset).coerceAtMost(LINE_FALLOFF_ALPHA.lastIndex)
    // Blur follows the line switch (focusLine), not the first word's start: the new line
    // clears and the old one blurs back in the same short tween. Reduce motion drops blur.
    val focusStep = (if (focusLine < 0) 0 else abs(index - focusLine))
        .coerceAtMost(LINE_FALLOFF_BLUR.lastIndex)
    // Fade and blur surrounding rows as they settle. The playing row is clear immediately,
    // including after a seek, instead of spending its first syllable blurred or dim.
    val blur = animateDpAsState(
        targetValue = when {
            !synced || !blurOk || listeningFocus || browsing || isActive || index == focusLine -> 0.dp
            else -> LINE_FALLOFF_BLUR[focusStep]
        },
        animationSpec = if (reduceMotion || isActive) androidx.compose.animation.core.snap() else tween(BLUR_SWITCH_MS, easing = LYRIC_EASING),
        label = "lyricBlur",
    )
    val lineAlpha = animateFloatAsState(
        targetValue = when {
            !synced -> 0.95f
            isActive || selected -> 1f
            // Reading by hand is not following along: the stack flattens to one brightness.
            browsing -> BROWSING_ALPHA
            listeningFocus -> LyricsListeningFocus.rowAlpha(activeRow, index, selected)
            else -> LINE_FALLOFF_ALPHA[step].coerceAtLeast(0.70f)
        },
        animationSpec = if (reduceMotion || isActive || listeningFocus) androidx.compose.animation.core.snap() else tween(LYRIC_SETTLE_MS, easing = LYRIC_EASING),
        label = "lyricAlpha",
    )

    if (row.isGap) {
        GapRow(row, clock, isActive, blur, lineAlpha, reduceMotion, onSeek)
        return
    }

    val cinematicSize = LocalCinematicLyrics.current
    val style = if (synced && cinematicSize != androidx.compose.ui.unit.TextUnit.Unspecified) {
        Immersive.Lyric.copy(fontSize = cinematicSize, lineHeight = cinematicSize * 1.13f)
    } else if (synced) {
        Immersive.Lyric
    } else {
        Immersive.Lyric.copy(fontSize = 26.sp, lineHeight = 33.sp)
    }
    // "Hide the original line" (the translate sheet): with a translation under the line, it stands
    // in the line's own place — same type, same light, same tap — rather than beneath it.
    val hideSource = LyricsTranslateDisplay.hideOriginal && translation != null
    val shownLine = if (hideSource) {
        PanelLine(row.timeMs, translation.orEmpty(), false, 0L, SweptLine(row.timeMs, translation.orEmpty()), row.sourceIndex, voice = row.voice)
    } else {
        row
    }
    // What TalkBack says of this line: its words, and how far into the song they are.
    val lineLabel = stringResource(R.string.immersive_lyrics_line_a11y, shownLine.text.trim(), lineNumber, lineCount)
    val lane = endLane(row, duet)
    val lineStyle = remember(style, shownLine.text, lane) { voiceStyle(style, shownLine.text, lane) }
    val sung = offset < 0
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    // Where the finger went down and how wide the row was: a tap plays from the word it hit.
    var pressAt by remember { mutableStateOf(Offset.Zero) }
    var pressWidth by remember { mutableStateOf(0) }
    val density = LocalDensity.current
    // Listening focus already means synced and not browsing/selecting. Requiring the
    // opposite made the Fluid spring unreachable. Scale around the line's existing anchor;
    // never animate its layout, brightness, source timing or scroll target.
    val fluid = listeningFocus && com.music.spotui.ui.look.rememberFluidMotion()
    val restingScale = if (fluid && activeRow >= 0 && !isActive) 0.928f else 1f
    val scale = animateFloatAsState(
        targetValue = when {
            reduceMotion -> 1f
            listeningFocus -> if (fluid && pressed) restingScale * PRESSED_SCALE else restingScale
            pressed -> PRESSED_SCALE
            isActive || !synced -> 1f
            else -> INACTIVE_SCALE
        },
        animationSpec = when {
            reduceMotion -> androidx.compose.animation.core.snap()
            fluid -> androidx.compose.animation.core.spring(
                dampingRatio = 1f, stiffness = if (pressed) 1250f else 420f, visibilityThreshold = 0.0005f,
            )
            else -> tween(durationMillis = if (pressed) 120 else LYRIC_SETTLE_MS, easing = LYRIC_EASING)
        },
        label = "lyricScale",
    )
    // The bloom on the line being sung fades in and out with the line rather than switching.
    val glow by animateFloatAsState(
        targetValue = if (isActive && glowing && !listeningFocus) GLOW_ALPHA else 0f,
        animationSpec = if (reduceMotion) androidx.compose.animation.core.snap() else tween(durationMillis = 420),
        label = "lyricGlow",
    )
    val pickedFill by animateColorAsState(
        // The line under the finger: a lift of the page's own ink, so it reads in either appearance.
        if (selected) Immersive.Text.copy(alpha = 0.16f) else Color.Transparent,
        if (reduceMotion) androidx.compose.animation.core.snap() else tween(180), label = "lyricPicked",
    )
    val shape = Modifier
        .fillMaxWidth()
        .graphicsLayer {
            scaleX = scale.value
            scaleY = scale.value
            // Anchored to the left edge (the right one for the second singer), so the words don't
            // slide sideways under the highlight.
            transformOrigin = TransformOrigin(if (lane == true) 1f else 0f, 0.5f)
            alpha = lineAlpha.value
            // What Modifier.blur does, with its radius read here instead of at composition.
            val radius = blur.value.toPx()
            renderEffect = if (radius > 0f) BlurEffect(radius, radius, TileMode.Decal) else null
        }
        .clip(RoundedCornerShape(10.dp))
        .background(pickedFill)
        .then(if (onNote != null) Modifier.drawWithCache {
            // Genius explains this line: each row of its words sits on a faint pill, as Genius
            // marks the lines it explains. Drawn behind the words, inside the row, so the sweep
            // and the glow are untouched and the pill dims and blurs with its line.
            val text = measureNoteLine(noteMeasurer, row.text, lineStyle, size.width.toInt(), GLOW_ROOM.roundToPx())
            val room = GLOW_ROOM.toPx()
            val padH = NOTE_PILL_PAD_H.toPx()
            val inset = NOTE_PILL_INSET.toPx()
            val radius = CornerRadius(NOTE_PILL_RADIUS.toPx())
            val pills = (0 until text.lineCount).mapNotNull { i ->
                val left = text.getLineLeft(i)
                val right = text.getLineRight(i)
                if (right - left < 1f) null
                else Rect(room + left - padH, room + text.getLineTop(i) + inset, room + right + padH, room + text.getLineBottom(i) - inset)
            }
            onDrawBehind {
                pills.forEach { r -> drawRoundRect(NOTE_PILL_COLOR, r.topLeft, r.size, radius) }
            }
        } else Modifier)
        .secondaryClick(onHold)
        .lastPress { at, size -> pressAt = at; pressWidth = size.width }
        .combinedClickable(
            enabled = synced || onHold != null || onPick != null, interactionSource = interaction, indication = com.music.spotui.ui.components.FocusOnlyIndication,
            onLongClick = onHold,
            onClick = {
                if (onPick != null) onPick()
                else if (synced) {
                    if (hideSource) onSeek(row.timeMs) else {
                        val room = with(density) { GLOW_ROOM.roundToPx() }
                        val laid = measureNoteLine(noteMeasurer, shownLine.text, lineStyle, pressWidth, room)
                        onSeek(tapTime(shownLine.swept, laid, pressAt - Offset(room.toFloat(), room.toFloat())))
                    }
                }
            },
        )
        // Read in place of the words: a line is a button with a name and a place, not announced twice.
        .clearAndSetSemantics {
            contentDescription = lineLabel
            role = Role.Button
            if (synced || onPick != null) {
                onClick {
                    if (onPick != null) onPick()
                    else onSeek(row.timeMs)
                    true
                }
            }
            if (onHold != null) {
                onLongClick { onHold(); true }
            }
        }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Column(shape) {
            NoteLayout(
                text = shownLine.text,
                style = lineStyle,
                measurer = noteMeasurer,
                onNote = onNote,
            ) {
                PanelVoice(
                    row = shownLine,
                    clock = clock,
                    style = lineStyle,
                    isActive = isActive,
                    sung = sung,
                    synced = synced,
                    browsing = browsing,
                    glowAlpha = glow,
                    rise = !listeningFocus,
                    room = GLOW_ROOM,
                    lane = lane,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            // Under the words, smaller and dimmer, and they take the row's blur and brightness with
            // them: the backing vocals, then the romanization, then the translation. The romanization
            // in italics and the translation a little apart: one says how the line sounds, the other
            // what it means.
            val romanized = row.romanization.takeIf { romanizing && !hideSource }
            if (row.background != null && !hideSource) {
                PanelBackground(
                    row = row, clock = clock, style = secondaryStyle(BACKGROUND_STYLE, lane),
                    isActive = isActive, sung = sung, synced = synced, lane = lane,
                    modifier = Modifier.fillMaxWidth().padding(start = GLOW_ROOM, end = GLOW_ROOM, bottom = if (romanized != null || translation != null) 4.dp else GLOW_ROOM),
                )
            }
            if (romanized != null) {
                Text(
                    text = romanized,
                    style = secondaryStyle(ROMANIZATION_STYLE, lane),
                    color = Immersive.TextSecondary,
                    modifier = Modifier.fillMaxWidth().padding(start = GLOW_ROOM, end = GLOW_ROOM, bottom = if (translation != null) 10.dp else GLOW_ROOM),
                )
            }
            if (translation != null && !hideSource) {
                Text(
                    text = translation,
                    style = secondaryStyle(TRANSLATION_STYLE, lane),
                    color = Immersive.TextSecondary,
                    modifier = Modifier.fillMaxWidth().padding(start = GLOW_ROOM, end = GLOW_ROOM, bottom = GLOW_ROOM),
                )
            }
        }
    }
}

/** Over the foot of the panel while lines are picked: what to do, then Cancel and Share. */
@Composable
private fun ShareBar(canShare: Boolean, onCancel: () -> Unit, onShare: () -> Unit, modifier: Modifier = Modifier) {
    // The same material as every other bar: the player's own sleeve refracted under it, rather
    // than a near-opaque rectangle sitting on the artwork.
    Column(modifier.fillMaxWidth().immersiveGlassSurface(RoundedCornerShape(26.dp)).padding(12.dp)) {
        Text(
            text = stringResource(R.string.lyrics_select_hint),
            style = Immersive.Caption,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ImmersiveButton(stringResource(R.string.cancel), onCancel, Modifier.weight(1f))
            ImmersiveButton(
                stringResource(R.string.lyrics_fullscreen_chip_label_share), onShare, Modifier.weight(1f),
                icon = Icons.Rounded.Share, filled = true, enabled = canShare,
            )
        }
    }
}

/** A translated line: well below the lyric's 30 sp, so the sung words stay the focus. */
private val TRANSLATION_STYLE: TextStyle
    @Composable get() = Immersive.Lyric.copy(fontSize = 18.sp, lineHeight = 24.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium)

/** A romanized line: a translation's size, in italics as a transliteration is set, so the two never read alike. */
private val ROMANIZATION_STYLE: TextStyle
    @Composable get() = TRANSLATION_STYLE.copy(fontStyle = androidx.compose.ui.text.font.FontStyle.Italic)

/** The backing vocals: a little smaller than a translation, and drawn dimmer still (see [PanelBackground]). */
private val BACKGROUND_STYLE: TextStyle
    @Composable get() = Immersive.Lyric.copy(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium)
private const val BACKGROUND_ALPHA = 0.7f

/** [base] set at the end of the row for the second singer of a duet, at its start otherwise. */
private fun secondaryStyle(base: TextStyle, lane: Boolean?): TextStyle =
    if (lane == true) base.copy(textAlign = TextAlign.Right) else base

// ─── Genius notes on the lines ───────────────────────────────────────────────────────────

private val NOTE_PILL_COLOR: Color get() = Immersive.Text.copy(alpha = 0.09f)
private val NOTE_PILL_PAD_H = 7.dp
private val NOTE_PILL_INSET = 3.dp
private val NOTE_PILL_RADIUS = 12.dp
/** The quote mark after an explained line, and the gap before it. */
private val NOTE_MARK_SIZE = 22.dp
private val NOTE_MARK_GAP = 6.dp
/** What the finger has to hit to open the note: larger than the mark it shows. */
private val NOTE_MARK_TOUCH = 48.dp

/**
 * The line's words laid out as the row lays them out: the row's width less the glow room on
 * each side, left to right. The measurer keeps the result, so the pills and the mark share it.
 */
private fun measureNoteLine(measurer: TextMeasurer, text: String, style: TextStyle, rowWidth: Int, room: Int): TextLayoutResult =
    measurer.measure(
        text = text,
        style = style,
        constraints = Constraints(maxWidth = (rowWidth - room * 2).coerceAtLeast(0)),
        layoutDirection = LayoutDirection.Ltr,
    )

/**
 * A lyric row, and when Genius explains it ([onNote] set) the small quote mark that opens the
 * note: just after the last word, centred on that row of text (before it for right-to-left
 * lines). When the last row of words runs too close to the edge for it, the mark goes on a row of
 * its own under the words rather than over them, so nothing the singing lights is ever covered.
 */
@Composable
private fun NoteLayout(
    text: String,
    style: TextStyle,
    measurer: TextMeasurer,
    onNote: (() -> Unit)?,
    modifier: Modifier = Modifier,
    voice: @Composable () -> Unit,
) {
    Layout(
        modifier = modifier,
        content = {
            voice()
            if (onNote != null) NoteMark(onNote)
        },
    ) { measurables, constraints ->
        val line = measurables[0].measure(constraints)
        val markMeasurable = measurables.getOrNull(1)
        if (markMeasurable == null) {
            return@Layout layout(line.width, line.height) { line.place(0, 0) }
        }
        val mark = markMeasurable.measure(Constraints())
        val room = GLOW_ROOM.roundToPx()
        val laid = measureNoteLine(measurer, text, style, line.width, room)
        val last = (laid.lineCount - 1).coerceAtLeast(0)
        val radius = NOTE_MARK_SIZE.toPx() / 2f
        val lead = NOTE_PILL_PAD_H.toPx() + NOTE_MARK_GAP.toPx() + radius
        val rtl = isRtl(text)
        val inlineX = if (rtl) room + laid.getLineLeft(last) - lead else room + laid.getLineRight(last) + lead
        val fits = if (rtl) inlineX - radius >= 0f else inlineX + radius <= line.width
        val centerX: Float
        val centerY: Float
        val height: Int
        if (fits) {
            centerX = inlineX
            centerY = room + (laid.getLineTop(last) + laid.getLineBottom(last)) / 2f
            height = line.height
        } else {
            centerX = if (rtl) line.width - room - radius else room + radius
            centerY = room + laid.size.height + NOTE_MARK_GAP.toPx() + radius
            height = maxOf(line.height, (centerY + radius + room / 2f).toInt())
        }
        layout(line.width, height) {
            line.place(0, 0)
            mark.place((centerX - mark.width / 2f).toInt(), (centerY - mark.height / 2f).toInt())
        }
    }
}

/** The quote mark itself: a small frosted disc, with a finger-sized target around it. */
@Composable
private fun NoteMark(onOpen: () -> Unit) {
    val label = stringResource(R.string.immersive_genius_note_open)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(NOTE_MARK_TOUCH)
            .clip(CircleShape)
            .immersiveClickable(onClick = onOpen, pressedScale = 0.85f)
            .semantics { contentDescription = label },
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(NOTE_MARK_SIZE)
                .immersiveGlassPlate(CircleShape, fill = Immersive.Text.copy(alpha = 0.16f)),
        ) {
            Icon(
                Icons.Rounded.FormatQuote,
                contentDescription = null,
                tint = Immersive.Text.copy(alpha = 0.9f),
                modifier = Modifier.size(15.dp),
            )
        }
    }
}

private fun isRtl(text: String): Boolean {
    var rtl = 0
    var ltr = 0
    for (ch in text) {
        if (ch.code in 0xFB1D..0xFB4F) return true
        when (Character.getDirectionality(ch)) {
            Character.DIRECTIONALITY_RIGHT_TO_LEFT,
            Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC -> rtl++
            Character.DIRECTIONALITY_LEFT_TO_RIGHT -> ltr++
        }
    }
    return rtl > ltr
}

/**
 * The style with an absolute alignment taken from the line's own text direction, or from its
 * duet [endLane] (true the right edge, false the left) when the song has two singers.
 */
private fun voiceStyle(base: TextStyle, text: String, endLane: Boolean? = null): TextStyle {
    val rtl = isRtl(text)
    return base.copy(
        textAlign = if (endLane ?: rtl) TextAlign.Right else TextAlign.Left,
        textDirection = if (rtl) TextDirection.Rtl else TextDirection.Ltr,
    )
}

/** A finished line's last words closing up as it dims; at once under "reduce motion". */
@Composable
private fun tailSpec(): AnimationSpec<Float> = if (rememberReduceMotion()) snap() else spring()

/**
 * One voice of a row: the whole line lit at once, or swept word by word where the source has
 * word timings.
 */
@Composable
private fun PanelVoice(
    row: PanelLine,
    clock: MutableLongState,
    style: TextStyle,
    isActive: Boolean,
    /** Whether the panel has already left this line behind. */
    sung: Boolean,
    /** Whether the source stamps its lines at all. */
    synced: Boolean,
    browsing: Boolean,
    glowAlpha: Float,
    rise: Boolean,
    room: Dp,
    /** The duet side: see [endLane]. */
    lane: Boolean?,
    modifier: Modifier = Modifier,
) {
    // The row supplies the dimming. Word paint uses the playhead; line-only paint changes
    // at the source onset, without another fade delaying the first syllable.
    val color = Immersive.Text
    if (row.isWordSynced && synced) {
        // Every word-synced line goes through the sweep, not just the playing one — a line
        // already sung is fully revealed and one still to come is not, which falls out of the
        // same arithmetic. Animating the tail lets a finished line close up as it dims away.
        val tail by animateFloatAsState(
            targetValue = if (sung) 1f else if (isActive && !browsing) LyricsListeningFocus.ACTIVE_UNSUNG else LyricsListeningFocus.WAITING_UNSUNG,
            animationSpec = tailSpec(),
            label = "lyricTail",
        )
        SweptLyricLine(
            line = row.swept,
            sourceTimedOnsets = true,
            clock = clock,
            style = style,
            dimAlpha = tail,
            modifier = modifier,
            // Browsing keeps the sweep but skips the bloom: a playback flourish, not a reading aid.
            glowAlpha = if (browsing) 0f else glowAlpha,
            glowRoom = room,
            feather = false,
            rise = rise,
            color = color,
            alignEnd = lane == true,
            laneLocked = lane != null,
        )
    } else {
        // No word timings, so there is no sweep to light the words as they are sung: the line
        // lights whole, the moment it starts, and holds itself back at the same dim a swept
        // line's unsung words sit at until then.
        val lit = if (!synced || sung || isActive) 1f else UNSUNG_ALPHA.coerceAtLeast(LyricsListeningFocus.WAITING_UNSUNG)
        Text(
            text = row.text,
            style = style,
            color = color.copy(alpha = lit),
            modifier = modifier.padding(room),
        )
    }
}

/**
 * The backing vocals under a line: swept word by word where the source times them, else lit
 * whole with their line. Smaller than the words and drawn at [BACKGROUND_ALPHA] of them.
 */
@Composable
private fun PanelBackground(
    row: PanelLine,
    clock: MutableLongState,
    style: TextStyle,
    isActive: Boolean,
    sung: Boolean,
    synced: Boolean,
    lane: Boolean?,
    modifier: Modifier = Modifier,
) {
    val color = if (isActive || !synced) Immersive.Text else Immersive.TextSecondary.copy(alpha = 0.85f)
    val dimmer = modifier.graphicsLayer { alpha = BACKGROUND_ALPHA }
    val swept = row.backgroundSwept
    if (swept != null && synced) {
        val tail by animateFloatAsState(if (sung) 1f else UNSUNG_ALPHA, tailSpec(), label = "lyricBackgroundTail")
        SweptLyricLine(
            line = swept,
            sourceTimedOnsets = true,
            clock = clock, style = style, dimAlpha = tail, modifier = dimmer,
            rise = false, color = color, alignEnd = lane == true, laneLocked = lane != null,
        )
    } else {
        val lit = if (!synced || sung || isActive) 1f else UNSUNG_ALPHA
        Text(text = row.background.orEmpty(), style = style, color = color.copy(alpha = lit), modifier = dimmer)
    }
}

/**
 * A break counts itself out rather than being marked: three dots lighting in turn across the
 * interlude, so a long one reads as time running down. The row itself opens and closes with
 * the break, so the list carries no dead space through the verses either side of it.
 */
@Composable
private fun GapRow(
    row: PanelLine,
    clock: MutableLongState,
    isActive: Boolean,
    blur: State<Dp>,
    lineAlpha: State<Float>,
    reduceMotion: Boolean,
    onSeek: (Long) -> Unit,
) {
    val until = row.untilMs
    // How far through the break the song is, held at 0 before it and 1 after: the dots read
    // the clock only while it is running, so a break that is not playing never redraws.
    val gapFill = remember(row, until, clock) {
        derivedStateOf(structuralEqualityPolicy()) {
            val now = clock.longValue
            when {
                now <= row.timeMs -> 0f
                now >= until -> 1f
                else -> GAP_RUNNING
            }
        }
    }
    val swell by animateFloatAsState(
        targetValue = if (isActive) 1f else 0f,
        animationSpec = if (reduceMotion) androidx.compose.animation.core.snap()
            else tween(durationMillis = if (isActive) 400 else 350, easing = LYRIC_EASING),
        label = "gapSwell",
    )
    val instrumental = stringResource(R.string.immersive_lyrics_instrumental)
    Box(
        contentAlignment = Alignment.CenterStart,
        modifier = Modifier
            .height((GAP_ROW_HEIGHT + GAP_ROW_SPACING) * swell)
            .clipToBounds(),
    ) {
        Box(
            modifier = Modifier
                // Its own layer, outside the clip and the grow below: the dots blur at the full
                // radius and the blur bleeds past the rounded rect, as a sung line's does.
                .graphicsLayer {
                    val radius = blur.value.toPx()
                    renderEffect = if (radius > 0f) BlurEffect(radius, radius, TileMode.Decal) else null
                }
                .clip(RoundedCornerShape(10.dp))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = com.music.spotui.ui.components.FocusOnlyIndication,
                    role = Role.Button,
                ) {
                    onSeek(row.timeMs)
                }
                // Matches the inset every sung line carries, so the rhythm of the list doesn't
                // break at a break.
                .padding(GLOW_ROOM)
                .size(width = GAP_DOT_SIZE * 3 + GAP_DOT_GAP * 2, height = GAP_DOT_SIZE)
                .graphicsLayer {
                    val grow = GAP_REST_SCALE + (1f - GAP_REST_SCALE) * swell
                    scaleX = grow
                    scaleY = grow
                    transformOrigin = TransformOrigin(0f, 0.5f)
                    alpha = lineAlpha.value * swell
                }
                .drawBehind {
                    val span = (until - row.timeMs).coerceAtLeast(1L)
                    val through = gapFill.value.takeUnless { it == GAP_RUNNING }
                        ?: ((clock.longValue - row.timeMs).toFloat() / span).coerceIn(0f, 1f)
                    val radius = GAP_DOT_SIZE.toPx() / 2f
                    val stride = (GAP_DOT_SIZE + GAP_DOT_GAP).toPx()
                    repeat(GAP_DOTS) { dot ->
                        // Each dot owns its share of the break and fills across it.
                        val lit = (through * GAP_DOTS - dot).coerceIn(0f, 1f)
                        drawCircle(
                            color = Immersive.Text.copy(alpha = GAP_DOT_REST + (1f - GAP_DOT_REST) * lit),
                            radius = radius,
                            center = Offset(radius + dot * stride, size.height / 2f),
                        )
                    }
                }
                .semantics { contentDescription = instrumental },
        )
    }
}

// ─── Loading skeleton ────────────────────────────────────────────────────────────────────

/**
 * The shape of the page the lyrics are going to fill: one entry per line of the song, and one
 * number per row that line wraps to. Text is blocks with ragged bottoms.
 */
private val SKELETON_BLOCKS = listOf(
    floatArrayOf(0.97f, 0.54f),
    floatArrayOf(0.92f, 0.99f, 0.41f),
    floatArrayOf(0.68f),
    floatArrayOf(0.95f, 0.73f),
    floatArrayOf(0.89f, 0.96f, 0.37f),
)
private val SKELETON_BAR = 26.dp
private val SKELETON_LEADING = 15.dp
private val SKELETON_BLOCK_GAP = 35.dp
private const val SKELETON_PERIOD_MS = 1_400

@Composable
private fun LyricsSkeleton(modifier: Modifier = Modifier) {
    // Under "reduce motion" the band stays off the bars: flat placeholders, nothing endless running.
    val sweep = if (rememberReduceMotion()) null else rememberInfiniteTransition(label = "lyricsSkeleton").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(SKELETON_PERIOD_MS, easing = LinearEasing)),
        label = "sweep",
    )
    BoxWithConstraints(modifier.padding(top = 40.dp)) {
        // Every bar sweeps against the width of the column rather than its own, so one band
        // crosses the whole page.
        val column = maxWidth
        Column(verticalArrangement = Arrangement.spacedBy(SKELETON_BLOCK_GAP)) {
            SKELETON_BLOCKS.forEach { rows ->
                Column(verticalArrangement = Arrangement.spacedBy(SKELETON_LEADING)) {
                    rows.forEach { fraction ->
                        Box(
                            Modifier
                                .fillMaxWidth(fraction)
                                .height(SKELETON_BAR)
                                .clip(RoundedCornerShape(4.dp))
                                // Read in the draw block, not the body: all any bar needs per
                                // frame is a fresh gradient.
                                .drawWithCache {
                                    val full = column.toPx()
                                    val band = full * 0.45f
                                    val startX = -band + (sweep?.value ?: 0f) * (full + band * 2)
                                    val brush = Brush.horizontalGradient(
                                        colors = listOf(
                                            Immersive.Text.copy(alpha = 0.10f),
                                            Immersive.Text.copy(alpha = 0.26f),
                                            Immersive.Text.copy(alpha = 0.10f),
                                        ),
                                        startX = startX,
                                        endX = startX + band,
                                    )
                                    onDrawBehind { drawRect(brush) }
                                },
                        )
                    }
                }
            }
        }
    }
}
