package com.music.spotui.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import app.myspoti.engine.R
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.res.ResourcesCompat
import com.music.spotui.data.local.YearCard
import com.music.spotui.data.local.YearDeck
import com.music.spotui.di.Graph
import com.music.spotui.ui.theme.AppAccent
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/**
 * The year deck, drawn as a paper ledger: one 1080x1920 page per [YearCard], off-white ground,
 * ink figures, a single accent on the number the card is about, and a hairline in the same place
 * on every page so the deck reads as one document. Nothing here is Spotify's look.
 *
 * Rendering is synchronous and may fetch cover art, so call [bitmap] off the main thread;
 * [share] does its own threading.
 */
object YearCards {
    private const val W = 1080
    private const val H = 1920

    /** The page's margin and the height of the rule every card carries: the deck's one constant. */
    private const val MARGIN = 96f
    private const val RULE_Y = 236f

    // Content band between the header rule and the wordmark.
    private const val TOP = 344f
    private const val BOTTOM = 1628f

    private val GROUND = Color.rgb(242, 239, 233)
    private val INK = Color.rgb(20, 17, 15)

    fun bitmap(deck: YearDeck, card: YearCard): Bitmap {
        val out = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(GROUND)
        header(c, deck, card)
        when (card) {
            YearCard.COVER -> coverPage(c, deck)
            YearCard.WEEKS -> weeksPage(c, deck)
            YearCard.TRACKS -> tracksPage(c, deck)
            YearCard.ARTISTS -> artistsPage(c, deck)
            YearCard.ALBUM -> albumPage(c, deck)
            YearCard.DAY -> dayPage(c, deck)
            YearCard.HOUR -> hourPage(c, deck)
            YearCard.STREAK -> streakPage(c, deck)
            YearCard.OWNED -> ownedPage(c, deck)
            YearCard.LOOP -> loopPage(c, deck)
            YearCard.QUIET -> quietPage(c)
        }
        footer(c, deck, card)
        return out
    }

    /** Writes the page as a PNG and hands it to the share sheet through the same FileProvider as [ShareCard]. */
    fun share(context: Context, deck: YearDeck, card: YearCard) {
        val app = context.applicationContext
        val name = "spotless_year_${card.name.lowercase(Locale.ROOT)}.png"
        val chooser = runCatching { app.getString(R.string.year_deck_share_chooser) }.getOrDefault("Share")
        // The render waits on cover art, so it cannot run on the UI thread.
        Thread {
            val file = runCatching { ShareCard.write(app, bitmap(deck, card), name) }.getOrNull() ?: return@Thread
            ShareCard.handOff(app, file, chooser)
        }.start()
    }

    // ---------------------------------------------------------------- page furniture

    /** The page head: which card of the deck this is, its name, the year, and the deck's one rule. */
    private fun header(c: Canvas, deck: YearDeck, card: YearCard) {
        val index = deck.cards.indexOf(card).let { if (it < 0) card.ordinal else it } + 1
        val total = deck.cards.size.coerceAtLeast(1)
        val eyebrow = type(29f, Typeface.NORMAL, fade(INK, 190), tracking = 0.18f)
        c.drawText(
            "%02d / %02d   %s".format(index, total, s(titleOf(card)).uppercase(Locale.getDefault())),
            MARGIN, RULE_Y - 46f, eyebrow,
        )
        eyebrow.textAlign = Paint.Align.RIGHT
        c.drawText(deck.year.toString(), W - MARGIN, RULE_Y - 46f, eyebrow)
        hair(c, MARGIN, RULE_Y, W - MARGIN, 80)
    }

    /** The page foot: the wordmark at the left margin, never centred, and the page's place in the deck. */
    private fun footer(c: Canvas, deck: YearDeck, card: YearCard) {
        val index = deck.cards.indexOf(card).let { if (it < 0) card.ordinal else it } + 1
        val mark = type(33f, Typeface.BOLD, fade(INK, 165), tracking = 0.16f)
        c.drawText("Spotless", MARGIN, H - 116f, mark)
        mark.textAlign = Paint.Align.RIGHT
        c.drawText("%02d".format(index), W - MARGIN, H - 116f, mark)
    }

    // ---------------------------------------------------------------- the cards

    private fun coverPage(c: Canvas, deck: YearDeck) {
        line(c, deck.year.toString(), MARGIN, TOP + 170f, type(172f, Typeface.BOLD), W - MARGIN * 2)
        label(c, s(R.string.year_card_minutes), MARGIN, 946f)
        // The deck's biggest number, and the only one the accent touches here.
        line(c, num(deck.minutes), MARGIN, 1294f, type(252f, Typeface.BOLD, accent), W - MARGIN * 2)
        // One line, as a title page's footnote: it shrinks to sit under the number rather than wrapping.
        block(
            c, s(R.string.year_card_cover_files, num(deck.minutesFromFiles)),
            MARGIN, 1382f, W - MARGIN * 2, type(48f, Typeface.NORMAL, fade(INK, 225)), 1, 26f,
        )
    }

    private fun weeksPage(c: Canvas, deck: YearDeck) {
        val weeks = deck.weekly
        if (weeks.isEmpty()) return honest(c, s(R.string.year_card_weeks_empty))
        lede(c, s(R.string.year_card_lede_weeks))
        val last = weeks.last()
        val thisWeek = type(36f, Typeface.NORMAL, accent).apply { textAlign = Paint.Align.RIGHT }
        line(c, s(R.string.year_card_weeks_this, num(last.minutes)), W - MARGIN, 420f, thisWeek, 420f)

        val top = 560f
        val base = 1330f
        val tallest = weeks.maxByOrNull { it.minutes }?.minutes ?: 0L
        val span = (base - top) / tallest.coerceAtLeast(1L).toFloat()
        val slot = (W - MARGIN * 2) / weeks.size
        val bar = Paint(Paint.ANTI_ALIAS_FLAG)
        weeks.forEachIndexed { i, week ->
            val current = i == weeks.lastIndex
            bar.color = if (current) accent else fade(INK, 150)
            bar.strokeWidth = if (current) 5f else 3f
            val x = MARGIN + slot * i + slot / 2f
            val h = (week.minutes * span).coerceAtLeast(3f)
            c.drawLine(x, base, x, base - h, bar)
        }
        hair(c, MARGIN, base, W - MARGIN, 100)
        // The tallest week is the one worth a figure; the rest stay a drawing.
        if (tallest > 0) {
            val peakIndex = weeks.indexOfFirst { it.minutes == tallest }
            val x = MARGIN + slot * peakIndex + slot / 2f
            val peak = type(32f, Typeface.NORMAL, fade(INK, 210)).apply { textAlign = Paint.Align.CENTER }
            line(c, num(tallest), x, base - tallest * span - 28f, peak, slot * 3f, 18f)
        }
        val axis = type(26f, Typeface.NORMAL, fade(INK, 160))
        c.drawText(s(R.string.year_card_weeks_first), MARGIN, base + 46f, axis)
        axis.textAlign = Paint.Align.RIGHT
        c.drawText(s(R.string.year_card_weeks_last), W - MARGIN, base + 46f, axis)
    }

    private fun tracksPage(c: Canvas, deck: YearDeck) {
        lede(c, s(R.string.year_card_lede_tracks))
        val items = deck.topTracks.take(5)
        if (items.isEmpty()) return honest(c, s(R.string.year_card_tracks_empty))
        val rowH = 216f
        val art = 124f
        items.forEachIndexed { i, item ->
            val y = 470f + i * rowH
            specimen(c, art(item.cover), MARGIN, y, art)
            val x = MARGIN + art + 36f
            val valueX = W - MARGIN
            val room = valueX - 200f - x
            block(c, item.name, x, y + 14f, room, type(44f, Typeface.BOLD), 2, 26f)
            line(c, item.subtitle, x, y + 168f, type(30f, Typeface.NORMAL, fade(INK, 165)), room, 22f)
            minutes(c, item.minutes, valueX, y + 58f)
            hair(c, x, y + rowH - 20f, valueX, 75)
        }
    }

    private fun artistsPage(c: Canvas, deck: YearDeck) {
        lede(c, s(R.string.year_card_lede_artists))
        val items = deck.topArtists.take(5)
        if (items.isEmpty()) return honest(c, s(R.string.year_card_artists_empty))
        val rowH = 196f
        items.forEachIndexed { i, item ->
            val y = 470f + i * rowH
            val valueX = W - MARGIN
            line(c, "%02d".format(i + 1), MARGIN, y + 56f, type(30f, Typeface.NORMAL, fade(INK, 150)), 90f)
            block(c, item.name, MARGIN + 92f, y + 12f, valueX - 200f - (MARGIN + 92f), type(46f, Typeface.BOLD), 2, 26f)
            // A count of plays is the weight behind the minutes: both are printed.
            line(c, s(R.string.year_card_plays, item.count), MARGIN + 92f, y + 150f, type(30f, Typeface.NORMAL, fade(INK, 165)), 500f, 22f)
            minutes(c, item.minutes, valueX, y + 56f)
            hair(c, MARGIN + 92f, y + rowH - 22f, valueX, 75)
        }
        block(c, s(R.string.year_card_artists_note), MARGIN, 1490f, W - MARGIN * 2, type(26f, Typeface.NORMAL, fade(INK, 150)), 2, 20f)
    }

    private fun albumPage(c: Canvas, deck: YearDeck) {
        val album = deck.playedThrough ?: return honest(c, s(R.string.year_card_album_none))
        specimen(c, art(album.cover), MARGIN, 380f, 300f)
        val titleH = block(c, album.album, MARGIN, 726f, W - MARGIN * 2, type(72f, Typeface.BOLD), 2)
        block(c, album.artist, MARGIN, 740f + titleH, W - MARGIN * 2, type(40f, Typeface.NORMAL, fade(INK, 175)), 1, 28f)
        hair(c, MARGIN, 1030f, W - MARGIN, 80)
        // Two figures side by side: the minutes the record took, and how much of it was heard.
        label(c, s(R.string.year_card_minutes), MARGIN, 1094f)
        line(c, num(album.minutes), MARGIN, 1250f, type(132f, Typeface.BOLD, accent), 420f)
        val songs = type(28f, Typeface.NORMAL, fade(INK, 190), tracking = 0.18f).apply { textAlign = Paint.Align.RIGHT }
        c.drawText(s(R.string.year_card_album_songs_label).uppercase(Locale.getDefault()), W - MARGIN, 1094f, songs)
        val count = type(132f, Typeface.BOLD).apply { textAlign = Paint.Align.RIGHT }
        c.drawText(num(album.tracks.toLong()), W - MARGIN, 1250f, count)
    }

    private fun dayPage(c: Canvas, deck: YearDeck) {
        val day = deck.mostInADay ?: return honest(c, s(R.string.year_card_day_none))
        specimen(c, art(day.cover), MARGIN, 380f, 240f)
        val titleH = block(c, day.title, MARGIN, 672f, W - MARGIN * 2, type(60f, Typeface.BOLD), 2)
        block(c, day.artist, MARGIN, 686f + titleH, W - MARGIN * 2, type(36f, Typeface.NORMAL, fade(INK, 175)), 1, 26f)
        hair(c, MARGIN, 906f, W - MARGIN, 80)
        // The count is the card: one song, one day, that many plays.
        line(c, num(day.plays.toLong()), MARGIN, 1140f, type(196f, Typeface.BOLD, accent), 400f)
        label(c, s(R.string.year_card_day_plays), MARGIN, 1210f)
        val date = date(day.atMs)
        if (date.isNotBlank()) line(c, date, MARGIN, 1400f, type(38f, Typeface.NORMAL, fade(INK, 190)), W - MARGIN * 2, 26f)
    }

    private fun hourPage(c: Canvas, deck: YearDeck) {
        val hours = deck.hours
        val peak = hours.indices.maxByOrNull { hours[it] } ?: return honest(c, s(R.string.year_card_hour_none))
        if (hours[peak] <= 0L) return honest(c, s(R.string.year_card_hour_none))
        lede(c, s(R.string.year_card_lede_hour))
        val peakLine = type(44f, Typeface.NORMAL)
        block(
            c, s(R.string.year_card_hour_peak, clock(peak), clock((peak + 1) % 24)),
            MARGIN, 452f, W - MARGIN * 2, peakLine, 1, 26f,
        )

        val top = 640f
        val base = 1290f
        val tallest = hours[peak].toFloat()
        val slot = (W - MARGIN * 2) / 24f
        val bar = Paint(Paint.ANTI_ALIAS_FLAG)
        hours.forEachIndexed { h, minutes ->
            bar.color = if (h == peak) accent else fade(INK, 150)
            bar.strokeWidth = if (h == peak) 5f else 3f
            val x = MARGIN + slot * h + slot / 2f
            val height = (minutes / tallest * (base - top)).coerceAtLeast(3f)
            c.drawLine(x, base, x, base - height, bar)
        }
        hair(c, MARGIN, base, W - MARGIN, 90)
        val axis = type(26f, Typeface.NORMAL, fade(INK, 160)).apply { textAlign = Paint.Align.CENTER }
        listOf(0, 6, 12, 18, 23).forEach { h ->
            // The end ticks are set against the margins; centred, their labels would run past them.
            axis.textAlign = when (h) {
                0 -> Paint.Align.LEFT
                23 -> Paint.Align.RIGHT
                else -> Paint.Align.CENTER
            }
            val x = when (h) {
                0 -> MARGIN
                23 -> W - MARGIN
                else -> MARGIN + slot * h + slot / 2f
            }
            c.drawText(clock(h), x, base + 46f, axis)
        }
        block(
            c, s(R.string.year_card_hour_minutes, num(hours[peak])),
            MARGIN, 1420f, W - MARGIN * 2, type(34f, Typeface.NORMAL, fade(INK, 190)), 1, 24f,
        )
    }

    private fun streakPage(c: Canvas, deck: YearDeck) {
        if (deck.longestStreak <= 0) return honest(c, s(R.string.year_card_streak_none))
        label(c, s(R.string.year_card_streak_longest), MARGIN, 520f)
        val days = s(R.string.year_card_days_unit)
        val figure = type(232f, Typeface.BOLD, accent)
        val drawn = line(c, num(deck.longestStreak.toLong()), MARGIN, 760f, figure, 600f)
        val suffix = type(56f, Typeface.NORMAL, fade(INK, 175))
        c.drawText(days, MARGIN + drawn + 28f, 760f, suffix)
        hair(c, MARGIN, 880f, W - MARGIN, 80)
        label(c, s(R.string.year_card_streak_current), MARGIN, 970f)
        val current = type(148f, Typeface.BOLD)
        val currentDrawn = line(c, num(deck.currentStreak.toLong()), MARGIN, 1140f, current, 520f)
        c.drawText(days, MARGIN + currentDrawn + 24f, 1140f, type(44f, Typeface.NORMAL, fade(INK, 175)))
    }

    private fun ownedPage(c: Canvas, deck: YearDeck) {
        lede(c, s(R.string.year_card_lede_owned))
        rows(
            c,
            listOf(
                Triple(s(R.string.year_card_owned_files), num(deck.ownedSongs.toLong()), s(R.string.year_card_owned_files_unit)),
                Triple(s(R.string.year_card_owned_size), gigabytes(deck.ownedBytes), s(R.string.year_card_owned_size_unit)),
                Triple(
                    s(R.string.year_card_owned_oldest),
                    deck.oldestKeptDays?.let { num(it.toLong()) } ?: "—",
                    if (deck.oldestKeptDays != null) s(R.string.year_card_days_unit) else s(R.string.year_card_owned_unknown),
                ),
            ),
        )
    }

    /** Three ledger lines: the measure at the margin, the figure right-aligned, the unit beneath it. */
    private fun rows(c: Canvas, items: List<Triple<String, String, String>>) {
        items.forEachIndexed { i, (label, value, unit) ->
            val y = 520f + i * 288f
            label(c, label, MARGIN, y)
            // The accent marks the size of the collection: the one figure that shows what it cost.
            val accentRow = i == 1
            val figure = type(96f, Typeface.BOLD, if (accentRow) accent else INK).apply { textAlign = Paint.Align.RIGHT }
            c.drawText(value, W - MARGIN, y + 108f, figure)
            val sub = type(27f, Typeface.NORMAL, fade(INK, 170)).apply { textAlign = Paint.Align.RIGHT }
            c.drawText(unit, W - MARGIN, y + 156f, sub)
            hair(c, MARGIN, y + 200f, W - MARGIN, 75)
        }
    }

    private fun loopPage(c: Canvas, deck: YearDeck) {
        val loop = deck.loop ?: return honest(c, s(R.string.year_card_loop_none))
        block(c, s(R.string.year_card_loop_sentence, num(loop.plays.toLong()), loop.title), MARGIN, 396f, W - MARGIN * 2, type(50f, Typeface.BOLD), 2)
        block(c, loop.artist, MARGIN, 570f, W - MARGIN * 2, type(34f, Typeface.NORMAL, fade(INK, 175)), 1, 24f)

        // The same cover as a chain of equal tiles, fading as the run goes on: one more look each time.
        val cover = art(loop.cover)
        val tiles = loop.plays.coerceIn(1, 6)
        val gap = 14f
        val side = ((W - MARGIN * 2 - gap * (tiles - 1)) / tiles).coerceAtMost(190f)
        val top = 720f
        for (i in 0 until tiles) {
            val left = MARGIN + i * (side + gap)
            // The chain fades tile by tile: the same look, one after another, until it runs out.
            val alpha = (255 * (1f - i * (0.82f / tiles))).toInt().coerceIn(40, 255)
            specimen(c, cover, left, top, side, alpha)
        }
        val stamp = stamp(loop.atMs)
        if (stamp.isNotBlank()) block(c, stamp, MARGIN, top + side + 86f, W - MARGIN * 2, type(34f, Typeface.NORMAL, fade(INK, 190)), 1, 24f)
        block(c, s(R.string.year_card_loop_minutes, num(loop.minutes)), MARGIN, top + side + 152f, W - MARGIN * 2, type(30f, Typeface.NORMAL, fade(INK, 150)), 1, 22f)
    }

    private fun quietPage(c: Canvas) {
        block(c, s(R.string.year_card_quiet), MARGIN, 660f, W - MARGIN * 2, type(84f, Typeface.BOLD), 6, 44f)
        hair(c, MARGIN, 1400f, MARGIN + 300f, 80)
    }

    // ---------------------------------------------------------------- shared drawing

    /** A card with nothing behind it says so, at the same place its content would have started. */
    private fun honest(c: Canvas, text: String) {
        block(c, text, MARGIN, TOP + 80f, W - MARGIN * 2, type(42f, Typeface.NORMAL, fade(INK, 190)), 3, 28f)
    }

    /** The one sentence of context a page may carry, just under the rule. */
    private fun lede(c: Canvas, text: String) {
        block(c, text, MARGIN, 372f, W - MARGIN * 2, type(32f, Typeface.NORMAL, fade(INK, 165)), 1, 22f)
    }

    /** A small caps-ish label: the word above a figure, spaced like type-set lettering. */
    private fun label(c: Canvas, text: String, x: Float, baseline: Float) {
        c.drawText(text.uppercase(Locale.getDefault()), x, baseline, type(27f, Typeface.NORMAL, fade(INK, 185), tracking = 0.18f))
    }

    /** A row's minutes, right-aligned, with the unit beneath: the number Spotify never prints. */
    private fun minutes(c: Canvas, value: Long, right: Float, baseline: Float) {
        val figure = type(44f, Typeface.BOLD).apply { textAlign = Paint.Align.RIGHT }
        c.drawText(num(value), right, baseline, figure)
        val unit = type(24f, Typeface.NORMAL, fade(INK, 160)).apply { textAlign = Paint.Align.RIGHT }
        c.drawText(s(R.string.year_card_min), right, baseline + 40f, unit)
    }

    /** Cover art as a printed specimen: small, square, framed in a hairline whether or not it arrived. */
    private fun specimen(c: Canvas, cover: Bitmap?, left: Float, top: Float, side: Float, alpha: Int = 255) {
        val box = RectF(left, top, left + side, top + side)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { this.alpha = alpha }
        if (cover != null) {
            c.save()
            c.clipRect(box)
            c.drawBitmap(cover, null, box, paint)
            c.restore()
        }
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2f
        paint.color = fade(INK, 95 * alpha / 255)
        // Inset by half the stroke, so the frame sits inside the margin rather than straddling it.
        c.drawRect(box.left + 1f, box.top + 1f, box.right - 1f, box.bottom - 1f, paint)
        if (cover == null) {
            // An empty plate keeps the page's rhythm rather than leaving a hole.
            c.drawLine(box.left + side * 0.34f, box.centerY(), box.right - side * 0.34f, box.centerY(), paint)
        }
    }

    private fun hair(c: Canvas, fromX: Float, y: Float, toX: Float, alpha: Int) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fade(INK, alpha); strokeWidth = 2f }
        c.drawLine(fromX, y, toX, y, paint)
    }

    /** Draws [text] on one line, shrinking the type until it fits rather than letting it run off the page. */
    private fun line(c: Canvas, text: String, x: Float, baseline: Float, paint: TextPaint, maxWidth: Float, minSize: Float = 18f): Float {
        while (paint.textSize > minSize && paint.measureText(text) > maxWidth) paint.textSize -= 2f
        c.drawText(text, x, baseline, paint)
        return paint.measureText(text)
    }

    /** Draws [text] wrapped into at most [maxLines], shrinking the type until it fits; returns the height. */
    private fun block(c: Canvas, text: String, x: Float, top: Float, width: Float, paint: TextPaint, maxLines: Int, minSize: Float = 18f): Float {
        var layout = wrap(text, paint, width)
        while (layout.lineCount > maxLines && paint.textSize > minSize) {
            paint.textSize -= 2f
            layout = wrap(text, paint, width)
        }
        c.save()
        c.translate(x, top)
        layout.draw(c)
        c.restore()
        return layout.height.toFloat()
    }

    private fun wrap(text: String, paint: TextPaint, width: Float): StaticLayout =
        StaticLayout.Builder.obtain(text, 0, text.length, paint, width.toInt().coerceAtLeast(1))
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setIncludePad(false)
            .setLineSpacing(0f, 1.14f)
            .build()

    // ---------------------------------------------------------------- type, colour, numbers

    private val face: Typeface by lazy {
        runCatching { ResourcesCompat.getFont(Graph.app, R.font.app_sans) }.getOrNull() ?: Typeface.SANS_SERIF
    }

    private fun type(size: Float, weight: Int = Typeface.NORMAL, color: Int = INK, tracking: Float = 0f): TextPaint =
        TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            textSize = size
            this.color = color
            typeface = Typeface.create(face, weight)
            letterSpacing = tracking
            // Tabular figures, so a column of numbers sits straight as it would in a ledger.
            fontFeatureSettings = "tnum"
        }

    /** The app's own accent, darkened only when it is too light to read on paper. */
    private val accent: Int
        get() = runCatching { com.music.spotui.ui.theme.AppAccent.toArgb() }.getOrNull()?.let(::readable) ?: INK

    private fun readable(argb: Int): Int {
        val l = (0.2126 * Color.red(argb) + 0.7152 * Color.green(argb) + 0.0722 * Color.blue(argb)) / 255.0
        return if (l > 0.6) blend(argb, INK, 0.45f) else argb
    }

    private fun blend(a: Int, b: Int, t: Float): Int = Color.rgb(
        (Color.red(a) * (1 - t) + Color.red(b) * t).toInt(),
        (Color.green(a) * (1 - t) + Color.green(b) * t).toInt(),
        (Color.blue(a) * (1 - t) + Color.blue(b) * t).toInt(),
    )

    private fun fade(color: Int, alpha: Int) = Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color))

    private fun num(value: Long): String = NumberFormat.getIntegerInstance(Locale.getDefault()).format(value)

    private fun gigabytes(bytes: Long): String = String.format(Locale.getDefault(), "%.1f", bytes / 1_000_000_000.0)

    private fun clock(hour: Int): String = String.format(Locale.getDefault(), "%02d:00", hour)

    /** The device's zone decides the day a listen fell on. */
    private fun date(atMs: Long): String = runCatching {
        DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(Locale.getDefault())
            .withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(atMs))
    }.getOrDefault("")

    private fun stamp(atMs: Long): String = runCatching {
        DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(Locale.getDefault())
            .withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(atMs))
    }.getOrDefault("")

    private fun s(id: Int, vararg args: Any): String =
        runCatching { Graph.app.getString(id, *args) }.getOrDefault("")

    private fun titleOf(card: YearCard): Int = when (card) {
        YearCard.COVER -> R.string.year_card_t_cover
        YearCard.WEEKS -> R.string.year_card_t_weeks
        YearCard.TRACKS -> R.string.year_card_t_tracks
        YearCard.ARTISTS -> R.string.year_card_t_artists
        YearCard.ALBUM -> R.string.year_card_t_album
        YearCard.DAY -> R.string.year_card_t_day
        YearCard.HOUR -> R.string.year_card_t_hour
        YearCard.STREAK -> R.string.year_card_t_streak
        YearCard.OWNED -> R.string.year_card_t_owned
        YearCard.LOOP -> R.string.year_card_t_loop
        YearCard.QUIET -> R.string.year_card_t_quiet
    }

    // ---------------------------------------------------------------- cover art

    /**
     * The covers of the deck being read, at most [COVER_CACHE] of them.
     *
     * A deck's art is a 1000 px Bitmap (4 MB); the map this replaces kept every cover of every deck
     * ever opened until the process died, which is tens of megabytes after a few minutes of
     * browsing. Twelve is more than the pages of one deck (eight) plus a cover or two of its
     * neighbour, so nothing re-fetches within a deck and the deck you left is not held forever.
     */
    private val covers = object : LinkedHashMap<String, Bitmap?>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bitmap?>?) = size > COVER_CACHE
    }

    private const val COVER_CACHE = 12

    /** The cover for a page, fetched once per uri: five pages open on the same deck reuse the same art. */
    private fun art(uri: String): Bitmap? {
        if (uri.isBlank()) return null
        synchronized(covers) { if (covers.containsKey(uri)) return covers[uri] }
        val bitmap = ShareCard.loadCover(Graph.app, uri)
        synchronized(covers) { covers[uri] = bitmap }
        return bitmap
    }

}
