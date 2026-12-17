package com.music.spotui.extensions

import org.junit.Assert.*
import org.junit.Test

class AudioAnswerMemoryTest {
    data class Reply(val mark: String, val expires: Long)

    @Test fun sourceSwitchPreservesOnlyActiveAndRejectsPreviousRequests() {
        val cache = AudioAnswerMemory<Reply>(4) { true }
        val a = cache.request("a")
        val b = cache.request("b")
        assertTrue(cache.put(a, Reply("active", 1)))
        assertTrue(cache.put(b, Reply("queued", 1)))
        cache.invalidate("a")
        assertEquals("active", cache["a"]?.mark)
        assertNull(cache["b"])
        assertFalse(cache.put(b, Reply("late", 1)))
        assertTrue(cache.put(cache.request("b"), Reply("new source", 1)))
        assertEquals("new source", cache["b"]?.mark)
    }

    @Test fun newSessionCannotReadOrRepopulateAnOldAnswer() {
        val cache = AudioAnswerMemory<Reply>(4) { true }
        val old = cache.request("same-song")
        assertTrue(cache.put(old, Reply("session one", 1)))
        cache.invalidate()
        val new = cache.request("same-song")
        assertFalse(cache.current(old))
        assertNull(cache["same-song"])
        assertFalse(cache.put(old, Reply("stale response", 1)))
        assertTrue(cache.put(new, Reply("session two", 1)))
        cache.remove(old)
        assertEquals("session two", cache["same-song"]?.mark)
    }

    @Test fun unreadExpiredAnswersAndLeastRecentAnswersAreEvicted() {
        var now = 1L
        val cache = AudioAnswerMemory<Reply>(2) { it.expires > now }
        cache.put(cache.request("a"), Reply("a", 8))
        cache.put(cache.request("b"), Reply("b", 10))
        assertNotNull(cache["a"])
        cache.put(cache.request("c"), Reply("c", 3))
        assertNull(cache["b"])
        now = 3
        assertNull(cache["c"])
        assertFalse(cache.put(cache.request("expired"), Reply("expired", 0)))
        now = 9
        assertNull(cache["a"])
    }
}
