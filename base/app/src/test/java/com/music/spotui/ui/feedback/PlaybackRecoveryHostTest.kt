/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.feedback

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import app.myspoti.engine.R
import com.music.spotui.di.PlaybackDecision
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

/** Native Compose control and Android lifecycle, with no network or player attached. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xhdpi", application = Application::class)
class PlaybackRecoveryHostTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val confirmed = mutableListOf<String>()
    private val allowed = mutableStateOf(true)

    @After fun clear() = rule.runOnUiThread { PlaybackRecovery.clear() }

    private fun mount() {
        rule.setContent { MaterialTheme { Box(Modifier.fillMaxSize()) { PlaybackRecoveryHost() } } }
    }

    private fun choice(title: String) = PlaybackDecision.Choice(title, { true },
        retry = { confirmed += "retry" }, next = { confirmed += "next" },
        mayUseSpotify = { allowed.value }, useSpotify = { confirmed += title })

    @Test fun stoppedHostAndNoticeTimeoutDoNotConsumeTheChoice() {
        mount()
        val pending = choice("Playback can continue once you choose.")
        rule.runOnUiThread { PlaybackRecovery.show(rule.activity, pending) }
        val button = rule.activity.getString(R.string.playback_recovery_spotify)
        rule.onNodeWithText(button).assertIsDisplayed()
        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        ShadowLooper.idleMainLooper(20, TimeUnit.SECONDS)
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        rule.onNodeWithText(pending.message).assertIsDisplayed()
        assertEquals(emptyList<String>(), confirmed)
        rule.onNodeWithText(button).performClick()
        assertEquals(listOf(pending.message), confirmed)
        rule.onNodeWithText(button).assertDoesNotExist()
    }

    @Test fun flacOnlyNeverShowsSpotifyAndOldChoiceCannotGrantIt() {
        mount()
        val old = choice("Previous row")
        val current = choice("Current row")
        rule.runOnUiThread {
            PlaybackRecovery.show(rule.activity, old)
            allowed.value = false
            PlaybackRecovery.show(rule.activity, current)
            PlaybackRecovery.perform(old, PlaybackDecision.Action.SPOTIFY)
        }
        rule.onNodeWithText(current.message).assertIsDisplayed()
        rule.onNodeWithText(rule.activity.getString(R.string.playback_recovery_spotify)).assertDoesNotExist()
        rule.onNodeWithText(rule.activity.getString(R.string.retry_button)).performClick()
        assertEquals(listOf("retry"), confirmed)
    }
}
