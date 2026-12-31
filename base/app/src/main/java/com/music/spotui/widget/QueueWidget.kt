package com.music.spotui.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.view.View
import android.widget.RemoteViews
import app.myspoti.engine.R
import com.music.spotui.di.SongPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Home screen widget (4x2): the artwork, the song and its artist, previous / play / next, and the
 * two songs after it. A tap on the artwork opens the player, anywhere else the app. [show] is called
 * with each now-playing change and [showQueue] with each queue change; both keep what they drew on
 * disk ([WidgetSnapshot]) so the launcher's own redraw — after a reboot, or with the app not
 * running — still shows the last song. The buttons drive [SongPlayer]; with nothing to play they
 * open the app, which is where a song starts from.
 */
class QueueWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        content = card(context)
        render(context, manager, ids)
        loadArt(context, manager, ids)
    }

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_PREVIOUS -> SongPlayer.previous()
            ACTION_NEXT -> SongPlayer.next()
            ACTION_TOGGLE -> if (SongPlayer.isPlaying()) SongPlayer.pause(by = "widget") else SongPlayer.play(by = "widget")
            else -> super.onReceive(context, intent)
        }
    }

    companion object {
        private const val ACTION_PREVIOUS = "app.myspoti.queuewidget.PREVIOUS"
        private const val ACTION_TOGGLE = "app.myspoti.queuewidget.TOGGLE"
        private const val ACTION_NEXT = "app.myspoti.queuewidget.NEXT"

        /** The artwork's side: Glide decodes at the widget's size, off its disk cache. */
        private const val ART_PX = 200
        /** A peek row's cover. */
        private const val ROW_PX = 64
        /** The peek's covers kept: two rows, and the song before. */
        private const val ROW_CACHE = 4

        /** What the widget shows now: null until this process has drawn, or read the saved card. */
        @Volatile private var content: QueueWidgetContent? = null
        @Volatile private var art: Bitmap? = null
        @Volatile private var artUrl: String? = null
        private val rowCovers = java.util.LinkedHashMap<String, Bitmap>()
        private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        /** The song on screen changed (or its play state): draw it, and keep it for the next cold start. */
        fun show(context: Context, title: String, artist: String, coverUrl: String?, playing: Boolean, upNext: Iterable<QueueWidgetContent.Song>) {
            update(context, QueueWidgetContent.of(title, artist, coverUrl, playing, upNext))
        }

        /**
         * The queue changed while the song did not: the peek is redrawn over the card already drawn
         * (or the one saved from the last run — on a cold start that is the whole card).
         */
        fun showQueue(context: Context, upNext: List<QueueWidgetContent.Song>) {
            val card = card(context)
            val now = if (card.idle) null else QueueWidgetContent.Song(card.title, card.artist, card.coverUrl)
            update(context, card.copy(upNext = if (now == null) emptyList() else QueueWidgetContent.peek(now, upNext)))
        }

        private fun update(context: Context, next: QueueWidgetContent) {
            if (next == content) return
            content = next
            val app = context.applicationContext
            WidgetKit.save(app, next)
            val manager = AppWidgetManager.getInstance(app)
            val ids = manager.getAppWidgetIds(ComponentName(app, QueueWidget::class.java))
            if (ids.isEmpty()) return
            render(app, manager, ids)
            loadArt(app, manager, ids)
        }

        /** The card to act on: this process's, else the saved one, else an empty one. */
        private fun card(context: Context): QueueWidgetContent =
            content ?: WidgetKit.saved(context)

        /**
         * The artwork, once per song: Glide answers a cover already seen from its disk cache, and
         * decodes at the widget's size (a bare download decoded the 640 px original every time).
         */
        private fun loadArt(context: Context, manager: AppWidgetManager, ids: IntArray) {
            val card = content ?: return
            val wanted = card.coverUrl
            if (wanted != null && wanted != artUrl) io.launch {
                val bitmap = WidgetKit.cover(context, wanted, ART_PX) ?: return@launch
                // A later song may have replaced it meanwhile.
                if (content?.coverUrl != wanted) return@launch
                art = WidgetKit.rounded(bitmap, 8f / 48f)
                artUrl = wanted
                render(context, manager, ids)
            }
            for (row in card.rows) {
                val url = row.coverUrl ?: continue
                if (rowCovers.containsKey(url)) continue
                io.launch {
                    val bitmap = WidgetKit.cover(context, url, ROW_PX)?.let { WidgetKit.rounded(it, 0.2f) } ?: return@launch
                    synchronized(rowCovers) {
                        rowCovers[url] = bitmap
                        while (rowCovers.size > ROW_CACHE) rowCovers.remove(rowCovers.keys.first())
                    }
                    render(context, manager, ids)
                }
            }
        }

        private fun render(context: Context, manager: AppWidgetManager, ids: IntArray) {
            val card = content ?: return
            fun action(name: String, code: Int) = WidgetKit.action(context, QueueWidget::class.java, name, code, card.idle)
            val views = RemoteViews(context.packageName, R.layout.widget_queue).apply {
                WidgetKit.titles(this, context, R.id.widget_queue_title, R.id.widget_queue_artist, card.title, card.artist)
                val big = art.takeIf { card.coverUrl != null && artUrl == card.coverUrl }
                if (big != null) setImageViewBitmap(R.id.widget_queue_cover, big) else setImageViewResource(R.id.widget_queue_cover, R.mipmap.ic_launcher)
                WidgetKit.playButton(this, context, R.id.widget_queue_play_disc, R.id.widget_queue_play, card.playing)

                // The peek: its label and a row per song, gone when there is nothing to peek at.
                setViewVisibility(R.id.widget_queue_up_next, if (card.showsUpNext) View.VISIBLE else View.GONE)
                for (index in 0..1) {
                    val song = card.rows.getOrNull(index)
                    setViewVisibility(rowId(index, "row"), if (song != null) View.VISIBLE else View.GONE)
                    if (song == null) continue
                    setTextViewText(rowId(index, "title"), song.title)
                    setTextViewText(rowId(index, "artist"), song.artist)
                    val small = song.coverUrl?.let { url -> synchronized(rowCovers) { rowCovers[url] } }
                    if (small != null) setImageViewBitmap(rowId(index, "cover"), small)
                    else setImageViewResource(rowId(index, "cover"), R.mipmap.ic_launcher)
                }

                // With nothing to play the transport opens the app: never a button that does nothing.
                setOnClickPendingIntent(R.id.widget_queue_previous, action(ACTION_PREVIOUS, 1))
                setOnClickPendingIntent(R.id.widget_queue_play, action(ACTION_TOGGLE, 2))
                setOnClickPendingIntent(R.id.widget_queue_next, action(ACTION_NEXT, 3))
                // Anywhere but a button opens the player. The artwork is given it too: it is a tap target of its own.
                for (part in intArrayOf(R.id.widget_queue_cover, R.id.widget_queue_root)) setOnClickPendingIntent(part, WidgetKit.openCard(context, card.idle))
            }
            manager.updateAppWidget(ids, views)
        }

        private fun rowId(index: Int, part: String): Int = when (index) {
            0 -> when (part) {
                "row" -> R.id.widget_queue_row1
                "cover" -> R.id.widget_queue_row1_cover
                "title" -> R.id.widget_queue_row1_title
                else -> R.id.widget_queue_row1_artist
            }
            else -> when (part) {
                "row" -> R.id.widget_queue_row2
                "cover" -> R.id.widget_queue_row2_cover
                "title" -> R.id.widget_queue_row2_title
                else -> R.id.widget_queue_row2_artist
            }
        }
    }
}
