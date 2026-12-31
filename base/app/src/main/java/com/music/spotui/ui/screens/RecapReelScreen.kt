package com.music.spotui.ui.screens

import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import com.music.spotui.ui.components.safeTopPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.myspoti.engine.R
import com.music.spotui.data.local.ListenHistory
import com.music.spotui.data.local.Milestone
import com.music.spotui.data.local.MilestoneKind
import com.music.spotui.data.local.RecapCard
import com.music.spotui.data.local.RecapPeriod
import com.music.spotui.data.local.RecapStats
import com.music.spotui.ui.components.RecapMedia
import com.music.spotui.ui.components.ReelMovie
import com.music.spotui.ui.components.ShareCard
import com.music.spotui.ui.theme.AppAccent
import com.music.spotui.ui.theme.AppBackground
import com.music.spotui.ui.theme.AppMuted
import com.music.spotui.ui.theme.AppText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val CARD_MS = 6_000
private const val WORDMARK = "Spotless"

/**
 * The recap as a reel: one full-screen card per highlight — the minutes, the song, the artist, the
 * album, the streak, a milestone, what was playing a year ago — tapped through like a story, and
 * shareable as the card on screen or as a short video of all of them.
 *
 * The card is Compose, and it is captured by its own graphics layer: the image handed out is what
 * the screen drew, not a second renderer that could drift from it.
 */
@Composable
internal fun RecapReel(
    stats: RecapStats,
    covers: ReelCovers,
    onClose: () -> Unit,
    /**
     * The Immersive look's reel: holding a card (or Pause) stops the clock, each card stays its full
     * time whatever the phone's animation speed, and with animations removed none moves on by itself.
     */
    story: Boolean = false,
) {
    val cards = stats.cards
    var index by remember { mutableIntStateOf(0) }
    val layer = rememberGraphicsLayer()
    val progress = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var busy by remember { mutableStateOf(false) }
    var rendering by remember { mutableStateOf(0f) }

    fun toast(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()

    // Read through the state: the covers land after the timer has started.
    val coversReady by rememberUpdatedState(covers.ready)
    val still = com.music.spotui.ui.look.rememberReduceMotion()
    var held by remember { mutableStateOf(false) }
    var paused by remember { mutableStateOf(false) }
    LaunchedEffect(index, story, still) {
        if (story) {
            progress.snapTo(if (still) 1f else 0f)
            if (still) return@LaunchedEffect
            // Counted in real time: an animation used as the timer ends at once when the phone's
            // animation speed is off, and the cards then flashed past to the last one.
            var spent = 0L
            var last = withFrameNanos { it }
            while (spent < CARD_MS * 1_000_000L) {
                if (held || paused || busy || !coversReady) {
                    snapshotFlow { held || paused || busy || !coversReady }.first { !it }
                    last = withFrameNanos { it }
                    continue
                }
                val now = withFrameNanos { it }
                spent += now - last
                last = now
                progress.snapTo((spent / (CARD_MS * 1_000_000f)).coerceIn(0f, 1f))
            }
            if (index < cards.lastIndex) index++
            return@LaunchedEffect
        }
        progress.snapTo(0f)
        progress.animateTo(1f, tween(CARD_MS, easing = LinearEasing))
        if (index < cards.lastIndex) index++ else progress.snapTo(1f)
    }

    /** The card as drawn, for the file the share sheet or the gallery gets. */
    suspend fun capture(): Bitmap {
        withFrameNanos { }
        return layer.toImageBitmap().asAndroidBitmap()
    }

    /**
     * Every card, drawn one after another and kept: the card on screen is stepped, so a frame is
     * only ever captured from the layer that just drew it.
     */
    suspend fun captureAll(): List<Bitmap> {
        val back = index
        val out = ArrayList<Bitmap>(cards.size)
        for (i in cards.indices) {
            index = i
            repeat(3) { withFrameNanos { } }
            out += layer.toImageBitmap().asAndroidBitmap()
        }
        index = back
        return out
    }

    fun stamp(): String = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())

    Box(Modifier.fillMaxSize().background(AppBackground)) {
        Box(
            Modifier.fillMaxSize().drawWithContent {
                layer.record { this@drawWithContent.drawContent() }
                drawLayer(layer)
            },
        ) {
            val card = cards.getOrElse(index) { RecapCard.CLOSING }
            StoryCard(stats, card, covers.bitmaps, Modifier.fillMaxSize().safeTopPadding())
            // Tap to move on, the way a story does: the right side next, the left back.
            if (story) Row(Modifier.fillMaxSize()) {
                val back = { index = (index - 1).coerceAtLeast(0) }
                val next: () -> Unit = { if (index < cards.lastIndex) index++ else onClose() }
                Box(Modifier.weight(0.3f).fillMaxHeight().storyZone(stringResource(R.string.browse_reel_previous), { held = it }, back))
                Box(Modifier.weight(0.7f).fillMaxHeight().storyZone(stringResource(R.string.browse_reel_next), { held = it }, next))
            } else Row(Modifier.fillMaxSize()) {
                Box(Modifier.weight(0.3f).fillMaxHeight().clickable { index = (index - 1).coerceAtLeast(0) })
                Box(Modifier.weight(0.7f).fillMaxHeight().clickable { if (index < cards.lastIndex) index++ else onClose() })
            }
            Column(Modifier.fillMaxSize().align(Alignment.TopCenter)) {
                Segments(cards.size, index, progress.value)
            }
        }

        // The controls sit above the card, and out of the layer, so they are never in a shared image.
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().safeTopPadding().padding(12.dp),
        ) {
            if (story && !still) Icon(
                if (paused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                contentDescription = stringResource(if (paused) R.string.immersive_player_play else R.string.immersive_player_pause),
                tint = Color.White,
                modifier = Modifier.size(48.dp).padding(4.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.35f)).clickable { paused = !paused }.padding(8.dp),
            )
            Spacer(Modifier.weight(1f))
            Icon(
                Icons.Filled.Close,
                contentDescription = stringResource(R.string.recap2_reel_close),
                tint = Color.White,
                modifier = (if (story) Modifier.size(48.dp).padding(4.dp) else Modifier.size(40.dp))
                    .clip(CircleShape).background(Color.Black.copy(alpha = 0.35f)).clickable(onClick = onClose).padding(8.dp),
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .then(if (story) Modifier.navigationBarsPadding() else Modifier).padding(horizontal = 16.dp, vertical = 26.dp),
        ) {
            ActionButton(Icons.Filled.Download, stringResource(R.string.recap2_reel_save_image), enabled = !busy && covers.ready) {
                scope.launch {
                    // The capture reads the layer that was just drawn, so it stays on the main thread;
                    // only the write to the gallery goes off it.
                    val card = capture()
                    val ok = withContext(Dispatchers.IO) { RecapMedia.saveImage(context, card, "spotless_recap_${stamp()}.png") }
                    toast(context.getString(if (ok) R.string.recap2_reel_saved else R.string.recap2_reel_save_failed))
                }
            }
            ActionButton(Icons.Filled.Movie, stringResource(R.string.recap2_reel_video), enabled = !busy && covers.ready) {
                busy = true
                scope.launch {
                    val frames = captureAll()
                    val made = withContext(Dispatchers.IO) {
                        val file = File(context.cacheDir, "shared/spotless_reel.mp4").apply { parentFile?.mkdirs() }
                        if (file.exists()) file.delete()
                        if (ReelMovie.encode(frames, file) { rendering = it }) {
                            RecapMedia.saveVideo(context, file, "spotless_recap_${stamp()}.mp4")
                        } else {
                            false
                        }
                    }
                    busy = false
                    if (!made) toast(context.getString(R.string.recap2_reel_video_failed))
                }
            }
            ActionButton(Icons.Filled.Share, stringResource(R.string.recap2_reel_share), enabled = !busy && covers.ready) {
                scope.launch {
                    val card = capture()
                    val file = withContext(Dispatchers.IO) {
                        runCatching { ShareCard.write(context, card, "spotless_recap_card.png") }.getOrNull()
                    }
                    if (file == null) toast(context.getString(R.string.recap2_reel_share_failed))
                    else ShareCard.handOff(context, file, context.getString(R.string.recap2_reel_chooser))
                }
            }
        }

        if (busy) Rendering(rendering)
        if (!covers.ready) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)), contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.recap2_reel_preparing), color = AppText, fontSize = 14.sp)
        }
    }
}

/** One side of a story: a tap moves, a hold stops the clock until the finger lifts, and TalkBack hears what it does. */
private fun Modifier.storyZone(label: String, onHold: (Boolean) -> Unit, onTap: () -> Unit): Modifier = this
    .semantics {
        contentDescription = label
        role = Role.Button
        onClick { onTap(); true }
    }
    .pointerInput(Unit) {
        detectTapGestures(
            onPress = {
                onHold(true)
                try { tryAwaitRelease() } finally { onHold(false) }
            },
            // Taken, so letting go after a hold does not also turn the card.
            onLongPress = {},
            onTap = { onTap() },
        )
    }

/** The story's progress: one segment a card, the one on screen filling as its seconds run out. */
@Composable
private fun Segments(count: Int, index: Int, progress: Float) {
    Row(Modifier.safeTopPadding().fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        repeat(count) { i ->
            val fill = when {
                i < index -> 1f
                i > index -> 0f
                else -> progress
            }
            Box(Modifier.weight(1f).height(2.dp).clip(RoundedCornerShape(1.dp)).background(Color.White.copy(alpha = 0.28f))) {
                Box(Modifier.fillMaxWidth(fill).fillMaxHeight().background(Color.White))
            }
        }
    }
}

@Composable
private fun ActionButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(Color.Black.copy(alpha = 0.45f))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp),
    ) {
        Icon(icon, contentDescription = null, tint = AppText, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, color = AppText, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
private fun Rendering(progress: Float) {
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.72f)), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(stringResource(R.string.recap2_reel_rendering), color = AppText, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(10.dp))
            Box(Modifier.width(180.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = 0.2f))) {
                Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).fillMaxHeight().background(AppAccent))
            }
        }
    }
}

/** One card: the accent's tint at the top, the period, the one figure it is about, and the mark. */
@Composable
internal fun StoryCard(stats: RecapStats, card: RecapCard, covers: Map<String, Bitmap?>, modifier: Modifier = Modifier) {
    Column(
        modifier.background(
            Brush.verticalGradient(
                0f to AppAccent.copy(alpha = 0.30f),
                0.42f to AppBackground,
                1f to AppBackground,
            ),
        ).padding(horizontal = 26.dp, vertical = 18.dp),
    ) {
        Spacer(Modifier.height(46.dp))
        // The period at the top of every card, as a story's header: which stretch of listening this is.
        Text(
            if (card == RecapCard.CLOSING) WORDMARK else period(stats),
            color = AppMuted, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp, maxLines = 1,
        )
        Spacer(Modifier.weight(1f))
        when (card) {
            RecapCard.MINUTES -> MinutesCard(stats)
            RecapCard.TRACK -> TrackCard(stats, covers)
            RecapCard.ARTIST -> ArtistCard(stats, covers)
            RecapCard.ALBUM -> AlbumCard(stats, covers)
            RecapCard.STREAK -> StreakCard(stats)
            RecapCard.MILESTONE -> MilestoneCard(stats)
            RecapCard.THROWBACK -> ThrowbackCard(stats, covers)
            RecapCard.CLOSING -> ClosingCard(stats)
        }
        Spacer(Modifier.weight(1f))
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(bottom = 76.dp)) {
            Text(WORDMARK, color = AppMuted, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
        }
    }
}

@Composable
private fun MinutesCard(stats: RecapStats) {
    Figure(stats.minutes, unit = stringResource(R.string.recap2_reel_minutes_title))
    Spacer(Modifier.height(14.dp))
    Text(
        pluralStringResource(R.plurals.browse_across_listens, stats.listens, stats.listens, period(stats)),
        color = AppMuted, fontSize = 15.sp,
    )
}

/** The one figure a card is about, in type that shrinks for a number long enough to need it. */
@Composable
private fun Figure(value: Long, unit: String) {
    val size = when {
        value >= 100_000 -> 68.sp
        value >= 10_000 -> 80.sp
        value >= 1_000 -> 92.sp
        else -> 104.sp
    }
    Text(num(value), color = AppText, fontSize = size, fontWeight = FontWeight.Bold, maxLines = 1)
    Text(unit, color = AppAccent, fontSize = 24.sp, fontWeight = FontWeight.Bold, maxLines = 2)
}

@Composable
private fun TrackCard(stats: RecapStats, covers: Map<String, Bitmap?>) {
    val track = stats.topTracks.firstOrNull()
    Label(stringResource(R.string.recap2_reel_track))
    Art(covers[track?.cover], round = false)
    TitleAndArtist(track?.name ?: "", track?.subtitle ?: "")
    Played(track?.count ?: 0)
}

@Composable
private fun ArtistCard(stats: RecapStats, covers: Map<String, Bitmap?>) {
    val artist = stats.topArtists.firstOrNull()
    Label(stringResource(R.string.recap2_reel_artist))
    Art(covers[artist?.cover], round = true)
    TitleAndArtist(artist?.name ?: "", "")
    Played(artist?.count ?: 0)
}

@Composable
private fun AlbumCard(stats: RecapStats, covers: Map<String, Bitmap?>) {
    val album = stats.topAlbums.firstOrNull()
    Label(stringResource(R.string.recap2_reel_album))
    Art(covers[album?.cover], round = false)
    TitleAndArtist(album?.name ?: "", album?.subtitle ?: "")
    Played(album?.count ?: 0)
}

@Composable
private fun StreakCard(stats: RecapStats) {
    val shown = if (stats.streak.current > 0) stats.streak.current else stats.streak.longest
    Figure(shown.toLong(), unit = stringResource(R.string.recap2_reel_streak))
    Spacer(Modifier.height(14.dp))
    Text(pluralStringResource(R.plurals.browse_longest_run, stats.streak.longest, stats.streak.longest), color = AppMuted, fontSize = 15.sp)
    Text(stringResource(R.string.recap2_reel_streak_freeze_detail), color = AppMuted, fontSize = 15.sp)
}

@Composable
private fun MilestoneCard(stats: RecapStats) {
    val milestone = stats.milestone ?: return
    Figure(milestone.value, unit = milestoneLabel(milestone))
    stats.nextMilestone?.let {
        Spacer(Modifier.height(14.dp))
        Text(stringResource(R.string.recap2_next_milestone, milestoneLabel(it)), color = AppMuted, fontSize = 15.sp, maxLines = 2)
    }
}

@Composable
private fun ThrowbackCard(stats: RecapStats, covers: Map<String, Bitmap?>) {
    val memory = stats.memories.maxByOrNull { it.monthsAgo } ?: return
    Label(stringResource(R.string.recap2_reel_throwback))
    Art(covers[memory.top?.cover], round = false)
    TitleAndArtist(memory.top?.name ?: "", memory.top?.subtitle ?: "")
    Text(
        stringResource(R.string.recap2_memory_detail, memory.minutes, memory.listens),
        color = AppAccent, fontSize = 16.sp, fontWeight = FontWeight.Bold,
    )
}

@Composable
private fun ClosingCard(stats: RecapStats) {
    Text(
        stringResource(R.string.recap2_reel_closing_title, period(stats)),
        color = AppText, fontSize = 40.sp, fontWeight = FontWeight.Bold, lineHeight = 44.sp, maxLines = 3,
    )
    Spacer(Modifier.height(14.dp))
    Text(stringResource(R.string.recap2_reel_closing_detail), color = AppMuted, fontSize = 15.sp)
}

@Composable
private fun Art(cover: Bitmap?, round: Boolean) {
    val shape = if (round) CircleShape else RoundedCornerShape(10.dp)
    Box(Modifier.size(220.dp).clip(shape).background(Color.White.copy(alpha = 0.10f))) {
        if (cover != null) {
            Image(bitmap = cover.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
    }
    Spacer(Modifier.height(20.dp))
}

@Composable
private fun TitleAndArtist(title: String, subtitle: String) {
    Text(
        title, color = AppText, fontSize = 34.sp, fontWeight = FontWeight.Bold, maxLines = 3,
        lineHeight = 38.sp, overflow = TextOverflow.Ellipsis,
    )
    if (subtitle.isNotBlank()) {
        Spacer(Modifier.height(6.dp))
        Text(subtitle, color = AppMuted, fontSize = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
    Spacer(Modifier.height(12.dp))
}

@Composable
private fun Played(count: Int) {
    if (count > 0) Text(pluralStringResource(R.plurals.browse_plays, count, count), color = AppAccent, fontSize = 16.sp, fontWeight = FontWeight.Bold)
}

// ---------------------------------------------------------------- words

/** What a card is, in the accent, just above the thing it is about. */
@Composable
private fun Label(text: String) {
    Text(text.uppercase(Locale.getDefault()), color = AppAccent, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
    Spacer(Modifier.height(14.dp))
}

/** "December 2026", "2026" or "All time", as the card and the dashboard write it. */
@Composable
internal fun period(stats: RecapStats): String = when (stats.period) {
    RecapPeriod.MONTH -> monthName(stats.startMs) + " " + stats.year
    RecapPeriod.YEAR -> stats.year.toString()
    RecapPeriod.ALL -> stringResource(R.string.recap2_all_time)
}

internal fun monthName(ms: Long): String =
    runCatching { SimpleDateFormat("LLLL", Locale.getDefault()).format(Date(ms)) }.getOrDefault("")

@Composable
internal fun milestoneLabel(milestone: Milestone): String {
    val value = num(milestone.value)
    return when (milestone.kind) {
        MilestoneKind.MINUTES -> stringResource(R.string.recap2_milestone_minutes, value)
        MilestoneKind.LISTENS -> stringResource(R.string.recap2_milestone_listens, value)
        MilestoneKind.ARTISTS -> stringResource(R.string.recap2_milestone_artists, value)
        MilestoneKind.STREAK -> stringResource(R.string.recap2_milestone_streak, value)
        MilestoneKind.YEARS -> stringResource(R.string.recap2_milestone_years, value)
    }
}

internal fun num(value: Long): String = NumberFormat.getIntegerInstance(Locale.getDefault()).format(value)

/** The art a reel needs, and whether it has arrived: a card is only worth capturing once it has. */
internal data class ReelCovers(val ready: Boolean, val bitmaps: Map<String, Bitmap?>)

/**
 * The covers a reel needs, fetched before it opens so every card — and every frame of the video —
 * is drawn with its art in place rather than a grey box that filled in a moment later.
 */
@Composable
internal fun rememberCovers(stats: RecapStats): ReelCovers {
    val urls = remember(stats) {
        buildList {
            stats.topTracks.firstOrNull()?.cover?.let(::add)
            stats.topArtists.firstOrNull()?.cover?.let(::add)
            stats.topAlbums.firstOrNull()?.cover?.let(::add)
            stats.memories.maxByOrNull { it.monthsAgo }?.top?.cover?.let(::add)
        }.filter { it.isNotBlank() }.distinct()
    }
    val app = LocalContext.current.applicationContext
    val loaded by produceState<ReelCovers?>(null, urls) {
        value = ReelCovers(
            ready = false,
            bitmaps = withContext(Dispatchers.IO) {
                urls.associateWith { runCatching { ShareCard.loadCover(app, it) }.getOrNull() }
            },
        ).let { it.copy(ready = true) }
    }
    return loaded ?: ReelCovers(ready = urls.isEmpty(), bitmaps = emptyMap())
}
