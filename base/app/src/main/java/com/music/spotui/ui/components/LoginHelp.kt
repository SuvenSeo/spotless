package com.music.spotui.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import app.myspoti.engine.R
import app.myspoti.host.android.Logbook
import app.myspoti.host.android.MyspotiRuntime
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import com.music.spotui.ui.theme.AppAccent
import com.music.spotui.ui.theme.AppSans
import com.music.spotui.ui.theme.AppText

/**
 * A failed sign-in had no way to a diagnostic report: the export lives in the settings, which
 * only a signed-in app reaches (the reported "Oops! Something went wrong" and e-mail loops came
 * with no log at all). What the page shows is noted first, then the usual share sheet.
 */
private fun sendLoginReport(context: android.content.Context, owner: LifecycleOwner) {
    MyspotiRuntime.host.noteLoginPage {
        owner.lifecycleScope.launch { exportAndShareReport(context, owner) }
    }
}

/**
 * The caller owns cancellation. Querying the device, masking logs, writing
 * the file and resolving its canonical provider path all happen off main.
 * Only a still-visible screen may launch Android's share UI.
 */
internal suspend fun exportAndShareReport(context: android.content.Context, owner: LifecycleOwner) {
    if (!owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
    val app = context.applicationContext
    val uri = withContext(Dispatchers.IO) {
        runCatching {
            val file = Logbook.export(app)
            androidx.core.content.FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", file)
        }.getOrNull()
    }
    if (!owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
    val title = context.getString(R.string.diagnostic_export_title)
    val shared = uri != null && runCatching {
        val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
            type = "application/octet-stream"
            putExtra(android.content.Intent.EXTRA_STREAM, uri)
            putExtra(android.content.Intent.EXTRA_SUBJECT, title)
            addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(android.content.Intent.createChooser(send, null).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
    }.isSuccess
    if (!shared) com.music.spotui.ui.feedback.Feedback.show(context, context.getString(R.string.diagnostic_export_failed))
}

/**
 * "Help" over Spotify's sign-in page. The page is a WebView above the app's screens, so this is a
 * popup (a window of its own, above it), small, in the top corner Spotify's page leaves empty, and
 * not focusable: the keyboard and the form keep working under it.
 */
@Composable
fun LoginHelpButton() {
    var open by remember { mutableStateOf(false) }
    val top = WindowInsets.safeDrawing.getTop(LocalDensity.current)
    val gap = with(LocalDensity.current) { 12.dp.roundToPx() }
    Popup(alignment = Alignment.TopEnd, offset = IntOffset(-gap, top + gap)) {
        Text(
            stringResource(R.string.login_help_button),
            color = AppText, fontFamily = AppSans, fontWeight = FontWeight.Bold, fontSize = 13.sp,
            modifier = Modifier.clip(RoundedCornerShape(50)).background(Color(0xCC2A2A2A))
                .clickable { open = true }.padding(horizontal = 14.dp, vertical = 7.dp),
        )
    }
    if (open) LoginHelpDialog(onClose = { open = false })
}

@Composable
fun LoginHelpDialog(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = Color(0xFF242424),
        title = { Text(stringResource(R.string.login_help_title), color = AppText) },
        text = {
            androidx.compose.foundation.layout.Column {
                Text(stringResource(R.string.login_help_detail), color = AppText.copy(alpha = 0.7f))
                // Spotify's own risk check answers "Oops! Something went wrong" to some browser
                // identities at the e-mail step. This asks the sign-in page for the phone's own
                // rather than the desktop string the player runs with, and starts the flow again.
                var native by remember {
                    mutableStateOf(
                        ctx.getSharedPreferences("settings_prefs", android.content.Context.MODE_PRIVATE)
                            .getBoolean("login_native_ua", true),
                    )
                }
                Spacer(Modifier.height(14.dp))
                Text(
                    (if (native) "✓  " else "") + stringResource(R.string.login_help_native_ua),
                    color = if (native) AppAccent else AppText,
                    fontFamily = AppSans, fontSize = 14.sp,
                    modifier = Modifier.clip(RoundedCornerShape(50)).clickable {
                        native = !native
                        ctx.getSharedPreferences("settings_prefs", android.content.Context.MODE_PRIVATE)
                            .edit().putBoolean("login_native_ua", native).apply()
                        onClose()
                        MyspotiRuntime.host.retryLogin()
                    }.padding(vertical = 8.dp),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onClose(); sendLoginReport(ctx, owner) }) {
                Text(stringResource(R.string.login_help_send), color = AppAccent)
            }
        },
        dismissButton = {
            // A half-finished flow is what Spotify answers "Oops! Something went wrong" to: from nothing.
            TextButton(onClick = { onClose(); MyspotiRuntime.host.retryLogin() }) {
                Text(stringResource(R.string.login_help_restart), color = AppText)
            }
        },
    )
}

/** Under a wait that lasts (the loading screen after the sign-in), the same way to a report. */
@Composable
fun LoginReportLink(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    Text(
        stringResource(R.string.login_help_slow),
        color = AppText.copy(alpha = 0.6f), fontFamily = AppSans, fontSize = 14.sp,
        modifier = modifier.clip(RoundedCornerShape(50)).clickable { sendLoginReport(ctx, owner) }.padding(horizontal = 14.dp, vertical = 10.dp),
    )
}
