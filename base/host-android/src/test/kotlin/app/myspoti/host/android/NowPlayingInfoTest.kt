package app.myspoti.host.android

import android.support.v4.media.session.PlaybackStateCompat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NowPlayingInfoTest {
    private fun info(id: String = "spotify:track:x", playing: Boolean = false, buffering: Boolean = false) =
        NowPlayingInfo(id, "t", "a", "al", null, 200_000L, 0L, playing, buffering)

    @Test fun playingOrLoadingMakesSound() {
        assertTrue(info(playing = true).makesSound)
        assertTrue(info(buffering = true).makesSound)
    }

    /** An ad break is shown paused, but the service keeps the foreground and the locks through it. */
    @Test fun adBreakMakesSoundThoughShownPaused() {
        assertTrue(info(id = NowPlayingInfo.AD_ID).makesSound)
    }

    @Test fun pausedSongMakesNoSound() {
        assertFalse(info().makesSound)
    }

    @Test fun wifiProtectionOnlyWhileThePhoneMayBeStreaming() {
        val streaming = info(playing = true)
        assertTrue(streaming.wantsWifiProtection(remote = false))
        assertTrue(info(buffering = true).wantsWifiProtection(remote = false))
        assertTrue(info(id = NowPlayingInfo.AD_ID).wantsWifiProtection(remote = false))
        assertFalse(streaming.copy(playing = false).wantsWifiProtection(remote = false))
        assertFalse(streaming.copy(mayUseNetwork = false).wantsWifiProtection(remote = false))
        assertFalse(streaming.wantsWifiProtection(remote = true))
    }

    @Test fun aStationOffersNoSeekAndNoSkips() {
        val seekOrSkip = PlaybackStateCompat.ACTION_SEEK_TO or PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
            PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or PlaybackStateCompat.ACTION_SET_SHUFFLE_MODE
        assertEquals(0L, LIVE_ACTIONS and seekOrSkip)
        assertFalse(info(playing = true).sameAs(info(playing = true).copy(live = true)))
    }

    @Test fun sourceChangeReachesServiceEvenWhenSessionMetadataIsIdentical() {
        val streaming = info(playing = true)
        assertFalse(streaming.sameAs(streaming.copy(mayUseNetwork = false)))
    }
}
