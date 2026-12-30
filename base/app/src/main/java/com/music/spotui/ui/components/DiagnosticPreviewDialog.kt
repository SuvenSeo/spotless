/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.components

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.myspoti.engine.R
import app.myspoti.host.android.Logbook
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun DiagnosticPreviewDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    var detailed by remember { mutableStateOf(false) }
    var report by remember { mutableStateOf<String?>(null) }
    var unavailable by remember { mutableStateOf(false) }
    var sharing by remember { mutableStateOf(false) }
    LaunchedEffect(detailed) {
        val next = withContext(Dispatchers.IO) {
            runCatching { Logbook.previewReport(context.applicationContext, detailed) }.getOrNull()
        }
        report = next
        unavailable = next == null
    }
    val lines = remember(report) { report?.lines().orEmpty() }
    AlertDialog(
        onDismissRequest = { if (!sharing) onDismiss() },
        title = { Text(stringResource(R.string.diagnostic_export_title)) },
        text = {
            LazyColumn(Modifier.heightIn(max = 340.dp)) {
                item { Text(stringResource(R.string.diagnostic_privacy_detail)) }
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = detailed,
                            enabled = !sharing,
                            onCheckedChange = {
                                unavailable = false
                                report = null
                                detailed = it
                            },
                        )
                        Text(stringResource(R.string.diagnostic_include_log))
                    }
                }
                if (report == null) {
                    item { Text(stringResource(if (unavailable) R.string.diagnostic_export_failed else R.string.diagnostic_preparing)) }
                } else items(lines) { line -> Text(line.ifEmpty { " " }) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val text = report ?: return@TextButton
                sharing = true
                scope.launch {
                    exportAndShareReport(context, owner, previewed = text)
                    onDismiss()
                }
            }, enabled = report != null && !sharing) {
                Text(stringResource(R.string.diagnostic_share))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !sharing) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}
