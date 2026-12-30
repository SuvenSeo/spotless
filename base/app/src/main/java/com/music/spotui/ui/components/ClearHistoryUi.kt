/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.components

import android.content.Context
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.myspoti.engine.R
import com.music.spotui.data.index.LibraryIndex
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

internal class ClearHistoryUi(private val context: Context, private val scope: CoroutineScope) {
    var opened by mutableStateOf(false)
    private var busy by mutableStateOf(false)
    val working: Boolean get() = busy

    fun confirm() {
        if (busy) return
        busy = true
        scope.launch {
            try {
                val ok = LibraryIndex.clearListeningOnDevice()
                announce(ok)
            } catch (c: CancellationException) {
                throw c
            } catch (_: Exception) {
                announce(false)
            } finally {
                busy = false
                opened = false
            }
        }
    }

    private fun announce(ok: Boolean) = com.music.spotui.ui.feedback.Feedback.show(
        context, context.getString(if (ok) R.string.history_clear_done else R.string.history_clear_unconfirmed),
    )
}

@Composable
internal fun rememberClearHistoryUi(): ClearHistoryUi {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    return remember(context, scope) { ClearHistoryUi(context, scope) }
}

@Composable
internal fun ClearHistoryDialog(ui: ClearHistoryUi) {
    if (!ui.opened) return
    AlertDialog(
        onDismissRequest = { if (!ui.working) ui.opened = false },
        title = { Text(stringResource(R.string.history_clear_title)) },
        text = { Text(stringResource(R.string.history_clear_confirm)) },
        confirmButton = {
            TextButton(onClick = ui::confirm, enabled = !ui.working) { Text(stringResource(R.string.history_clear_title)) }
        },
        dismissButton = {
            TextButton(onClick = { ui.opened = false }, enabled = !ui.working) { Text(stringResource(R.string.cancel)) }
        },
    )
}
