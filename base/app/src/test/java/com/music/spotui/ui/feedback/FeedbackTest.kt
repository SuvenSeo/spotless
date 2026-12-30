/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.feedback

import android.app.Application
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowToast

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class FeedbackTest {
    private val app get() = RuntimeEnvironment.getApplication()

    @After fun tearDown() { Feedback.hosts = 0; Feedback.clear() }

    /** Lets the dedupe window pass, so each test starts clean. */
    private fun later() = ShadowLooper.idleMainLooper(3, java.util.concurrent.TimeUnit.SECONDS)

    @Test fun withNoCardOnScreenAMessageIsAToast() {
        later()
        Feedback.show(app, "Saved to library")
        assertEquals("Saved to library", ShadowToast.getTextOfLatestToast())
        assertNull(Feedback.current)
    }

    @Test fun theSameWordsTwiceShowOnce() {
        later()
        Feedback.hosts = 1
        Feedback.show(app, "Added to queue")
        val first = Feedback.current
        Feedback.show(app, "Added to queue")
        Feedback.done(first!!)
        assertNull(Feedback.current)
    }

    @Test fun anErrorGoesAheadOfPlainNews() {
        later()
        Feedback.hosts = 1
        Feedback.show(app, "One")
        Feedback.show(app, "Two")
        Feedback.show(app, "Broke", Feedback.Kind.ERROR)
        Feedback.done(Feedback.current!!)
        assertEquals("Broke", Feedback.current?.text)
        Feedback.done(Feedback.current!!)
        assertEquals("Two", Feedback.current?.text)
    }

    @Test fun anUndoReplacesTheCardOnScreen() {
        later()
        Feedback.hosts = 1
        Feedback.show(app, "Plain")
        Feedback.show(app, "Removed", action = Feedback.Action("Undo") {})
        assertEquals("Removed", Feedback.current?.text)
    }

    @Test fun interruptedActionsCannotRunAfterReplacementTimeoutOrFirstClick() {
        later()
        Feedback.hosts = 1
        val calls = mutableListOf<String>()
        fun send(label: String): Feedback.Message {
            Feedback.show(app, "Same caption", action = Feedback.Action(label) { calls.add(label) })
            return requireNotNull(Feedback.current)
        }
        val replaced = send("Old")
        val expired = send("Expired")
        Feedback.performAction(replaced)
        assertEquals(expired, Feedback.current)
        Feedback.done(expired)
        val newest = send("New")
        Feedback.show(app, "Queued")
        Feedback.performAction(expired)
        Feedback.performAction(newest)
        Feedback.performAction(newest)
        assertEquals(listOf("New"), calls)
        assertEquals("Queued", Feedback.current?.text)
    }
}
