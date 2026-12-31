/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.widget

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.widget.RemoteViews
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import app.myspoti.engine.R
import com.music.spotui.data.api.SupportReminder
import com.music.spotui.data.preferences.Look
import com.music.spotui.data.preferences.LookPref
import com.music.spotui.shortcuts.HomeShortcuts
import com.music.spotui.ui.immersive.screens.HomeAccent
import com.music.spotui.ui.immersive.screens.HomeOnAccent
import com.music.spotui.ui.navigation.Routes

/**
 * What the three widgets share, so they read as one family: the song saved for a redraw without the
 * app, the round play button, rounded covers, and what a tap opens. Their card and its ink are
 * resources (light, and dark in values-night), so the launcher follows the phone by itself.
 */
internal object WidgetKit {
    private const val PREFS = "widget_queue"
    private const val KEY = "card"

    /** The song last shown, for a launcher that asks after a restart. Nothing plays then, whatever was saved. */
    fun saved(context: Context): QueueWidgetContent =
        WidgetSnapshot.decode(prefs(context).getString(KEY, null))?.content()?.copy(playing = false)
            ?: QueueWidgetContent.of("", "", null, false, emptyList())

    fun save(context: Context, card: QueueWidgetContent) =
        prefs(context).edit().putString(KEY, WidgetSnapshot().withContent(card).encode()).apply()

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /**
     * A cover at the widget's size, off the main thread: Glide answers one already seen from its disk
     * cache (a bare download decoded the 640 px original every time). Null when it cannot be had.
     */
    fun cover(context: Context, url: String, px: Int): Bitmap? = runCatching {
        com.bumptech.glide.Glide.with(context.applicationContext).asBitmap()
            .load(com.music.spotui.ui.components.spotifyImageUrl(url))
            // Drawn on a canvas to round it, which a hardware bitmap does not allow.
            .disallowHardwareConfig().submit(px, px).get()
    }.getOrNull()

    /** [bitmap] with its corners rounded by [share] of its side. */
    fun rounded(bitmap: Bitmap, share: Float): Bitmap {
        val out = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val radius = minOf(bitmap.width, bitmap.height) * share
        canvas.drawRoundRect(RectF(0f, 0f, bitmap.width.toFloat(), bitmap.height.toFloat()), radius, radius, paint)
        paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
        canvas.drawBitmap(bitmap, 0f, 0f, paint)
        return out
    }

    /** The play button: a disc in Home's green or the accent chosen, its glyph, and what a tap does now, for TalkBack. */
    fun playButton(views: RemoteViews, context: Context, disc: Int, button: Int, playing: Boolean) {
        val immersive = LookPref.look == Look.IMMERSIVE
        views.setInt(disc, "setColorFilter", (if (immersive) HomeAccent else SupportReminder.accentColor).toArgb())
        views.setInt(button, "setColorFilter", (if (immersive) HomeOnAccent else Color.Black).toArgb())
        views.setImageViewResource(button,
            if (playing) app.myspoti.host.android.R.drawable.msp_ic_pause else app.myspoti.host.android.R.drawable.msp_ic_play)
        views.setContentDescription(button, context.getString(
            if (playing) app.myspoti.host.android.R.string.msp_pause else app.myspoti.host.android.R.string.msp_play))
    }

    /** The song's two lines, or what to do when there is none. */
    fun titles(views: RemoteViews, context: Context, titleId: Int, artistId: Int, title: String, artist: String) {
        views.setTextViewText(titleId, title.ifBlank { context.getString(R.string.app_name) })
        views.setTextViewText(artistId, if (title.isBlank()) context.getString(R.string.widget_queue_idle) else artist)
    }

    /** The card itself: the full player, or the app's own page while there is no song to show there. */
    fun openCard(context: Context, idle: Boolean): PendingIntent? = if (idle) openApp(context) else openPlayer(context)

    /** The full player, by the route the app's own shortcuts use. */
    fun openPlayer(context: Context): PendingIntent = PendingIntent.getActivity(context, 5,
        HomeShortcuts.routeIntent(context, Routes.Player.route),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    fun openApp(context: Context): PendingIntent? {
        val open = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return null
        return PendingIntent.getActivity(context, 4, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    /** A button of [widget]: its command, or the app when there is nothing to command. */
    fun action(context: Context, widget: Class<*>, action: String, code: Int, idle: Boolean): PendingIntent? =
        if (idle) openApp(context) else PendingIntent.getBroadcast(
            context, code, Intent(context, widget).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
}
