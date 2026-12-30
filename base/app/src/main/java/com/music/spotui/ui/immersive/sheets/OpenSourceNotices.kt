/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.sheets

import android.content.res.AssetManager
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.myspoti.engine.BuildConfig
import app.myspoti.engine.R
import com.music.spotui.ui.components.pressable
import com.music.spotui.ui.immersive.Immersive
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Signed releases are built from v<version>. A local build need not have a published tag. */
internal fun installedSourceUrl(
    repository: String = BuildConfig.UPDATE_REPO,
    version: String = BuildConfig.VERSION_NAME,
    published: Boolean = BuildConfig.APPLICATION_ID == BuildConfig.UPDATE_PACKAGE,
): String {
    val root = "https://github.com/${repository.ifBlank { "SuvenSeo/spotless" }}"
    val tagged = published && version.matches(Regex("""\d+\.\d+\.\d+(-beta\.\d+)?"""))
    return if (tagged) "$root/tree/v$version" else root
}

private enum class Notice(@StringRes val label: Int) {
    Licence(R.string.about_licence),
    Credits(R.string.about_credits),
}

/** One prominent disclosure in About. Only an explicit tap on the source link leaves the app. */
@Composable
internal fun OpenSourceNotices() {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val row = Modifier.fillMaxWidth().heightIn(min = 48.dp)
    Column(Modifier.padding(horizontal = 20.dp)) {
        Row(
            row.semantics {
                if (expanded) collapse { expanded = false; true } else expand { expanded = true; true }
            }.pressable(0.98f) { expanded = !expanded },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.about_notices), style = Immersive.BodyStrong,
                color = Immersive.Text, modifier = Modifier.weight(1f))
            Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = null, tint = Immersive.TextSecondary)
        }
        if (expanded) {
            Text(stringResource(R.string.about_provenance), style = Immersive.Subhead, color = Immersive.Text)
            Text(stringResource(R.string.about_rights), style = Immersive.Subhead, color = Immersive.Text,
                modifier = Modifier.padding(vertical = 8.dp))
            val source = installedSourceUrl()
            val uri = LocalUriHandler.current
            Row(row.pressable(0.98f) { runCatching { uri.openUri(source) } }, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                    Text(stringResource(R.string.about_source), style = Immersive.Body, color = Immersive.Text)
                    Text(source, style = Immersive.Caption, color = Immersive.TextSecondary)
                }
                Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, tint = Immersive.TextSecondary)
            }
            var reading by rememberSaveable { mutableStateOf<Notice?>(null) }
            Notice.entries.forEach { notice ->
                Row(row.pressable(0.98f) { reading = notice }, verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(notice.label), style = Immersive.Body, color = Immersive.Text,
                        modifier = Modifier.weight(1f))
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = Immersive.TextSecondary)
                }
            }
            reading?.let { NoticeReader(it) { reading = null } }
        }
    }
}

private fun Notice.paragraphs(assets: AssetManager): List<String> {
    val files = when (this) {
        Notice.Licence -> listOf("LICENSE")
        Notice.Credits -> listOf("THIRD_PARTY_NOTICES.md") +
            assets.list("open-source").orEmpty().filter { it.endsWith(".txt") }.sorted()
    }
    return files.flatMap { file ->
        val text = assets.open("open-source/$file").bufferedReader().use { it.readText() }.replace("\r\n", "\n")
        // The dialog already carries the translated title. Keep the original files untouched.
        val body = if (file.endsWith(".md")) text.removePrefix("# Third-party notices").replace("`", "") else text
        body.split("\n\n").map { it.trim() }.filter(String::isNotBlank)
    }
}

/** Render long documents a paragraph at a time. Done stays visible even at large font scales. */
@Composable
private fun NoticeReader(notice: Notice, close: () -> Unit) {
    val assets = LocalContext.current.assets
    val paragraphs by produceState<List<String>?>(null, notice, assets) {
        value = withContext(Dispatchers.IO) {
            try { notice.paragraphs(assets) } catch (_: IOException) { emptyList() }
        }
    }
    ImmersiveAlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(notice.label), style = Immersive.BodyStrong, color = Immersive.Text) },
        text = {
            val lines = paragraphs
            when {
                lines == null -> CircularProgressIndicator(color = Immersive.AccentInk)
                lines.isEmpty() -> Text(stringResource(R.string.about_notice_failed), color = Immersive.Text)
                else -> LazyColumn(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(lines) { paragraph ->
                        val heading = paragraph.startsWith("## ")
                        Text(paragraph.removePrefix("## "), color = Immersive.Text,
                            style = if (heading) Immersive.BodyStrong else Immersive.Subhead)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = close) {
                Text(stringResource(R.string.done), style = Immersive.BodyStrong, color = Immersive.AccentInk)
            }
        },
    )
}
