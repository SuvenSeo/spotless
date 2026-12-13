package com.music.spotui.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.view.View
import android.widget.RemoteViews
import androidx.compose.ui.graphics.toArgb
import app.myspoti.engine.R
import com.music.spotui.di.SongPlayer
import com.music.spotui.shortcuts.HomeShortcuts
import com.music.spotui.ui.navigation.Routes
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
        content = WidgetSnapshot.decode(prefs(context).getString(KEY, null))?.content()
            ?: QueueWidgetContent.of("", "", null, false, emptyList())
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

        private const val PREFS = "widget_queue"
        private const val KEY = "card"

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
            prefs(app).edit().putString(KEY, WidgetSnapshot().withContent(next).encode()).apply()
            val manager = AppWidgetManager.getInstance(app)
            val ids = manager.getAppWidgetIds(ComponentName(app, QueueWidget::class.java))
            if (ids.isEmpty()) return
            render(app, manager, ids)
            loadArt(app, manager, ids)
        }

        /** The card to act on: this process's, else the saved one, else an empty one. */
        private fun card(context: Context): QueueWidgetContent =
            content ?: WidgetSnapshot.decode(prefs(context).getString(KEY, null))?.content()
                ?: QueueWidgetContent.of("", "", null, false, emptyList())

        /**
         * The artwork, once per song: Glide answers a cover already seen from its disk cache, and
         * decodes at the widget's size (a bare download decoded the 640 px original every time).
         */
        private fun loadArt(context: Context, manager: AppWidgetManager, ids: IntArray) {
            val card = content ?: return
            val wanted = card.coverUrl
            if (wanted != null && wanted != artUrl) io.launch {
                val bitmap = runCatching { glide(context, wanted, ART_PX) }.getOrNull() ?: return@launch
                // A later song may have replaced it meanwhile.
                if (content?.coverUrl != wanted) return@launch
                art = bitmap
                artUrl = wanted
                render(context, manager, ids)
            }
            for (row in card.rows) {
                val url = row.coverUrl ?: continue
                if (rowCovers.containsKey(url)) continue
                io.launch {
                    val bitmap = runCatching { glide(context, url, ROW_PX) }.getOrNull() ?: return@launch
                    synchronized(rowCovers) {
                        rowCovers[url] = bitmap
                        while (rowCovers.size > ROW_CACHE) rowCovers.remove(rowCovers.keys.first())
                    }
                    render(context, manager, ids)
                }
            }
        }

        private fun glide(context: Context, url: String, px: Int): Bitmap? =
            com.bumptech.glide.Glide.with(context).asBitmap().load(url).submit(px, px).get()

        private fun render(context: Context, manager: AppWidgetManager, ids: IntArray) {
            val card = content ?: return
            val openApp = appIntent(context)
            val views = RemoteViews(context.packageName, R.layout.widget_queue).apply {
                setTextViewText(R.id.widget_queue_title,
                    if (card.idle) context.getString(R.string.app_name) else card.title)
                setTextViewText(R.id.widget_queue_artist,
                    if (card.idle) context.getString(R.string.widget_queue_idle) else card.artist)
                val big = art.takeIf { artUrl == card.coverUrl }
                if (big != null) setImageViewBitmap(R.id.widget_queue_cover, big) else setImageViewResource(R.id.widget_queue_cover, R.mipmap.ic_launcher)
                setImageViewResource(R.id.widget_queue_play,
                    if (card.playing) app.myspoti.host.android.R.drawable.msp_ic_pause else app.myspoti.host.android.R.drawable.msp_ic_play)
                // The accent picked in Settings, as the widgets beside this one.
                setInt(R.id.widget_queue_play, "setColorFilter", com.music.spotui.data.api.SupportReminder.accentColor.toArgb())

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
                if (card.idle) {
                    setOnClickPendingIntent(R.id.widget_queue_previous, openApp)
                    setOnClickPendingIntent(R.id.widget_queue_play, openApp)
                    setOnClickPendingIntent(R.id.widget_queue_next, openApp)
                } else {
                    setOnClickPendingIntent(R.id.widget_queue_previous, action(context, ACTION_PREVIOUS, 1))
                    setOnClickPendingIntent(R.id.widget_queue_play, action(context, ACTION_TOGGLE, 2))
                    setOnClickPendingIntent(R.id.widget_queue_next, action(context, ACTION_NEXT, 3))
                }
                // The artwork opens the player; the rest of the card opens the app.
                playerIntent(context)?.let { setOnClickPendingIntent(R.id.widget_queue_cover, it) }
                if (openApp != null) setOnClickPendingIntent(R.id.widget_queue_root, openApp)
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

        private fun action(context: Context, action: String, code: Int) = PendingIntent.getBroadcast(
            context, code, Intent(context, QueueWidget::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        /** The player, by the route the app's own shortcuts use (App.kt opens the player sheet on it). */
        private fun playerIntent(context: Context): PendingIntent? = PendingIntent.getActivity(context, 5,
            Intent(context, app.myspoti.MainActivity::class.java)
                .setAction(HomeShortcuts.ACTION)
                .putExtra(HomeShortcuts.EXTRA_ROUTE, Routes.Player.route)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

        private fun appIntent(context: Context): PendingIntent? {
            val open = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return null
            return PendingIntent.getActivity(context, 4, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }

        private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }
}
