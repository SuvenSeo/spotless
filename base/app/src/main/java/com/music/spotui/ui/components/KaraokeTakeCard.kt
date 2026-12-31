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
import com.music.spotui.audio.karaoke.SongScore
import com.music.spotui.di.Graph
import java.util.Locale

/**
 * A karaoke take as one poster: 1080x1350, dark ground, the song, the score as the one loud
 * figure, then how the rhythm and the pitch went, the key the take turned out to be in, and the
 * line count — good, close, missed. Drawn rather than screenshotted so it carries no controls and
 * nothing of the phone, and written through [ShareCard]'s cache folder like the month and year
 * cards.
 *
 * The foot says what the score is not: there are no song notes behind it, so it is consistency —
 * steady pitch in a key, lines landing with the words — and nothing was recorded.
 */
object KaraokeTakeCard {
    fun bitmap(score: SongScore, title: String, artist: String, context: Context = Graph.app): Bitmap =
        TakePage(context).render(score, title, artist)

    /** Writes the poster as a PNG and hands it to the share sheet through [ShareCard]. */
    fun share(context: Context, score: SongScore, title: String, artist: String) {
        val app = context.applicationContext
        val chooser = runCatching { app.getString(R.string.karaoke_card_chooser) }.getOrDefault("Share")
        Thread {
            val file = runCatching { ShareCard.write(app, bitmap(score, title, artist, app), "spotless_karaoke.png") }.getOrNull() ?: return@Thread
            ShareCard.handOff(app, file, chooser)
        }.start()
    }

    /** The one word the card gives the take, by score. */
    fun gradeRes(score: Int): Int = when {
        score >= 90 -> R.string.karaoke_card_grade_great
        score >= 78 -> R.string.karaoke_card_grade_good
        score >= 55 -> R.string.karaoke_card_grade_close
        else -> R.string.karaoke_card_grade_missed
    }
}

/** One poster's drawing, with the resources and typeface of the phone it is drawn on. */
private class TakePage(private val context: Context) {
    private val W = 1080
    private val H = 1350
    private val MARGIN = 84f

    private val GROUND = Color.rgb(10, 10, 10)
    private val PAPER = Color.rgb(245, 245, 245)

    private val face: Typeface by lazy {
        runCatching { ResourcesCompat.getFont(context, R.font.app_sans) }.getOrNull() ?: Typeface.SANS_SERIF
    }

    fun render(score: SongScore, title: String, artist: String): Bitmap {
        val out = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(GROUND)
        head(c)
        val titleBlock = block(c, title, MARGIN, 214f, W - MARGIN * 2, type(86f, Typeface.BOLD, PAPER), 2, minSize = 54f)
        c.drawText(artist, MARGIN, 214f + titleBlock + 52f, type(40f, Typeface.NORMAL, fade(PAPER, 165)))
        if (score.sung) body(c, score, 214f + titleBlock + 52f) else empty(c)
        foot(c)
        return out
    }

    private fun head(c: Canvas) {
        val caps = type(24f, Typeface.NORMAL, fade(PAPER, 140), tracking = 0.26f)
        c.drawText(s(R.string.karaoke_mode).uppercase(Locale.getDefault()), MARGIN, 92f, caps)
        caps.textAlign = Paint.Align.RIGHT
        caps.color = accent
        c.drawText(s(R.string.karaoke_card_kicker), W - MARGIN, 92f, caps)
        c.drawLine(MARGIN, 124f, W - MARGIN, 124f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fade(PAPER, 46); strokeWidth = 2f })
    }

    private fun body(c: Canvas, score: SongScore, artistBaseline: Float) {
        // The score as the one loud figure, with its scale beside it.
        val top = maxOf(artistBaseline + 150f, 600f)
        val figure = type(260f, Typeface.BOLD, accent)
        val drawn = figure.measureText(score.total.toString())
        figure.textAlign = Paint.Align.LEFT
        c.drawText(score.total.toString(), MARGIN, top, figure)
        c.drawText("/100", MARGIN + drawn + 16f, top - 6f, type(52f, Typeface.NORMAL, fade(PAPER, 150)))

        // How it got there: rhythm and pitch, then the key the take was in.
        val labelY = top + 70f
        val valueY = top + 140f
        val column = 300f
        stat(c, MARGIN, labelY, valueY, s(R.string.karaoke_card_rhythm), score.rhythm.toString())
        stat(c, MARGIN + column, labelY, valueY, s(R.string.karaoke_card_pitch), score.pitch.toString())
        stat(c, MARGIN + column * 2, labelY, valueY, s(R.string.karaoke_card_key), keyName(score))

        c.drawLine(MARGIN, valueY + 62f, W - MARGIN, valueY + 62f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = fade(PAPER, 40); strokeWidth = 2f
        })
        c.drawText(s(KaraokeTakeCard.gradeRes(score.total)), MARGIN, valueY + 128f, type(46f, Typeface.BOLD, PAPER))
        c.drawText(
            s(R.string.karaoke_card_counts, score.good, score.close, score.missed),
            MARGIN, valueY + 186f, type(34f, Typeface.NORMAL, fade(PAPER, 170)),
        )
    }

    private fun stat(c: Canvas, x: Float, labelY: Float, valueY: Float, label: String, value: String) {
        c.drawText(label.uppercase(Locale.getDefault()), x, labelY, type(22f, Typeface.NORMAL, fade(PAPER, 130), tracking = 0.18f))
        c.drawText(value, x, valueY, type(64f, Typeface.BOLD, PAPER))
    }

    private fun empty(c: Canvas) {
        c.drawText(s(R.string.karaoke_card_empty), MARGIN, 780f, type(52f, Typeface.BOLD, fade(PAPER, 190)))
    }

    private fun foot(c: Canvas) {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = fade(PAPER, 130); textSize = 27f; typeface = face
        }
        val layout = StaticLayout.Builder.obtain(s(R.string.karaoke_card_foot), 0, s(R.string.karaoke_card_foot).length, paint, (W - MARGIN * 2).toInt())
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .build()
        c.save()
        c.translate(MARGIN, H - MARGIN - layout.height)
        layout.draw(c)
        c.restore()
    }

    private fun keyName(score: SongScore): String {
        val key = score.key ?: return s(R.string.karaoke_key_unknown)
        return s(if (key.minor) R.string.karaoke_key_minor else R.string.karaoke_key_major, key.noteName)
    }

    private fun type(size: Float, weight: Int, color: Int, tracking: Float = 0f): TextPaint =
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size
            this.color = color
            typeface = Typeface.create(face, weight)
            letterSpacing = tracking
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

    private fun block(c: Canvas, text: String, x: Float, top: Float, width: Float, paint: TextPaint, maxLines: Int, minSize: Float): Float {
        fun wrap(): StaticLayout = StaticLayout.Builder.obtain(text, 0, text.length, paint, width.toInt().coerceAtLeast(1))
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setIncludePad(false)
            .setLineSpacing(0f, 1.1f)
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

    private fun s(id: Int, vararg args: Any): String = runCatching { context.getString(id, *args) }.getOrDefault("")
}
