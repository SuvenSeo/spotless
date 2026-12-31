package com.music.spotui.queue

import com.music.spotui.data.entity.SongsModel
import com.music.spotui.queue.RelayRules.Step
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RelayRulesTest {
    private fun item(id: String) = SongsModel(id.hashCode(), id, "", "", "", if (id.startsWith("e")) "episode:$id" else "spotify:track:$id")

    @Test fun episodesStandAloneAndSongsGoTogether() {
        val legs = RelayRules.legs(listOf("e1", "s1", "s2", "e2", "e3", "s3").map(::item)).map { leg -> leg.map { it.title } }
        assertEquals(listOf(listOf("e1"), listOf("s1", "s2"), listOf("e2"), listOf("e3"), listOf("s3")), legs)
        assertTrue(RelayRules.legs(emptyList()).isEmpty())
    }

    private fun step(
        inLeg: Boolean = false, landed: Boolean = true, wasLast: Boolean = false, queued: Boolean = false,
        suggested: Boolean = false, byHand: Boolean = false, waitedOut: Boolean = false,
    ) = RelayRules.step(inLeg, landed, wasLast, queued, suggested, byHand, waitedOut)

    @Test fun goesOnWhenTheLegIsOver() {
        assertEquals(Step.PLAYING, step(inLeg = true))
        assertEquals(Step.LEG_OVER, step(wasLast = true))
        assertEquals(Step.LEG_OVER, step(suggested = true))
    }

    @Test fun anotherPickEndsTheMix() {
        assertEquals(Step.LEFT, step(wasLast = true, byHand = true))
        assertEquals(Step.LEFT, step())
    }

    @Test fun waitsForTheLegToStartAndForSongsAddedByHand() {
        assertEquals(Step.WAIT, step(landed = false, byHand = true))
        assertEquals(Step.LEFT, step(landed = false, waitedOut = true))
        assertEquals(Step.WAIT, step(queued = true, wasLast = true))
    }
}
