package com.music.spotui.ui.components

import com.music.spotui.ui.theme.LookText
import com.music.spotui.ui.theme.LookMuted
import com.music.spotui.ui.theme.tone

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.myspoti.engine.BuildConfig
import app.myspoti.engine.R
import com.music.spotui.data.api.AppUpdater
import com.music.spotui.data.api.SupportReminder
import com.music.spotui.data.api.rememberUpdateCheckState
import com.music.spotui.ui.theme.AppAccent
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.heightIn
import com.music.spotui.data.api.UpdateChecker
import com.music.spotui.data.api.UpdateCheckState
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.sheets.ImmersiveSheetDivider
import com.music.spotui.ui.immersive.sheets.InstalledReleaseSheet
import kotlinx.coroutines.CoroutineScope
import com.music.spotui.ui.immersive.sheets.OpenSourceNotices
import com.music.spotui.ui.navigation.isImmersive
import com.music.spotui.updateRelease

private fun openUrl(context: Context, url: String) {
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

/** App identity and updates, without community or donation links. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutSheet(onDismiss: () -> Unit) {
    com.music.spotui.extensions.ProtectedSurfaceEffect(app.myspoti.extensions.ProtectedSurface.ABOUT)
    // Swap the two modal windows rather than stacking them. Keep an in-progress check
    // alive, along with its timestamp, the scroll position and any expanded notices.
    val scope = rememberCoroutineScope()
    val check = rememberUpdateCheckState(LocalContext.current, openCard = false)
    val stateHolder = rememberSaveableStateHolder()
    val context = LocalContext.current
    val notes = remember { UpdateChecker.cleanNotes(BuildConfig.INSTALLED_RELEASE_NOTES) }
    val history = remember(context, notes) {
        com.music.spotui.data.api.ReleaseHistory.view(
            BuildConfig.VERSION_NAME, notes,
            com.music.spotui.data.api.InstalledReleaseHistory.previous(context),
            BuildConfig.INSTALLED_RELEASE_HISTORY,
        )
    }
    val hasNotes = isImmersive() && notes.isNotBlank()
    var reading by rememberSaveable { mutableStateOf(false) }
    if (reading && hasNotes) {
        InstalledReleaseSheet(notes, history = history) { reading = false }
        return
    }
    LookSheet(
        onDismissRequest = onDismiss,
        sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = tone(0xFF282828),
    ) {
        stateHolder.SaveableStateProvider("about") {
            AboutContent(
                check = check, scope = scope,
                onWhatsNew = if (hasNotes) ({ reading = true }) else null,
                onReviewUpdate = { release ->
                    // Only an available update goes to the root prompt and its installer.
                    onDismiss()
                    updateRelease.value = release
                },
            )
        }
    }
}

@Composable
internal fun AboutContent(
    onReviewUpdate: (UpdateChecker.Release) -> Unit,
    onWhatsNew: (() -> Unit)? = null,
    check: UpdateCheckState = rememberUpdateCheckState(LocalContext.current, openCard = false),
    scope: CoroutineScope = rememberCoroutineScope(),
) {
    Column(Modifier.navigationBarsPadding().verticalScroll(rememberScrollState()).padding(bottom = 20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 20.dp)) {
            Image(
                painterResource(R.drawable.myspoti_brand_tile), contentDescription = null,
                modifier = Modifier.size(56.dp).clip(RoundedCornerShape(14.dp)).background(tone(0xFF121212)),
            )
            Column(Modifier.padding(start = 14.dp)) {
                Text(stringResource(R.string.app_name), color = LookText, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("${stringResource(R.string.settings_item_version_title)} ${BuildConfig.VERSION_NAME}",
                    color = LookMuted, fontSize = 13.sp)
            }
        }
        Text(stringResource(R.string.about_free), color = LookMuted, fontSize = 13.sp,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 8.dp))
        if (isImmersive()) {
            OpenSourceNotices()
            if (onWhatsNew != null) InstalledReleaseRow(onWhatsNew)
        } else {
            // GPL-3.0: the origin, the licence and where the source is, in the app itself.
            Text(stringResource(R.string.about_provenance), color = LookMuted, fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 20.dp))
            val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
            Text(stringResource(R.string.about_source), color = LookText, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp).clip(RoundedCornerShape(8.dp))
                    .clickable(role = androidx.compose.ui.semantics.Role.Button) {
                        runCatching { uriHandler.openUri("https://github.com/SuvenSeo/Myspoti") }
                    }
                    .padding(horizontal = 8.dp, vertical = 12.dp))
        }
        UpdateSection(check, scope, onReviewUpdate = if (isImmersive()) onReviewUpdate else null)
    }
}

@Composable
private fun InstalledReleaseRow(open: () -> Unit) {
    val installed = stringResource(R.string.spotless_update_installed)
    val title = stringResource(R.string.spotless_update_title)
    val version = BuildConfig.VERSION_NAME
    Column(Modifier.padding(horizontal = 20.dp)) {
        ImmersiveSheetDivider()
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).pressable(0.98f, onClick = open)
                .semantics { stateDescription = installed }.padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (LocalDensity.current.fontScale > 1.4f) {
                Column(Modifier.weight(1f)) {
                    Text(title, style = Immersive.BodyStrong, color = Immersive.Text)
                    Text(version, style = Immersive.Caption, color = Immersive.TextSecondary)
                }
            } else {
                Text(title, style = Immersive.BodyStrong, color = Immersive.Text, modifier = Modifier.weight(1f))
                Text(version, style = Immersive.Caption, color = Immersive.TextSecondary,
                    modifier = Modifier.padding(horizontal = 8.dp))
            }
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = Immersive.TextSecondary)
        }
        ImmersiveSheetDivider()
    }
}

/**
 * The version's update check, under the name: "Check for updates" asks GitHub now and says what
 * happened. Immersive hands the release to the shared update popup. Classic keeps its inline card
 * and its own permission handoff.
 */
@Composable
private fun UpdateSection(check: UpdateCheckState, scope: CoroutineScope, onReviewUpdate: ((UpdateChecker.Release) -> Unit)?) {
    val context = LocalContext.current
    val updater = AppUpdater
    val state by updater.state.collectAsState()
    val release = check.release
    // Back from the "Install unknown apps" page with the switch on: carry on by itself.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    if (onReviewUpdate == null) DisposableEffect(lifecycle, release?.version) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && release != null &&
                updater.state.value == AppUpdater.State.NeedsPermission && updater.canInstall(context)) {
                updater.update(context, release)
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                // A release found speaks for itself in the card below; an error is always said.
                val line = check.message?.takeIf { check.isError || release == null } ?: check.lastCheckedText
                Text(line, color = if (check.isError) MaterialTheme.colorScheme.error else LookMuted, fontSize = 12.sp)
            }
            if (check.checking) {
                CircularProgressIndicator(Modifier.padding(horizontal = 8.dp).size(20.dp), strokeWidth = 2.dp, color = LookMuted)
            } else {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.clip(RoundedCornerShape(50)).border(1.dp, LookText.copy(alpha = 0.35f), RoundedCornerShape(50))
                        .pressable(0.96f) { scope.launch { check.run() } }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                ) { Text(stringResource(R.string.updates_check), color = LookText, fontSize = 13.sp, fontWeight = FontWeight.Bold) }
            }
        }
        if (release != null) {
            if (onReviewUpdate == null) {
                UpdateCard(release, state) { updater.update(context, release) }
            } else {
                Box(
                    modifier = Modifier.padding(top = 10.dp).fillMaxWidth()
                        .clip(RoundedCornerShape(50))
                        .border(1.dp, LookText.copy(alpha = 0.35f), RoundedCornerShape(50))
                        .pressable(0.96f) { onReviewUpdate(release) }
                        .heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(stringResource(R.string.updates_available, release.version), color = LookText,
                        fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

/** The release found: its version, what changed and the one action that starts the install. */
@Composable
private fun UpdateCard(release: com.music.spotui.data.api.UpdateChecker.Release, state: AppUpdater.State, install: () -> Unit) {
    val context = LocalContext.current
    val busy = state.busy
    val status = AppUpdater.statusText(context, state)
    Column(
        Modifier.fillMaxWidth().padding(top = 10.dp).clip(RoundedCornerShape(14.dp))
            .background(tone(0xFF1E1E1E)).padding(16.dp),
    ) {
        Text(stringResource(R.string.updates_available, release.version), color = AppAccent, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        if (release.notes.isNotBlank()) {
            Text(stringResource(R.string.updates_changes), color = LookText, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 12.dp))
            Text(release.notes, color = LookMuted, fontSize = 13.sp, lineHeight = 19.sp, maxLines = 8,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
        }
        status?.let {
            Text(it, color = if (state is AppUpdater.State.Failed) MaterialTheme.colorScheme.error else LookMuted,
                fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp))
        }
        UpdateTransferDetails(release, state, LookMuted, centered = false)
        state.indicator?.let { progress ->
            val bar = Modifier.padding(top = 8.dp).fillMaxWidth()
            if (progress < 0) androidx.compose.material3.LinearProgressIndicator(modifier = bar)
            else androidx.compose.material3.LinearProgressIndicator(progress = { progress }, modifier = bar)
        }
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(top = 12.dp).fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(50))
                .background(if (busy) AppAccent.copy(alpha = 0.4f) else AppAccent)
                .pressable(0.96f, enabled = !busy) {
                    when {
                        // A release without an APK for this phone: its page, where GitHub shows the files.
                        release.apkUrl.isBlank() -> openUrl(context, release.pageUrl)
                        state == AppUpdater.State.NeedsPermission && !AppUpdater.canInstall(context) ->
                            AppUpdater.openInstallSettings(context)
                        else -> install()
                    }
                },
        ) {
            Text(
                stringResource(
                    when {
                        state == AppUpdater.State.NeedsPermission && !AppUpdater.canInstall(context) -> R.string.update_allow
                        state is AppUpdater.State.ConfirmFull -> R.string.update_use_full
                        state == AppUpdater.State.Paused -> R.string.updater_resume
                        state is AppUpdater.State.Failed -> R.string.update_retry
                        release.apkUrl.isBlank() -> R.string.updates_open_page
                        else -> R.string.updates_install
                    },
                ),
                color = Color.Black, fontSize = 15.sp, fontWeight = FontWeight.Bold,
            )
        }
    }
}

/** GitHub Sponsors, under the Ko-fi button: outlined, so Ko-fi stays the main one. */
@Composable
fun GitHubSponsorButton(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    val context = LocalContext.current
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(50))
            .border(1.dp, LookText.copy(alpha = 0.6f), RoundedCornerShape(50))
            .pressable(0.96f) { onClick?.invoke() ?: SupportReminder.openSponsors(context) },
    ) { Text(stringResource(R.string.support_github_action), color = LookText, fontSize = 16.sp, fontWeight = FontWeight.Bold) }
}

/** "Support the Myspoti author" from the profile menu: Ko-fi or GitHub Sponsors, the user picks. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SupportSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    com.music.spotui.extensions.ProtectedSurfaceEffect(app.myspoti.extensions.ProtectedSurface.SUPPORT)
    LookSheet(
        onDismissRequest = onDismiss,
        sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = tone(0xFF282828),
    ) {
        androidx.compose.foundation.layout.Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 28.dp)) {
            Text(stringResource(R.string.entry_support_title), color = LookText, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text(stringResource(R.string.entry_support_body), color = LookMuted, fontSize = 14.sp,
                modifier = Modifier.padding(top = 10.dp, bottom = 18.dp))
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(50))
                    .background(AppAccent).pressable(0.96f) { onDismiss(); SupportReminder.open(context) },
            ) { Text(stringResource(R.string.support_action), color = Color.Black, fontSize = 16.sp, fontWeight = FontWeight.Bold) }
            GitHubSponsorButton(Modifier.padding(top = 10.dp)) { onDismiss(); SupportReminder.openSponsors(context) }
        }
    }
}
