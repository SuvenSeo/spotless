/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 * Adapted from BitChord (https://github.com/kushagrasinghx/BitChord), GPL-3.0-or-later.
 */
package com.music.spotui.ui.immersive.lyrics

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.music.spotui.di.SongPlayer
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

private const val PAUSED_POLL_MS = 120L

internal class LyricsPlayhead(startMs: Long) {
    val clock = mutableLongStateOf(startMs)

    // The audio reader must never query ExoPlayer from its recording thread. Publish the
    // main-thread media timestamp alongside the stage clock without a background snapshot read.
    @Volatile var sampledMs = startMs
        private set

    fun sample(position: Long) {
        sampledMs = position.coerceAtLeast(0L)
        clock.longValue = sampledMs
    }
}

internal val currentLyricsPosition: () -> Long = { SongPlayer.getLyricsPosition() }

/**
 * Follow the actual playback time. Local playback already reports the media clock, and
 * Spotify's reader already extrapolates from a timestamp. Smoothing either a second time
 * lagged behind a valid forward correction and could continue through a short stall. The
 * decorative scroll is animated separately; the words and sought positions must not be.
 *
 * The source is scoped to this composition (not shared between lyrics panels): while mixing,
 * outgoing lyrics can follow the outgoing deck without changing another panel's playhead.
 * Keep reading while paused, less often, so a paused seek still updates the words.
 */
@Composable
internal fun rememberLyricsPlayhead(
    trackKey: Any,
    playing: Boolean,
    readPosition: () -> Long = currentLyricsPosition,
    enabled: Boolean = true,
    nextSampleMs: ((Long) -> Long)? = null,
): LyricsPlayhead {
    val head = remember(trackKey, readPosition, enabled) {
        LyricsPlayhead(if (enabled) readPosition().coerceAtLeast(0L) else 0L)
    }
    val clock = head.clock
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(clock, playing, lifecycle, readPosition, enabled, nextSampleMs) {
        if (!enabled) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            head.sample(readPosition())
            while (isActive) {
                if (playing) {
                    // Never interpolate the media position. Wait between discrete line cues,
                    // leaving one frame of headroom. Word sweeps and singing get every frame.
                    val waitMs = nextSampleMs?.invoke(head.sampledMs) ?: 0L
                    if (waitMs > 16L) delay(waitMs - 16L)
                    withFrameNanos { head.sample(readPosition()) }
                } else {
                    delay(PAUSED_POLL_MS)
                    head.sample(readPosition())
                }
            }
        }
    }
    return head
}
