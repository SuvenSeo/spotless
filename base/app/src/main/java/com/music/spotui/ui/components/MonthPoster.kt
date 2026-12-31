package com.music.spotui.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.res.ResourcesCompat
import app.myspoti.engine.R
import com.music.spotui.data.local.RecapPeriod
import com.music.spotui.data.local.RecapStats
import com.music.spotui.di.Graph
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * A month as one poster: 1080x1350, dark ground, the month set as a headline, the minutes as the
 * one loud figure, and the three songs that took it. Drawn here rather than screenshotted, so it
 * carries no status bar, no controls and nothing of the phone.
 *
 * Kept clear of YearCards' paper ledger on purpose: this is the month as an announcement, not a
 * page of the year's statement.
 */
object MonthPoster {
    fun bitmap(stats: RecapStats, context: Context = Graph.app): Bitmap = Page(context).render(stats)

    /** Writes the poster as a PNG and hands it to the share sheet through [ShareCard]. */
    fun share(context: Context, stats: RecapStats) {
        val app = context.applicationContext
        val name = "spotless_month_${stats.year}_${(stats.month ?: 0).toString().padStart(2, '0')}.png"
        val chooser = runCatching { app.getString(R.string.recap2_poster_chooser) }.getOrDefault("Share")
        Thread {
            val file = runCatching { ShareCard.write(app, bitmap(stats, app), name) }.getOrNull() ?: return@Thread
            ShareCard.handOff(app, file, chooser)
        }.start()
    }
}

/** One poster's drawing, with the resources and typeface of the phone it is drawn on. */
private class Page(private val context: Context) {
    private val W = 1080
    private val H = 1350
    private val MARGIN = 84f

    private val GROUND = Color.rgb(10, 10, 10)
    private val PAPER = Color.rgb(245, 245, 245)

    private val face: Typeface by lazy {
        runCatching { ResourcesCompat.getFont(context, R.font.app_sans) }.getOrNull() ?: Typeface.SANS_SERIF
    }

    fun render(stats: RecapStats): Bitmap {
        val out = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(GROUND)
        head(c, stats)
        val floor = rows(c, stats)
        foot(stats, c, floor)
        return out
    }

    private fun head(c: Canvas, stats: RecapStats) {
        val caps = type(24f, Typeface.NORMAL, fade(PAPER, 140), tracking = 0.26f)
        c.drawText("SPOTLESS", MARGIN, 92f, caps)
        caps.textAlign = Paint.Align.RIGHT
        c.drawText(period(stats).uppercase(Locale.getDefault()), W - MARGIN, 92f, caps)
        c.drawLine(MARGIN, 124f, W - MARGIN, 124f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fade(PAPER, 46); strokeWidth = 2f })

        // The month is the poster: two lines at the top, the year under it in the accent.
        line(c, monthName(stats).uppercase(Locale.getDefault()), MARGIN, 300f, type(140f, Typeface.BOLD, PAPER), W - MARGIN * 2, 66f)
        line(c, stats.year.toString(), MARGIN, 428f, type(140f, Typeface.BOLD, accent), W - MARGIN * 2, 66f)

        // The one loud figure, with the unit beside it rather than under it.
        val drawn = line(c, num(stats.minutes), MARGIN, 640f, type(164f, Typeface.BOLD, PAPER), 700f, 88f)
        c.drawText(s(R.string.recap2_minutes_unit), MARGIN + drawn + 22f, 640f, type(38f, Typeface.NORMAL, fade(PAPER, 170)))
        val detail = if (stats.inProgress) s(R.string.recap2_poster_so_far) else s(R.string.recap2_poster_total)
        line(c, detail, MARGIN, 706f, type(28f, Typeface.NORMAL, fade(PAPER, 130)), W - MARGIN * 2)
        c.drawLine(MARGIN, 760f, W - MARGIN, 760f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fade(PAPER, 46); strokeWidth = 2f })
    }

    /**
     * The three songs that took the month: a row each, rank at the margin, minutes at the right,
     * on a fixed pitch so three of them always end above the footer.
     */
    private fun rows(c: Canvas, stats: RecapStats): Float {
        val head = 830f
        c.drawText(s(R.string.recap2_poster_heard).uppercase(Locale.getDefault()), MARGIN, head, type(24f, Typeface.NORMAL, fade(PAPER, 140), tracking = 0.26f))
        val items = stats.topTracks.take(3)
        if (items.isEmpty()) {
            c.drawText(s(R.string.recap2_poster_quiet), MARGIN, head + 64f, type(34f, Typeface.NORMAL, fade(PAPER, 180)))
            return head + 96f
        }
        val rowH = 104f
        val room = W - MARGIN * 2 - 82f - 150f
        items.forEachIndexed { i, item ->
            val top = head + 24f + i * rowH
            line(c, "%02d".format(i + 1), MARGIN, top + 56f, type(30f, Typeface.NORMAL, fade(PAPER, 120), tracking = 0.1f), 70f)
            block(c, item.name, MARGIN + 82f, top + 6f, room, type(38f, Typeface.BOLD, PAPER), 1, 22f)
            line(c, item.subtitle, MARGIN + 82f, top + 62f, type(25f, Typeface.NORMAL, fade(PAPER, 150)), room, 17f)
            val figure = type(32f, Typeface.BOLD, fade(PAPER, 210)).apply { textAlign = Paint.Align.RIGHT }
            c.drawText(s(R.string.recap2_minutes_short, num(item.minutes)), W - MARGIN, top + 56f, figure)
            c.drawLine(MARGIN, top + 88f, W - MARGIN, top + 88f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fade(PAPER, 34); strokeWidth = 2f })
        }
        return head + 24f + items.size * rowH
    }

    /** The artist, then the one line saying what the figures are. */
    private fun foot(stats: RecapStats, c: Canvas, floor: Float) {
        stats.topArtists.firstOrNull()?.let { artist ->
            line(c, s(R.string.recap2_poster_artist, artist.name), MARGIN, floor + 62f, type(32f, Typeface.BOLD, accent), W - MARGIN * 2, 20f)
        }
        block(c, s(R.string.recap2_poster_note), MARGIN, H - 62f, W - MARGIN * 2, type(21f, Typeface.NORMAL, fade(PAPER, 120)), 1, 15f)
    }

    private fun monthName(stats: RecapStats): String {
        if (stats.period == RecapPeriod.ALL) return s(R.string.recap2_all_time)
        val month = stats.month ?: return s(R.string.recap2_all_time)
        return runCatching { SimpleDateFormat("LLLL", Locale.getDefault()).format(Date(stats.startMs)) }.getOrDefault("$month")
    }

    private fun period(stats: RecapStats): String = when (stats.period) {
        RecapPeriod.MONTH -> s(R.string.recap2_poster_month)
        RecapPeriod.YEAR -> s(R.string.recap2_poster_year)
        RecapPeriod.ALL -> s(R.string.recap2_all_time)
    }

    // ---------------------------------------------------------------- drawing

    private fun type(size: Float, weight: Int = Typeface.NORMAL, color: Int = PAPER, tracking: Float = 0f): TextPaint =
        TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            textSize = size
            this.color = color
            typeface = Typeface.create(face, weight)
            letterSpacing = tracking
            fontFeatureSettings = "tnum"
        }

    private fun line(c: Canvas, text: String, x: Float, baseline: Float, paint: TextPaint, maxWidth: Float, minSize: Float = 16f): Float {
        while (paint.textSize > minSize && paint.measureText(text) > maxWidth) paint.textSize -= 2f
        c.drawText(text, x, baseline, paint)
        return paint.measureText(text)
    }

    private fun block(c: Canvas, text: String, x: Float, top: Float, width: Float, paint: TextPaint, maxLines: Int, minSize: Float = 16f): Float {
        fun wrap(): StaticLayout = StaticLayout.Builder.obtain(text, 0, text.length, paint, width.toInt().coerceAtLeast(1))
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setIncludePad(false)
            .setLineSpacing(0f, 1.16f)
            .build()
        var layout = wrap()
        while (layout.lineCount > maxLines && paint.textSize > minSize) {
            paint.textSize -= 2f
            layout = wrap()
        }
        c.save()
        c.translate(x, top)
        layout.draw(c)
        c.restore()
        return layout.height.toFloat()
    }

    /** The app's own accent, lifted off the ground when it is too dark to read on it. */
    private val accent: Int
        get() = runCatching { com.music.spotui.ui.theme.AppAccent.toArgb() }.getOrNull()?.let(::lift) ?: Color.rgb(30, 215, 96)

    private fun lift(argb: Int): Int {
        val l = (0.2126 * Color.red(argb) + 0.7152 * Color.green(argb) + 0.0722 * Color.blue(argb)) / 255.0
        return if (l >= 0.32) argb else blend(argb, PAPER, 0.35f)
    }

    private fun blend(a: Int, b: Int, t: Float): Int = Color.rgb(
        (Color.red(a) * (1 - t) + Color.red(b) * t).toInt(),
        (Color.green(a) * (1 - t) + Color.green(b) * t).toInt(),
        (Color.blue(a) * (1 - t) + Color.blue(b) * t).toInt(),
    )

    private fun fade(color: Int, alpha: Int) = Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color))

    private fun num(value: Long): String = NumberFormat.getIntegerInstance(Locale.getDefault()).format(value)

    private fun s(id: Int, vararg args: Any): String = runCatching { context.getString(id, *args) }.getOrDefault("")
}
