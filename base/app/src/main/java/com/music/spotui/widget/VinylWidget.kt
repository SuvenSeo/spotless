package com.music.spotui.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.view.View
import android.widget.RemoteViews
import app.myspoti.engine.R
import com.music.spotui.di.SongPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Home screen widget (3x2), beside [NowPlayingWidget]: the cover as the label of a record, turning
 * while a song plays, with previous, play / pause and next. [show] is called with each now-playing
 * change; the buttons drive [SongPlayer]. The record's motion is the framework's own indeterminate
 * ring: a widget has no frame clock to spin a bitmap with.
 */
class VinylWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = draw(context.applicationContext, manager, ids)

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_PREVIOUS -> SongPlayer.previous()
            ACTION_TOGGLE -> if (SongPlayer.isPlaying()) SongPlayer.pause(by = "widget") else SongPlayer.play(by = "widget")
            ACTION_NEXT -> SongPlayer.next()
            else -> super.onReceive(context, intent)
        }
    }

    companion object {
        private const val ACTION_PREVIOUS = "app.myspoti.vinyl.PREVIOUS"
        private const val ACTION_TOGGLE = "app.myspoti.vinyl.TOGGLE"
        private const val ACTION_NEXT = "app.myspoti.vinyl.NEXT"
        /** The label's side: small, rounded, drawn from Glide's cached decode. */
        private const val LABEL_PX = 160

        private data class Shown(val title: String, val artist: String, val coverUrl: String?, val playing: Boolean)

        /** What the widget shows: null until this process was told, or read the saved song. */
        @Volatile private var shown: Shown? = null
        @Volatile private var label: Bitmap? = null
        @Volatile private var labelUrl: String? = null
        private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        /** The track on screen changed (or its play state): turn or stop the record, and redraw. */
        fun show(context: Context, title: String, artist: String, coverUrl: String?, playing: Boolean) {
            val next = Shown(title, artist, coverUrl?.takeIf { it.isNotBlank() }, playing)
            if (next == shown) return
            shown = next
            val app = context.applicationContext
            val manager = AppWidgetManager.getInstance(app)
            val ids = manager.getAppWidgetIds(ComponentName(app, VinylWidget::class.java))
            if (ids.isNotEmpty()) draw(app, manager, ids)
        }

        private fun draw(context: Context, manager: AppWidgetManager, ids: IntArray) {
            val s = shown ?: WidgetKit.saved(context).let { Shown(it.title, it.artist, it.coverUrl, false) }.also { shown = it }
            render(context, manager, ids, s)
            val url = s.coverUrl ?: return
            if (url != labelUrl) io.launch {
                val bitmap = WidgetKit.cover(context, url, LABEL_PX) ?: return@launch
                // A later track may have replaced it meanwhile.
                val now = shown?.takeIf { it.coverUrl == url } ?: return@launch
                label = round(bitmap)
                labelUrl = url
                render(context, manager, ids, now)
            }
        }

        private fun render(context: Context, manager: AppWidgetManager, ids: IntArray, s: Shown) {
            val animations = android.provider.Settings.Global.getFloat(context.contentResolver,
                android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) != 0f
            val content = VinylContent.of(s.title, s.artist, s.coverUrl, s.playing, animations)
            val idle = content.title.isBlank()
            fun action(name: String, code: Int) = WidgetKit.action(context, VinylWidget::class.java, name, code, idle)
            val views = RemoteViews(context.packageName, R.layout.widget_vinyl).apply {
                WidgetKit.titles(this, context, R.id.widget_vinyl_title, R.id.widget_vinyl_artist, content.title, content.artist)
                setViewVisibility(R.id.widget_vinyl_spin, if (content.spinning) View.VISIBLE else View.GONE)
                val art = label.takeIf { s.coverUrl != null && labelUrl == s.coverUrl }
                if (art != null) setImageViewBitmap(R.id.widget_vinyl_label, art)
                else setImageViewResource(R.id.widget_vinyl_label, R.mipmap.ic_launcher)
                WidgetKit.playButton(this, context, R.id.widget_vinyl_play_disc, R.id.widget_vinyl_play, content.playing)
                setOnClickPendingIntent(R.id.widget_vinyl_previous, action(ACTION_PREVIOUS, 1))
                setOnClickPendingIntent(R.id.widget_vinyl_play, action(ACTION_TOGGLE, 2))
                setOnClickPendingIntent(R.id.widget_vinyl_next, action(ACTION_NEXT, 3))
                // Anywhere but a button opens the player. The artwork is given it too: it is a tap target of its own.
                for (part in intArrayOf(R.id.widget_vinyl_record, R.id.widget_vinyl_root)) setOnClickPendingIntent(part, WidgetKit.openCard(context, idle))
            }
            manager.updateAppWidget(ids, views)
        }

        /** The label as a disc: the cover's centre, cropped round, with the record's groove at its edge. */
        private fun round(bitmap: Bitmap): Bitmap {
            val size = minOf(bitmap.width, bitmap.height)
            val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            val path = Path().apply { addCircle(size / 2f, size / 2f, size / 2f, Path.Direction.CW) }
            canvas.clipPath(path)
            val left = (bitmap.width - size) / 2
            val top = (bitmap.height - size) / 2
            canvas.drawBitmap(bitmap, Rect(left, top, left + size, top + size), Rect(0, 0, size, size), Paint(Paint.FILTER_BITMAP_FLAG))
            canvas.drawCircle(size / 2f, size / 2f, size / 2f - 1f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2f; color = 0xFF111111.toInt() })
            return out
        }
    }
}
