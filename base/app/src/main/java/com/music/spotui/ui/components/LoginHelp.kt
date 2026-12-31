package com.music.spotui.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import com.music.spotui.data.preferences.Look
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.components.immersiveClickable
import com.music.spotui.ui.look.LocalLook
import com.music.spotui.ui.theme.AppBackground
import com.music.spotui.ui.theme.LookMuted
import com.music.spotui.ui.theme.LookText
import kotlinx.coroutines.delay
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.myspoti.engine.R
import app.myspoti.host.android.Logbook
import app.myspoti.host.android.MyspotiRuntime
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import com.music.spotui.ui.theme.AppAccent
import com.music.spotui.ui.theme.AppSans

/**
 * The caller owns cancellation. Querying the device, masking logs, writing
 * the file and resolving its canonical provider path all happen off main.
 * Only a still-visible screen may launch Android's share UI.
 */
internal suspend fun exportAndShareReport(context: android.content.Context, owner: LifecycleOwner, previewed: String? = null) {
    if (!owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
    val app = context.applicationContext
    val uri = withContext(Dispatchers.IO) {
        runCatching {
            val file = Logbook.export(app, previewed)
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

/** The page behind the app's own sign-in screens, in the look and the appearance in use. */
private val LoginPage: Color
    @Composable get() = if (LocalLook.current == Look.IMMERSIVE) Immersive.Page else AppBackground

/** Welcome stays drawn under these screens: a tap on their empty space must not press its buttons. */
private fun Modifier.holdsTouches(): Modifier = pointerInput(Unit) { detectTapGestures { } }

/** The height of [LoginBar] without the status bar: Spotify's page starts under it. */
val LoginBarHeight = 56.dp

/**
 * Above Spotify's sign-in page, which starts below it: back (a step back in the page first), the
 * address the page is really on, help, and close, which leaves the sign-in.
 */
@Composable
fun LoginBar(onBack: () -> Unit, onClose: () -> Unit) {
    var help by remember { mutableStateOf(false) }
    val url by MyspotiRuntime.host.url.collectAsState()
    val host = remember(url) {
        if (!url.startsWith("https://")) "" else runCatching { android.net.Uri.parse(url).host }.getOrNull().orEmpty()
    }
    Column(
        Modifier.fillMaxWidth().holdsTouches().background(LoginPage)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)),
    ) {
        Row(Modifier.fillMaxWidth().height(LoginBarHeight).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            LoginBarButton(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.accessibility_navigate_back), onBack)
            Row(
                Modifier.weight(1f).padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (host.isNotEmpty()) {
                    Icon(Icons.Rounded.Lock, contentDescription = null, tint = LookMuted, modifier = Modifier.size(14.dp))
                    Text(host, color = LookText, fontFamily = AppSans, fontWeight = FontWeight.Medium, fontSize = 14.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                }
            }
            Box(
                Modifier.height(48.dp).immersiveClickable(onClick = { help = true }, pressedScale = 0.94f).padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(stringResource(R.string.login_help_button), color = LookText, fontFamily = AppSans,
                    fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1)
            }
            LoginBarButton(Icons.Rounded.Close, stringResource(R.string.entry_login_close), onClose)
        }
    }
    if (help) LoginHelpDialog(onClose = { help = false })
}

@Composable
private fun LoginBarButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(Modifier.size(48.dp).immersiveClickable(onClick = onClick, pressedScale = 0.9f), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = label, tint = LookText, modifier = Modifier.size(24.dp))
    }
}

/** Between Spotify's sign-in page and the first screen: what is going on, and that it still is after a while. */
@Composable
fun ConnectingScreen() {
    var waited by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { delay(6_000); waited = 1; delay(6_000); waited = 2 }
    Box(Modifier.fillMaxSize().holdsTouches().background(LoginPage).safeDrawingPadding(), contentAlignment = Alignment.Center) {
        Column(
            Modifier.padding(horizontal = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            CircularProgressIndicator(
                color = if (LocalLook.current == Look.IMMERSIVE) Immersive.AccentInk else AppAccent,
                modifier = Modifier.clearAndSetSemantics {},
            )
            Text(
                stringResource(if (waited == 0) R.string.entry_connecting else R.string.entry_connecting_slow),
                color = LookText, fontFamily = AppSans, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, textAlign = TextAlign.Center,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        // Reported: a loading that never ends after the sign-in. Past a long wait, a way to a report.
        if (waited == 2) LoginReportLink(Modifier.align(Alignment.BottomCenter).padding(bottom = 24.dp))
    }
}

/** The sign-in page did not come (or the player did not start after it): what happened, and a way to go again. */
@Composable
fun LoginProblemScreen(onRetry: () -> Unit) {
    val immersive = LocalLook.current == Look.IMMERSIVE
    Column(
        Modifier.fillMaxSize().holdsTouches().background(LoginPage).safeDrawingPadding().padding(horizontal = 28.dp, vertical = LoginBarHeight),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stringResource(R.string.login_failed_title), color = LookText, fontFamily = AppSans,
            fontWeight = FontWeight.Bold, fontSize = 20.sp, textAlign = TextAlign.Center, modifier = Modifier.semantics { heading() })
        Text(stringResource(R.string.login_failed_detail), color = LookMuted, fontFamily = AppSans,
            fontSize = 15.sp, lineHeight = 21.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 10.dp, bottom = 28.dp))
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.fillMaxWidth().immersiveClickable(onClick = onRetry).heightIn(min = 54.dp).clip(RoundedCornerShape(50))
                .background(if (immersive) Immersive.Accent else AppAccent).padding(horizontal = 20.dp, vertical = 12.dp),
        ) {
            Text(stringResource(R.string.retry_button), color = if (immersive) Immersive.OnAccent else Color.Black, fontFamily = AppSans,
                fontWeight = FontWeight.Bold, fontSize = 17.sp)
        }
        LoginReportLink(Modifier.padding(top = 12.dp))
    }
}

@Composable
fun LoginHelpDialog(onClose: () -> Unit) {
    val ctx = LocalContext.current
    var preview by remember { mutableStateOf(false) }
    if (preview) {
        DiagnosticPreviewDialog(onDismiss = onClose)
        return
    }
    val accent = if (LocalLook.current == Look.IMMERSIVE) Immersive.AccentInk else AppAccent
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = if (LocalLook.current == Look.IMMERSIVE) Immersive.Raised else Color(0xFF242424),
        title = { Text(stringResource(R.string.login_help_title), color = LookText) },
        text = {
            androidx.compose.foundation.layout.Column {
                Text(stringResource(R.string.login_help_detail), color = LookMuted)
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
                    color = if (native) accent else LookText,
                    fontFamily = AppSans, fontSize = 14.sp,
                    modifier = Modifier.clip(RoundedCornerShape(50)).clickable {
                        native = !native
                        ctx.getSharedPreferences("settings_prefs", android.content.Context.MODE_PRIVATE)
                            .edit().putBoolean("login_native_ua", native).apply()
                        onClose()
                        MyspotiRuntime.host.retryLogin()
                    }.heightIn(min = 48.dp).padding(vertical = 14.dp),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { MyspotiRuntime.host.noteLoginPage {}; preview = true }) {
                Text(stringResource(R.string.login_help_send), color = accent)
            }
        },
        dismissButton = {
            // A half-finished flow is what Spotify answers "Oops! Something went wrong" to: from nothing.
            TextButton(onClick = { onClose(); MyspotiRuntime.host.retryLogin() }) {
                Text(stringResource(R.string.login_help_restart), color = LookText)
            }
        },
    )
}

/** Under a wait that lasts (the loading screen after the sign-in), the same way to a report. */
@Composable
fun LoginReportLink(modifier: Modifier = Modifier) {
    var preview by remember { mutableStateOf(false) }
    if (preview) DiagnosticPreviewDialog { preview = false }
    Text(
        stringResource(R.string.login_help_slow),
        color = LookMuted, fontFamily = AppSans, fontSize = 14.sp,
        modifier = modifier.clip(RoundedCornerShape(50)).clickable { MyspotiRuntime.host.noteLoginPage {}; preview = true }.heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 14.dp),
    )
}
