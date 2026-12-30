/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.di

import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.music.spotui.data.local.LocalTrack
import com.music.spotui.data.preferences.StrictLosslessPref
import com.music.spotui.extensions.NoAudioException
import com.music.spotui.extensions.SourceFailure
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The real LocalPlayer listener with a deterministic timeline, not a remote account or decoder. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = app.myspoti.MyspotiApplication::class)
class FlacQueueListenerTest {
    @Test fun aMissingStreamAdvancesOnlyInTheQueueAndAUserPauseAlwaysWins() {
        val ctx = RuntimeEnvironment.getApplication()
        StrictLosslessPref.setOnly(ctx, true)
        val type = LocalPlayer::class.java
        fun field(name: String) = type.getDeclaredField(name).apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val tracks = field("tracks").get(LocalPlayer) as MutableList<LocalTrack>
        assertTrue(tracks.isEmpty())
        val rows = (0L..7L).map { i ->
            LocalTrack(i, Uri.parse("myspoti-ext://song/" + i), "Song " + i, "Artist", "Album", 120_000L, Uri.EMPTY)
        }
        val items = rows.map { MediaItem.fromUri(it.uri) }
        var index = 0
        var playing = true
        var prepares = 0
        lateinit var listener: Player.Listener
        val player = Proxy.newProxyInstance(ExoPlayer::class.java.classLoader, arrayOf(ExoPlayer::class.java)) { _, method, _ ->
            when (method.name) {
                "getCurrentMediaItemIndex" -> index
                "getCurrentMediaItem" -> items[index]
                "getMediaItemCount" -> items.size
                "getMediaItemAt" -> MediaItem.EMPTY // No network prefetch in this test.
                "getNextMediaItemIndex" -> (index + 1) % items.size // Even a wrapping timeline must stop.
                "getPreviousMediaItemIndex" -> index - 1
                "getPlaybackState" -> Player.STATE_IDLE
                "getPlayWhenReady" -> playing
                "seekToNextMediaItem" -> {
                    index++
                    listener.onMediaItemTransition(items[index], Player.MEDIA_ITEM_TRANSITION_REASON_SEEK)
                }
                "prepare" -> { prepares++; null }
                "pause", "play" -> {
                    playing = method.name == "play"
                    listener.onPlayWhenReadyChanged(playing, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
                }
                else -> when (method.returnType) {
                    Boolean::class.javaPrimitiveType -> false
                    Int::class.javaPrimitiveType -> 0
                    Long::class.javaPrimitiveType -> 0L
                    Float::class.javaPrimitiveType -> 1f
                    else -> null
                }
            }
        } as ExoPlayer
        listener = type.getDeclaredMethod("listenerFor", ExoPlayer::class.java).apply {
            isAccessible = true
        }.invoke(LocalPlayer, player) as Player.Listener
        fun miss(reason: SourceFailure = SourceFailure.NO_MATCH) = listener.onPlayerError(
            PlaybackException("fixture", NoAudioException(reason.label, reason = reason), PlaybackException.ERROR_CODE_IO_UNSPECIFIED),
        )
        fun auto(at: Int) {
            index = at
            playing = true
            listener.onMediaItemTransition(items[index], Player.MEDIA_ITEM_TRANSITION_REASON_AUTO)
        }
        tracks.addAll(rows)
        field("exo").set(LocalPlayer, player)
        LocalPlayer.active.value = true
        try {
            auto(1)
            miss()
            assertEquals(1, index)
            assertFalse(playing) // Existing behavior, off by default.
            StrictLosslessPref.setSkipUnavailable(ctx, true)
            auto(2)
            miss()
            assertEquals(3, index)
            assertEquals(1, prepares)
            assertTrue(playing)
            miss()
            assertEquals(4, index)
            miss()
            assertEquals(4, index)
            assertFalse(playing) // Two skips, then pause.
            LocalPlayer.next()
            assertEquals(5, index)
            assertTrue(playing) // Explicit Next after a FLAC error pause.
            miss()
            assertEquals(6, index)
            LocalPlayer.pause()
            LocalPlayer.resume()
            miss()
            assertEquals(6, index)
            assertFalse(playing) // Manual resume is not a queue advance.
            auto(7)
            miss()
            assertEquals(7, index)
            assertFalse(playing)
            // A terminal read error after audio started is not an unavailable song.
            // Even an enabled skip switch must stay on this exact occurrence.
            auto(3)
            val errors = field("errors").get(LocalPlayer) as StreamErrors
            errors.markStarted()
            miss()
            assertEquals(3, index)
            assertFalse(playing)
            auto(4)
            assertFalse(errors.started)
            miss()
            assertEquals(5, index)
            assertTrue(playing)
            assertEquals(rows, tracks)
            // When the resolver reported a transient or unverified outcome, stop on this
            // occurrence even with optional skipping on. Next remains an explicit way out.
            for (reason in listOf(SourceFailure.BUSY, SourceFailure.COOLDOWN, SourceFailure.TIMEOUT,
                SourceFailure.TEMPORARY, SourceFailure.UNVERIFIED, SourceFailure.STREAM_FAILED)) {
                auto(2)
                val before = prepares
                miss(reason)
                assertEquals(reason.name, 2, index)
                assertEquals(reason.name, before, prepares)
                assertFalse(reason.name, playing)
                LocalPlayer.next()
                assertEquals(reason.name, 3, index)
                assertTrue(reason.name, playing)
            }
            StrictLosslessPref.setSkipUnavailable(ctx, false)
            auto(2)
            miss(SourceFailure.TEMPORARY)
            assertEquals(2, index)
            assertFalse(playing)
            LocalPlayer.next()
            assertEquals(3, index)
            assertTrue(playing)
            auto(2)
            miss(SourceFailure.TEMPORARY)
            LocalPlayer.pause()
            LocalPlayer.next()
            assertFalse(playing) // A deliberate Pause supersedes error recovery.
        } finally {
            LocalPlayer.active.value = false
            field("exo").set(LocalPlayer, null)
            tracks.clear()
            StrictLosslessPref.setSkipUnavailable(ctx, false)
            StrictLosslessPref.setOnly(ctx, false)
        }
    }
}
