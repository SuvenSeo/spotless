package com.music.spotui.ui.immersive.components

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.myspoti.engine.R
import com.music.spotui.data.AppVisible
import com.music.spotui.data.NewReleaseNotifier
import com.music.spotui.data.PermissionMoments
import com.music.spotui.data.offline.OfflineStatus
import com.music.spotui.data.offline.OfflineStore
import com.music.spotui.ui.components.AudioRoute
import com.music.spotui.ui.components.rememberAudioRoute
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.pages.ImmersiveSwitchRow
import com.music.spotui.ui.immersive.sheets.ImmersiveSheet
import com.music.spotui.ui.immersive.sheets.ImmersiveSheetTitle
import com.music.spotui.ui.immersive.shell.GlassHold
import com.music.spotui.ui.navigation.PlayerSheet
import com.music.spotui.ui.navigation.Routes
import com.music.spotui.ui.screens.Setup
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** A permission, what it is for, and the Android version that asks for it. */
private enum class FirstAsk(val permission: String, val sdk: Int, val title: Int, val detail: Int) {
    DOWNLOADS(Manifest.permission.POST_NOTIFICATIONS, 33, R.string.entry_ask_downloads_title, R.string.entry_ask_downloads_detail),
    RELEASES(Manifest.permission.POST_NOTIFICATIONS, 33, R.string.entry_ask_releases_title, R.string.entry_ask_releases_detail),
    HEADPHONES(Manifest.permission.BLUETOOTH_CONNECT, 31, R.string.entry_ask_headphones_title, R.string.entry_ask_headphones_detail),
}

/** Never granted, never refused in Android's own question, and this reason not given yet. */
private fun askable(context: Context, ask: FirstAsk): Boolean = Build.VERSION.SDK_INT >= ask.sdk &&
    context.checkSelfPermission(ask.permission) != PackageManager.PERMISSION_GRANTED &&
    !Setup.askedOnFirstUse(context, ask.permission) && !Setup.askedOnFirstUse(context, ask.name)

/** A download that starts this soon after a touch was asked for; any other is the app's own. */
private const val TAP_MS = 5_000L

/**
 * The permissions the short setup leaves out, each asked once, when something the user just did needs
 * it, and with one line of why before Android's own question: notifications when a download is started
 * by hand, or when an artist is followed or the releases are opened (their alerts are on, and silent
 * without it); Bluetooth when the player opens with headphones on. Phone files are asked where they
 * are opened, and the battery exemption stays in Settings. [route] is the page on screen.
 */
@Composable
fun FirstUsePermissions(route: String?) {
    val ctx = LocalContext.current
    val shortSetup = remember { Setup.asksOnFirstUse(ctx) }
    var ask by remember { mutableStateOf<FirstAsk?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

    suspend fun offer(reason: FirstAsk) {
        if (ask != null || !askable(ctx, reason)) return
        // The sheet the tap came from leaves first.
        withTimeoutOrNull(4_000) { snapshotFlow { GlassHold.held }.first { !it } } ?: return
        delay(400)
        if (ask == null && AppVisible.value) ask = reason
    }

    if (shortSetup) {
        val downloading by remember {
            derivedStateOf { OfflineStore.status.values.any { it is OfflineStatus.Queued || it is OfflineStatus.Downloading } }
        }
        LaunchedEffect(downloading) {
            if (downloading && SystemClock.elapsedRealtime() - AppVisible.lastTouchAt < TAP_MS) offer(FirstAsk.DOWNLOADS)
        }
        if (askable(ctx, FirstAsk.HEADPHONES)) {
            val headphones = rememberAudioRoute().kind == AudioRoute.Kind.BLUETOOTH
            val player = PlayerSheet.covering.value
            LaunchedEffect(headphones, player) { if (headphones && player) offer(FirstAsk.HEADPHONES) }
        }
    }
    LaunchedEffect(route) {
        if (NewReleaseNotifier.on && (route == Routes.WhatsNew.route || route == Routes.Messages.route)) {
            delay(1_200) // the page first
            offer(FirstAsk.RELEASES)
        }
    }
    LaunchedEffect(Unit) {
        PermissionMoments.artistFollowed.collect { if (NewReleaseNotifier.on) offer(FirstAsk.RELEASES) }
    }

    ask?.let { reason ->
        LaunchedEffect(reason) { Setup.setAskedOnFirstUse(ctx, reason.name) }
        ImmersiveSheet(onDismiss = { ask = null }) {
            ImmersiveSheetTitle(stringResource(reason.title))
            Text(stringResource(reason.detail), style = Immersive.Subhead, modifier = Modifier.padding(horizontal = 22.dp))
            Column(Modifier.padding(horizontal = 22.dp, vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ImmersiveButton(stringResource(R.string.setup_enable), onClick = {
                    ask = null
                    Setup.setAskedOnFirstUse(ctx, reason.permission)
                    runCatching { launcher.launch(reason.permission) }
                }, modifier = Modifier.fillMaxWidth(), filled = true)
                ImmersiveButton(stringResource(R.string.entry_ask_not_now), onClick = { ask = null }, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

/**
 * Settings: the new-release alerts. On only when they can really be shown: without the permission the
 * switch reads off and says why, and turning it on asks Android, or opens its page once it stopped asking.
 */
@Composable
fun ReleaseNotifyRow() {
    val ctx = LocalContext.current
    var allowed by remember { mutableStateOf(NotificationManagerCompat.from(ctx).areNotificationsEnabled()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { allowed = NotificationManagerCompat.from(ctx).areNotificationsEnabled() }
    fun openSettings() {
        runCatching {
            ctx.startActivity(Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, ctx.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
    var askedAt by remember { mutableStateOf(0L) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        allowed = granted
        // Answered at once: Android no longer shows its question, its settings page is the only way.
        if (!granted && SystemClock.elapsedRealtime() - askedAt < 500L) openSettings()
    }
    ImmersiveSwitchRow(
        stringResource(R.string.settings_release_notify),
        checked = NewReleaseNotifier.on && allowed,
        onChecked = { wanted ->
            NewReleaseNotifier.setOn(ctx, wanted)
            if (wanted && !allowed) {
                askedAt = SystemClock.elapsedRealtime()
                if (Build.VERSION.SDK_INT >= 33) runCatching { launcher.launch(Manifest.permission.POST_NOTIFICATIONS) } else openSettings()
            }
        },
        detail = stringResource(if (NewReleaseNotifier.on && !allowed) R.string.entry_release_notify_blocked else R.string.settings_release_notify_detail),
    )
}
