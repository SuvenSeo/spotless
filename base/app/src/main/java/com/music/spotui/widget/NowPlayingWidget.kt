package com.music.spotui.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.widget.RemoteViews
import app.myspoti.engine.R
import com.music.spotui.di.SongPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Home screen widget (4x1): the current track with previous, play / pause and next.
 * [show] is called with each now-playing change; the buttons drive [SongPlayer]. After a restart it
 * draws the song saved last (see [WidgetKit.saved]); with none, its buttons open the app.
 */
class NowPlayingWidget : AppWidgetProvider() {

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
        private const val ACTION_PREVIOUS = "app.myspoti.widget.PREVIOUS"
        private const val ACTION_TOGGLE = "app.myspoti.widget.TOGGLE"
        private const val ACTION_NEXT = "app.myspoti.widget.NEXT"
        /** The cover's side: the widget's artwork as this code has always drawn it. */
        private const val COVER_PX = 160
        /** 8 dp corners on the 48 dp cover. */
        private const val CORNER = 8f / 48f

        private data class Shown(val title: String, val artist: String, val coverUrl: String?, val playing: Boolean)

        /** What the widget shows: null until this process was told, or read the saved song. */
        @Volatile private var shown: Shown? = null
        @Volatile private var cover: Bitmap? = null
        @Volatile private var coverUrl: String? = null
        private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        /** The track on screen changed (or its play state): redraw the widgets, if any. */
        fun show(context: Context, title: String, artist: String, coverUrl: String?, playing: Boolean) {
            val next = Shown(title, artist, coverUrl?.takeIf { it.isNotBlank() }, playing)
            if (next == shown) return
            shown = next
            val app = context.applicationContext
            val manager = AppWidgetManager.getInstance(app)
            val ids = manager.getAppWidgetIds(ComponentName(app, NowPlayingWidget::class.java))
            if (ids.isNotEmpty()) draw(app, manager, ids)
        }

        private fun draw(context: Context, manager: AppWidgetManager, ids: IntArray) {
            val s = shown ?: WidgetKit.saved(context).let { Shown(it.title, it.artist, it.coverUrl, false) }.also { shown = it }
            render(context, manager, ids, s)
            val url = s.coverUrl ?: return
            if (url != coverUrl) io.launch {
                val bmp = WidgetKit.cover(context, url, COVER_PX) ?: return@launch
                // A later track may have replaced it meanwhile.
                val now = shown?.takeIf { it.coverUrl == url } ?: return@launch
                cover = WidgetKit.rounded(bmp, CORNER)
                coverUrl = url
                render(context, manager, ids, now)
            }
        }

        private fun render(context: Context, manager: AppWidgetManager, ids: IntArray, s: Shown) {
            val idle = s.title.isBlank()
            fun action(name: String, code: Int) = WidgetKit.action(context, NowPlayingWidget::class.java, name, code, idle)
            val views = RemoteViews(context.packageName, R.layout.widget_now_playing).apply {
                WidgetKit.titles(this, context, R.id.widget_title, R.id.widget_artist, s.title, s.artist)
                val bmp = cover.takeIf { s.coverUrl != null && coverUrl == s.coverUrl }
                if (bmp != null) setImageViewBitmap(R.id.widget_cover, bmp) else setImageViewResource(R.id.widget_cover, R.mipmap.ic_launcher)
                WidgetKit.playButton(this, context, R.id.widget_play_disc, R.id.widget_play, s.playing)
                setOnClickPendingIntent(R.id.widget_previous, action(ACTION_PREVIOUS, 1))
                setOnClickPendingIntent(R.id.widget_play, action(ACTION_TOGGLE, 2))
                setOnClickPendingIntent(R.id.widget_next, action(ACTION_NEXT, 3))
                // Anywhere but a button opens the player. The artwork is given it too: it is a tap target of its own.
                for (part in intArrayOf(R.id.widget_cover, R.id.widget_root)) setOnClickPendingIntent(part, WidgetKit.openCard(context, idle))
            }
            manager.updateAppWidget(ids, views)
        }
    }
}
