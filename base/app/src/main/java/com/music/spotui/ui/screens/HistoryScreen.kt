package com.music.spotui.ui.screens

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import com.music.spotui.ui.components.safeTopPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import app.myspoti.engine.R
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.data.local.ListenHistory
import com.music.spotui.data.preferences.ScrobblePref
import com.music.spotui.data.scrobble.HistoryExport
import com.music.spotui.data.scrobble.ScrobbleService
import com.music.spotui.data.scrobble.Scrobbler
import com.music.spotui.data.scrobble.TimeMachine
import com.music.spotui.di.SongPlayer
import com.music.spotui.ui.theme.AppAccent
import com.music.spotui.ui.theme.AppBackground
import com.music.spotui.ui.theme.AppMuted
import com.music.spotui.ui.theme.AppText
import com.music.spotui.ui.theme.tone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Settings > History. Two halves of the same record: the Time Machine, which rebuilds an hour of
 * any day on this phone as a queue, and the scrobbling settings for Last.fm and ListenBrainz.
 */
@Composable
fun HistoryScreen(navController: NavController) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize().background(AppBackground).safeTopPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(48.dp).clickable { navController.popBackStack() }, contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.accessibility_navigate_back), tint = AppText)
            }
            Text(stringResource(R.string.history_title), color = AppText, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
        Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(R.string.history_time_machine, R.string.history_scrobbling).forEachIndexed { i, label ->
                FilterChip(
                    selected = tab == i, onClick = { tab = i }, label = { Text(stringResource(label)) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = AppAccent, selectedLabelColor = Color.Black,
                        labelColor = AppText, containerColor = tone(0xFF2A2A2A),
                    ),
                )
            }
        }
        if (tab == 0) TimeMachineTab() else ScrobblingTab()
    }
}

/** The days heard on this phone, newest first; an hour of one plays back as a queue. */
@Composable
private fun TimeMachineTab() {
    val context = LocalContext.current
    val days by produceState<List<TimeMachine.Day>?>(null) {
        value = withContext(Dispatchers.IO) { TimeMachine.days(ListenHistory.everything()) }
    }
    var selected by rememberSaveable { mutableIntStateOf(0) }
    val loaded = days
    when {
        loaded == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = AppMuted, strokeWidth = 2.dp)
        }
        loaded.isEmpty() -> Text(
            stringResource(R.string.history_empty), color = AppMuted, fontSize = 14.sp,
            modifier = Modifier.fillMaxWidth().padding(24.dp),
        )
        else -> {
            val day = loaded.getOrNull(selected.coerceIn(0, loaded.lastIndex)) ?: loaded.first()
            DayChips(loaded, day, onPick = { selected = loaded.indexOf(it) })
            LazyColumn(Modifier.fillMaxSize().navigationBarsPadding()) {
                items(day.sessions, key = { it.startMs }) { session ->
                    SessionRow(session) { play(session, context) }
                }
            }
        }
    }
}

@Composable
private fun DayChips(days: List<TimeMachine.Day>, selected: TimeMachine.Day, onPick: (TimeMachine.Day) -> Unit) {
    val format = remember { SimpleDateFormat("EEE d MMM", Locale.getDefault()) }
    LazyRow(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(days, key = { it.startMs }) { day ->
            val on = day.startMs == selected.startMs
            Text(
                format.format(Date(day.startMs)),
                color = if (on) Color.Black else AppText, fontSize = 14.sp,
                modifier = Modifier.clip(RoundedCornerShape(50))
                    .background(if (on) AppAccent else tone(0xFF2A2A2A))
                    .clickable { onPick(day) }.padding(horizontal = 14.dp, vertical = 8.dp),
            )
        }
    }
}

@Composable
private fun SessionRow(session: TimeMachine.Session, onPlay: () -> Unit) {
    val hour = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    val next = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onPlay).padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                hour.format(Date(session.startMs)) + " – " + next.format(Date(session.startMs + 3_600_000L)),
                color = AppText, fontSize = 16.sp, fontWeight = FontWeight.Bold,
            )
            Text(
                stringResource(R.string.history_session_detail, session.tracks, session.minutes),
                color = AppMuted, fontSize = 12.sp, maxLines = 2,
            )
            Text(
                session.listens.map { it.title }.distinct().take(3).joinToString(" · "),
                color = AppMuted, fontSize = 12.sp, maxLines = 1,
            )
        }
        Spacer(Modifier.width(12.dp))
        Icon(Icons.Default.PlayArrow, contentDescription = stringResource(R.string.history_play_session), tint = AppAccent, modifier = Modifier.size(30.dp))
    }
}

/** The hour as a queue: its Spotify tracks in the order they played. */
private fun play(session: TimeMachine.Session, context: android.content.Context) {
    val songs = session.listens.mapNotNull { listen ->
        val id = listen.key.removePrefix("spotify:track:").substringBefore('|').takeIf { it.length == 22 } ?: return@mapNotNull null
        SongsModel(
            id = 0,
            title = listen.title,
            album = listen.album,
            singer = listen.artist,
            coverUri = listen.cover,
            url = SongPlayer.buildSpotifyPlayQuery(id, listen.title, listen.artist),
            spotifyTrackId = id,
            durationMs = (listen.durationMs ?: 0L).toInt(),
        )
    }
    if (songs.isEmpty()) {
        Toast.makeText(context, context.getString(R.string.history_play_unavailable), Toast.LENGTH_SHORT).show()
        return
    }
    SongPlayer.queueSongs(songs.drop(1), next = false) {
        SongPlayer.playSong(songs.first().url, songs = songs)
    }
}

/** Last.fm and ListenBrainz, with their own switches, a pending-count line, and the history export. */
@Composable
private fun ScrobblingTab() {
    val context = LocalContext.current
    var refresh by remember { mutableIntStateOf(0) }
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_RESUME) { refresh++ }
    val revision = Scrobbler.revision
    val pendingLastFm = remember(revision, refresh) { Scrobbler.pending(ScrobbleService.LASTFM) }
    val pendingListenBrainz = remember(revision, refresh) { Scrobbler.pending(ScrobbleService.LISTENBRAINZ) }
    val lastFmUser = remember(revision, refresh) { Scrobbler.lastFmUser() }
    val listenBrainzUser = remember(revision, refresh) { Scrobbler.listenBrainzUser() }

    LazyColumn(Modifier.fillMaxSize().navigationBarsPadding()) {
        item {
            HistorySection(R.string.history_lastfm)
            if (lastFmUser == null) LastFmConnect { refresh++ } else {
                OptionRow(
                    label = stringResource(R.string.history_lastfm_user, lastFmUser),
                    detail = pluralStringResource(R.plurals.sheets_listens_waiting, pendingLastFm, pendingLastFm),
                    checked = ScrobblePref.lastFm,
                    onChecked = { ScrobblePref.setLastFm(context, it); Scrobbler.flushNow(); refresh++ },
                )
                HistoryAction(stringResource(R.string.history_disconnect)) {
                    Scrobbler.disconnectLastFm(context); refresh++
                }
            }
            HistorySection(R.string.history_listenbrainz)
            if (listenBrainzUser == null) ListenBrainzConnect { refresh++ } else {
                OptionRow(
                    label = stringResource(R.string.history_listenbrainz_user, listenBrainzUser),
                    detail = pluralStringResource(R.plurals.sheets_listens_waiting, pendingListenBrainz, pendingListenBrainz),
                    checked = ScrobblePref.listenBrainz,
                    onChecked = { ScrobblePref.setListenBrainz(context, it); Scrobbler.flushNow(); refresh++ },
                )
                HistoryAction(stringResource(R.string.history_disconnect)) {
                    Scrobbler.disconnectListenBrainz(context); refresh++
                }
            }
            if (pendingLastFm + pendingListenBrainz > 0) HistoryAction(stringResource(R.string.history_send_now)) { Scrobbler.flushNow() }
            HistorySection(R.string.history_export)
            Text(
                stringResource(R.string.history_export_detail), color = AppMuted, fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 20.dp),
            )
            HistoryAction(stringResource(R.string.history_export_csv)) { HistoryExport.share(context, HistoryExport.Format.CSV) }
            HistoryAction(stringResource(R.string.history_export_json)) { HistoryExport.share(context, HistoryExport.Format.JSON) }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun LastFmConnect(onDone: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var key by remember { mutableStateOf("") }
    var secret by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp)) {
        Text(stringResource(R.string.history_lastfm_needs), color = AppMuted, fontSize = 12.sp)
        SecretField(key, { key = it }, stringResource(R.string.history_lastfm_api_key))
        SecretField(secret, { secret = it }, stringResource(R.string.history_lastfm_api_secret))
        error?.let { Text(it, color = androidx.compose.material3.MaterialTheme.colorScheme.error, fontSize = 12.sp) }
        Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = AppMuted) else Text(
                stringResource(R.string.history_connect),
                color = if (key.isBlank() || secret.isBlank()) AppMuted else AppAccent, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.clickable(enabled = !busy && key.isNotBlank() && secret.isNotBlank()) {
                    busy = true; error = null
                    scope.launch {
                        val result = Scrobbler.startLastFmAuth(context, key.trim(), secret.trim())
                        busy = false
                        result.onSuccess { url ->
                            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                            onDone()
                        }.onFailure { error = it.message }
                    }
                }.padding(vertical = 8.dp),
            )
        }
    }
}

@Composable
private fun ListenBrainzConnect(onDone: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var token by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp)) {
        Text(stringResource(R.string.history_listenbrainz_needs), color = AppMuted, fontSize = 12.sp)
        SecretField(token, { token = it }, stringResource(R.string.history_listenbrainz_token))
        error?.let { Text(it, color = androidx.compose.material3.MaterialTheme.colorScheme.error, fontSize = 12.sp) }
        Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = AppMuted) else Text(
                stringResource(R.string.history_connect),
                color = if (token.isBlank()) AppMuted else AppAccent, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.clickable(enabled = !busy && token.isNotBlank()) {
                    busy = true; error = null
                    scope.launch {
                        val result = Scrobbler.connectListenBrainz(context, token.trim())
                        busy = false
                        result.onSuccess { onDone() }.onFailure { error = it.message }
                    }
                }.padding(vertical = 8.dp),
            )
        }
    }
}

@Composable
private fun SecretField(value: String, onChange: (String) -> Unit, label: String) {
    OutlinedTextField(
        value = value, onValueChange = onChange, singleLine = true, label = { Text(label) },
        shape = RoundedCornerShape(12.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = AppText, unfocusedTextColor = AppText, focusedBorderColor = AppAccent,
            unfocusedBorderColor = tone(0xFF3E3E3E), cursorColor = AppAccent, focusedLabelColor = AppAccent, unfocusedLabelColor = AppMuted,
        ),
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
    )
}

@Composable
private fun HistorySection(title: Int) {
    Text(
        stringResource(title), color = AppMuted, fontSize = 12.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 4.dp),
    )
}

@Composable
private fun HistoryAction(label: String, onClick: () -> Unit) {
    Text(
        label, color = AppAccent, fontSize = 14.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp).clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 10.dp),
    )
}
