package com.music.spotui.ui.immersive.player

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BluetoothAudio
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import app.myspoti.engine.R
import com.music.spotui.di.SongPlayer
import com.music.spotui.ui.components.activeDeviceLabel
import com.music.spotui.ui.immersive.Immersive
import kotlinx.coroutines.delay
import com.music.spotui.ui.components.AudioRoute
import com.music.spotui.ui.components.rememberAudioRoute

/**
 * The player's output button, as the state it is in: the glyph and the words for where the sound
 * goes. The phone's own speaker keeps the devices glyph the button always had, so the common case
 * looks exactly as it did; headphones, Bluetooth, a speaker, a cast and the other device each get
 * their own; the volume at zero says it is muted rather than where it would go.
 */
internal data class OutputGlyph(val icon: ImageVector, val description: String)

/** At or under this the bar reads as silence to the ear, whatever the system's own scale says. */
private const val MUTED_AT = 0.001f

/**
 * Whether the volume bar stands at silence, as the output glyph reads it. Derived: a drag or a
 * glide through the bar moves its value on every frame, and the glyph changes only when the bar
 * reaches the end — so the row that holds it is not recomposed for the whole of the movement.
 */
@Composable
internal fun rememberMuted(volume: PlayerVolume): Boolean =
    remember(volume) { derivedStateOf { volume.level.value <= MUTED_AT } }.value

/**
 * What the output button shows. Read from what the app already knows: the cast session, the
 * Spotify Connect device playing, and — on the phone — the route it actually plays on.
 */
@Composable
internal fun rememberOutputGlyph(muted: Boolean): OutputGlyph {
    if (muted) return OutputGlyph(Icons.Rounded.VolumeOff, stringResource(R.string.immersive_player_output_muted))
    // A cast session first: the songs are on it whatever the phone's own route is.
    com.music.spotui.cast.CastPlayback.device.value?.let { cast ->
        return OutputGlyph(Icons.Rounded.Cast, cast.name.ifBlank { stringResource(R.string.immersive_player_output_cast) })
    }
    com.music.spotui.di.SongPlayer.activeDevice.value?.let { device ->
        val speaker = device.type.equals("speaker", ignoreCase = true) ||
            device.type.equals("castaudio", ignoreCase = true) ||
            device.type.equals("castvideo", ignoreCase = true)
        return OutputGlyph(
            if (speaker) Icons.Rounded.Speaker else Icons.Rounded.Devices,
            device.name.ifBlank { stringResource(R.string.immersive_player_output_connect) },
        )
    }
    return when (rememberAudioRoute().kind) {
        AudioRoute.Kind.BLUETOOTH -> OutputGlyph(
            Icons.Rounded.BluetoothAudio,
            stringResource(R.string.label_bluetooth),
        )
        AudioRoute.Kind.WIRED -> OutputGlyph(Icons.Rounded.Headphones, stringResource(R.string.headphones))
        AudioRoute.Kind.SPEAKER -> OutputGlyph(Icons.Rounded.Cast, stringResource(R.string.immersive_player_devices))
    }
}

/** Whole minutes until [endsAt] (elapsedRealtime), the one under way counted. */
internal fun sleepMinutesLeft(endsAt: Long, now: Long): Int =
    ((endsAt - now).coerceAtLeast(0L) + 59_999L).div(60_000L).toInt()

/** When the sleep timer ends what plays, in words; null while none runs. */
@Composable
internal fun sleepTimeLeft(): String? {
    com.music.spotui.ui.immersive.queue.stopAfterText()?.let { return it }
    val endsAt = SongPlayer.sleepEndsAt.value ?: return null
    if (endsAt < 0L) return stringResource(R.string.player_sleep_ends_with_this)
    val minutes by produceState(sleepMinutesLeft(endsAt, android.os.SystemClock.elapsedRealtime()), endsAt) {
        while (true) {
            value = sleepMinutesLeft(endsAt, android.os.SystemClock.elapsedRealtime())
            delay(1_000L)
        }
    }
    val shown = minutes.coerceAtLeast(1)
    return pluralStringResource(R.plurals.player_sleep_ends_in, shown, shown)
}

/** The quiet line under the player's last row: where the sound goes, and when the sleep timer ends it. */
@Composable
internal fun PlayerStatusLine(modifier: Modifier = Modifier, style: TextStyle = Immersive.Caption) {
    val device = activeDeviceLabel()
    val sleep = sleepTimeLeft()
    // "Don't count this" is said first: it is the one a person forgets they left on.
    val quietPlays = com.music.spotui.ui.immersive.sheets.dontCountUntil()
    val line = if (sleep == null) device else stringResource(R.string.player_status_pair, sleep, device)
    val tint = LocalPlayerTint.current
    val quiet = LocalPlayerQuiet.current
    Text(
        text = if (quietPlays == null) line else stringResource(R.string.player_status_pair, quietPlays, line),
        style = style,
        color = ColorProducer { tint.value.copy(alpha = quiet) },
        textAlign = TextAlign.Center,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}
