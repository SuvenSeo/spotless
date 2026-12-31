package com.music.spotui.ui.components

import com.music.spotui.ui.theme.LookText
import com.music.spotui.ui.theme.LookMuted
import com.music.spotui.ui.theme.tone
import com.music.spotui.ui.theme.AppText
import com.music.spotui.ui.theme.AppMuted

import androidx.compose.ui.res.stringResource
import app.myspoti.engine.R

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.background
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import androidx.compose.runtime.collectAsState
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.zIndex
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import com.music.spotui.ui.navigation.isImmersive
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.Speaker
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bumptech.glide.integration.compose.ExperimentalGlideComposeApi
import com.bumptech.glide.integration.compose.CrossFade
import com.bumptech.glide.integration.compose.GlideImage
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.di.Graph
import com.music.spotui.di.LocalPlayer
import com.music.spotui.di.SongPlayer
import com.music.spotui.ui.screens.ExplicitBadge

private val Green: Color get() = com.music.spotui.ui.theme.AppAccent
private val SheetColor: androidx.compose.ui.graphics.Color get() = tone(0xFF282828)

/**
 * The ground of a queue row at rest: the sheet's own colour, nothing on the Immersive glass
 * sheet (an opaque row there is a dark stripe across the glass).
 */
private val RowGround: androidx.compose.ui.graphics.Color
    @Composable get() = if (isImmersive()) androidx.compose.ui.graphics.Color.Transparent else SheetColor

/**
 * Name of the output playing now: the Connect device, else the headphones this phone
 * plays into (their Bluetooth name), else "This phone".
 */
@Composable
fun activeDeviceLabel(): String {
    com.music.spotui.cast.CastPlayback.device.value?.let { return it.name }
    SongPlayer.activeDevice.value?.let { return it.name }
    val route = rememberAudioRoute()
    return when (route.kind) {
        // "This phone", in the player as in the official app. Spotify Connect still lists it under
        // the device's own name (the engine registers that name); only this label says "this phone".
        AudioRoute.Kind.SPEAKER -> stringResource(R.string.connect_phone_is_self)
        AudioRoute.Kind.BLUETOOTH -> route.name.ifBlank { stringResource(R.string.label_bluetooth) }
        AudioRoute.Kind.WIRED -> stringResource(R.string.headphones)
    }
}

/** The icon of the output playing now, matching [activeDeviceLabel]: a phone when this phone plays. */
@Composable
fun activeDeviceIcon(): ImageVector {
    if (com.music.spotui.cast.CastPlayback.device.value != null) return Icons.Default.Cast
    SongPlayer.activeDevice.value?.let { return deviceIcon(it.type) }
    return when (rememberAudioRoute().kind) {
        AudioRoute.Kind.SPEAKER -> Icons.Default.Smartphone
        AudioRoute.Kind.BLUETOOTH -> Icons.Default.Bluetooth
        AudioRoute.Kind.WIRED -> Icons.Default.Headphones
    }
}

/**
 * Where the sound comes from while Myspoti's own player plays a song (an extension's stream: its
 * name and the quality it announced; a download; Spotify's codec and bitrate), shown under the
 * output device; "" while a song is being asked for or on another device.
 */
@Composable
fun playingSourceLabel(): String {
    val uri = SongPlayer.nowPlaying.value.uri
    val answers = com.music.spotui.extensions.ExtensionAudio.answers.intValue
    val downloaded = stringResource(R.string.player_source_downloaded)
    // A source picked in the quality sheet for this session: said, discreetly, at the line's end.
    val temporary = com.music.spotui.extensions.Extensions.sessionSource.collectAsState().value?.let { stringResource(R.string.source_pick_tag) }
    if (SongPlayer.routing) return ""
    val label = if (!com.music.spotui.di.LocalPlayer.active.value) spotifyQualityLabel(uri) else remember(uri, answers, downloaded) {
        com.music.spotui.di.LocalPlayer.current()?.let { com.music.spotui.extensions.ExtensionAudio.sourceLabel(it, downloaded) }.orEmpty()
    }
    return if (temporary == null || label.isBlank() || uri.startsWith("spotify:episode:")) label else "$label · $temporary"
}

/**
 * What Spotify streams while its own player plays here: "Spotify · AAC · 160 kbit/s", read from the
 * page once the song has loaded (it reports the stream a moment after the start); "" on another
 * device or while it is not known. Same line, same tap (the quality sheet) as an extension's source.
 */
/** How many times (every 2 s, about half a minute) the page is asked for the stream it plays. */
private const val QUALITY_TRIES = 15

@Composable
private fun spotifyQualityLabel(uri: String): String {
    if (SongPlayer.activeDevice.value != null || uri.isBlank()) return ""
    val label by androidx.compose.runtime.produceState("", uri) {
        value = ""
        // The Immersive player is composed from the song's start, before the page has loaded the
        // stream (later still after a pause or a slow start): asked again until it is known.
        repeat(QUALITY_TRIES) { i ->
            kotlinx.coroutines.delay(if (i == 0) 1500L else 2000L)
            val (bitrate, mime) = app.myspoti.host.android.MyspotiRuntime.spotify.player.audioInfo()
            if (bitrate > 0) { value = "${codecName(mime)} · ${bitrate / 1000} kbit/s"; return@produceState }
        }
    }
    // While the page has not said what it streams (the first seconds, an ad, a slow start) the
    // line still says where the sound comes from: never a blank where every other source has one.
    return if (label.isBlank()) stringResource(R.string.player_source_spotify_plain)
    else stringResource(R.string.player_source_spotify, label)
}

/**
 * Whether the selected source on this phone is FLAC or ALAC, so the source line can say it at a glance rather than in a whisper: Spotify and the lossy
 * fallbacks stay neutral. Read from what is actually playing, not from a setting.
 */
@Composable
fun playingSourceLossless(): Boolean {
    val uri = SongPlayer.nowPlaying.value.uri
    if (SongPlayer.routing || SongPlayer.isBuffering || !LocalPlayer.active.value ||
        SongPlayer.activeDevice.value != null || com.music.spotui.cast.CastPlayback.active) return false
    return androidx.compose.runtime.key(uri) {
        val verified by androidx.compose.runtime.produceState(false) {
            while (true) {
                value = com.music.spotui.audio.OriginalAudio.losslessCodec(currentLocalInput()?.sampleMimeType) != null
                kotlinx.coroutines.delay(1_000)
            }
        }
        verified
    }
}

/** The name of the extension streaming the song playing, for the mini player; null otherwise (see [playingSourceLabel]). */
@Composable
fun playingExtensionName(): String? {
    val uri = SongPlayer.nowPlaying.value.uri
    val answers = com.music.spotui.extensions.ExtensionAudio.answers.intValue
    if (!com.music.spotui.di.LocalPlayer.active.value || SongPlayer.routing) return null
    return remember(uri, answers) { com.music.spotui.di.LocalPlayer.current()?.let(com.music.spotui.extensions.ExtensionAudio::streamedBy) }
}

private fun deviceIcon(type: String): ImageVector = when (type.uppercase()) {
    "SMARTPHONE", "TABLET" -> Icons.Default.Smartphone
    "SPEAKER", "AVR", "STB", "AUDIO_DONGLE", "CAST_AUDIO" -> Icons.Default.Speaker
    "TV", "CAST_VIDEO", "GAME_CONSOLE" -> Icons.Default.Tv
    else -> Icons.Default.Computer
}

// ── Connect: where the music plays ──

/** How often the open Devices sheet looks again (Immersive). */
private const val DEVICES_REFRESH_MS = 6_000L

/** The Immersive glass sheet does not scroll what is on it: a long list, large text or a phone on its side needs this. */
@Composable
private fun Modifier.sheetScroll(): Modifier =
    if (isImmersive()) verticalScroll(androidx.compose.foundation.rememberScrollState()) else this

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DevicesSheet(onDismiss: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var devices by remember { mutableStateOf<List<SongPlayer.ConnectDevice>?>(null) }
    var quality by remember { mutableStateOf(false) }
    val immersive = isImmersive()
    LaunchedEffect(Unit) {
        devices = SongPlayer.devices()
        // Immersive: a speaker switched on while the sheet is open turns up in it.
        while (immersive) {
            kotlinx.coroutines.delay(DEVICES_REFRESH_MS)
            devices = SongPlayer.devices()
        }
    }
    val remote = SongPlayer.activeDevice.value
    val route = rememberAudioRoute()
    val headphones = remote == null && route.kind != AudioRoute.Kind.SPEAKER
    if (quality) QualitySheet(onDismiss = { quality = false })
    com.music.spotui.ui.components.LookSheet(onDismissRequest = onDismiss, containerColor = SheetColor) {
        Column(modifier = Modifier.fillMaxWidth().sheetScroll().navigationBarsPadding().padding(bottom = 16.dp)) {
            Text(
                stringResource(R.string.listen_on),
                color = LookText, fontSize = 22.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
            // The output playing now, the song, and its quality (tap: what plays, and change it).
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
                    .clip(RoundedCornerShape(16.dp)).background(tone(0xFF333333)).padding(16.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(activeDeviceLabel(), color = LookText, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        if (remote == null) Text(
                            stringResource(streamingLabel(com.music.spotui.data.preferences.getStreamingQuality(context, com.music.spotui.data.DataSaver.metered))),
                            color = Color(0xFFDDDDDD), fontSize = 12.sp, fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(start = 8.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xFF4A4A4A))
                                .clickable { quality = true }.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                    val title = Graph.currentSongState.title.value
                    if (title.isNotBlank()) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                        Icon(Icons.Default.Equalizer, null, tint = Green, modifier = Modifier.size(16.dp))
                        Text("$title — ${Graph.currentSongState.singer.value}", color = Green, fontSize = 14.sp, maxLines = 1,
                            overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 6.dp))
                    }
                }
                Icon(
                    when {
                        com.music.spotui.cast.CastPlayback.device.value != null -> Icons.Default.Cast
                        remote != null -> deviceIcon(remote.type)
                        headphones -> Icons.Default.Headphones
                        else -> Icons.Default.Smartphone
                    },
                    contentDescription = null, tint = Green, modifier = Modifier.padding(start = 12.dp).size(40.dp),
                )
            }
            Spacer(Modifier.height(4.dp))
            val list = devices
            val self = list?.firstOrNull { it.isSelf }
            // This phone's speaker: from headphones (the system's output picker), or back from a Connect device.
            if (remote != null || headphones) DeviceRow(Icons.Default.Smartphone, stringResource(R.string.connect_phone_is_self), null) {
                if (remote != null) self?.let { SongPlayer.transferTo(it) } else AudioRoute.pickOutput(context)
                onDismiss()
            }
            // The headphones this phone plays into, while a Connect device has the music.
            if (remote != null && route.kind != AudioRoute.Kind.SPEAKER || headphones) DeviceRow(
                Icons.Default.Headphones,
                if (route.kind == AudioRoute.Kind.BLUETOOTH) route.name.ifBlank { stringResource(R.string.label_bluetooth) } else stringResource(R.string.headphones),
                if (route.kind == AudioRoute.Kind.BLUETOOTH) stringResource(R.string.label_bluetooth) else null,
                current = headphones,
            ) {
                if (remote != null) self?.let { SongPlayer.transferTo(it) } else AudioRoute.pickOutput(context)
                onDismiss()
            }
            if (list == null) {
                Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Green, modifier = Modifier.size(28.dp))
                }
            } else {
                list.filter { !it.isSelf && !it.isActive }.forEach { d ->
                    DeviceRow(deviceIcon(d.type), d.name, null) { SongPlayer.transferTo(d); onDismiss() }
                }
                if (list.none { !it.isSelf } && !headphones && remote == null && com.music.spotui.cast.CastDiscovery.devices.isEmpty() &&
                    com.music.spotui.connect.LanDiscovery.devices.isEmpty() && com.music.spotui.cast.CastPlayback.device.value == null)
                    Text(stringResource(R.string.no_devices), color = LookText.copy(alpha = 0.7f), modifier = Modifier.padding(20.dp))
            }
            // Spotify Connect devices of the network that are not logged in to the account yet.
            com.music.spotui.connect.LanDeviceRows()
            // Cast devices, for Myspoti's own songs (Spotify's go through Spotify Connect above).
            com.music.spotui.cast.CastDeviceRows(onDismiss)
            JamSection(onDismiss)
            // Bluetooth: pair or pick headphones and speakers in the system settings.
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)
                    .clip(RoundedCornerShape(12.dp)).background(tone(0xFF333333))
                    .clickable { AudioRoute.openBluetooth(context) }.padding(14.dp),
            ) {
                Icon(Icons.Default.Bluetooth, null, tint = Green, modifier = Modifier.size(26.dp))
                Text(stringResource(R.string.label_bluetooth), color = Green, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}

@Composable
private fun DeviceRow(icon: ImageVector, name: String, detail: String?, current: Boolean = false, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)
            .semantics { if (current) selected = true }
            .padding(horizontal = 20.dp, vertical = 14.dp),
    ) {
        Icon(icon, contentDescription = null, tint = if (current) Green else LookText, modifier = Modifier.size(28.dp))
        Spacer(Modifier.width(16.dp))
        val immersive = isImmersive()
        Column(if (immersive) Modifier.weight(1f) else Modifier) {
            Text(name, color = if (current) Green else LookText, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            if (detail != null) Text(detail, color = LookMuted, fontSize = 13.sp)
        }
        // The one that plays has a tick too, not a colour alone.
        if (current && immersive) Icon(Icons.Default.Check, contentDescription = null, tint = Green, modifier = Modifier.size(22.dp))
    }
}

internal fun streamingLabel(q: com.music.spotui.data.preferences.StreamingQuality): Int = when (q) {
    com.music.spotui.data.preferences.StreamingQuality.AUTO -> R.string.quality_streaming_auto
    com.music.spotui.data.preferences.StreamingQuality.LOW -> R.string.quality_streaming_low
    com.music.spotui.data.preferences.StreamingQuality.NORMAL -> R.string.quality_streaming_normal
    com.music.spotui.data.preferences.StreamingQuality.HIGH -> R.string.quality_streaming_high
    com.music.spotui.data.preferences.StreamingQuality.VERY_HIGH -> R.string.quality_streaming_very_high
}

/** A decoder can still describe the last song during a handoff. Only trust a playing
 * input that belongs to the track on screen, never a manifest label or a file suffix. */
internal fun currentLocalInput(): androidx.media3.common.Format? {
    if (!LocalPlayer.active.value || SongPlayer.routing || SongPlayer.isBuffering || !LocalPlayer.isPlaying() ||
        SongPlayer.activeDevice.value != null || com.music.spotui.cast.CastPlayback.active) return null
    val track = LocalPlayer.current() ?: return null
    val uri = SongPlayer.nowPlaying.value.uri
    val expected = if (track.uri.scheme == com.music.spotui.extensions.ExtensionAudio.SCHEME)
        "spotify:track:${track.uri.lastPathSegment ?: return null}" else "local:${track.id}"
    return if (uri == expected) LocalPlayer.selectedInput(track) else null
}

/** The sound quality page: what plays now (codec and bitrate, the downloaded file, or what an extension announced), and the setting. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QualitySheet(onDismiss: () -> Unit) {
    val local = com.music.spotui.di.LocalPlayer.active.value
    val immersive = isImmersive()
    val player = com.music.spotui.di.LocalPlayer
    val currentUri = SongPlayer.nowPlaying.value.uri
    val playing = Graph.currentSongState.playingState.value
    val answers = com.music.spotui.extensions.ExtensionAudio.answers.intValue
    val canRead = (playing && !SongPlayer.routing && !SongPlayer.isBuffering &&
        currentUri.isNotBlank() && SongPlayer.activeDevice.value == null && !com.music.spotui.cast.CastPlayback.active)
    val now = androidx.compose.runtime.key(local, currentUri, canRead) {
        val observed by androidx.compose.runtime.produceState<String?>(null, answers) {
            value = null
            if (!canRead) value = "" else if (local) {
                while (true) {
                    value = detectedLabel(currentLocalInput()).orEmpty()
                    kotlinx.coroutines.delay(1_000L)
                }
            } else {
                val (bitrate, mime) = app.myspoti.host.android.MyspotiRuntime.spotify.player.audioInfo()
                value = if (bitrate <= 0 || mime.isBlank()) "" else "${codecName(mime)} · ${bitrate / 1000} kbit/s"
            }
        }
        observed
    }
    com.music.spotui.ui.components.LookSheet(onDismissRequest = onDismiss, containerColor = SheetColor) {
        Column(Modifier.fillMaxWidth().verticalScroll(androidx.compose.foundation.rememberScrollState()).navigationBarsPadding().padding(bottom = 16.dp)) {
            Text(stringResource(R.string.quality_sheet_title), color = LookText, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            val text = if (canRead) now else ""
            Text(
                when {
                    text == null -> "…"
                    text.isBlank() -> stringResource(if (immersive) R.string.immersive_quality_unverified else R.string.quality_now_unknown)
                    else -> stringResource(if (immersive && local) R.string.why_source_detected else R.string.quality_now, text)
                },
                color = Green, fontSize = 15.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            )
            val extId = if (local) player.current()?.uri
                ?.takeIf { it.scheme == com.music.spotui.extensions.ExtensionAudio.SCHEME }?.lastPathSegment
                ?.takeIf { !immersive || (!SongPlayer.routing && currentUri == "spotify:track:$it") } else null
            val lastAttemptId = if (immersive && extId == null && !local && currentUri.startsWith("spotify:track:")) {
                val id = currentUri.removePrefix("spotify:track:")
                com.music.spotui.extensions.Extensions.attempts.latest(id)?.takeIf { it.fallback != null }?.trackId
            } else null
            if (immersive) {
                val output = activeDeviceLabel()
                val reported = extId?.let(com.music.spotui.extensions.ExtensionAudio::qualityOf)
                if (!reported.isNullOrBlank()) {
                    Text(stringResource(R.string.why_source_announced, reported), color = LookMuted, fontSize = 14.sp,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
                }
                Text(stringResource(R.string.immersive_quality_output, output), color = LookMuted, fontSize = 14.sp,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            }
            val detailsId = extId ?: lastAttemptId
            var why by remember(detailsId) { mutableStateOf(false) }
            if (detailsId != null) {
                Text(stringResource(R.string.why_source_title), color = LookText, fontSize = 15.sp,
                    modifier = Modifier.fillMaxWidth().clickable { why = true }.padding(horizontal = 20.dp, vertical = 12.dp))
                if (why) WhySourceSheet(detailsId, when {
                    !local -> null
                    immersive -> detectedLabel(currentLocalInput())
                    else -> detectedLabel(currentLocalInput())
                }) { why = false }
            }
            // Another audio source for this song and the next ones, until the app restarts.
            SourcePicker(Modifier.padding(top = 12.dp))
            // The level of the network in use now (Wi-Fi and mobile data each keep their own).
            if (!local) StreamingQualityPicker(Modifier.padding(top = 12.dp), cellular = com.music.spotui.data.DataSaver.metered,
                title = if (com.music.spotui.data.DataSaver.metered) R.string.quality_streaming_cell_title else R.string.quality_streaming_wifi_title)
        }
    }
}

internal fun codecName(mime: String): String = when {
    "mp4a" in mime -> "AAC"
    "flac" in mime -> "FLAC"
    "opus" in mime -> "Opus"
    "vorbis" in mime -> "Ogg Vorbis"
    "mpeg" in mime -> "MP3"
    else -> mime.substringBefore(';').substringAfter('/').uppercase()
}

/** Spotify Jam: listen together. Free accounts can join (Spotify keeps starting one to Premium). */
@Composable
private fun JamSection(onDismiss: () -> Unit) {
    val jam = app.myspoti.host.android.MyspotiRuntime.api.jam
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val session by jam.session.collectAsState()
    val availability by androidx.compose.runtime.produceState<app.myspoti.api.JamAvailability?>(null) {
        value = runCatching { jam.refresh(); jam.availability() }.getOrDefault(app.myspoti.api.JamAvailability.UNKNOWN)
    }
    fun failed() = com.music.spotui.ui.feedback.Feedback.show(context, context.getString(R.string.jam_failed))
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
        Text(stringResource(R.string.jam_title), color = LookText, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        val s = session
        if (s != null) {
            Text(stringResource(R.string.jam_members, s.members.size), color = Green, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
            // A member: where the music plays, as Spotify let this phone in (see JamSession.listensHere).
            if (!s.isHost) Text(stringResource(if (s.listensHere) R.string.jam_plays_here else R.string.jam_plays_on_host),
                color = LookMuted, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp, bottom = 4.dp))
            Text(stringResource(R.string.jam_invite), color = LookText, fontSize = 15.sp,
                modifier = Modifier.fillMaxWidth().clickable {
                    scope.launch {
                        val url = runCatching { jam.inviteLink() }.getOrNull() ?: return@launch failed()
                        val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, url)
                        context.startActivity(android.content.Intent.createChooser(send, null).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                }.padding(vertical = 10.dp))
            Text(stringResource(R.string.jam_leave), color = LookText, fontSize = 15.sp,
                modifier = Modifier.fillMaxWidth().clickable {
                    scope.launch { runCatching { if (s.isHost) jam.end() else jam.leave() }; onDismiss() }
                }.padding(vertical = 10.dp))
            return@Column
        }
        if (availability == app.myspoti.api.JamAvailability.AVAILABLE) Text(stringResource(R.string.jam_start), color = Green, fontSize = 15.sp,
            modifier = Modifier.fillMaxWidth().clickable {
                scope.launch { if (runCatching { jam.start() }.isFailure) failed() }
            }.padding(vertical = 10.dp))
        // Spotify refuses to start a Jam on a free account (FREE_USER_NOT_ALLOWED); joining one works.
        if (availability == app.myspoti.api.JamAvailability.RESTRICTED && session == null) Text(stringResource(R.string.jam_start_premium),
            color = LookMuted, fontSize = 13.sp, modifier = Modifier.padding(vertical = 6.dp))
        // Join: scan the QR code another phone shows in its Jam.
        Text(stringResource(R.string.jam_scan), color = Green, fontSize = 15.sp,
            modifier = Modifier.fillMaxWidth().clickable {
                com.google.mlkit.vision.codescanner.GmsBarcodeScanning.getClient(context).startScan()
                    .addOnSuccessListener { code ->
                        val raw = code.rawValue.orEmpty()
                        joinJam(context, raw, onDismiss)
                    }
                    // No scanner on this phone (Play services missing or too old): say so.
                    .addOnFailureListener { failed() }
            }.padding(vertical = 10.dp))
        // Join: an invite link copied from a message.
        Text(stringResource(R.string.jam_paste_link), color = Green, fontSize = 15.sp,
            modifier = Modifier.fillMaxWidth().clickable {
                val clip = context.getSystemService(android.content.ClipboardManager::class.java)?.primaryClip
                val raw = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                joinJam(context, raw, onDismiss)
            }.padding(vertical = 10.dp))
    }
}

/**
 * Joins the Jam of the invite [raw] (a link, a QR code's text) on the app's scope, not the sheet's.
 * Reported: "Spotify refused the Jam" while the phone was in it: the sheet closes as soon as the
 * Jam's device shows up, which cancelled the join still waiting on the page, and that cancellation
 * was shown as a failure. Only an answer Spotify refused (or a link that is not one) says so now.
 */
private fun joinJam(context: android.content.Context, raw: String, onDismiss: () -> Unit) {
    fun failed() = com.music.spotui.ui.feedback.Feedback.show(context.applicationContext, context.getString(R.string.jam_failed))
    onDismiss()
    app.myspoti.host.android.MyspotiRuntime.scope.launch {
        // A short link (spotify.link) is followed to its token first.
        val token = JamLinks.token(raw)
            ?: return@launch kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { failed() }
        val error = runCatching { app.myspoti.host.android.MyspotiRuntime.api.jam.join(token) }.exceptionOrNull()
        if (error != null && error !is kotlinx.coroutines.CancellationException) {
            app.myspoti.host.android.Logbook.log("jam: join failed: ${error.message}")
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { failed() }
        }
    }
}

/** Jam invite codes: `open.spotify.com/socialsession/<token>`, or a spotify.link short link to it. */
private object JamLinks {
    private val http = app.myspoti.host.android.SharedHttp.base.newBuilder().followRedirects(true).build()

    suspend fun token(raw: String): String? {
        val url = if (raw.contains("spotify.link") || raw.contains("spoti.fi")) resolve(raw) ?: raw else raw
        Regex("socialsession/([A-Za-z0-9_-]+)").find(url)?.let { return it.groupValues[1] }
        Regex("spotify:socialsession:([A-Za-z0-9_-]+)").find(url)?.let { return it.groupValues[1] }
        return null
    }

    /** Where a short link leads (its final URL after redirects). */
    private suspend fun resolve(link: String): String? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        runCatching {
            http.newCall(okhttp3.Request.Builder().url(link).header("user-agent", "Mozilla/5.0").build()).execute().use { r ->
                val final = r.request.url.toString()
                // Some short links answer with a page that holds the target in a meta refresh / link.
                if (final.contains("socialsession")) final
                else Regex("https://open\\.spotify\\.com/socialsession/[A-Za-z0-9_-]+").find(r.body.string())?.value ?: final
            }
        }.getOrNull()
    }
}

// ── Sleep timer ──

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SleepTimerSheet(onDismiss: () -> Unit) {
    val active = SongPlayer.sleepEndsAt.value != null
    com.music.spotui.ui.components.LookSheet(onDismissRequest = onDismiss, containerColor = SheetColor) {
        Column(modifier = Modifier.fillMaxWidth().sheetScroll().navigationBarsPadding().padding(bottom = 16.dp)) {
            Text(
                stringResource(R.string.context_menu_sleep_timer),
                color = LookText, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
            val endOfTrack = stringResource(R.string.context_menu_sleep_timer_end_of_track)
            val options = buildList {
                for (m in listOf(5, 10, 15, 30, 45)) add(stringResource(R.string.sleep_minutes, m) to m)
                add(stringResource(R.string.mute_chat_duration_one_hour) to 60)
                add(endOfTrack to 0)
            }
            options.forEach { (label, minutes) ->
                Text(
                    label,
                    color = LookText, fontSize = 16.sp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { SongPlayer.setSleepTimer(minutes); onDismiss() }
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                )
            }
            if (active) {
                Text(
                    stringResource(R.string.context_menu_sleep_timer_turn_off),
                    color = Green, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { SongPlayer.setSleepTimer(null); onDismiss() }
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                )
            }
        }
    }
}

// ── Queue (official layout: sheet over the now-playing screen) ──

private val QueueRowHeight = 64.dp

@OptIn(ExperimentalMaterial3Api::class, ExperimentalGlideComposeApi::class)
@Composable
fun QueueSheet(contextName: String, onDismiss: () -> Unit) {
    val q by SongPlayer.engineQueue
    val state = Graph.currentSongState
    val playing = state.playingState.value
    val shuffle = state.shuffle.value
    var showTimer by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    if (showTimer) SleepTimerSheet { showTimer = false }

    // The queue's rows are items of this list, so a drag scrolls the sheet through this state and
    // the rows it moves are the list's own.
    val listState = rememberLazyListState()
    val drag = rememberQueueDrag(q, listState)

    com.music.spotui.ui.components.LookSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = SheetColor,
    ) {
        Column(modifier = Modifier.fillMaxWidth().fillMaxHeight(0.92f).navigationBarsPadding()) {
            Row(verticalAlignment = Alignment.Top, modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.action_queue_label), color = LookText, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    if (contextName.isNotBlank()) Row(modifier = Modifier.padding(top = 4.dp)) {
                        Text(stringResource(R.string.playing_on), color = LookText.copy(alpha = 0.7f), fontSize = 14.sp)
                        Text(contextName, color = LookText, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp, bottom = 8.dp)) {
                        Icon(activeDeviceIcon(), contentDescription = null, tint = Green, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(activeDeviceLabel(), color = Green, fontSize = 13.sp)
                    }
                }
                PillButton(if (editing) "OK" else stringResource(R.string.curation_actions_edit_button_title)) { editing = !editing }
            }
            com.music.spotui.ui.screens.CuratedListeningWidgets(q)
            LazyColumn(state = listState, modifier = Modifier.weight(1f).then(drag.dropBar())) {
                q.current?.let { cur ->
                    item(key = "current") {
                        QueueSheetRow(cur, current = true, trailing = {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(LookText)
                                    .clickable { if (playing) SongPlayer.pause() else SongPlayer.play() },
                            ) {
                                Icon(
                                    if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                                    contentDescription = if (playing) stringResource(R.string.content_description_pause_button) else stringResource(R.string.content_description_play_button),
                                    tint = com.music.spotui.ui.theme.AppBackground, modifier = Modifier.size(22.dp),
                                )
                            }
                        }, onClick = {})
                    }
                }
                queueItems(contextName, editing, drag)
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                QueueAction(Icons.Default.Shuffle, stringResource(R.string.play_mode_item_shuffle_title), shuffle, Modifier.weight(1f)) {
                    SongPlayer.setShuffle(!shuffle); state.shuffle.value = !shuffle
                }
                val mode = SongPlayer.repeatMode.value
                QueueAction(when (mode) { 2 -> Icons.Default.RepeatOne; 3 -> RepeatIcons.once; else -> Icons.Default.Repeat }, stringResource(R.string.np_content_desc_repeat), mode != 0, Modifier.weight(1f)) {
                    SongPlayer.cycleRepeat()
                }
                QueueAction(Icons.Outlined.Timer, stringResource(R.string.np_content_desc_sleep_timer), SongPlayer.sleepEndsAt.value != null, Modifier.weight(1f)) {
                    showTimer = true
                }
            }
        }
    }
}

@Composable
private fun PillButton(label: String, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(tone(0xFF3E3E3E))
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 8.dp),
    ) { Text(label, color = LookText, fontSize = 14.sp, fontWeight = FontWeight.Bold) }
}

private val QueueHeaderHeight = 48.dp

/** Strip at each end of the list where a held row starts scrolling it. */
private val QueueEdgeZone = 48.dp

/** Scroll speed at the very edge, a second: about six rows. See [QueueDragMath.edgeSpeed] for the curve. */
private val QueueEdgeSpeed = 360.dp

/**
 * Top of the queue block in viewport pixels (negative once scrolled past the top).
 * The sheet's list holds the current track (optional) above the queue's entries, so
 * [queueContentTop] is that first item's measured height; [firstVisibleIndex] /
 * [firstVisibleScrollOffset] are [LazyListState]'s own numbers, which keeps this in step with
 * the scroll.
 */
internal fun queueTopInViewport(
    totalItems: Int,
    firstVisibleIndex: Int,
    firstVisibleScrollOffset: Int,
    queueContentTop: Float,
): Float {
    if (totalItems == 0) return 0f
    val firstItemTop = if (firstVisibleIndex > 0 && totalItems > 1) queueContentTop else 0f
    return queueContentTop - (firstItemTop + firstVisibleScrollOffset)
}

/** The y (in the queue block) of the gap [item] would drop into from [centerY]; mirrors the drop's own placement. */
private fun dropLineY(
    entries: List<QEntry>, item: SongPlayer.QueueItem, fromQueued: Boolean, centerY: Float,
    headerPx: Float, rowPx: Float, topOf: (Int) -> Float,
): Float? {
    val rowsOf = { queuedSection: Boolean -> entries.filterIsInstance<QEntry.Row>().filter { it.queued == queuedSection }.map { it.item } }
    fun rowTop(target: SongPlayer.QueueItem) = topOf(entries.indexOfFirst { it is QEntry.Row && it.item == target })
    val nextHeaderIndex = entries.indexOfFirst { it is QEntry.Header && !it.queuedSection }
    val nextHeaderMid = if (nextHeaderIndex >= 0) topOf(nextHeaderIndex) + headerPx / 2 else Float.MAX_VALUE
    val toQueue = centerY < nextHeaderMid
    val others = rowsOf(toQueue) - item
    if (others.isEmpty()) return if (toQueue && !fromQueued) 0f else null
    val slot = if (toQueue) ((centerY - headerPx) / rowPx).toInt().coerceIn(0, others.size)
        else ((centerY - (topOf(nextHeaderIndex) + headerPx)) / rowPx).toInt().coerceIn(0, others.size)
    return if (slot < others.size) rowTop(others[slot]) else rowTop(others.last()) + rowPx
}

private sealed class QEntry {
    data class Header(val queuedSection: Boolean) : QEntry()
    data class Row(val item: SongPlayer.QueueItem, val queued: Boolean, val key: String) : QEntry()
}

/** A row's key: the song it shows, told apart when the queue holds it twice (Spotify allows that). */
private fun rowKey(item: SongPlayer.QueueItem, seen: MutableMap<String, Int>): String {
    val id = item.uid + item.uri
    return "$id#${seen.merge(id, 1, Int::plus)}"
}

@Composable
private fun rememberQueueDrag(q: SongPlayer.EngineQueue, listState: LazyListState): QueueDrag {
    val density = androidx.compose.ui.platform.LocalDensity.current
    val haptic = com.music.spotui.di.rememberSpotlessHapticFeedback()
    val scope = rememberCoroutineScope()
    val drag = remember(listState, density) {
        QueueDrag(listState, density, haptic, scope).apply { adopt(q.queued, q.nextUp) }
    }
    // The list carries the current track before the queue's entries, which shifts every entry's
    // index in it by one; the drag works in queue-local indexes and needs to know.
    drag.currentRow = q.current != null
    // The engine's queue is the truth: a track added, played or cleared elsewhere lands in the
    // rows as soon as it is heard of. A drag's own moves are already there, so nothing changes.
    SideEffect { drag.adopt(q.queued, q.nextUp) }
    return drag
}

/**
 * The queue's entries as items of the sheet's own [LazyColumn], in the queue's own order: the
 * drag works in those indexes, and [QueueGeometry] gives each one the top a hover or a drop is
 * measured from. Composing every row instead (Spotify sends up to ~100 next tracks, each with its
 * cover, three texts and a gesture) was the sheet's only unbounded composition.
 */
private fun LazyListScope.queueItems(contextName: String, editing: Boolean, drag: QueueDrag) {
    drag.entries.forEachIndexed { index, entry ->
        when (entry) {
            is QEntry.Header -> item(
                key = if (entry.queuedSection) "queue-header" else "next-header",
                contentType = "queue-header",
            ) { QueueHeaderItem(entry, contextName, drag) }
            is QEntry.Row -> item(key = entry.key, contentType = "queue-row") {
                QueueRowItem(entry, index, editing, drag)
            }
        }
    }
}

/**
 * The queue's drag, held outside the rows' own compositions: the rows are items of the sheet's
 * list, so the bar drawn between them and the auto-scroll that keeps a held row under the finger
 * both need the state they are composed from.
 */
private class QueueDrag(
    private val listState: LazyListState,
    density: androidx.compose.ui.unit.Density,
    private val haptic: androidx.compose.ui.hapticfeedback.HapticFeedback,
    private val scope: kotlinx.coroutines.CoroutineScope,
) {
    private val rowPx = with(density) { QueueRowHeight.toPx() }
    private val headerPx = with(density) { QueueHeaderHeight.toPx() }
    private val edgePx = with(density) { QueueEdgeZone.toPx() }
    private val edgeSpeedPx = with(density) { QueueEdgeSpeed.toPx() }

    /** Whether the sheet's list carries the current track above the queue's entries. */
    var currentRow = false

    var queued by mutableStateOf(emptyList<SongPlayer.QueueItem>())
        private set
    var nextUp by mutableStateOf(emptyList<SongPlayer.QueueItem>())
        private set

    var dragging by mutableStateOf<SongPlayer.QueueItem?>(null)
        private set
    var dragOffset by mutableStateOf(0f)
        private set
    private var lastSlot = -1
    private var autoScrollJob: Job? = null

    // Kept across recompositions and drag frames alike: a queue of 500 rows was rebuilt (and each
    // row copied into a fresh list) on every state the sheet saw.
    val entries by derivedStateOf {
        val seen = HashMap<String, Int>()
        buildList {
            if (queued.isNotEmpty()) add(QEntry.Header(true))
            queued.forEach { add(QEntry.Row(it, true, rowKey(it, seen))) }
            if (nextUp.isNotEmpty()) add(QEntry.Header(false))
            nextUp.forEach { add(QEntry.Row(it, false, rowKey(it, seen))) }
        }
    }
    // Where each entry starts, summed once: [topOf] was a running sum over every row before it, so a
    // drag frame over a long queue did hundreds of thousands of additions and as many list copies.
    private val tops by derivedStateOf { QueueGeometry.tops(entries.map { it is QEntry.Header }, rowPx, headerPx) }

    fun topOf(index: Int) = QueueGeometry.top(tops, index)

    /** Entry under a y position (list coordinates). */
    fun entryAt(y: Float): Int = QueueGeometry.entryAt(tops, y)

    /** The engine's queue, as it reports it. */
    fun adopt(engineQueued: List<SongPlayer.QueueItem>, engineNextUp: List<SongPlayer.QueueItem>) {
        if (engineQueued != queued) queued = engineQueued
        if (engineNextUp != nextUp) nextUp = engineNextUp
    }

    /**
     * Top of the queue block in viewport coordinates (negative once scrolled past the
     * top). Computing it from the scroll state instead of measuring the composable
     * guarantees it matches the scroll the drag itself is doing: the first visible item is
     * either the current track, one item above the block, or an entry already inside it.
     */
    fun queueBlockTop(): Float {
        val info = listState.layoutInfo
        if (info.totalItemsCount == 0) return 0f
        val offset = listState.firstVisibleItemScrollOffset
        val first = listState.firstVisibleItemIndex
        if (first == 0) {
            // Its measured height rather than a nominal row: the current track is the list's own item.
            val current = info.visibleItemsInfo.firstOrNull { it.key == "current" }?.size ?: 0
            return queueTopInViewport(info.totalItemsCount, first, offset, current.toFloat())
        }
        // Past the first item: the block has scrolled up by the top of the entry now at the top.
        return -(offset + topOf(if (currentRow) first - 1 else first))
    }

    /** Pixels a second to scroll for the held row's top at [rowTop]: negative near the top edge, positive near the bottom. */
    private fun edgeScrollSpeed(rowTop: Float): Float {
        val info = listState.layoutInfo
        return com.music.spotui.ui.immersive.lyrics.QueueDragMath.edgeSpeed(
            rowTop, rowTop + rowPx,
            info.viewportStartOffset.toFloat(), info.viewportEndOffset.toFloat(),
            edgePx, edgeSpeedPx,
        )
    }

    /** Recomputes the hovered entry after the list moved; ticks only when it changes. */
    private fun syncHoveredSlot(index: Int) {
        val slot = entryAt(topOf(index) + dragOffset + rowPx / 2)
        if (slot != lastSlot) {
            lastSlot = slot
            haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.SegmentTick)
        }
    }

    /** Scrolls the list, paced by the clock rather than by frames, while the dragged row stays in an edge zone. */
    private fun startAutoScroll(index: Int) {
        autoScrollJob?.cancel()
        autoScrollJob = scope.launch {
            var previous = withFrameNanos { it }
            while (isActive) {
                val now = withFrameNanos { it }
                // A dropped frame paid back in full lands as a lurch, so it is not.
                val seconds = ((now - previous) / 1_000_000_000f).coerceAtMost(1f / 30f)
                previous = now
                val rowTop = queueBlockTop() + topOf(index) + dragOffset
                val step = edgeScrollSpeed(rowTop) * seconds
                if (step != 0f) {
                    val moved = listState.scrollBy(step)
                    if (moved != 0f) {
                        // The rows live in list CONTENT space: the content slid under a
                        // still finger, so the drag has to slide by the same amount or
                        // the row escapes the finger and the hovered slot stops matching.
                        dragOffset += moved
                        syncHoveredSlot(index)
                    }
                }
            }
        }
    }

    private fun stopAutoScroll() {
        autoScrollJob?.cancel()
        autoScrollJob = null
    }

    fun start(index: Int, item: SongPlayer.QueueItem) {
        dragging = item; dragOffset = 0f; lastSlot = index
        haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
        startAutoScroll(index)
    }

    fun move(index: Int, dy: Float) {
        dragOffset += dy
        syncHoveredSlot(index)
    }

    fun end(index: Int, item: SongPlayer.QueueItem, fromQueued: Boolean) {
        stopAutoScroll()
        drop(item, fromQueued, topOf(index) + dragOffset + rowPx / 2)
        haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.GestureEnd)
        dragging = null; dragOffset = 0f
    }

    /** A drop the finger let go of: the row goes back where it was. */
    fun cancel() {
        stopAutoScroll()
        dragging = null; dragOffset = 0f
    }

    /** Takes [item] out of its section and off the queue: a row swiped away or its remove button. */
    fun remove(item: SongPlayer.QueueItem, fromQueued: Boolean) {
        if (fromQueued) queued = queued - item else nextUp = nextUp - item
        SongPlayer.removeFromQueue(item)
    }

    fun clearQueued() {
        haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.Confirm)
        queued = emptyList(); SongPlayer.clearQueue()
    }

    fun drop(item: SongPlayer.QueueItem, fromQueued: Boolean, centerY: Float) {
        val nextHeaderIndex = entries.indexOfFirst { it is QEntry.Header && !it.queuedSection }
        val nextHeaderMid = if (nextHeaderIndex >= 0) topOf(nextHeaderIndex) + headerPx / 2 else Float.MAX_VALUE
        // Either way across the line: a song moved up into the queue can be taken back down.
        val toQueue = centerY < nextHeaderMid
        // A queued Spotify song cannot go back into "next from" (Spotify has no such move).
        if (!toQueue && fromQueued && item.provider != SongPlayer.LOCAL) return
        if (toQueue) {
            val others = queued - item
            if (others.isEmpty()) {
                if (!fromQueued) {
                    // Empty queue: becomes the first queued track.
                    nextUp = nextUp - item; queued = listOf(item)
                    SongPlayer.showQueueOrder(queued, nextUp)
                    SongPlayer.moveToQueueFront(item)
                }
                return
            }
            // Position among the queued rows (rows start after the queue header).
            val slot = ((centerY - headerPx) / rowPx).toInt().coerceIn(0, others.size)
            val newQueued = others.toMutableList().apply { add(slot, item) }
            if (newQueued == queued) return
            if (!fromQueued) nextUp = nextUp - item
            queued = newQueued
            SongPlayer.showQueueOrder(queued, nextUp)
            val (target, after) = if (slot < others.size) others[slot] to false else others[slot - 1] to true
            if (fromQueued) SongPlayer.reorder(item, target, after) else SongPlayer.moveIntoQueue(item, target, after)
        } else {
            val others = nextUp - item
            if (others.isEmpty()) return
            val startY = topOf(nextHeaderIndex) + headerPx
            val slot = ((centerY - startY) / rowPx).toInt().coerceIn(0, others.size)
            val newNext = others.toMutableList().apply { add(slot, item) }
            if (newNext == nextUp) return
            if (fromQueued) queued = queued - item
            nextUp = newNext
            SongPlayer.showQueueOrder(queued, nextUp)
            if (slot < others.size) SongPlayer.reorder(item, others[slot], after = false)
            else SongPlayer.reorder(item, others[slot - 1], after = true)
        }
    }

    /**
     * Where the dragged song would land if let go: a thin accent bar between two rows, worked out
     * exactly as [drop] places it. It is drawn over the sheet's list, so the queue-local y it is
     * worked out at is moved down by the block's own top in the list.
     */
    fun dropBar(): Modifier {
        val accent = com.music.spotui.ui.theme.AppAccent
        return Modifier.drawWithContent {
            drawContent()
            val item = dragging ?: return@drawWithContent
            val from = entries.indexOfFirst { it is QEntry.Row && it.item == item }
            if (from < 0) return@drawWithContent
            val y = dropLineY(entries, item, (entries[from] as QEntry.Row).queued, topOf(from) + dragOffset + rowPx / 2, headerPx, rowPx, ::topOf)
                ?: return@drawWithContent
            val lineY = y + queueBlockTop()
            val inset = 20.dp.toPx()
            val h = 1.5.dp.toPx()
            drawRoundRect(androidx.compose.ui.graphics.lerp(accent, Color.Black, 0.35f).copy(alpha = 0.8f), topLeft = androidx.compose.ui.geometry.Offset(inset, lineY - h / 2),
                size = androidx.compose.ui.geometry.Size(size.width - inset * 2, h), cornerRadius = androidx.compose.ui.geometry.CornerRadius(h / 2))
        }
    }
}

@Composable
private fun QueueHeaderItem(entry: QEntry.Header, contextName: String, drag: QueueDrag) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().height(QueueHeaderHeight),
    ) {
        Box(Modifier.weight(1f)) {
            SheetHeader(
                if (entry.queuedSection) com.music.spotui.ui.screens.CuratedManualQueueTitle(
                    stringResource(R.string.next_in_queue), drag.queued.size)
                else if (contextName.isNotBlank()) stringResource(R.string.next_from, contextName) else stringResource(R.string.next_up)
            )
        }
        if (entry.queuedSection) Text(
            stringResource(R.string.clear_queue),
            color = LookText, fontSize = 13.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier
                .padding(end = 20.dp)
                .clickable { drag.clearQueued() },
        )
    }
}

/** One upcoming track: swiped left to remove, dragged by its handle, tapped to play it now. */
@Composable
private fun QueueRowItem(entry: QEntry.Row, index: Int, editing: Boolean, drag: QueueDrag) {
    val item = entry.item
    val isDragged = drag.dragging == item
    // The gesture below outlives this composition (keyed by the song only): it calls the latest of
    // these, so it works on the row as it is now, not as it was at its first frame.
    val onDragStartNow by androidx.compose.runtime.rememberUpdatedState { drag.start(index, item) }
    val onDragEndNow by androidx.compose.runtime.rememberUpdatedState { drag.end(index, item, entry.queued) }
    val onDragNow by androidx.compose.runtime.rememberUpdatedState { dy: Float -> drag.move(index, dy) }
    // A row scrolled out of the list is disposed, and the gesture with it: the drag ends here
    // rather than leaving the sheet holding a row nothing will let go of.
    androidx.compose.runtime.DisposableEffect(item) {
        onDispose { if (drag.dragging == item) drag.cancel() }
    }
    Box(
        modifier = Modifier
            .graphicsLayer { translationY = if (isDragged) drag.dragOffset else 0f }
            .zIndex(if (isDragged) 1f else 0f)
            .background(if (isDragged) tone(0xFF3A3A3A) else RowGround),
    ) {
        SwipeLeftToRemove(enabled = !editing && drag.dragging == null, onRemove = {
            drag.remove(item, entry.queued)
        }) {
            QueueSheetRow(item.song, current = false, leading = {
                if (editing) Icon(
                    Icons.Default.RemoveCircleOutline,
                    contentDescription = stringResource(R.string.aligned_curation_first_save_default_row_remove_action_description),
                    tint = LookText.copy(alpha = 0.8f),
                    modifier = Modifier
                        .padding(end = 12.dp)
                        .size(24.dp)
                        .clickable { drag.remove(item, entry.queued) },
                )
            }, trailing = {
                Icon(
                    Icons.Default.DragHandle,
                    contentDescription = stringResource(R.string.edit_playlist_items_move_chip),
                    tint = LookText.copy(alpha = 0.8f),
                    modifier = Modifier
                        .size(28.dp)
                        .pointerInput(item.uid + item.uri) {
                            detectDragGestures(
                                onDragStart = { onDragStartNow() },
                                onDragEnd = { onDragEndNow() },
                                onDragCancel = { drag.cancel() },
                            ) { change, amount ->
                                change.consume()
                                onDragNow(amount.y)
                            }
                        },
                )
            }, onClick = { if (!editing) SongPlayer.skipTo(item) })
        }
    }
}

/** Swipe a queue row from right to left to remove it (red strip, haptic tick at the threshold). */
@Composable
private fun SwipeLeftToRemove(enabled: Boolean, onRemove: () -> Unit, content: @Composable () -> Unit) {
    val haptic = com.music.spotui.di.rememberSpotlessHapticFeedback()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val threshold = with(androidx.compose.ui.platform.LocalDensity.current) { 110.dp.toPx() }
    val offset = remember { androidx.compose.animation.core.Animatable(0f) }
    var armed by remember { mutableStateOf(false) }
    // The strip appears with the first pixel of travel and leaves with the last, but the value
    // behind it is written on every pointer event: derived, so a swipe recomposes the row twice
    // (in, out) instead of once per event.
    val sliding by remember { derivedStateOf { offset.value < 0f } }
    val ground = RowGround
    Box(modifier = Modifier.fillMaxWidth()) {
        if (sliding) Box(
            contentAlignment = Alignment.CenterEnd,
            modifier = Modifier.matchParentSize().background(if (armed) Color(0xFFE22134) else Color(0xFF7A1F1F)),
        ) {
            Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.aligned_curation_first_save_default_row_remove_action_description), tint = LookText, modifier = Modifier.padding(end = 24.dp).size(24.dp))
        }
        Box(
            modifier = Modifier
                .graphicsLayer { translationX = offset.value }
                // Opaque once it slides, to cover the red strip it uncovers. Drawn rather than read
                // in composition: the row's own content is not recomposed while the finger moves.
                .drawBehind { drawRect(if (offset.value == 0f) ground else SheetColor) }
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            if (armed) {
                                scope.launch { offset.animateTo(-size.width.toFloat()) ; onRemove(); offset.snapTo(0f) }
                            } else scope.launch { offset.animateTo(0f) }
                            armed = false
                        },
                        onDragCancel = { armed = false; scope.launch { offset.animateTo(0f) } },
                    ) { change, dx ->
                        change.consume()
                        val next = (offset.value + dx).coerceIn(-size.width.toFloat(), 0f)
                        scope.launch { offset.snapTo(next) }
                        val nowArmed = -next >= threshold
                        if (nowArmed && !armed) haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.GestureThresholdActivate)
                        armed = nowArmed
                    }
                },
        ) { content() }
    }
}

@Composable
private fun SheetHeader(text: String) {
    Text(
        text, color = LookText, fontSize = 15.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(horizontal = 20.dp),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SwipeToRemove(item: SongPlayer.QueueItem) {
    val dismiss = rememberSwipeToDismissBoxState(confirmValueChange = { v ->
        if (v != SwipeToDismissBoxValue.Settled) { SongPlayer.removeFromQueue(item); true } else false
    })
    SwipeToDismissBox(
        state = dismiss,
        backgroundContent = { Box(Modifier.fillMaxWidth().fillMaxHeight().background(Color(0xFF7A1F1F))) },
    ) {
        Box(Modifier.background(SheetColor)) {
            QueueSheetRow(item.song, current = false, trailing = {}, onClick = { SongPlayer.skipTo(item) })
        }
    }
}

@OptIn(ExperimentalGlideComposeApi::class)
@Composable
private fun QueueSheetRow(
    song: SongsModel,
    current: Boolean,
    leading: @Composable () -> Unit = {},
    trailing: @Composable () -> Unit,
    onClick: () -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val rec = com.music.spotui.ui.screens.SmartShuffle.isRecommendation(song.spotifyTrackId)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .height(QueueRowHeight)
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp),
    ) {
        leading()
        if (!com.music.spotui.ui.screens.curatedTextFirstQueue()) {
            GlideImage(
                transition = CrossFade,
                model = song.coverUri, contentDescription = "", contentScale = ContentScale.Crop,
                modifier = Modifier.size(48.dp).clip(RoundedCornerShape(4.dp)),
            )
            Spacer(Modifier.width(12.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (current) {
                    Icon(Icons.Default.Equalizer, contentDescription = null, tint = Green, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                }
                Text(
                    song.title, color = if (current) Green else LookText, fontSize = 16.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 2.dp)) {
                // Mixed in by smart shuffle: marked, as in the official app, not taken for one of the playlist's songs.
                if (rec) { Icon(Icons.Outlined.AutoAwesome, contentDescription = stringResource(R.string.smart_shuffle_recommended), tint = Green, modifier = Modifier.size(14.dp)); Spacer(Modifier.width(4.dp)) }
                if (song.explicit) { ExplicitBadge(); Spacer(Modifier.width(6.dp)) }
                Text(song.singer, color = LookText.copy(alpha = 0.7f), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (rec) Icon(
            Icons.Outlined.AddCircleOutline,
            contentDescription = stringResource(R.string.smart_shuffle_add),
            tint = LookText,
            modifier = Modifier.padding(end = 12.dp).size(26.dp).clip(CircleShape).clickable { com.music.spotui.ui.screens.SmartShuffle.keep(context, song) },
        )
        trailing()
    }
}

@Composable
private fun QueueAction(icon: ImageVector, label: String, active: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(tone(0xFF3E3E3E))
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
    ) {
        Icon(icon, contentDescription = null, tint = if (active) Green else LookText, modifier = Modifier.size(26.dp))
        Spacer(Modifier.height(4.dp))
        Text(label, color = if (active) Green else LookText, fontSize = 13.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
}
