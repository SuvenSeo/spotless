package com.music.spotui.data.index

import java.io.File
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ProfileIndexStoreTest {
    @get:Rule val folder = TemporaryFolder()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val a = "a".repeat(24)
    private val b = "b".repeat(24)
    private fun file(dir: File) = File(dir, "index")
    private fun store(
        beforeRead: (File) -> Unit = {},
        failure: (Exception) -> Unit = { throw it },
    ) = ProfileIndexStore(
        scope = scope, empty = "",
        read = { dir -> beforeRead(dir); file(dir).takeIf { it.exists() }?.readText().orEmpty() },
        write = { dir, value -> dir.mkdirs(); file(dir).writeText(value) },
        failure = failure, debounceMs = 60_000L,
    )

    @After fun close() { scope.cancel() }

    private suspend fun ProfileIndexStore<String>.open(key: String): Long {
        bind(folder.root, key)
        val token = requireNotNull(session)
        withTimeout(5_000) { loaded.first { it == token } }
        return token
    }

    @Test fun unownedLegacyDataIsNeverAdoptedOrDestroyed() = runBlocking {
        val legacy = file(folder.root).apply { writeText("unattributed") }
        val db = store()
        assertNull(db.ownerKey)
        assertNull(db.session)
        db.edit(null) { "unknown" }
        db.open(a)
        assertEquals("", db.items.value)
        assertEquals("unattributed", legacy.readText())
    }

    @Test fun switchFlushesPendingWritesAndRejectsOldCallbacksEvenBackOnSameAccount() = runBlocking {
        val db = store()
        val firstLogin = db.open(a)
        db.edit(firstLogin) { "private tag A" }
        db.detach()
        assertNull(db.session)
        assertNull(db.loaded.value)
        assertEquals("", db.items.value)
        val other = db.open(b)
        assertNull(db.directory(firstLogin))
        assertEquals("", db.items.value)
        db.edit(firstLogin) { "late A" }
        db.edit(other) { it + "private tag B" }
        val nextLogin = db.open(a)
        assertNotEquals(firstLogin, nextLogin)
        assertEquals("private tag A", db.items.value)
        db.edit(firstLogin) { "late A" }
        db.edit(nextLogin) { it + "!" }
        db.open(b)
        assertEquals("private tag B", db.items.value)
        db.open(a)
        assertEquals("private tag A!", db.items.value)
    }

    @Test fun delayedReadNeverPublishesIntoAnotherProfile() = runBlocking {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val next = CountDownLatch(1)
        val allowNext = CountDownLatch(1)
        val db = store(beforeRead = { dir ->
            if (dir.name == a) {
                dir.mkdirs()
                file(dir).writeText("old profile")
                started.countDown()
                check(release.await(5, TimeUnit.SECONDS))
            } else {
                next.countDown()
                check(allowNext.await(5, TimeUnit.SECONDS))
            }
        })
        db.bind(folder.root, a)
        assertTrue(started.await(5, TimeUnit.SECONDS))
        db.detach()
        db.bind(folder.root, b)
        release.countDown()
        assertTrue(next.await(5, TimeUnit.SECONDS))
        assertEquals("", db.items.value)
        assertNull(db.loaded.value)
        allowNext.countDown()
        db.open(b)
        assertEquals("", db.items.value)
    }

    @Test fun concurrentUpdatesCannotClobberEachOther() = runBlocking {
        val db = store()
        val token = db.open(a)
        coroutineScope { repeat(100) { launch(Dispatchers.Default) { db.edit(token) { it + "." } } } }
        db.detach()
        db.open(a)
        assertEquals(100, db.items.value.length)
    }

    @Test fun readFailureDoesNotOverwriteExistingData() = runBlocking {
        val failed = CountDownLatch(1)
        val db = store(beforeRead = { dir ->
            if (dir.name == a) {
                dir.mkdirs()
                file(dir).writeText("preserve")
                throw IOException()
            }
        }, failure = { failed.countDown() })
        db.bind(folder.root, a)
        assertTrue(failed.await(5, TimeUnit.SECONDS))
        val original = file(requireNotNull(db.directory(requireNotNull(db.session))))
        db.edit(db.session) { "empty rebuild" }
        db.open(b)
        assertEquals("preserve", original.readText())
    }

    @Test fun restartNeedsTheSameConfirmedWebProfileAndNonAnonymousSession() {
        val receipt = "primary:$a"
        assertEquals(a, ProfileIndexStore.restorableKey(true, "primary", a, receipt))
        assertNull(ProfileIndexStore.restorableKey(true, "primary", b, receipt))
        assertNull(ProfileIndexStore.restorableKey(true, "new", a, receipt))
        assertNull(ProfileIndexStore.restorableKey(false, "primary", a, receipt))
        assertNull(ProfileIndexStore.restorableKey(true, "primary", a, null))
        assertNull(ProfileIndexStore.restorableKey(true, "primary", null, null))
        assertNull(ProfileIndexStore.restorableKey(true, "primary", "unknown", "primary:unknown"))
    }
}
