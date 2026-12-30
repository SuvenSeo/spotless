package com.music.spotui.ui.feedback

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * The app's one way of saying what just happened: "Added to queue", "Couldn't load", with an Undo
 * or a Retry where there is one.
 *
 * In the Immersive look, while the app is on screen, a message is a glass card over the bottom
 * chrome ([ImmersiveFeedbackHost]): it waits its turn behind the one showing, a message already
 * showing (or just shown) is not repeated, and TalkBack reads it.
 * Anywhere else (the Classic look, the app in the background, a service) it is the system's toast,
 * as before, so no message is ever lost.
 *
 * Safe to call from any thread.
 */
object Feedback {

    enum class Kind { INFO, SUCCESS, ERROR }

    /** A button on a message: its label and what it does (Undo, Retry, Open). */
    class Action(val label: String, val run: () -> Unit)

    class Message internal constructor(
        val text: String,
        val kind: Kind,
        val action: Action?,
        val long: Boolean,
    ) {
        /** How long the card stays: longer with a button, so there is time to reach it. */
        val showMs: Long get() = when {
            action != null -> 6_000L
            long -> 4_000L
            else -> 2_600L
        }
    }

    private val main = Handler(Looper.getMainLooper())
    private val waiting = ArrayDeque<Message>()
    private var lastText = ""
    private var lastAt = 0L

    /** The message on screen now, null when none. Read by [ImmersiveFeedbackHost]. */
    var current by mutableStateOf<Message?>(null)
        private set

    /** Messages show as Immersive cards now (the look is on and the app on screen); toasts otherwise. */
    val cardsOn: Boolean get() = hosts > 0

    /** Hosts on screen in the Immersive look (set by [ImmersiveFeedbackHost] as the app starts and stops). */
    internal var hosts by mutableStateOf(0)

    fun show(context: Context, text: String, kind: Kind = Kind.INFO, action: Action? = null, long: Boolean = false) {
        if (text.isBlank()) return
        val app = context.applicationContext
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post { show(app, text, kind, action, long) }
            return
        }
        val now = SystemClock.uptimeMillis()
        // The same words twice in quick succession (a double tap, a retry loop) are said once. A
        // message with a button always shows: its Undo is for the newest change, not the last one.
        if (action == null) {
            // Suppress a repeat only while the same card is showing or queued. If it already
            // left the screen, for example while a system picker was open, say it again.
            if (text == lastText && now - lastAt < DEDUPE_MS &&
                (current?.text == text || waiting.any { it.text == text })) return
            if (current?.text == text || waiting.any { it.text == text }) return
        }
        lastText = text; lastAt = now
        if (hosts <= 0) {
            Toast.makeText(app, text, if (long || action != null) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()
            return
        }
        val message = Message(text, kind, action, long)
        // An Undo replaces the card on screen at once: it is about what was just done.
        if (current == null || action != null) current = message
        else {
            // An error goes ahead of plain news; nothing waits forever behind a burst.
            if (kind == Kind.ERROR) waiting.addFirst(message) else waiting.addLast(message)
            while (waiting.size > MAX_WAITING) waiting.removeLast()
        }
    }

    fun show(context: Context, @StringRes text: Int, kind: Kind = Kind.INFO, action: Action? = null, long: Boolean = false) =
        show(context, context.getString(text), kind, action, long)

    fun error(context: Context, text: String, retry: (() -> Unit)? = null) =
        show(context, text, Kind.ERROR, retry?.let { Action(context.getString(app.myspoti.engine.R.string.retry_button), it) }, long = true)

    fun error(context: Context, @StringRes text: Int, retry: (() -> Unit)? = null) = error(context, context.getString(text), retry)

    /** The card on screen is done (its time ran out, it was dismissed or its button pressed): the next one shows. */
    internal fun done(message: Message) {
        if (current !== message) return
        current = waiting.removeFirstOrNull()
    }

    /** A click can already be in the input queue when a card times out or is replaced.
     * Take it off screen before running the action, so even a re-entrant click is harmless. */
    internal fun performAction(message: Message) {
        if (current !== message) return
        val action = message.action ?: return
        done(message)
        action.run()
    }

    /** The look changed or the app left the screen: what was waiting is dropped, as a toast would have gone. */
    internal fun clear() {
        waiting.clear()
        current = null
    }

    private const val DEDUPE_MS = 2_500L
    private const val MAX_WAITING = 3
}
