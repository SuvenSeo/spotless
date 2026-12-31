package com.music.spotui.data.offline

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import app.myspoti.engine.R
import com.music.spotui.di.Graph
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * The downloads' one notification: the queue's progress, updated in place, and gone when the
 * queue is over. It is a foreground service while there is work, so the phone does not freeze
 * the app mid-file and the progress keeps showing with the app in the background (Android 14).
 */
object DownloadNotice {
    const val ID = 7411
    private const val CHANNEL = "downloads"

    /** Shown at most this often: a download's progress ticks every 400 ms. */
    private const val MIN_GAP_MS = 500L

    /** Songs in this run, downloaded so far, failed. */
    private val total = AtomicInteger()
    private val finished = AtomicInteger()
    private val failed = AtomicInteger()

    /** The downloads in flight with a known progress, by track id, 0..1. */
    private val partials = ConcurrentHashMap<String, Float>()
    @Volatile private var current = ""
    private val shownAt = AtomicLong(0)
    @Volatile private var foreground = false

    /** A run is on screen: counts only move for the run the notification is about. */
    @Volatile private var listed = false

    /** [count] songs joined the queue. */
    fun enqueued(count: Int) {
        if (count <= 0) return
        total.addAndGet(count)
        listed = true
        holdForeground()
        show()
    }

    /** A download moved: [fraction] 0..1, or -1 while its size is not known yet. */
    fun progress(trackId: String, title: String, fraction: Float) {
        if (!listed) return
        if (title.isNotBlank()) current = title
        if (fraction >= 0f) partials[trackId] = fraction else partials.remove(trackId)
        show()
    }

    /** One song's download ended: downloaded, or failed. */
    fun ended(trackId: String, ok: Boolean) {
        if (!listed) return
        partials.remove(trackId)
        if (ok) finished.incrementAndGet() else failed.incrementAndGet()
        show()
    }

    /**
     * Nothing is queued any more. The last state replaces the progress notification in the same
     * place: what came of the queue, or nothing when the user stopped it.
     */
    fun drained() {
        // A queue stopped and started again may report the first drain twice: only the run on
        // screen is answered, once.
        if (!listed) return
        listed = false
        val done = finished.get()
        val bad = failed.get()
        total.set(0); finished.set(0); failed.set(0); partials.clear(); current = ""
        val context = context() ?: return
        if (done + bad == 0) NotificationManagerCompat.from(context).cancel(ID)
        else post(context, completion(context, done, bad))
        releaseForeground()
    }

    /**
     * Android ended the time it gives the app for background downloads: the queue waits, and the
     * notification says so. A tap opens the app, which starts the downloads again.
     */
    fun paused() {
        val context = context() ?: return
        post(context, base(context, context.getString(R.string.download_notice_paused_title),
            context.getString(R.string.download_notice_paused_text)).setOngoing(false).setAutoCancel(true).build())
        releaseForeground()
    }

    /** The paused queue goes on (the app is in front): the run's notification and service come back. */
    fun resumed() {
        listed = true
        holdForeground()
        shownAt.set(0)
        show()
    }

        /** The service could not be put in the foreground: the downloads wait for the app to be opened. */
    internal fun foregroundRefused(reason: Throwable) {
        foreground = false
        runCatching { app.myspoti.host.android.Logbook.log("downloads: foreground service refused: ${reason.javaClass.simpleName}") }
        OfflineDownloader.pauseForSystemLimit()
    }

    /** The notification the foreground service starts with: Android expects it right away. */
    internal fun notification(context: Context): Notification =
        if (total.get() > 0) progress(context) else base(context, context.getString(R.string.download_notice_complete_title), "").build()

    private fun show() {
        val context = context() ?: return
        if (total.get() <= 0) return
        val now = SystemClock.elapsedRealtime()
        if (now - shownAt.get() < MIN_GAP_MS) return
        shownAt.set(now)
        post(context, progress(context))
    }

    private fun progress(context: Context): Notification {
        val all = total.get()
        val scale = all.coerceAtLeast(1)
        val done = finished.get()
        val at = (done + partials.values.sumOf { it.toDouble() }).toFloat()
        val title = context.getString(R.string.download_notice_title, (done + 1).coerceAtMost(all), all)
        return base(context, title, current.ifBlank { context.getString(R.string.download_notice_waiting) })
            .setProgress(100, (at / scale * 100).toInt().coerceIn(0, 100), partials.isEmpty())
            .setOngoing(true)
            .build()
    }

    private fun completion(context: Context, done: Int, bad: Int): Notification {
        val parts = mutableListOf<String>()
        if (done > 0) parts += context.resources.getQuantityString(R.plurals.download_notice_done, done, done)
        if (bad > 0) parts += context.resources.getQuantityString(R.plurals.download_notice_failed, bad, bad)
        return base(context, context.getString(R.string.download_notice_complete_title), parts.joinToString(" · "))
            .setOngoing(false)
            .setAutoCancel(true)
            .build()
    }

    private fun base(context: Context, title: String, text: String): NotificationCompat.Builder =
        NotificationCompat.Builder(context, channel(context))
            .setSmallIcon(R.drawable.msp_ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setOnlyAlertOnce(true)
            .setContentIntent(open(context))
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)

    private fun channel(context: Context): String {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL) == null) manager.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.download_notice_channel), NotificationManager.IMPORTANCE_LOW)
                .apply { setShowBadge(false) })
        return CHANNEL
    }

    /** The app, on the Downloads screen's page: a tap brings the queue back into view. */
    private fun open(context: Context): PendingIntent = PendingIntent.getActivity(
        context, 6, com.music.spotui.shortcuts.HomeShortcuts.routeIntent(context, com.music.spotui.ui.navigation.Routes.Downloads.route),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun post(context: Context, n: Notification) {
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        runCatching { NotificationManagerCompat.from(context).notify(ID, n) }
    }

    /** The queue has work: the app is held out of the frozen-app state until it drains. */
    private fun holdForeground() {
        val context = context() ?: return
        if (foreground) return
        foreground = true
        // Refused when the app is in the background (Android 12): the notification alone shows then.
        runCatching { ContextCompat.startForegroundService(context, Intent(context, DownloadNoticeService::class.java)) }
            .onFailure { foreground = false }
    }

    private fun releaseForeground() {
        val context = context() ?: return
        if (!foreground) return
        foreground = false
        // Allowed with the service running (the app is not in the background then); a refusal
        // leaves nothing to stop the ongoing notification, so the service is dropped outright.
        runCatching { context.startService(Intent(context, DownloadNoticeService::class.java).setAction(DownloadNoticeService.ACTION_FINISH)) }
            .onFailure { runCatching { context.stopService(Intent(context, DownloadNoticeService::class.java)) } }
    }

    private fun context(): Context? = runCatching { Graph.app }.getOrNull()
}

/**
 * Holds the app out of Android's frozen-app state while downloads are queued. The notification
 * it shows is [DownloadNotice]'s, updated in place by the queue itself.
 */
class DownloadNoticeService : Service() {
    companion object {
        /** The queue is over: stop, leaving the notification as it was posted. */
        const val ACTION_FINISH = "com.music.spotui.data.offline.FINISH"
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Within a few seconds of the start, or Android kills the app: also when a finish comes
        // in first (the queue ended before the service caught up).
        val started = runCatching {
            startForeground(DownloadNotice.ID, DownloadNotice.notification(this), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        }
        started.exceptionOrNull()?.let { refused ->
            // Not swallowed: without the foreground the service must stop at once, or Android ends
            // the app a few seconds later. The queue waits for the app to be opened.
            stopSelf()
            if (intent?.action != ACTION_FINISH) DownloadNotice.foregroundRefused(refused)
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_FINISH) {
            // Detached, so the outcome posted just before stays on screen and clears on tap.
            stopForeground(STOP_FOREGROUND_DETACH)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    /**
     * Android 15+: the app's data-sync time for the day is over. The service has to stop now, or
     * Android ends the app; the downloads wait, and start again when the app is opened.
     */
    override fun onTimeout(startId: Int, fgsType: Int) {
        runCatching { app.myspoti.host.android.Logbook.log("downloads: foreground time limit reached") }
        OfflineDownloader.pauseForSystemLimit()
        stopForeground(STOP_FOREGROUND_DETACH)
        stopSelf()
    }
}
