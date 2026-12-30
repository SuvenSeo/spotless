/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioMixerAttributes
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.RequiresApi
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Bit-perfect USB (Settings > Playback, Android 14 and later): the local player's songs reach a
 * USB DAC exactly as the file holds them, past Android's mixer, its resampling and its volume.
 *
 * Android does this only when the app asks for one of the formats the DAC itself lists as
 * bit-perfect, and only for audio that nothing has changed. So it is armed ([armed]) only while
 * the switch is on, a USB DAC is plugged in and every effect is off: the equalizer (or a flat
 * curve), loudness, crossfeed, spatial, the vocal fader, a speed other than 1x, silence skipping,
 * the crossfade and AutoMix. Armed, the player tries each song as 16-bit (see [HiResSink]); just
 * before the song's audio starts, [prepare] picks the DAC's bit-perfect format for exactly that
 * encoding, rate and channel count. A song the DAC can't take as it is (a Hi-Res one, on most DACs,
 * which list 24-bit only as whole numbers) plays through the mixer as before, every bit still kept,
 * and [state] says so. Nothing ever goes silent for want of a match.
 *
 * In bit-perfect playback Android leaves the volume to the DAC: its own control, or full volume
 * when it has none. The settings row says so before it is turned on.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
object BitPerfect : HiResSink.OutputPolicy {
    /** What the settings row shows. */
    sealed interface State {
        /** The switch is off. */
        data object Off : State
        /** On, but no USB DAC is plugged in. */
        data object NoDac : State
        /** On, but an effect would change the sound. */
        data object EffectsOn : State
        /** Armed: the next song starts bit-perfect when the DAC takes its format. */
        data object Ready : State
        /** Android accepted the mixer request; the hardware output is not verified. */
        data class Playing(val sampleRate: Int, val bits: Int) : State
        /** Armed, but the DAC lists no bit-perfect format for this song: it plays through the mixer. */
        data class NotThisSong(val sampleRate: Int, val bits: Int) : State
    }

    private const val PREFS = "myspoti_prefs"
    private const val KEY = "bit_perfect"

    /** Android 14 is the first with bit-perfect mixer attributes. */
    @androidx.annotation.ChecksSdkIntAtLeast(api = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    fun supported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE

    /** The switch (Compose state). */
    var on by mutableStateOf(false)
        private set

    var state by mutableStateOf<State>(State.Off)
        private set

    @Volatile private var armedNow = false
    override val armed: Boolean get() = armedNow

    private val lock = Any()
    @Volatile private var dac: AudioDeviceInfo? = null
    @Volatile private var preferred: Any? = null
    private val statusGeneration = java.util.concurrent.atomic.AtomicLong()
    private var app: Context? = null
    private val main by lazy { Handler(Looper.getMainLooper()) }

    private val media: AudioAttributes by lazy {
        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
    }

    /** Reads the switch and starts following the USB DAC and the effects. Once, at launch. */
    fun install(context: Context) {
        if (app != null || !supported()) return
        val c = context.applicationContext
        app = c
        on = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, false)
        val am = c.getSystemService(AudioManager::class.java) ?: return
        am.registerAudioDeviceCallback(object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) = refresh()
            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) = refresh()
        }, main)
        // Any effect turned on or off re-arms it (or not) for the next song.
        CoroutineScope(SupervisorJob() + Dispatchers.Main).launch {
            snapshotFlow { on to effectsOff() }.collect { refresh() }
        }
    }

    fun set(context: Context, value: Boolean) {
        on = value
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY, value).apply()
        refresh()
    }

    /** Nothing in the app would change the sound of a local song. */
    fun effectsOff(): Boolean {
        val eq = com.music.spotui.data.preferences.EqualizerPref
        val curveHeard = eq.enabled && !com.music.spotui.di.EqTuning(eq.gains, eq.preamp).flat
        return !curveHeard && !eq.loudness && !eq.crossfeed && !eq.spatial && eq.speed == 1f && !eq.skipSilence &&
            !com.music.spotui.data.preferences.VocalFaderPref.enabled &&
            com.music.spotui.data.preferences.CrossfadePref.seconds == 0 &&
            !com.music.spotui.automix.AutoMix.on
    }

    /** Works out [armed] and [state] again (main thread), letting go of the DAC when no longer armed. */
    private fun refresh() {
        val c = app ?: return
        if (!supported()) return
        val am = c.getSystemService(AudioManager::class.java) ?: return
        val nextState: State
        synchronized(lock) {
            val usb = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                .firstOrNull { it.type == AudioDeviceInfo.TYPE_USB_DEVICE || it.type == AudioDeviceInfo.TYPE_USB_HEADSET }
            val now = on && usb != null && effectsOff()
            // A stale callback must not mark a newly connected device or newly armed route as playing.
            val sameDac = usb?.id == dac?.id
            if (!now || !sameDac) {
                statusGeneration.incrementAndGet()
                releaseLocked(am)
            }
            dac = usb
            val wasArmed = armedNow
            armedNow = now
            nextState = when {
                !on -> State.Off
                usb == null -> State.NoDac
                !now -> State.EffectsOn
                wasArmed && sameDac && (state is State.Playing || state is State.NotThisSong) -> state
                else -> State.Ready
            }
        }
        state = nextState
    }

    /** Called on the playback thread just before a song's audio starts (see [HiResSink.configure]). */
    override fun prepare(encoding: Int, sampleRate: Int, channels: Int): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return false
        val c = app ?: return false
        val am = c.getSystemService(AudioManager::class.java) ?: return false
        val bits = when (encoding) {
            androidx.media3.common.C.ENCODING_PCM_32BIT -> 32
            androidx.media3.common.C.ENCODING_PCM_24BIT,
            androidx.media3.common.C.ENCODING_PCM_FLOAT -> 24
            else -> 16
        }
        val request: Long
        val device: AudioDeviceInfo
        val ok: Boolean
        synchronized(lock) {
            if (!armedNow) return false
            device = dac ?: return false
            request = statusGeneration.incrementAndGet()
            ok = runCatching { pickLocked(am, device, encoding, sampleRate, channels) }.getOrDefault(false)
            if (!ok) releaseLocked(am)
        }
        val next = if (ok) State.Playing(sampleRate, bits) else State.NotThisSong(sampleRate, bits)
        main.post {
            synchronized(lock) {
                if (armedNow && dac?.id == device.id && statusGeneration.get() == request) state = next
            }
        }
        return ok
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun pickLocked(am: AudioManager, device: AudioDeviceInfo, encoding: Int, sampleRate: Int, channels: Int): Boolean {
        val match = am.getSupportedMixerAttributes(device).firstOrNull {
            it.mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT &&
                it.format.encoding == encoding && it.format.sampleRate == sampleRate && it.format.channelCount == channels
        } ?: return false
        if (preferred == match) return true
        val set = am.setPreferredMixerAttributes(media, device, match)
        preferred = if (set) match else null
        return set
    }

    /** A rate as the settings row shows it: 44100 as 44.1, 96000 as 96. */
    fun khz(sampleRate: Int): String =
        if (sampleRate % 1000 == 0) "${sampleRate / 1000}" else "${sampleRate / 1000}.${sampleRate % 1000 / 100}"

    private fun releaseLocked(am: AudioManager) {
        if (preferred == null) return
        val device = dac
        preferred = null
        if (device != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
            runCatching { am.clearPreferredMixerAttributes(media, device) }
    }
}
