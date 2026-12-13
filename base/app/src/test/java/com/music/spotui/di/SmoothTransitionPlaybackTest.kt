/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.di

import android.net.Uri
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.ExoPlayer
import app.myspoti.automix.MixPlan
import com.music.spotui.automix.AutoMix
import com.music.spotui.automix.SmoothTransitions
import com.music.spotui.data.local.LocalTrack
import com.music.spotui.data.preferences.CrossfadePref
import com.music.spotui.data.preferences.EqualizerPref
import com.music.spotui.data.preferences.Look
import com.music.spotui.data.preferences.LookPref
import com.music.spotui.data.preferences.StrictLosslessPref
import com.music.spotui.data.preferences.TransitionPref
import com.music.spotui.data.settings.SettingsBackup
import java.lang.reflect.Proxy
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Real LocalPlayer control flow with deterministic timelines. No renderer, network or device audio. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = app.myspoti.MyspotiApplication::class)
class SmoothTransitionPlaybackTest {
    private class Deck(rows: List<LocalTrack>, var pos: Long, var playing: Boolean) {
        val items = rows.map { MediaItem.Builder().setUri(it.uri).setMediaId(it.id.toString()).build() }.toMutableList()
        var index = 0
        var gain = if (playing) 1f else 0f
        var params = PlaybackParameters.DEFAULT
        var mime = "audio/flac"
        var buffered = 8_000L
        var live = false
        var session = 42
        var released = false
        var seeks = 0
        var startAllowed = true
        var stalled = false
        var threwOnStart = false
        var skipSilence = false
        val starts = mutableListOf<Triple<Long, Float, PlaybackParameters>>()
        @Suppress("UNCHECKED_CAST")
        val player = Proxy.newProxyInstance(ExoPlayer::class.java.classLoader, arrayOf(ExoPlayer::class.java)) { obj, m, args ->
            when (m.name) {
                "equals" -> obj === args[0]
                "hashCode" -> System.identityHashCode(obj)
                "getPlaybackParameters" -> params
                "setPlaybackParameters" -> { params = args[0] as PlaybackParameters; null }
                "getVolume" -> gain
                "setVolume" -> { gain = args[0] as Float; null }
                "getCurrentMediaItemIndex" -> index
                "getCurrentMediaItem" -> items[index]
                "getMediaItemCount" -> items.size
                "getMediaItemAt" -> items[args[0] as Int]
                "getPreviousMediaItemIndex" -> index - 1
                "getNextMediaItemIndex" -> if (index + 1 < items.size) index + 1 else -1
                "getPlaybackState" -> if (stalled) Player.STATE_BUFFERING else Player.STATE_READY
                "isPlaying" -> playing && !stalled
                "getPlayWhenReady" -> playing
                "isCurrentMediaItemLive" -> live
                "getSkipSilenceEnabled" -> skipSilence
                "getCurrentPosition" -> pos
                "getDuration" -> 120_000L
                "getTotalBufferedDuration" -> buffered
                "getCurrentTracks" -> Tracks.EMPTY
                "getAudioSessionId" -> session
                "getAudioFormat" -> Format.Builder().setSampleRate(48_000).setChannelCount(2).setSampleMimeType(mime).build()
                "addMediaItems" -> {
                    val added = args.last() as List<MediaItem>
                    if (args.size == 1) items.addAll(added) else {
                        val at = args[0] as Int
                        items.addAll(at, added)
                        if (at <= index) index += added.size
                    }
                    null
                }
                "removeMediaItems" -> { items.subList(args[0] as Int, args[1] as Int).clear(); null }
                "play" -> {
                    check(!threwOnStart) { "deck already stopped" }
                    starts += Triple(pos, gain, params)
                    playing = startAllowed
                    null
                }
                "stop", "pause" -> { playing = false; null }
                "seekTo", "seekToDefaultPosition" -> { seeks++; null }
                "seekToNextMediaItem" -> { index++; pos = 0; null }
                "hasNextMediaItem" -> index + 1 < items.size
                "release" -> { released = true; null }
                else -> when (m.returnType) {
                    Boolean::class.javaPrimitiveType -> false
                    Int::class.javaPrimitiveType -> 0
                    Long::class.javaPrimitiveType -> 0L
                    Float::class.javaPrimitiveType -> 0f
                    else -> null
                }
            }
        } as ExoPlayer
    }

    private val local = LocalPlayer::class.java
    private fun field(name: String) = local.getDeclaredField(name).apply { isAccessible = true }
    private fun get(name: String) = field(name).get(LocalPlayer)
    private fun set(name: String, v: Any?) = field(name).set(LocalPlayer, v)
    private fun step() {
        local.getDeclaredMethod("mixTick", ExoPlayer::class.java).apply { isAccessible = true }
            .invoke(LocalPlayer, get("exo"))
    }

    private fun fixture(
        edit: (List<LocalTrack>) -> List<LocalTrack> = { it },
        runTest: (Deck, Deck, MutableList<LocalTrack>) -> Unit,
    ) {
        val ctx = RuntimeEnvironment.getApplication()
        LookPref.set(ctx, Look.IMMERSIVE)
        TransitionPref.setSmooth(ctx, true)
        EqualizerPref.setSpeed(ctx, 1f)
        EqualizerPref.setSkipSilence(ctx, false)
        StrictLosslessPref.setOnly(ctx, true)
        val rows = edit((1L..3L).map { LocalTrack(it, Uri.parse("file:///$it.flac"), "Track $it",
            "Artist", "Album $it", 120_000L, Uri.EMPTY) })
        val a = Deck(rows, 118_800L, true)
        val b = Deck(listOf(rows[1]), 0L, false)
        val pairType = local.declaredClasses.single { it.simpleName == "SmoothPair" }
        val pair = pairType.declaredConstructors.single().apply { isAccessible = true }.newInstance(get("queueOwner"), rows[0], rows[1])
        val runType = local.declaredClasses.single { it.simpleName == "MixRun" }
        val plan = MixPlan(MixPlan.Style.FADE, 118.8, 0.0, 1.2, 1.0, 0, 0.5, 0.1, 1.0, 0.0, "fixture")
        val run = runType.declaredConstructors.single { it.parameterCount == 7 }.apply { isAccessible = true }
            .newInstance(plan, 1, "2", b.player, null, 0L, false)
        fun setup(name: String, value: Any) = runType.getDeclaredField(name).apply { isAccessible = true }.set(run, value)
        setup("a", a.player)
        setup("state", LocalPlayer.MixState.READY)
        setup("smoothPair", pair)
        val session = runType.getDeclaredField("warmupSession").apply { isAccessible = true }
            .get(run) as SmoothTransitions.WarmupSession
        session.observe(b.session)
        @Suppress("UNCHECKED_CAST") val queue = get("tracks") as MutableList<LocalTrack>
        assertTrue(queue.isEmpty())
        queue.addAll(rows)
        set("noFadeFor", -1)
        set("repeat", LocalRepeat.OFF)
        set("exo", a.player)
        set("mix", run)
        LocalPlayer.active.value = true
        try {
            runTest(a, b, queue)
        } finally {
            TransitionPref.setSmooth(ctx, false)
            LocalPlayer.active.value = false
            set("mix", null)
            set("outgoing", null)
            set("exo", null)
            set("mainListener", null)
            queue.clear()
            StrictLosslessPref.setOnly(ctx, false)
        }
    }

    @Test fun queueTapWinsWhileDownloadsAreStillPreparing() = fixture { a, _, rows ->
        // Leave the downloads preparation unfinished, select a real local occurrence, then
        // resume at the same gate the IO result must pass before replacing the current queue.
        val next = rows[1]
        @Suppress("UNCHECKED_CAST")
        val ids = SongPlayer::class.java.getDeclaredField("queueIds").apply { isAccessible = true }
            .get(SongPlayer) as MutableMap<LocalTrack, String>
        ids[next] = "test-next"
        val song = com.music.spotui.data.entity.SongsModel(
            next.id.toInt(), next.title, next.album, next.artist, "", "local:${next.id}",
        )
        val token = SongPlayer.beginDownloadStart()
        try {
            assertTrue(SongPlayer.downloadStartCurrent(token))
            val before = a.seeks
            SongPlayer.skipTo(SongPlayer.QueueItem(song, song.url, "test-next", SongPlayer.LOCAL))
            assertTrue("The selected occurrence must actually seek", a.seeks > before)
            assertFalse("An older download must not take over", SongPlayer.downloadStartCurrent(token))
        } finally {
            SongPlayer.finishDownloadStart(token)
            ids.remove(next)
        }
    }

    @Test fun noPrerollOrTempoChangeAndOnlyOneQueueOwnerAfterHandoff() = fixture { a, b, rows ->
        for (lead in listOf(490L, 190L, 1L)) {
            a.pos = 118_800L - lead
            step()
            assertTrue(b.starts.isEmpty())
            assertEquals(0, b.seeks)
            assertEquals(1f, a.gain, 0f)
        }
        a.pos = 118_820L // a late timer tick must NOT seek B to catch up
        step()
        val (pos, gain, params) = b.starts.single()
        assertEquals(0L, pos)
        assertTrue(gain > 0f)
        assertEquals(PlaybackParameters.DEFAULT, params)
        assertSame(b.player, get("exo"))
        assertSame(rows[1], LocalPlayer.current())
        assertEquals(listOf("1", "2", "3"), b.items.map { it.mediaId })
        assertEquals(listOf("1"), a.items.map { it.mediaId })
        a.pos += 590L
        b.pos += 590L
        step()
        assertEquals(1f, a.gain + b.gain, 0.0001f)
        assertTrue(b.gain in 0.55f..0.60f)
        assertEquals(PlaybackParameters.DEFAULT, b.params)
        TransitionPref.setSmooth(RuntimeEnvironment.getApplication(), false)
        assertTrue(a.released)
        assertFalse(b.released)
        assertTrue(b.playing)
        assertEquals(1f, b.gain, 0f)
        assertEquals(0, b.seeks)
        assertNull(get("mix"))
    }

    @Test fun naturalEndRestoresTheNewDeckEvenAfterBuffering() = fixture { a, b, _ ->
        step()
        b.stalled = true
        step()
        assertEquals(1f, a.gain, 0f)
        b.stalled = false
        a.pos = 120_000L
        step()
        assertTrue(a.released)
        assertTrue(b.playing)
        assertEquals(1f, b.gain, 0f)
        assertEquals(1, b.starts.size)
        assertNull(get("mix"))
        assertEquals("smooth: complete", AutoMix.journalLines().last())
    }

    @Test fun unreadyWrongCodecNonzeroIntroOrReplacedOccurrenceNeverConsumesQueue() {
        val cases = listOf<(Deck, Deck, MutableList<LocalTrack>) -> Unit>(
            { _, b, _ -> b.buffered = 60L },
            { _, b, _ -> b.stalled = true },
            { _, b, _ -> b.mime = "audio/mp4a-latm" },
            { _, b, _ -> b.pos = 190L },
            { _, b, _ -> b.live = true },
            { _, b, _ -> b.session++ },
            { _, _, _ -> set("repeat", LocalRepeat.ONCE) },
            { _, _, _ -> set("repeat", LocalRepeat.ONE) },
            { _, _, _ -> set("queueOwner", Any()) },
            { _, b, _ -> b.items[0] = MediaItem.fromUri("file:///other.flac") },
            { _, b, _ -> b.params = PlaybackParameters(1f, 1.04f) },
            { a, _, _ -> a.skipSilence = true },
            { a, _, _ -> a.playing = false },
            { _, _, rows -> rows[1] = rows[1].copy() },
        )
        for (change in cases) fixture { a, b, rows ->
            change(a, b, rows)
            step()
            assertTrue(b.starts.isEmpty())
            assertTrue(b.released)
            assertNull(get("mix"))
            assertSame(a.player, get("exo"))
            assertEquals(listOf("1", "2", "3"), a.items.map { it.mediaId })
            assertEquals(1f, a.gain, 0f)
        }
    }

    @Test fun consecutiveAlbumSongsAndSpeechKeepTheOriginalQueue() {
        fixture(edit = { rows -> rows.mapIndexed { i, row -> row.copy(album = "One", trackNo = i + 1) } }) { _, b, _ ->
            step()
            assertTrue(b.released)
            assertTrue(b.starts.isEmpty())
        }
        fixture(edit = { rows -> rows.map { it.copy(speech = true) } }) { _, b, _ ->
            step()
            assertTrue(b.released)
            assertTrue(b.starts.isEmpty())
        }
    }

    @Test fun startRefusalOrDuckNeverLeavesTheMainSongQuiet() {
        fixture { a, b, _ ->
            b.startAllowed = false
            step()
            assertTrue(b.released)
            assertEquals(1f, a.gain, 0f)
            assertSame(a.player, get("exo"))
        }
        fixture { a, b, _ ->
            b.threwOnStart = true
            step()
            assertTrue(b.released)
            assertEquals(1f, a.gain, 0f)
            assertSame(a.player, get("exo"))
        }
        fixture { a, b, _ ->
            LocalPlayer.setDjDuck(0.3f)
            assertTrue(b.released)
            assertEquals(0.3f, a.gain, 0f)
            assertSame(a.player, get("exo"))
        }
        fixture { a, b, _ ->
            step()
            LocalPlayer.setGain(0.2f)
            assertTrue(a.released)
            assertEquals(0.2f, b.gain, 0f)
            assertSame(b.player, get("exo"))
        }
    }

    @Test fun manualNextAndSeekDoNotWaitForTheDeckOrSkipTwoSongs() {
        fixture { a, b, rows ->
            LocalPlayer.next()
            assertTrue(b.released)
            assertTrue(b.starts.isEmpty())
            assertSame(a.player, get("exo"))
            assertSame(rows[1], LocalPlayer.current())
            assertEquals(0L, a.pos)
            assertTrue(a.playing)
        }
        fixture { a, b, rows ->
            step()
            LocalPlayer.next() // first half of overlap: finish the join, not a second skip
            assertTrue(a.released)
            assertTrue(b.playing)
            assertEquals(1f, b.gain, 0f)
            assertSame(rows[1], LocalPlayer.current())
            LocalPlayer.next()
            assertSame(rows[2], LocalPlayer.current())
        }
        fixture { a, b, rows ->
            LocalPlayer.seekTo(119_000L)
            assertSame(rows[0], LocalPlayer.current())
            assertTrue(b.released)
            assertTrue(b.starts.isEmpty())
            assertEquals(1, a.seeks)
            assertEquals(0, get("noFadeFor"))
        }
    }

    @Test fun sourceChangeAndDisablingCancelThePreparedTrackWithoutChangingTheQueue() {
        for (action in listOf<() -> Unit>(
            { LocalPlayer.sourcesChanged() },
            { LocalPlayer.enforceFlacOnly() },
            { TransitionPref.setSmooth(RuntimeEnvironment.getApplication(), false) },
            { EqualizerPref.setSpeed(RuntimeEnvironment.getApplication(), 1.25f) },
        )) fixture { a, b, rows ->
            action()
            assertTrue(b.released)
            assertTrue(b.starts.isEmpty())
            assertTrue(a.playing)
            assertSame(rows[0], LocalPlayer.current())
            assertNull(get("mix"))
            assertNull(LocalPlayer.mixCue.value)
        }
    }

    @Test fun restoringEitherLegacyKeyNeverLeavesTheOtherEnabledBehindTheSwitch() {
        val ctx = RuntimeEnvironment.getApplication()
        LookPref.set(ctx, Look.IMMERSIVE)
        fun restore(json: String) = SettingsBackup.apply(ctx, """{"app":"sonnet","version":1,"prefs":{$json}}""")
        TransitionPref.setSmooth(ctx, false)
        restore(""""settings_prefs":{"crossfade_seconds":6}""")
        assertTrue(TransitionPref.smooth)
        assertEquals(6, CrossfadePref.seconds)
        restore(""""myspoti_prefs":{"automix_on":false}""")
        assertFalse(TransitionPref.smooth)
        assertEquals(0, CrossfadePref.seconds)
        restore(""""myspoti_prefs":{"automix_on":true}""")
        assertTrue(TransitionPref.smooth)
        restore(""""settings_prefs":{"crossfade_seconds":0}""")
        assertFalse(TransitionPref.smooth)
        assertFalse(AutoMix.on)
        TransitionPref.setSmooth(ctx, true)
        assertTrue(TransitionPref.smooth)
        restore(""""settings_prefs":{"unrelated":true}""")
        assertTrue(TransitionPref.smooth)
        TransitionPref.setSmooth(ctx, false)
        assertFalse(ctx.getSharedPreferences("myspoti_prefs", 0).getBoolean("automix_on", true))
        assertEquals(0, ctx.getSharedPreferences("settings_prefs", 0).getInt("crossfade_seconds", -1))
    }
}
