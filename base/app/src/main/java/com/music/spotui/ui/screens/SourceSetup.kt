package com.music.spotui.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.myspoti.engine.R
import app.myspoti.extensions.Action
import app.myspoti.extensions.ExtensionPackage
import com.music.spotui.extensions.Extensions
import com.music.spotui.extensions.Grants
import com.music.spotui.extensions.InstalledExtension
import kotlinx.coroutines.launch

/**
 * A source Spotless knows how to add, with the address it is installed from. [id] is the manifest id
 * it installs as: what says whether it is there already.
 */
internal class KnownSource(
    val id: String,
    val name: Int,
    val detail: Int,
    val url: String,
    val versionCode: Int,
    val legacyUrl: String,
    val packageSha256: String,
    val priorPinnedUrls: Set<String> = emptySet(),
    val officialFileHashes: Map<Int, String> = emptyMap(),
) {
    fun verifies(pkg: ExtensionPackage): Boolean =
        pkg.manifest.id == id && pkg.manifest.versionCode == versionCode && pkg.sha256 == packageSha256

    fun offersUpdate(installedId: String, installedSource: String, installedVersionCode: Int, installedSha256: String? = null): Boolean {
        if (id != installedId || installedVersionCode !in 1 until versionCode) return false
        val officialFile = officialFileHashes[installedVersionCode]
        return installedSource == legacyUrl || installedSource == url || installedSource in priorPinnedUrls ||
            (installedSource == "file" && officialFile != null && installedSha256 == officialFile)
    }

    fun offersUpdate(installed: InstalledExtension): Boolean =
        offersUpdate(installed.id, installed.source, installed.versionCode, installed.sha256)
}

/**
 * The sources listed in Settings > Playback. One row per source, each with a verified address: a
 * repository holding a `manifest.json` with the source actions, or the package itself. A wrong one
 * would offer the user an install that refuses at the prompt. A source is added, never bundled:
 * nothing of it ships inside the APK (the package is a file in this repository, installed over the
 * network like any other).
 */
internal val KnownSources = listOf(
    KnownSource(
        id = "audio.lossless.flac",
        name = R.string.sources_flac_name,
        detail = R.string.sources_flac_detail,
        url = "https://raw.githubusercontent.com/SuvenSeo/spotless/v17.1.0/extensions/lossless-flac/lossless-flac.zip",
        versionCode = 12,
        // Exact published paths, or an exact byte match for a previously published archive.
        // An unknown package with the same name, ID or version remains user-managed.
        officialFileHashes = mapOf(
            8 to "587ce1fe2ca5023c1967b969747f339e11df707aa406a83b28ec80a5f09d9cd0",
            9 to "709d49bc2e770c2ac0b6520ce51c2f2a2ce15de2ca13b9a74799e5f2f51d4a41",
            10 to "4f52cfe11290d828cec1b6cd22bbfde3b73a14e165e9d65cc6f0d307775ba822",
            11 to "019d1c09d4e86ce27d04a01021745edcbf334633a1ad4d38e350bc861b5e722c",
        ),
        priorPinnedUrls = buildSet {
            for (tag in listOf("v14.1.4", "v14.1.5")) {
                add("https://github.com/SuvenSeo/spotless/releases/download/$tag/Lossless-FLAC-1.2.6.zip")
            }
            for (repo in listOf("Myspoti", "spotless")) {
                for (tag in listOf("main", "v12.0.1", "v12.1.3", "v12.1.4", "v14.0.7", "v14.1.0", "v14.1.1", "v14.1.4", "v14.1.6", "v17.0.0")) {
                    add("https://raw.githubusercontent.com/SuvenSeo/$repo/$tag/extensions/lossless-flac/lossless-flac.zip")
                }
                for (tag in listOf("v14.0.7", "v14.1.0")) {
                    add("https://github.com/SuvenSeo/$repo/releases/download/$tag/Lossless-FLAC-1.2.4.zip")
                }
                for (tag in listOf("v14.1.1", "v14.1.2", "v14.1.3")) {
                    add("https://github.com/SuvenSeo/$repo/releases/download/$tag/Lossless-FLAC-1.2.5.zip")
                }
            }
        },
        legacyUrl = "https://raw.githubusercontent.com/SuvenSeo/Myspoti/main/extensions/lossless-flac/lossless-flac.zip",
        packageSha256 = "8429d95f2cc6a734f92c803f9d7cf29e0c87f221612e1d4568508e73fc4a1b11",
    ),
)

/**
 * Settings > Playback's Sources block, in both looks: the order songs play in today (one row to
 * where it is changed), then the sources that can be added in one tap. An install runs
 * [offer], the Extensions screen's own prompt, so the permissions and the
 * checks are the same; the row only says which of them is installed, needs a permission or is off,
 * and its button does that. A source installed from here is put first in the order: the row is the
 * app's own offer, and a song should play from it without a second trip to Settings.
 */
@Composable
internal fun SourcesSetupBlock(look: SourceLook, onOpenOrder: () -> Unit, onOpenExtension: (String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val registry by Extensions.registry.collectAsState()
    val errors by Extensions.errors.collectAsState()
    val statuses by Extensions.statuses.collectAsState()
    val enable = rememberEnabler()
    var installing by remember { mutableStateOf<String?>(null) }
    val order = sourceLineSummary(Action.AUDIO_SOURCE)
    Column(Modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().clickable(onClick = onOpenOrder).padding(horizontal = 20.dp, vertical = 10.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.sources_audio_title), style = look.name)
                Text(order ?: stringResource(R.string.sources_order_spotify), style = look.line, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, stringResource(R.string.sources_setup_open_order), tint = look.muted, modifier = Modifier.size(20.dp))
        }
        KnownSources.forEach { s ->
            val e = registry.find(s.id)
            val refused = remember(e) { e?.let { inst -> Extensions.manifest(inst.id)?.let { Grants.refused(inst, it) } }.orEmpty() }
            val problem = e?.let { stateLine(it, errors[it.id], statuses[it.id]) }
            val updateAvailable = e?.let(s::offersUpdate) == true
            val state: Int? = when {
                e == null -> null
                refused.isNotEmpty() -> R.string.sources_state_needs_permission
                !e.enabled -> R.string.sources_state_off
                updateAvailable -> R.string.sources_state_update_available
                else -> R.string.sources_state_installed
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 8.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            stringResource(s.name), style = look.name.copy(color = if (e != null && !e.enabled) look.muted else look.text),
                            maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                        )
                        if (state != null) {
                            Spacer(Modifier.width(6.dp))
                            val tint = if (state == R.string.sources_state_needs_permission) Warning else if (state == R.string.sources_state_installed) look.accent else look.muted
                            ExtPill(stringResource(state), tint, tint.copy(alpha = 0.16f))
                        }
                    }
                    Text(stringResource(s.detail), style = look.line, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    problem?.let { Text(it.first, style = look.line.copy(color = it.second), maxLines = 2, overflow = TextOverflow.Ellipsis) }
                }
                Spacer(Modifier.width(12.dp))
                when {
                    installing == s.id -> CircularProgressIndicator(Modifier.size(20.dp), color = look.accent, strokeWidth = 2.dp)
                    e == null || (updateAvailable && e.enabled && refused.isEmpty()) ->
                        SourceAction(look, if (e == null) R.string.sources_action_install else R.string.sources_action_update) {
                            installing = s.id
                            scope.launch {
                                try {
                                    offerKnownSource(ctx, s, updating = e != null)
                                } finally {
                                    installing = null
                                }
                            }
                        }
                    refused.isNotEmpty() -> SourceAction(look, R.string.sources_action_review) { onOpenExtension(e.id) }
                    !e.enabled -> SourceAction(look, R.string.sources_action_turn_on) { enable(e.id, true) }
                    else -> SourceAction(look, R.string.sources_action_open) { onOpenExtension(e.id) }
                }
            }
        }
        Text(stringResource(R.string.sources_setup_footer), style = look.line, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
        if (com.music.spotui.ui.navigation.isImmersive()) {
            com.music.spotui.ui.immersive.pages.OpenSourcesSection()
        }
    }
    // Extensions.install handles firstOnInstall. Rendering Settings, re-enabling a source
    // or updating its ZIP must not move it ahead of the user's preferred source.
}

/**
 * Shared by Sources and the extension details screen. Avoid opening an obsolete offer if the
 * installed version changed during the download. The normal permission/confirmation sheet follows.
 */
internal suspend fun offerKnownSource(ctx: android.content.Context, source: KnownSource, updating: Boolean) {
    fun eligible(): Boolean {
        val installed = Extensions.registry.value.find(source.id)
        return if (updating) installed != null && source.offersUpdate(installed) else installed == null
    }

    if (!eligible()) return
    try {
        val (zip, pkg) = Extensions.downloadPackage(source.url)
        if (!source.verifies(pkg)) throw IllegalStateException(ctx.getString(R.string.sources_package_verification_failed))
        if (eligible()) offer(ctx, zip, source.url)
    } catch (cancelled: kotlinx.coroutines.CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        toastError(ctx, failure)
    }
}

/** A source row's one button: the Immersive look's own, or the classic outline. */
@Composable
private fun SourceAction(look: SourceLook, label: Int, onClick: () -> Unit) {
    val text = stringResource(label)
    if (com.music.spotui.ui.navigation.isImmersive()) {
        com.music.spotui.ui.immersive.components.ImmersiveButton(text, onClick)
        return
    }
    OutlinedButton(onClick = onClick, border = BorderStroke(1.dp, look.muted.copy(alpha = 0.5f))) {
        Text(text, color = look.text, fontSize = 13.sp)
    }
}
