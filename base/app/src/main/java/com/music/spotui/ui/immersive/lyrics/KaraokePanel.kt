package com.music.spotui.ui.immersive.lyrics

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.myspoti.engine.R
import com.music.spotui.audio.karaoke.KaraokeLyrics
import com.music.spotui.audio.karaoke.LyricTimingEditor
import com.music.spotui.audio.karaoke.ScoreLine
import com.music.spotui.data.entity.Lyrics
import com.music.spotui.di.Graph
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.components.immersiveClickable
import com.music.spotui.ui.immersive.shell.immersiveGlassPlate
import com.music.spotui.ui.immersive.shell.immersiveGlassSurface
import com.music.spotui.ui.look.rememberReduceMotion
import kotlin.math.floor

/**
 * The karaoke stage: one line at a time, oversized, its words lit from left to right as they are
 * sung, the line after it ghosted underneath, and a bar under the line showing how far through it
 * the singing is. A duet is split by singer — the first on the left in the accent colour, the
 * second on the right in a cool one.
 *
 * Where the source timed the words they are followed as they come; where it timed only the lines,
 * the model spreads the line between its words by character weight and the stage says so under
 * the lyrics. Either way the playhead is read inside the draw pass, so a frame costs a clip and a
 * draw and never a recomposition — the word highlight stays off the main thread's composition.
 *
 * The user's own timing (see [LyricTimingEditor]) is read instead of the fetched one when it
 * exists, and the editor is opened from the foot of this stage.
 */
@Composable
internal fun KaraokePanel(
    lyrics: Lyrics,
    trackKey: String,
    title: String,
    artist: String,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(),
    readPosition: () -> Long = currentLyricsPosition,
) {
    // The authored lyrics are read when the track opens and after each save: the stage shows the
    // user's timing until they close the editor without it.
    var saved by remember(trackKey) { mutableIntStateOf(0) }
    var editing by remember(trackKey) { mutableStateOf(false) }
    var authored by remember(trackKey) { mutableStateOf<Lyrics?>(null) }
    LaunchedEffect(trackKey, saved) {
        authored = KaraokeLyrics.load(trackKey)
    }
    val shown = authored ?: lyrics
    val lines = remember(shown) { karaokeLines(shown) }
    val playing = Graph.currentSongState.playingState.value
    val head = rememberLyricsPlayhead(trackKey + saved, playing, readPosition, enabled = lines.isNotEmpty())
    val clock = head.clock
    val timeline = remember(lines) { LyricTimeline(LongArray(lines.size) { lines[it].startMs }) }
    val active by remember(timeline, clock) { derivedStateOf { timeline.indexAt(clock.longValue) } }
    val highlight = shown.colors?.highlight?.let { Color(it) } ?: Immersive.AccentInk
    // The take listens only while this stage is composed and the song is playing; the scorer sees
    // the same lines the stage draws, so a verdict lands under the line it belongs to.
    val scoreLines = remember(lines) {
        lines.map { line -> ScoreLine(line.startMs, line.endMs, line.words.map { it.startMs }, line.interpolated) }
    }
    val take = rememberKaraokeTake(trackKey + saved, scoreLines, playing, head)

    Box(modifier.fillMaxSize().padding(contentPadding)) {
        if (lines.isEmpty()) {
            Column(
                Modifier.fillMaxSize().padding(horizontal = Immersive.Gutter),
                verticalArrangement = Arrangement.Center,
            ) {
                Text(stringResource(R.string.karaoke_needs_timing), style = Immersive.Headline, color = Immersive.TextSecondary)
                Spacer(Modifier.height(16.dp))
                Text(
                    stringResource(R.string.karaoke_edit_timing),
                    style = Immersive.Body,
                    color = Immersive.AccentInk,
                    modifier = Modifier
                        .immersiveClickable(onClick = { editing = true })
                        .immersiveGlassPlate(CircleShape, fill = Immersive.Text.copy(alpha = 0.10f))
                        .padding(horizontal = 18.dp, vertical = 11.dp),
                )
            }
        } else {
            val verdict = take.active?.let { line ->
                stringResource(R.string.karaoke_verdict_value, stringResource(line.grade.labelRes), line.total)
            }
            KaraokeStage(
                lines = lines,
                clock = head,
                active = active,
                duet = shown.hasDuet,
                highlight = highlight,
                modifier = Modifier.fillMaxSize(),
                verdict = verdict,
                verdictColor = take.active?.grade?.ink ?: Immersive.OnArtwork,
            )
            // Over the stage, out of the words' way: whether the microphone is listening, the way
            // to grant it, or the retry when it failed.
            KaraokeMicChip(
                take,
                Modifier.align(Alignment.TopEnd).padding(top = 4.dp, end = Immersive.Gutter),
            )
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = Immersive.Gutter, vertical = 12.dp),
            ) {
                KaraokeScoreRow(take, onOpenCard = { take.cardOpen = true })
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    val note = lines.getOrNull(active)?.takeIf { it.interpolated }
                    Text(
                        text = if (note != null) stringResource(R.string.karaoke_interpolated) else stringResource(R.string.karaoke_source_words),
                        style = Immersive.Caption,
                        color = Immersive.TextSecondary,
                        modifier = Modifier.weight(1f),
                    )
                    // The way into the timing editor sits on the material rather than a flat raised
                    // fill, as the round toggles over the lyrics do: at the foot of the stage it is
                    // clear of the line being sung.
                    val editSource = remember { MutableInteractionSource() }
                    Text(
                        text = stringResource(R.string.karaoke_edit_timing),
                        style = Immersive.Caption,
                        color = Immersive.AccentInk,
                        modifier = Modifier
                            .immersiveGlassSurface(RoundedCornerShape(20.dp), interactionSource = editSource)
                            .clickable(interactionSource = editSource, indication = com.music.spotui.ui.components.FocusOnlyIndication, role = Role.Button) { editing = true }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
            }
        }
    }

    val score = take.song
    if (take.cardOpen && score != null && score.sung) {
        KaraokeTakeSheet(score, title, artist) { take.cardOpen = false }
    }

    if (editing) {
        LyricTimingEditor(
            trackKey = trackKey,
            title = title,
            artist = artist,
            seed = shown.lines,
            onClose = { editing = false },
            onSaved = { saved++ },
        )
    }
}

private const val NO_LINE = Int.MIN_VALUE

/** How far under its place a line starts, about where it waited ghosted, and how long it takes to come up. */
private val KARAOKE_RISE = 56.dp
private const val KARAOKE_RISE_MS = 260

@Composable
internal fun KaraokeStage(
    lines: List<KaraokeLine>,
    clock: LyricsPlayhead,
    active: Int,
    duet: Boolean,
    highlight: Color,
    modifier: Modifier,
    verdict: String? = null,
    verdictColor: Color = Color.Unspecified,
    style: TextStyle = Immersive.Lyric.copy(fontSize = 42.sp, lineHeight = 50.sp, fontWeight = FontWeight.Bold),
    ghostStyle: TextStyle = Immersive.Lyric.copy(fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.SemiBold),
    verdictStyle: TextStyle? = null,
    gutterDp: Dp = Immersive.Gutter,
) {
    BoxWithConstraints(modifier) {
        val measurer = rememberTextMeasurer(cacheSize = 8)
        val density = LocalDensity.current
        val gutter = with(density) { gutterDp.toPx() }
        val widthPx = with(density) { (maxWidth - gutterDp * 2).toPx() }.toInt().coerceAtLeast(1)
        val current = lines.getOrNull(active)
        // Before the first line the stage still shows what is about to be sung, ghosted.
        val next = if (active < 0) lines.firstOrNull() else lines.getOrNull(active + 1)
        val layout = remember(measurer, current?.text, widthPx, style) {
            current?.let { measure(measurer, it.text, style, widthPx) }
        }
        val nextLayout = remember(measurer, next?.text, widthPx, ghostStyle) {
            next?.let { measure(measurer, it.text, ghostStyle, widthPx) }
        }
        val verdictLayout = remember(measurer, verdict, widthPx, verdictStyle) {
            verdict?.let { measure(measurer, it, verdictStyle ?: Immersive.Caption.copy(fontWeight = FontWeight.SemiBold), widthPx) }
        }

        // A playhead tick changes the highlight, not the measured lines' right edges.
        val blockWidth = remember(layout) { layout?.widestLineRight() ?: 0f }
        val nextWidth = remember(nextLayout) { nextLayout?.widestLineRight() ?: 0f }
        // The ghosted line comes up into the singing one's place instead of jumping there. Only from
        // one line to the next: a seek lands where it lands, and the first line is simply there.
        val still = rememberReduceMotion()
        val shownLine = remember { intArrayOf(NO_LINE) }
        val arrival = remember(active) {
            Animatable(if (still || shownLine[0] == NO_LINE || active != shownLine[0] + 1) 1f else 0f)
        }
        SideEffect { shownLine[0] = active }
        LaunchedEffect(arrival) { arrival.animateTo(1f, tween(KARAOKE_RISE_MS, easing = FastOutSlowInEasing)) }
        Canvas(
            Modifier.fillMaxSize().graphicsLayer {
                translationY = KARAOKE_RISE.toPx() * (1f - arrival.value)
                alpha = 0.4f + 0.6f * arrival.value
            },
        ) {
            drawKaraokeFrame(
                layout = layout,
                nextLayout = nextLayout,
                blockWidth = blockWidth,
                nextWidth = nextWidth,
                line = current,
                next = next,
                position = clock.clock.longValue,
                duet = duet,
                highlight = highlight,
                gutter = gutter,
                verdictLayout = verdictLayout,
                verdictColor = verdictColor,
            )
        }
    }
}

private fun measure(measurer: androidx.compose.ui.text.TextMeasurer, text: String, style: TextStyle, widthPx: Int): TextLayoutResult =
    measurer.measure(
        text = AnnotatedString(text),
        style = style,
        constraints = Constraints(maxWidth = if (widthPx > 0) widthPx else Constraints.Infinity),
    )

private fun TextLayoutResult.widestLineRight(): Float = (0 until lineCount).maxOfOrNull { getLineRight(it) } ?: 0f

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawKaraokeFrame(
    layout: TextLayoutResult?,
    nextLayout: TextLayoutResult?,
    blockWidth: Float,
    nextWidth: Float,
    line: KaraokeLine?,
    next: KaraokeLine?,
    position: Long,
    duet: Boolean,
    highlight: Color,
    gutter: Float,
    verdictLayout: TextLayoutResult?,
    verdictColor: Color,
) {
    if (layout == null) {
        // The song has not started singing yet: the first line waits, ghosted, where it will fill.
        if (nextLayout != null) {
            drawText(nextLayout, color = UNSUNG, topLeft = Offset(gutter, size.height * 0.42f))
        }
        return
    }
    val sung = line?.sungCharsAt(position) ?: 0f
    val progress = line?.progressForSungChars(sung) ?: 0f
    val laneRight = duet && line?.voice == 2
    val lit = if (duet && line?.voice == 2) SECOND_SINGER else highlight
    // The widest line of the text, not the measure's constraint: that is what the lane
    // alignment and the progress bar have to sit under.
    val left = if (laneRight) (size.width - gutter - blockWidth).coerceAtLeast(gutter) else gutter
    val top = (size.height * 0.42f - layout.size.height / 2f).coerceAtLeast(gutter)

    // The line as it will read once sung, held back so the lit part has something to come out of.
    drawText(layout, color = UNSUNG, topLeft = Offset(left, top))

    // The sung part, per visual line, clipped at the character the playhead has reached. Words
    // are lit by the same walk the model timed them with, so a line with interpolated words
    // still moves word by word rather than as one bar.
    for (i in 0 until layout.lineCount) {
        val lineStart = layout.getLineStart(i)
        val lineEnd = layout.getLineEnd(i)
        val inLine = (sung - lineStart).coerceIn(0f, (lineEnd - lineStart).toFloat())
        if (inLine <= 0f) continue
        val x0 = left + layout.getHorizontalPosition(lineStart, true)
        val x1 = if (inLine >= lineEnd - lineStart) {
            left + layout.getLineRight(i)
        } else {
            val chars = floor(inLine).toInt()
            val fraction = inLine - chars
            val at = (lineStart + chars).coerceAtMost(layout.layoutInput.text.length)
            val from = left + layout.getHorizontalPosition(at, true)
            val to = left + layout.getHorizontalPosition((at + 1).coerceAtMost(lineEnd), true)
            from + (to - from) * fraction
        }
        if (x1 <= x0) continue
        clipRect(
            left = x0,
            top = top + layout.getLineTop(i),
            right = x1,
            bottom = top + layout.getLineBottom(i),
        ) {
            drawText(layout, color = lit, topLeft = Offset(left, top))
        }
    }

    // The word being sung, marked under it so a held word is still visible when the clip has
    // already crossed it.
    val word = line?.activeWordAt(position) ?: -1
    val span = line?.wordSpans?.getOrNull(word)
    if (span != null && position < (line?.endMs ?: 0L) + 400L) {
        val startX = left + layout.getHorizontalPosition(span.first.coerceAtMost(line?.text?.length ?: 0), true)
        val endX = left + layout.getHorizontalPosition((span.last + 1).coerceAtMost(line?.text?.length ?: 0), true)
        val firstLine = layout.getLineForOffset(span.first.coerceAtMost(line?.text?.length ?: 0))
        val bottom = top + layout.getLineBottom(firstLine) + 4f
        drawRoundRect(
            color = lit.copy(alpha = 0.85f),
            topLeft = Offset(startX, bottom),
            size = Size((endX - startX).coerceAtLeast(6f), 3f),
            cornerRadius = CornerRadius(2f, 2f),
        )
    }

    // How far through this line the singing is, so a long instrumental hold has something to show.
    val barTop = top + layout.size.height + 14f
    drawRoundRect(
        color = Immersive.OnArtwork.copy(alpha = if (Immersive.light) 0.45f else 0.12f),
        topLeft = Offset(left, barTop),
        size = Size(blockWidth, 3f),
        cornerRadius = CornerRadius(2f, 2f),
    )
    if (progress > 0f) {
        drawRoundRect(
            color = lit,
            topLeft = Offset(left, barTop),
            size = Size(blockWidth * progress, 3f),
            cornerRadius = CornerRadius(2f, 2f),
        )
    }

    // The verdict on this line, under it: the take's own answer, as it is sung. The band is only
    // taken when there is one to show, so a stage nobody is scoring reads exactly as it did.
    val underBar = if (verdictLayout != null) {
        drawText(verdictLayout, color = verdictColor, topLeft = Offset(left, barTop + 12f))
        barTop + 12f + verdictLayout.size.height + 14f
    } else {
        barTop + 26f
    }

    // The line after this one, ghosted under it: what to look at next without leaving this one.
    if (nextLayout != null) {
        val nextRight = duet && next?.voice == 2
        val nextLeft = if (nextRight) (size.width - gutter - nextWidth).coerceAtLeast(gutter) else left
        drawText(
            nextLayout,
            color = UNSUNG.copy(alpha = UNSUNG.alpha * 0.7f),
            topLeft = Offset(nextLeft, underBar),
        )
    }
}

/**
 * What has not been sung yet: bright enough to read ahead, quiet enough for the lit part to lead.
 * White at 30 % in dark; in light the ink is near-black, and 30 % of it on a pale wash is 2.2:1,
 * under the 3:1 large text needs — so it is held back less there.
 */
private val UNSUNG: Color get() = Immersive.OnArtwork.copy(alpha = if (Immersive.light) 0.45f else 0.30f)

/** The second singer of a duet, cool against the accent the first one takes. */
private val SECOND_SINGER: Color get() = if (Immersive.light) Color(0xFF1F5FD8) else Color(0xFF6EC7FF)
