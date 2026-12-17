/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.components

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.myspoti.engine.R
import com.music.spotui.data.settings.SettingsBackup
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class SettingsBackupUi(private val context: Context, private val scope: CoroutineScope) {
    var importing by mutableStateOf(false)
    var pasted by mutableStateOf("")
    var status by mutableStateOf<String?>(null)
        private set
    var busy by mutableStateOf(false)
        private set

    fun export() {
        if (busy) return
        busy = true
        scope.launch {
            try {
                val item = withContext(Dispatchers.IO) { SettingsBackup.export(context.applicationContext) }
                val send = Intent(Intent.ACTION_SEND)
                    .setType("text/plain")
                    .putExtra(Intent.EXTRA_SUBJECT, context.getString(R.string.settings_backup_share_subject))
                    .putExtra(Intent.EXTRA_TEXT, item.json)
                context.startActivity(Intent.createChooser(send, context.getString(R.string.settings_backup_export)))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                status = context.getString(R.string.settings_backup_export_failed)
                com.music.spotui.ui.feedback.Feedback.show(context, status.orEmpty())
            } finally {
                busy = false
            }
        }
    }

    fun restore() {
        if (busy || pasted.isBlank()) return
        val input = pasted
        busy = true
        status = null
        scope.launch {
            try {
                val applied = withContext(Dispatchers.IO) { SettingsBackup.write(context.applicationContext, input) }
                runCatching { SettingsBackup.refresh(context, applied) } // persisted values still apply on reopen
                status = if (applied.count == 0) context.getString(R.string.settings_backup_none)
                else context.resources.getQuantityString(R.plurals.settings_backup_restored, applied.count, applied.count)
                importing = false
                pasted = ""
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                status = context.getString(
                    when {
                        e is SettingsBackup.StorageFailure && !e.rollbackCompleted -> R.string.settings_backup_partial
                        e is SettingsBackup.StorageFailure -> R.string.settings_backup_save_failed
                        else -> R.string.immersive_backup_not_imported
                    },
                )
            } finally {
                busy = false
            }
        }
    }

    fun dismiss() {
        if (busy) return
        importing = false
        pasted = ""
    }
}

@Composable
internal fun rememberSettingsBackupUi(): SettingsBackupUi {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    return remember(context, scope) { SettingsBackupUi(context, scope) }
}

@Composable
internal fun SettingsBackupDialog(backup: SettingsBackupUi) {
    if (!backup.importing) return
    AlertDialog(
        onDismissRequest = backup::dismiss,
        title = { Text(stringResource(R.string.settings_backup_import)) },
        text = {
            Column {
                Text(stringResource(R.string.settings_backup_import_detail))
                OutlinedTextField(
                    value = backup.pasted,
                    onValueChange = { backup.pasted = it.take(320_001) },
                    enabled = !backup.busy,
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier.padding(top = 10.dp).fillMaxWidth(),
                    label = { Text(stringResource(R.string.settings_backup_paste)) },
                )
                backup.status?.let { Text(it, modifier = Modifier.padding(top = 6.dp)) }
            }
        },
        confirmButton = {
            TextButton(onClick = backup::restore, enabled = !backup.busy && backup.pasted.isNotBlank()) {
                Text(stringResource(R.string.settings_backup_apply))
            }
        },
        dismissButton = {
            TextButton(onClick = backup::dismiss, enabled = !backup.busy) { Text(stringResource(R.string.cancel)) }
        },
    )
}
