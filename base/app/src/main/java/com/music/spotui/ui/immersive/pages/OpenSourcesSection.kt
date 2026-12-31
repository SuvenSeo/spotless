package com.music.spotui.ui.immersive.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.myspoti.engine.R
import com.music.spotui.data.preferences.StrictLosslessPref
import com.music.spotui.extensions.opensources.AddonProtocolClient
import com.music.spotui.extensions.opensources.DetectedOpenSource
import com.music.spotui.extensions.opensources.OpenSourceConfig
import com.music.spotui.extensions.opensources.OpenSourceKind
import com.music.spotui.extensions.opensources.OpenSourceStore
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.components.ImmersiveButton
import com.music.spotui.ui.immersive.components.immersiveClickable
import com.music.spotui.ui.immersive.sheets.ImmersiveAlertDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val TOLERANCE_CHOICES = listOf(4, 6, 10, 15, 20)

/**
 * Immersive-only settings section for parallel zero-config racing, track length tolerance,
 * and optional user-added BitChord-compatible Addon / Module Index sources.
 */
@Composable
internal fun OpenSourcesSection() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val configs by OpenSourceStore.configs.collectAsState()
    val toleranceSec by OpenSourceStore.toleranceSec.collectAsState()
    val parallel = StrictLosslessPref.parallelEnabled
    var showAdd by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxWidth().padding(top = 12.dp)) {
        // Parallel source racing toggle
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .immersiveClickable(onClick = { StrictLosslessPref.setParallel(ctx, !parallel) })
                .padding(horizontal = 20.dp, vertical = 10.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.open_sources_parallel_title), color = Immersive.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                Text(stringResource(R.string.open_sources_parallel_detail), color = Immersive.TextSecondary, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(12.dp))
            ImmersiveSwitch(checked = parallel, onChecked = { StrictLosslessPref.setParallel(ctx, it) })
        }

        // Track length tolerance chips
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
            Text(stringResource(R.string.open_sources_tolerance_title), color = Immersive.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Text(stringResource(R.string.open_sources_tolerance_detail), color = Immersive.TextSecondary, fontSize = 13.sp)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TOLERANCE_CHOICES.forEach { sec ->
                    val selected = toleranceSec == sec
                    val shape = RoundedCornerShape(10.dp)
                    Text(
                        text = stringResource(R.string.open_sources_tolerance_sec, sec),
                        color = if (selected) Immersive.AccentInk else Immersive.Text,
                        fontSize = 13.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        modifier = Modifier
                            .clip(shape)
                            .background(if (selected) Immersive.Accent.copy(alpha = 0.16f) else Immersive.Raised)
                            .border(1.dp, if (selected) Immersive.Accent.copy(alpha = 0.55f) else Immersive.TextSecondary.copy(alpha = 0.25f), shape)
                            .immersiveClickable(onClick = {
                                OpenSourceStore.setToleranceSec(sec)
                                if (com.music.spotui.extensions.Extensions.registry.value.find("audio.lossless.flac") != null) {
                                    com.music.spotui.extensions.Extensions.setSetting("audio.lossless.flac", "match_length_tolerance_sec", "\"$sec\"")
                                }
                            })
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }
        }

        // Custom BitChord-compatible Addon & Module Index sources
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.open_sources_title), color = Immersive.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                Text(stringResource(R.string.open_sources_detail), color = Immersive.TextSecondary, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(12.dp))
            ImmersiveButton(stringResource(R.string.open_sources_add), onClick = { showAdd = true })
        }

        configs.forEach { cfg ->
            val kindLabel = stringResource(if (cfg.kind == OpenSourceKind.ADDON) R.string.open_sources_kind_addon else R.string.open_sources_kind_module)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(cfg.displayName, color = if (cfg.enabled && !cfg.requiresExternalAuth) Immersive.Text else Immersive.TextSecondary, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        if (cfg.requiresExternalAuth) "$kindLabel · ${stringResource(R.string.open_sources_auth_unsupported)}" else "$kindLabel · ${cfg.baseUrl}",
                        color = Immersive.TextSecondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                if (!cfg.requiresExternalAuth) {
                    Spacer(Modifier.width(8.dp))
                    ImmersiveSwitch(checked = cfg.enabled, onChecked = { OpenSourceStore.setEnabled(cfg.id, it) })
                }
                Spacer(Modifier.width(4.dp))
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = stringResource(R.string.open_sources_remove),
                    tint = Immersive.TextSecondary,
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .immersiveClickable(onClick = { OpenSourceStore.remove(cfg.id) })
                        .padding(8.dp),
                )
            }
        }
    }

    if (showAdd) {
        var urlInput by remember { mutableStateOf("") }
        var checking by remember { mutableStateOf(false) }
        var error by remember { mutableStateOf<String?>(null) }

        ImmersiveAlertDialog(
            onDismissRequest = { if (!checking) showAdd = false },
            title = { Text(stringResource(R.string.open_sources_dialog_title), color = Immersive.Text) },
            text = {
                Column {
                    OutlinedTextField(
                        value = urlInput,
                        onValueChange = { urlInput = it; error = null },
                        placeholder = { Text(stringResource(R.string.open_sources_dialog_hint)) },
                        singleLine = true,
                        enabled = !checking,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (checking) {
                        Spacer(Modifier.height(10.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = Immersive.Accent)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.open_sources_checking), color = Immersive.TextSecondary, fontSize = 13.sp)
                        }
                    }
                    error?.let {
                        Spacer(Modifier.height(8.dp))
                        Text(it, color = Immersive.TextSecondary, fontSize = 13.sp)
                    }
                }
            },
            dismissButton = {
                Text(
                    stringResource(R.string.open_sources_cancel),
                    color = Immersive.TextSecondary,
                    modifier = Modifier.immersiveClickable(onClick = { if (!checking) showAdd = false }).padding(horizontal = 12.dp, vertical = 8.dp),
                )
            },
            confirmButton = {
                ImmersiveButton(stringResource(R.string.open_sources_save), onClick = {
                    if (checking) return@ImmersiveButton
                    checking = true
                    error = null
                    scope.launch {
                        val detected = withContext(Dispatchers.IO) { AddonProtocolClient.detect(urlInput) }
                        checking = false
                        when (detected) {
                            is DetectedOpenSource.Addon -> {
                                if (detected.requiresExternalAuth) {
                                    error = AddonProtocolClient.AUTH_UNSUPPORTED_MESSAGE
                                } else {
                                    OpenSourceStore.addOrReplace(
                                        OpenSourceConfig(
                                            kind = OpenSourceKind.ADDON,
                                            label = detected.name,
                                            baseUrl = detected.baseUrl,
                                            allowDownloads = detected.allowDownloads,
                                            checkValidLossless = detected.checkValidLossless,
                                            qualityOptions = detected.qualityOptions,
                                        ),
                                    )
                                    showAdd = false
                                }
                            }
                            is DetectedOpenSource.ModuleIndex -> {
                                OpenSourceStore.addOrReplace(
                                    OpenSourceConfig(
                                        kind = OpenSourceKind.MODULE_INDEX,
                                        label = detected.name,
                                        baseUrl = detected.indexUrl,
                                    ),
                                )
                                showAdd = false
                            }
                            is DetectedOpenSource.Unsupported -> error = detected.reason
                        }
                    }
                })
            },
        )
    }
}
