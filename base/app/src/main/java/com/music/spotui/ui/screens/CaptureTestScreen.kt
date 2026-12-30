package com.music.spotui.ui.screens

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.media.AudioManager
import android.media.projection.MediaProjectionManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import com.music.spotui.ui.components.safeTopPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import app.myspoti.engine.R
import com.music.spotui.audio.capture.BeatHaptics
import com.music.spotui.audio.capture.CaptureJudge
import com.music.spotui.audio.capture.CapturePulse
import com.music.spotui.audio.capture.CaptureReport
import com.music.spotui.audio.capture.CaptureService
import com.music.spotui.audio.capture.CaptureState
import com.music.spotui.audio.capture.CaptureStatus
import com.music.spotui.audio.capture.PulseAnalyzer
import com.music.spotui.audio.capture.PulseSnapshot
import com.music.spotui.audio.capture.Tempo
import com.music.spotui.data.preferences.ShowModePref
import com.music.spotui.ui.components.PulseVisualizer
import com.music.spotui.ui.components.bottomBarsSpace
import com.music.spotui.ui.components.pressable
import com.music.spotui.ui.theme.AppAccent
import com.music.spotui.ui.theme.AppBackground
import com.music.spotui.ui.theme.AppMuted
import com.music.spotui.ui.theme.AppText
import com.music.spotui.ui.theme.tone
import kotlinx.coroutines.delay

/**
 * Settings > Diagnostics > Audio capture self-test, and the Show mode switches.
 *
 * The test is the spike's evidence: it asks for the microphone permission and the screen-capture
 * consent, captures only this app's own output for five seconds while something plays, and says
 * whether capture works, came back silent, or was refused — with the measured level and the
 * exact parameters in a text the tester can copy. The live visualiser below draws the same
 * analysis the feature uses, so a working capture is visible, not just reported.
 */
@Composable
fun CaptureTestScreen(navController: NavController) {
    val ctx = LocalContext.current
    val phase by CaptureState.phase.collectAsStateWithLifecycle()
    val pulse by CapturePulse.latest.collectAsStateWithLifecycle()
    val running = phase is CaptureState.Phase.Running

    var report by remember { mutableStateOf<CaptureReport?>(null) }
    var wantTest by remember { mutableStateOf(false) }
    var refusedText by remember { mutableStateOf<String?>(null) }
    val haptics = remember { BeatHaptics(ctx) }

    val audio = remember { ctx.getSystemService(AudioManager::class.java) }
    var musicActive by remember { mutableStateOf(audio?.isMusicActive == true) }

    fun buildReport(verdict: com.music.spotui.audio.capture.CaptureVerdict, session: com.music.spotui.audio.capture.CaptureSession?): CaptureReport =
        CaptureReport(
            verdict = verdict,
            seconds = session?.capturedSeconds ?: 0.0,
            rmsDb = session?.rmsDb() ?: CaptureReport.FLOOR_DB,
            peak = session?.peak() ?: 0f,
            droppedSamples = session?.droppedSamples ?: 0L,
            pulseFrames = session?.pulseFrames ?: 0L,
            tempo = CapturePulse.latest.value.tempo,
            mode = if (ShowModePref.lowRate) "Low-rate (${PulseAnalyzer.FFT_SIZE}-point FFT, ~40 ms hop, 12 fps)"
            else "Full (${PulseAnalyzer.FFT_SIZE}-point FFT, ~10 ms hop, 60 fps)",
            environment = listOf(
                "Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})",
                "Device: ${Build.MANUFACTURER} ${Build.MODEL}",
                "App: ${app.myspoti.engine.BuildConfig.VERSION_NAME} (${app.myspoti.engine.BuildConfig.APPLICATION_ID})",
            ),
        )

    val projection = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data
        if (result.resultCode == android.app.Activity.RESULT_OK && data != null) {
            runCatching { CaptureService.start(ctx, result.resultCode, data, ShowModePref.lowRate) }
                .onFailure {
                    refusedText = "Refused: the capture service would not start (${it.message})."
                    wantTest = false
                }
        } else {
            refusedText = "Refused: screen-capture consent was declined."
            ShowModePref.setOn(ctx, false)
            wantTest = false
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            val manager = ctx.getSystemService(MediaProjectionManager::class.java)
            projection.launch(manager.createScreenCaptureIntent())
        } else {
            refusedText = "Refused: the microphone permission (needed by Android for playback capture) was denied."
            ShowModePref.setOn(ctx, false)
            wantTest = false
        }
    }

    fun begin(test: Boolean) {
        wantTest = test
        refusedText = null
        report = null
        musicActive = audio?.isMusicActive == true
        if (androidx.core.content.ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            val manager = ctx.getSystemService(MediaProjectionManager::class.java)
            projection.launch(manager.createScreenCaptureIntent())
        } else {
            permission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    // The test's clock: five seconds after the capture reports running, measure and stop.
    LaunchedEffect(phase) {
        val p = phase
        if (p is CaptureState.Phase.Running && wantTest) {
            delay(TEST_MS)
            val session = CaptureState.session
            val verdict = CaptureJudge.judge(
                permitted = true,
                projectionGranted = true,
                recording = session?.recording == true,
                seconds = session?.capturedSeconds ?: 0.0,
                rmsDb = session?.rmsDb() ?: CaptureReport.FLOOR_DB,
            )
            report = buildReport(verdict, session)
            wantTest = false
            CaptureService.stop(ctx)
            ShowModePref.setOn(ctx, false)
        }
    }

    // A stop the system made (revoked, playback stopped): the verdict is the service's.
    LaunchedEffect(phase) {
        val p = phase
        if (p is CaptureState.Phase.Ended) {
            if (report == null) report = buildReport(p.verdict, null)
            wantTest = false
            // The switch follows the capture: a stopped run is not an on Show mode.
            if (p.verdict.status != CaptureStatus.WORKS) ShowModePref.setOn(ctx, false)
        }
    }

    LaunchedEffect(running) {
        while (running) { musicActive = audio?.isMusicActive == true; delay(1_000) }
    }

    // Haptics follow the live pulse while the switch is on and the screen is open.
    LaunchedEffect(pulse, running) {
        if (running && ShowModePref.haptics) haptics.onFrame(pulse.tempo, pulse.level) else haptics.stop()
    }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { haptics.stop() } }

    Column(Modifier.fillMaxSize().background(AppBackground).safeTopPadding()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(4.dp)) {
            IconButton(onClick = { navController.popBackStack() }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.accessibility_navigate_back), tint = AppText)
            }
            Text(stringResource(R.string.capture_test_title), color = AppText, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
        Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding()) {
            Text(stringResource(R.string.capture_test_explain), color = AppMuted, fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))

            Section(R.string.show_mode_title)
            Text(stringResource(R.string.show_mode_consent), color = AppMuted, fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            OptionRow(
                label = stringResource(R.string.show_mode_enable),
                detail = stringResource(R.string.show_mode_enable_detail),
                checked = ShowModePref.on || running,
                onChecked = { on ->
                    ShowModePref.setOn(ctx, on)
                    if (on) begin(false) else { CaptureService.stop(ctx); wantTest = false }
                },
            )
            OptionRow(
                label = stringResource(R.string.show_mode_visualiser),
                detail = stringResource(R.string.show_mode_visualiser_detail),
                checked = ShowModePref.visualiser,
                enabled = ShowModePref.on,
                onChecked = { ShowModePref.setVisualiser(ctx, it) },
            )
            OptionRow(
                label = stringResource(R.string.show_mode_haptics),
                detail = stringResource(R.string.show_mode_haptics_detail),
                checked = ShowModePref.haptics,
                enabled = ShowModePref.on,
                onChecked = { ShowModePref.setHaptics(ctx, it) },
            )
            OptionRow(
                label = stringResource(R.string.show_mode_low_rate),
                detail = stringResource(R.string.show_mode_low_rate_detail),
                checked = ShowModePref.lowRate,
                onChecked = { ShowModePref.setLowRate(ctx, it) },
            )
            Text(stringResource(R.string.show_mode_battery_note), color = AppMuted, fontSize = 11.sp,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))

            if (ShowModePref.visualiser) {
                PulseCard(pulse, running)
            }

            Section(R.string.capture_test_title)
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                TestButton(
                    label = stringResource(if (running) R.string.capture_test_stop else R.string.capture_test_start),
                    onClick = { if (running) { CaptureService.stop(ctx); wantTest = false; ShowModePref.setOn(ctx, false) } else begin(true) },
                )
                Spacer(Modifier.width(8.dp))
                report?.let {
                    TestButton(label = stringResource(R.string.capture_test_copy), accent = true) {
                        copy(ctx, it.text())
                        android.widget.Toast.makeText(ctx, ctx.getString(R.string.capture_test_copied), android.widget.Toast.LENGTH_SHORT).show()
                    }
                }
            }
            if (running && !musicActive) {
                Text(stringResource(R.string.capture_test_playing_hint), color = tone(0xFFFFB74D), fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            }
            val shown = report?.verdict
                ?: (phase as? CaptureState.Phase.Ended)?.verdict
                ?: refusedText?.let { com.music.spotui.audio.capture.CaptureVerdict(CaptureStatus.REFUSED, it) }
            if (running) {
                Text(stringResource(R.string.capture_test_running), color = AppAccent, fontSize = 14.sp,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            } else shown?.let { StatusLine(it.status, it.reason) }
            report?.let { r ->
                Text(r.text(), color = AppMuted, fontFamily = FontFamily.Monospace, fontSize = 11.sp,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)
                        .clip(RoundedCornerShape(12.dp)).background(tone(0xFF151515)).padding(12.dp))
            }
            Spacer(Modifier.height(bottomBarsSpace()))
        }
    }
}

@Composable
private fun PulseCard(pulse: PulseSnapshot, running: Boolean) {
    val tempo = pulse.tempo
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)
        .clip(RoundedCornerShape(16.dp)).background(tone(0xFF101010)).padding(12.dp)) {
        PulseVisualizer(pulse, Modifier.fillMaxWidth().height(120.dp))
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(R.string.capture_test_live), color = AppMuted, fontSize = 11.sp)
            Text(tempoLine(tempo, running), color = if (tempo?.trusted == true) AppAccent else AppMuted, fontSize = 12.sp)
        }
    }
}

/** The tempo, never as a fact until it is trusted ([Tempo.trusted]). */
@Composable
private fun tempoLine(tempo: Tempo?, running: Boolean): String = when {
    tempo == null -> stringResource(if (running) R.string.capture_test_running else R.string.capture_test_tempo_unknown)
    tempo.trusted -> "${stringResource(R.string.capture_test_tempo)} ${tempo.bpmText} BPM · ${(tempo.confidence * 100).toInt()} %"
    else -> "${stringResource(R.string.capture_test_tempo)} ~${"%.0f".format(tempo.bpm)} BPM · low confidence (${(tempo.confidence * 100).toInt()} %)"
}

@Composable
private fun StatusLine(status: CaptureStatus, reason: String) {
    val color = when (status) {
        CaptureStatus.WORKS -> tone(0xFF7ED48A)
        CaptureStatus.SILENT, CaptureStatus.NO_AUDIO -> tone(0xFFFFB74D)
        CaptureStatus.REFUSED -> tone(0xFFEF6B6B)
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)) {
        Text(status.name.replace('_', ' '), color = color, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Text(reason, color = AppText, fontSize = 12.sp)
    }
}

@Composable
private fun TestButton(label: String, accent: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(20.dp))
            .background(if (accent) AppAccent else tone(0xFF2A2A2A))
            .pressable(0.96f) { onClick() }
            .padding(horizontal = 20.dp, vertical = 10.dp),
    ) {
        Text(label, color = if (accent) Color.Black else AppText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

private fun copy(ctx: Context, text: String) {
    val clipboard = ctx.getSystemService(ClipboardManager::class.java)
    clipboard?.setPrimaryClip(ClipData.newPlainText("Spotless capture self-test", text))
}

private const val TEST_MS = 5_000L
