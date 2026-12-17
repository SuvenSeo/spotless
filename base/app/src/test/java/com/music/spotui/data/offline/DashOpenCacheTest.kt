/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.offline

import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.*
import org.junit.Test

class DashOpenCacheTest {
    private fun <T> start(action: () -> T): Pair<Thread, FutureTask<T>> {
        val task = FutureTask { action() }
        return Thread(task).apply { isDaemon = true; start() } to task
    }

    // A waiter launched only after the owner entered its builder has no other latch to wait on.
    private fun awaitFollower(thread: Thread) {
        val until = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (thread.state != Thread.State.WAITING && thread.isAlive && System.nanoTime() < until) {
            Thread.yield()
        }
        assertEquals(Thread.State.WAITING, thread.state)
    }

    @Test fun warmPlaybackAndSeekShareOneColdIndexWithoutBlockingAnotherRecording() {
        val cache = DashOpenCache<Any>(4, 1000) { 0L }
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val count = AtomicInteger()
        val value = Any()
        fun open() = cache.open("A", mapOf("X-Test" to "one"), "ua") {
            count.incrementAndGet()
            entered.countDown()
            check(release.await(7, TimeUnit.SECONDS))
            value
        }
        val (_, first) = start(::open)
        try {
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            val (thread, second) = start(::open)
            val (otherThread, third) = start(::open)
            awaitFollower(thread)
            awaitFollower(otherThread)
            assertNotSame(value, cache.open("B", emptyMap(), "ua") { Any() })
            release.countDown()
            listOf(first, second, third).forEach { assertSame(value, it.get(5, TimeUnit.SECONDS)) }
            assertEquals(1, count.get())
        } finally { release.countDown() }
    }

    @Test fun interruptedWaiterDoesNotCancelOrEvictTheHealthyOwner() {
        val cache = DashOpenCache<String>(4, 1000) { 0L }
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val count = AtomicInteger()
        fun open() = cache.open("same", emptyMap(), "ua") {
            count.incrementAndGet()
            entered.countDown()
            check(release.await(7, TimeUnit.SECONDS))
            "ready"
        }
        val (_, owner) = start(::open)
        try {
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            val (waiter, result) = start {
                try { open(); false }
                catch (e: InterruptedIOException) { Thread.currentThread().isInterrupted }
            }
            awaitFollower(waiter)
            waiter.interrupt()
            assertTrue(result.get(5, TimeUnit.SECONDS))
            release.countDown()
            assertEquals("ready", owner.get(5, TimeUnit.SECONDS))
            assertEquals("ready", open())
            assertEquals(1, count.get())
        } finally { release.countDown() }
    }

    @Test fun aLiveForegroundReaderReplacesACancelledWarmOwnerOnlyOnce() {
        val cache = DashOpenCache<String>(4, 1000) { 0L }
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val count = AtomicInteger()
        fun open() = cache.open("same", emptyMap(), "ua") {
            if (count.incrementAndGet() == 1) {
                entered.countDown()
                check(release.await(7, TimeUnit.SECONDS))
            }
            "ready"
        }
        val (warming, interrupted) = start {
            try { open(); false }
            catch (e: InterruptedIOException) { Thread.currentThread().isInterrupted }
        }
        try {
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            val (playing, result) = start(::open)
            awaitFollower(playing)
            warming.interrupt()
            assertTrue(interrupted.get(5, TimeUnit.SECONDS))
            assertEquals("ready", result.get(5, TimeUnit.SECONDS))
            assertEquals("ready", open())
            assertEquals(2, count.get())
        } finally { release.countDown() }
    }

    @Test fun networkTimeoutIsSharedAsFailureAndNotTreatedAsOwnerCancellation() {
        val cache = DashOpenCache<String>(4, 1000) { 0L }
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val count = AtomicInteger()
        fun open(): Boolean = try {
            cache.open("same", emptyMap(), "ua") {
                count.incrementAndGet()
                entered.countDown()
                check(release.await(7, TimeUnit.SECONDS))
                throw java.net.SocketTimeoutException("fixture timed out")
            }
            false
        } catch (e: java.net.SocketTimeoutException) { true }
        val (_, owner) = start(::open)
        try {
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            val (waiter, result) = start(::open)
            awaitFollower(waiter)
            release.countDown()
            assertTrue(owner.get(5, TimeUnit.SECONDS))
            assertTrue(result.get(5, TimeUnit.SECONDS))
            assertEquals(1, count.get())
        } finally { release.countDown() }
    }

    @Test fun failuresNeverPoisonTheCacheAndBoundariesStillHold() {
        var clock = 10L
        val cache = DashOpenCache<String>(2, 1000) { clock }
        val headers = mutableMapOf("X-Test" to "old")
        val saved = mutableListOf<Map<String, String>>()
        var attempts = 0
        fun open(agent: String = "ua") = cache.open("same", headers, agent) {
            saved += it
            if (++attempts == 1) throw IOException("fixture disconnected")
            "index-$attempts"
        }
        assertThrows(IOException::class.java) { open() }
        assertEquals("index-2", open())
        headers["X-Test"] = "new"
        assertEquals("old", saved.last()["X-Test"])
        assertEquals("index-3", open()) // same manifest, different header
        assertEquals("index-4", open("other-agent"))
        headers["X-Test"] = "old"
        assertEquals("index-5", open()) // evicted by 2-entry limit
        clock += 999
        assertEquals("index-5", open())
        clock++
        assertEquals("index-6", open()) // expired exactly at the boundary
    }
}
