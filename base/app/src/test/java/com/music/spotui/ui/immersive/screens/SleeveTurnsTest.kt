package com.music.spotui.ui.immersive.screens

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class SleeveTurnsTest {
    @Test fun inputDuringIntroRunsAfterOpenAndOnlyTheLatestTurnIsKept() = runBlocking {
        val turns = SleeveTurns()
        val open = CompletableDeferred<Unit>()
        turns.offer(1)
        val first = async(start = CoroutineStart.UNDISPATCHED) { turns.nextAfter { open.await() } }
        assertFalse(first.isCompleted)
        repeat(50) { turns.offer(1) }
        turns.offer(-1)
        open.complete(Unit)
        assertEquals(-1, first.await())
        val second = async(start = CoroutineStart.UNDISPATCHED) { turns.nextAfter {} }
        assertFalse(second.isCompleted)
        turns.offer(1)
        assertEquals(1, second.await())
    }

    @Test fun shortSwipesNeedSpeedAndMatchingDirection() {
        assertEquals(0, sleeveSwipe(4f, 1200f, 56f))
        assertEquals(0, sleeveSwipe(-16f, 1200f, 56f))
        assertEquals(1, sleeveSwipe(-16f, -1200f, 56f))
        assertEquals(-1, sleeveSwipe(38f, 0f, 56f))
    }
}
