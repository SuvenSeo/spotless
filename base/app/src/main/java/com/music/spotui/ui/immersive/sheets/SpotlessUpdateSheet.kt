/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.sheets

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.myspoti.engine.BuildConfig
import app.myspoti.engine.R
import com.music.spotui.ui.immersive.shell.glassRim
import com.music.spotui.data.api.AppUpdater
import com.music.spotui.data.api.ReleaseHistory
import com.music.spotui.data.api.ReleaseHistoryView
import com.music.spotui.data.api.UpdateChecker
import com.music.spotui.data.api.UpdateDownload
import com.music.spotui.data.preferences.AppFont
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.components.immersiveClickable
import com.music.spotui.ui.immersive.screens.SpotlessHomeGreen
import com.music.spotui.ui.immersive.shell.GlassHold
import com.music.spotui.ui.immersive.shell.immersiveGlassSurface
import com.music.spotui.ui.theme.families

private val updateFont get() = families(AppFont.CAL_SANS)
private val sheetCorners = RoundedCornerShape(topStart = 35.dp, topEnd = 35.dp)

internal data class UpdateNote(val title: String, val detail: String)

/** The release feed has already stripped Markdown. Retain plain lines, lists and notes without headings too. */
internal fun updateNotes(notes: String): List<UpdateNote> = notes.lineSequence().mapNotNull { raw ->
    val line = raw.trim().removePrefix("• ").removePrefix("- ").trim()
    if (line.isEmpty()) return@mapNotNull null
    val colon = line.indexOf(": ")
    if (colon in 1..55) UpdateNote(line.take(colon), line.drop(colon + 2).trim())
    else UpdateNote("", line)
}.toList()

private data class ReleaseAction(val label: String, val run: () -> Unit)

@Composable
internal fun SpotlessUpdateSheet(
    release: UpdateChecker.Release, state: AppUpdater.State, onUpdate: () -> Unit, onLater: () -> Unit,
) {
    val history = remember(release) {
        ReleaseHistory.view(release.version, release.notes, BuildConfig.VERSION_NAME, release.history)
    }
    val primary = when {
        state.canHide -> ReleaseAction(
            stringResource(if (state.transferring) R.string.updater_hide else R.string.updater_hide_verify), onLater,
        )
        state.busy -> null
        else -> ReleaseAction(stringResource(when (state) {
            AppUpdater.State.Paused -> R.string.updater_resume
            AppUpdater.State.Ready -> R.string.updater_install
            AppUpdater.State.NeedsPermission -> R.string.update_allow
            is AppUpdater.State.ConfirmFull -> R.string.update_use_full
            is AppUpdater.State.Failed -> R.string.update_retry
            else -> R.string.spotless_update_now
        }), onUpdate)
    }
    val secondary = when {
        state.transferring && state.canHide && UpdateDownload.resumable(release) ->
            ReleaseAction(stringResource(R.string.updater_pause), AppUpdater::pause)
        !state.busy -> ReleaseAction(stringResource(R.string.age_assurance_intro_cta_not_now), onLater)
        else -> null
    }
    ReleaseNotesSheet(release.version, release.notes, state.busy && !state.canHide, onLater, history,
        primary = primary, secondary = secondary,
        details = { UpdateDetails(release, state) },
        detailFocus = when {
            state is AppUpdater.State.ConfirmFull -> "full-download-consent"
            state == AppUpdater.State.NeedsPermission -> "installer-permission"
            state.busy -> "transfer"
            else -> null
        },
    )
}

/** Read-only. No updater observer, install action, or dismissal of a pending update. */
@Composable
internal fun InstalledReleaseSheet(notes: String, history: ReleaseHistoryView? = null, onDone: () -> Unit) {
    ReleaseNotesSheet(availableVersion = null, notes = notes, blockDismiss = false, onDismiss = onDone, history = history,
        primary = ReleaseAction(stringResource(R.string.done), onDone),
    )
}

/** Shared glass, typography, scroll and large-text behavior for installed and offered releases. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReleaseNotesSheet(
    availableVersion: String?, notes: String, blockDismiss: Boolean, onDismiss: () -> Unit,
    history: ReleaseHistoryView?, primary: ReleaseAction?, secondary: ReleaseAction? = null,
    details: (@Composable () -> Unit)? = null,
    detailFocus: String? = null,
) {
    val locked by rememberUpdatedState(blockDismiss)
    val sheet = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { it != SheetValue.Hidden || !locked },
    )
    DisposableEffect(Unit) {
        GlassHold.enter()
        onDispose { GlassHold.exit() }
    }
    val listState = rememberLazyListState()
    LaunchedEffect(detailFocus) {
        // Consent/permission must not be hidden by the user's previous scroll through the notes.
        if (detailFocus != null) listState.scrollToItem(0)
    }
    val rows = remember(notes) { updateNotes(notes) }
    val grouped = remember(history) {
        history?.sections?.map { it.version to updateNotes(UpdateChecker.cleanNotes(it.notes)) }.orEmpty()
    }
    var expanded by rememberSaveable(availableVersion, grouped.firstOrNull()?.first) { mutableStateOf(false) }
    ModalBottomSheet(
        sheetState = sheet, sheetMaxWidth = 490.dp, shape = sheetCorners,
        sheetGesturesEnabled = !locked, onDismissRequest = onDismiss,
        properties = ModalBottomSheetProperties(shouldDismissOnBackPress = !locked, shouldDismissOnClickOutside = availableVersion == null),
        containerColor = Color.Transparent, scrimColor = Color.Black.copy(alpha = .52f),
        dragHandle = null, contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
    ) {
        com.music.spotui.ui.components.FullScreenDialogEffect()
        val neutral = Immersive.Raised
        val edge = lerp(neutral, Immersive.Text, .09f)
        val foot = lerp(neutral, Immersive.Scrim, .38f)
        BoxWithConstraints(
            Modifier.fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .immersiveGlassSurface(sheetCorners, tint = Immersive.Scrim.copy(alpha = .43f))
                .background(Brush.verticalGradient(0f to edge.copy(alpha = .58f),
                    .38f to neutral.copy(alpha = .65f), 1f to foot.copy(alpha = .84f)))
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
                .padding(top = 10.dp, bottom = 14.dp),
        ) {
            val narrow = maxWidth <= 360.dp
            val compact = maxHeight < 380.dp || LocalDensity.current.fontScale > 1.4f
            // Pin the two short actions, not the variable-length download plan. In very small
            // windows there is not room for both chrome and reading: each action can scroll on its own.
            val pinActions = maxHeight >= 280.dp
            Column(Modifier.fillMaxWidth().padding(horizontal = if (narrow) 20.dp else 24.dp)) {
                Box(Modifier.align(Alignment.CenterHorizontally).size(38.dp, 4.dp)
                    .background(Immersive.Text.copy(alpha = .26f), CircleShape))
                LazyColumn(Modifier.weight(1f, fill = false), state = listState) {
                    if (details != null && detailFocus != null) item("update-transfer-details") { details() }
                    item("release-heading") { UpdateHeading(availableVersion, narrow) }
                    if (details != null && detailFocus == null) item("update-transfer-details") { details() }
                    if (history == null) {
                        itemsIndexed(rows) { index, note -> UpdateRow(note, index > 0, narrow) }
                    } else {
                        item("history-summary") {
                            Text(
                                history.since?.let { stringResource(R.string.spotless_notes_since, it) }
                                    ?: stringResource(R.string.spotless_notes_recent),
                                modifier = Modifier.padding(top = 8.dp, bottom = 14.dp).semantics { heading() },
                                style = Immersive.Subhead, color = Immersive.Text,
                            )
                        }
                        for ((version, versionRows) in if (expanded) grouped else grouped.take(2)) {
                            item("heading-$version") {
                                Text(stringResource(R.string.spotless_notes_version, version),
                                    modifier = Modifier.padding(top = 7.dp).semantics { heading() },
                                    style = Immersive.Caption, color = Immersive.TextSecondary)
                            }
                            itemsIndexed(versionRows, key = { index, _ -> "$version-$index" }) { index, note ->
                                UpdateRow(note, index > 0, narrow)
                            }
                        }
                        if (grouped.size > 2) item("earlier") {
                            TextButton(onClick = { expanded = !expanded }) {
                                Text(stringResource(if (expanded) R.string.spotless_notes_hide_earlier else R.string.spotless_notes_show_earlier),
                                    color = Immersive.Text, fontFamily = updateFont.text)
                            }
                        }
                    }
                    if (!pinActions) {
                        primary?.let { item("release-primary-action") { ReleaseActionButton(it, primary = true, compact = true) } }
                        secondary?.let { item("release-secondary-action") { ReleaseActionButton(it, primary = false, compact = true) } }
                    }
                }
                if (pinActions) {
                    primary?.let { ReleaseActionButton(it, primary = true, compact = compact) }
                    secondary?.let { ReleaseActionButton(it, primary = false, compact = compact) }
                }
            }
        }
    }
}

@Composable
private fun UpdateHeading(availableVersion: String?, narrow: Boolean) {
    Row(Modifier.fillMaxWidth().padding(top = 26.dp, bottom = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        Image(painterResource(R.drawable.myspoti_brand_tile), contentDescription = null, modifier = Modifier.size(56.dp))
        Column(Modifier.padding(start = 16.dp)) {
            Text(stringResource(R.string.spotless_update_title), fontFamily = updateFont.display,
                fontWeight = FontWeight.SemiBold, fontSize = if (narrow) 30.sp else 34.sp,
                lineHeight = 37.sp, letterSpacing = (-.3).sp, color = Immersive.Text,
                modifier = Modifier.semantics { heading() })
            Text(buildAnnotatedString {
                val current = "${stringResource(R.string.app_name)} ${BuildConfig.VERSION_NAME}"
                val strong = SpanStyle(color = Immersive.Text, fontWeight = FontWeight.Bold)
                if (availableVersion == null) {
                    withStyle(strong) { append(current) }
                    append("  ·  ")
                    append(stringResource(R.string.spotless_update_installed))
                } else {
                    append("$current  →  ")
                    withStyle(strong) { append(availableVersion) }
                }
            }, Modifier.padding(top = 4.dp), color = Immersive.Text.copy(alpha = .72f),
                fontFamily = updateFont.text, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp)
        }
    }
}

@Composable
private fun UpdateRow(note: UpdateNote, divider: Boolean, narrow: Boolean) {
    val label = note.title.ifEmpty { note.detail.take(40) }.lowercase()
    val icon = when {
        "flac" in label || "lossless" in label || "audio" in label -> Icons.Outlined.GraphicEq
        "search" in label -> Icons.Outlined.Search
        "library" in label -> Icons.Outlined.LibraryMusic
        "play" in label || "skip" in label || "queue" in label -> Icons.Outlined.Replay
        "update" in label || "install" in label -> Icons.Outlined.SystemUpdate
        else -> Icons.Outlined.Tune
    }
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
        Box(Modifier.padding(top = 21.dp).size(if (narrow) 34.dp else 44.dp, 28.dp), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = Immersive.inkOf(SpotlessHomeGreen), modifier = Modifier.size(28.dp))
        }
        Column(Modifier.padding(start = 9.dp).weight(1f)) {
            if (divider) Box(Modifier.fillMaxWidth().height(1.dp).background(Immersive.Separator))
            Column(Modifier.padding(vertical = 18.dp)) {
                if (note.title.isNotEmpty()) Text(note.title, color = Immersive.Text,
                    fontFamily = updateFont.text, fontWeight = FontWeight.Bold, fontSize = 16.sp,
                    lineHeight = 21.sp, letterSpacing = (-.37).sp, modifier = Modifier.padding(bottom = 4.dp))
                Text(note.detail, color = Immersive.Text.copy(alpha = .72f), fontFamily = updateFont.text,
                    fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 21.sp, letterSpacing = (-.12).sp)
            }
        }
    }
}

@Composable
private fun UpdateDetails(release: UpdateChecker.Release, state: AppUpdater.State) {
    val status = AppUpdater.statusText(LocalContext.current, state)
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        if (status != null) Text(status, Modifier.padding(bottom = 12.dp).semantics {
            if (state !is AppUpdater.State.Downloading) liveRegion = LiveRegionMode.Polite
        }, fontFamily = updateFont.text, fontSize = 14.sp, lineHeight = 20.sp,
            color = Immersive.Text, textAlign = TextAlign.Center)
        com.music.spotui.ui.components.UpdateTransferDetails(release, state, Immersive.TextSecondary, centered = true)
        state.indicator?.let { progress ->
            val bar = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape)
            val track = Immersive.Text.copy(alpha = .15f)
            if (progress < 0) LinearProgressIndicator(modifier = bar, color = SpotlessHomeGreen, trackColor = track)
            else LinearProgressIndicator(progress = { progress }, modifier = bar, color = SpotlessHomeGreen,
                trackColor = track, drawStopIndicator = {})
        }
    }
}

@Composable
private fun ReleaseActionButton(action: ReleaseAction, primary: Boolean, compact: Boolean) {
    val shape = if (primary) Modifier.glassRim(CircleShape).background(SpotlessHomeGreen, CircleShape) else Modifier
    val top = if (primary) 8.dp else if (compact) 2.dp else 5.dp
    Text(
        action.label,
        Modifier.fillMaxWidth().padding(top = top).immersiveClickable(onClick = action.run)
            .then(shape)
            .heightIn(min = if (primary) 55.dp else 49.dp)
            .padding(horizontal = 14.dp, vertical = if (compact) 9.dp else if (primary) 16.dp else 14.dp),
        textAlign = TextAlign.Center, fontFamily = updateFont.text,
        fontSize = if (primary) 16.sp else 15.sp,
        lineHeight = if (primary) 23.sp else 21.sp,
        fontWeight = if (primary) FontWeight.Bold else FontWeight.SemiBold,
        color = if (primary) Color.Black else Immersive.Text.copy(alpha = .86f),
    )
}
