/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.feedback

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationCompat
import com.music.spotui.data.preferences.Look
import com.music.spotui.di.PlaybackDecision
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.look.LocalLook
import app.myspoti.engine.R

/** A playback-session choice, not an Activity's timed message. */
internal object PlaybackRecovery {
    private val main = Handler(Looper.getMainLooper())
    private val decision = PlaybackDecision(SystemClock::elapsedRealtime)
    private const val CHANNEL = "playback_recovery"
    private const val ID = 0x24152
    private const val INTENT = "app.spotless.music.PLAYBACK_RECOVERY"

    private var app: Context? = null
    @Volatile private var lastChoice: PlaybackDecision.Choice? = null
    var current by mutableStateOf<PlaybackDecision.Choice?>(null)
        private set

    var countdownSeconds by mutableStateOf<Int?>(null)
        private set

    val automaticPending: Boolean get() = countdownSeconds != null

    // This Handler belongs to the playback process, not the composition. It still runs if the
    // user locks the screen or leaves the player, and a view recreation cannot reset the clock.
    private val tick = Runnable {
        val command = decision.current?.let(decision::tick)
        publish()
        command?.invoke()
    }

    fun show(context: Context, choice: PlaybackDecision.Choice) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post { show(context, choice) }
            return
        }
        if (!choice.isCurrent()) return
        app = context.applicationContext
        decision.offer(choice)
        publish()
    }

    fun clear() {
        val previous = lastChoice ?: return
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post { if (lastChoice === previous) clear() }
            return
        }
        decision.clear()
        publish()
    }

    fun perform(choice: PlaybackDecision.Choice, action: PlaybackDecision.Action) {
        val run = decision.take(choice, action)
        publish()
        run?.invoke()
    }

    fun clearOrphanNotice(context: Context) {
        if (current == null) runCatching { context.getSystemService(NotificationManager::class.java)?.cancel(ID) }
    }

    private fun publish() {
        val previous = current
        val wasAutomatic = automaticPending
        val next = decision.current
        val remaining = decision.remainingAutomaticMs()
        lastChoice = next
        current = next
        countdownSeconds = remaining?.let { ((it + 999L) / 1_000L).coerceAtLeast(1L).toInt() }
        val isAutomatic = automaticPending

        main.removeCallbacks(tick)
        if (remaining != null) main.postDelayed(tick, if (remaining == 0L) 0L else (remaining - 1L) % 1_000L + 1L)
        if (next == null) {
            app?.let(::clearOrphanNotice)
            app = null
        } else if (previous !== next || wasAutomatic != isAutomatic) {
            app?.let { notify(it, isAutomatic) }
        }
        // Keep the media service active while the countdown can start sound. Don't wake
        // the service on every visual tick, and stop reporting a pending start after cancel.
        if (wasAutomatic && (previous !== next || !isAutomatic)) previous?.automaticStateChanged?.invoke()
        if (isAutomatic && (previous !== next || !wasAutomatic)) next?.automaticStateChanged?.invoke()
    }

    private fun notify(context: Context, isAutomatic: Boolean) {
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        // Nothing about the song/account appears on the lock screen.
        runCatching {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(
                NotificationChannel(CHANNEL, context.getString(R.string.playback_recovery_title), NotificationManager.IMPORTANCE_LOW)
                    .apply { setShowBadge(false) }
            )
            val open = PendingIntent.getActivity(context, ID,
                Intent(INTENT).setClassName(context, "app.myspoti.MainActivity")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            manager.notify(ID, NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.msp_ic_notification)
                .setContentTitle(context.getString(R.string.playback_recovery_title))
                .setContentText(context.getString(
                    if (isAutomatic) R.string.playback_recovery_auto_notice else R.string.playback_recovery_notice
                ))
                .setContentIntent(open)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .setAutoCancel(true)
                .build())
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PlaybackRecoveryHost(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    LaunchedEffect(context) { PlaybackRecovery.clearOrphanNotice(context) }
    val choice = PlaybackRecovery.current?.takeIf { it.isCurrent() }
    if (!topNoticeShown(TopNotice.RECOVERY, choice != null) || choice == null) return
    // Immersive: the material and the ink of the look's other notices.
    val immersive = LocalLook.current == Look.IMMERSIVE
    val buttons = if (immersive) ButtonDefaults.textButtonColors(contentColor = Immersive.AccentInk) else ButtonDefaults.textButtonColors()
    val countdown = PlaybackRecovery.countdownSeconds
    BoxWithConstraints(modifier.safeDrawingPadding().padding(horizontal = 12.dp, vertical = 8.dp)) {
        val compact = maxHeight < 380.dp
        var expanded by remember(choice, compact) { mutableStateOf(!compact) }
        Card(
            modifier = Modifier.widthIn(max = 440.dp).fillMaxWidth(),
            shape = if (immersive) RoundedCornerShape(18.dp) else CardDefaults.shape,
            border = if (immersive) BorderStroke(0.5.dp, Immersive.GlassEdge) else null,
            colors = CardDefaults.cardColors(containerColor = if (immersive) Immersive.Raised else MaterialTheme.colorScheme.surface,
                contentColor = if (immersive) Immersive.Text else MaterialTheme.colorScheme.onSurface),
            elevation = CardDefaults.cardElevation(defaultElevation = if (immersive) 0.dp else 4.dp),
        ) {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
                TextButton(colors = buttons, onClick = { expanded = !expanded }) {
                    Text(stringResource(if (expanded) R.string.playback_recovery_collapse else R.string.playback_recovery_title))
                }
                if (countdown != null) {
                    val announcement = stringResource(R.string.playback_recovery_auto_notice)
                    Text(stringResource(R.string.playback_recovery_auto_countdown, countdown),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(horizontal = 8.dp).clearAndSetSemantics {
                            contentDescription = announcement
                            liveRegion = LiveRegionMode.Polite
                        })
                    TextButton(colors = buttons, onClick = { PlaybackRecovery.perform(choice, PlaybackDecision.Action.STAY_PAUSED) }) {
                        Text(stringResource(R.string.playback_recovery_stay_paused))
                    }
                }
                if (expanded) {
                    Text(choice.message, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 8.dp)
                        .semantics { if (countdown == null) liveRegion = LiveRegionMode.Polite })
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(colors = buttons, onClick = { PlaybackRecovery.perform(choice, PlaybackDecision.Action.RETRY) }) {
                            Text(stringResource(R.string.retry_button))
                        }
                        if (choice.hasNext) TextButton(colors = buttons, onClick = { PlaybackRecovery.perform(choice, PlaybackDecision.Action.NEXT) }) {
                            Text(stringResource(R.string.playback_recovery_next))
                        }
                        if (choice.allowsSpotify) TextButton(colors = buttons, onClick = { PlaybackRecovery.perform(choice, PlaybackDecision.Action.SPOTIFY) }) {
                            Text(stringResource(R.string.playback_recovery_spotify))
                        }
                    }
                }
            }
        }
    }
}
