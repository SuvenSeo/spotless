/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.feedback

import android.app.Application
import android.os.Looper
import com.music.spotui.di.PlaybackDecision
import java.time.Duration
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@LooperMode(LooperMode.Mode.PAUSED)
class TimedPlaybackRecoveryTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val calls = mutableListOf<String>()
    private val pendingChanges = mutableListOf<Boolean>()
    private var ready = true

    private fun choice() = PlaybackDecision.Choice(
        message = "Lossless unavailable", isCurrent = { true },
        retry = { calls.add("retry") }, next = null,
        mayUseSpotify = { true },
        useSpotify = { calls.add("manual") },
        automaticReady = { ready },
        useSpotifyAutomatically = { calls.add("auto") },
        stayPaused = { calls.add("paused") },
        automaticStateChanged = { pendingChanges.add(PlaybackRecovery.automaticPending) },
    )

    private fun elapse(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    @After fun finish() = PlaybackRecovery.clear()

    @Test fun processTimerRunsWithoutAnActivityIncludingThroughAViewRecreation() {
        val choice = choice()
        PlaybackRecovery.show(app, choice)
        assertEquals(10, PlaybackRecovery.countdownSeconds)
        elapse(6_000)
        PlaybackRecovery.clearOrphanNotice(app)
        PlaybackRecovery.show(app, choice)
        assertEquals(4, PlaybackRecovery.countdownSeconds)
        elapse(3_999)
        assertEquals(1, PlaybackRecovery.countdownSeconds)
        assertTrue(calls.isEmpty())
        elapse(1)
        assertEquals(listOf("auto"), calls)
        assertEquals(listOf(true, false), pendingChanges)
        assertNull(PlaybackRecovery.current)
        PlaybackRecovery.perform(choice, PlaybackDecision.Action.SPOTIFY)
        assertEquals(listOf("auto"), calls)
    }

    @Test fun cancellationClearsBothNoticeAndPendingStartBeforePlaybackCanFire() {
        val choice = choice()
        PlaybackRecovery.show(app, choice)
        elapse(9_999)
        PlaybackRecovery.perform(choice, PlaybackDecision.Action.STAY_PAUSED)
        elapse(10_001)
        assertEquals(listOf("paused"), calls)
        assertEquals(listOf(true, false), pendingChanges)
        assertNull(PlaybackRecovery.current)
    }

    @Test fun becameUnavailableShowsAnUntimedChoiceWithoutResumingWhenBackOnline() {
        val choice = choice()
        PlaybackRecovery.show(app, choice)
        elapse(5_500)
        ready = false
        elapse(500)
        assertFalse(PlaybackRecovery.automaticPending)
        assertSame(choice, PlaybackRecovery.current)
        ready = true
        elapse(20_000)
        assertTrue(calls.isEmpty())
        assertEquals(listOf(true, false), pendingChanges)
    }
}
