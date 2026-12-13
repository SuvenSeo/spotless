package com.music.spotui.radio

import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.music.spotui.di.Graph
import com.music.spotui.di.LocalPlayer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RadioPlaybackTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val radio2 = RadioBrowserApi.curatedPopular.first { it.stationUuid == "curated-nl-radio2" }
    private val radio1 = RadioBrowserApi.curatedPopular.first { it.stationUuid == "curated-nl-radio1" }

    @Test fun liveStationPlaysPausesResumesAndSwitches() {
        val context = instrumentation.targetContext
        val launch = requireNotNull(context.packageManager.getLaunchIntentForPackage(context.packageName))
        val activity = instrumentation.startActivitySync(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        try {
            onMain { RadioPlayer.play(radio2) }
            awaitPlayback(radio2)
            onMain {
                LocalPlayer.pause()
                assertFalse(LocalPlayer.playWhenReady())
                assertEquals(radio2.stationUuid, RadioPlayer.current()?.stationUuid)
                LocalPlayer.resume()
            }
            awaitPlayback(radio2)
            onMain {
                assertFalse(RadioPlayer.play(radio1.copy(streamUrl = "http://invalid.example/unsupported")))
                assertEquals(radio2.stationUuid, RadioPlayer.current()?.stationUuid)
                RadioPlayer.play(radio1)
            }
            awaitPlayback(radio1)
            onMain {
                assertEquals(RadioPlayer.songIdFor(radio1), Graph.currentSongState.songId.value)
                RadioPlayer.stop()
                assertNull(RadioPlayer.current())
            }
        } finally {
            onMain { RadioPlayer.stop(); activity.finish() }
        }
    }

    @Test fun favoritesToggleAndRetainTheStation() {
        val test = radio2.copy(stationUuid = "curated-instrumentation-favorite")
        try {
            onMain {
                RadioFavoritesStore.remove(test.stationUuid)
                RadioFavoritesStore.toggle(test)
                assertTrue(RadioFavoritesStore.isFavorite(test.stationUuid))
                assertEquals(test, RadioFavoritesStore.list().first { it.stationUuid == test.stationUuid })
                RadioFavoritesStore.toggle(test)
                assertFalse(RadioFavoritesStore.isFavorite(test.stationUuid))
            }
        } finally {
            onMain { RadioFavoritesStore.remove(test.stationUuid) }
        }
    }

    private fun awaitPlayback(station: RadioStation) {
        repeat(160) {
            var playing = false
            onMain {
                playing = RadioPlayer.current()?.stationUuid == station.stationUuid &&
                    LocalPlayer.isPlaying() && LocalPlayer.position() > 20 &&
                    Graph.currentSongState.songId.value == RadioPlayer.songIdFor(station)
            }
            if (playing) return
            Thread.sleep(250)
        }
        var state = ""
        onMain { state = LocalPlayer.playbackState() }
        error("Timed out waiting for ${station.name}, state: $state")
    }

    private fun onMain(action: () -> Unit) = instrumentation.runOnMainSync { action() }
}
