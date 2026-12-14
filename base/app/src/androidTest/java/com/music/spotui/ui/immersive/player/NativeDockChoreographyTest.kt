/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.player

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.music.spotui.ui.navigation.PlayerSheet
import java.io.File
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NativeDockChoreographyTest {
    private val i = InstrumentationRegistry.getInstrumentation()
    private val ui get() = i.uiAutomation
    private val args get() = InstrumentationRegistry.getArguments()
    private val key get() = args.getString("token", "local").also { require(it.matches(Regex("[a-zA-Z0-9_]+"))) }
    private val ready get() = "/data/local/tmp/spotless-motion-$key"
    private fun log(s: String) = Log.i("SpotlessMotionCapture", "$key ${SystemClock.uptimeMillis()} $s")
    private fun shell(s: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(ui.executeShellCommand(s)).bufferedReader().use { it.readText() }

    private fun waitFor(what: String, budget: Long = 4500, ok: () -> Boolean) {
        val start = SystemClock.uptimeMillis()
        while (!ok()) {
            check(SystemClock.uptimeMillis() - start < budget) { "Timed out: $what" }
            SystemClock.sleep(35)
        }
    }

    private fun bounds(id: String): Rect? {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        ui.rootInActiveWindow?.let { queue.add(it) }
        while (queue.isNotEmpty()) {
            val n = queue.removeFirst()
            if (n.viewIdResourceName?.substringAfterLast('/') == id || n.contentDescription?.toString() == id) {
                val rect = Rect().apply { n.getBoundsInScreen(this) }
                if (!rect.isEmpty) return rect
            }
            for (j in 0 until n.childCount) n.getChild(j)?.let { queue.add(it) }
        }
        return null
    }

    private fun state(block: () -> Boolean): Boolean {
        var value = false
        i.runOnMainSync { value = block() }
        return value
    }

    private fun closed() = waitFor("redocked, only mini exposed") {
        state { !PlayerSheet.open.value && !PlayerSheet.covering.value } &&
            bounds("spotless_player") == null && bounds("spotless_mini_player") != null
    }

    private fun opened() {
        var lastY: Float? = null
        var stableSince = 0L
        var summary = ""
        try {
            waitFor("settled, only full player covering") {
                val handleY = bounds("Close player")?.exactCenterY()
                val top = bounds("spotless_player")?.top
                val open = state { PlayerSheet.open.value && PlayerSheet.covering.value }
                val windowHeight = i.targetContext.resources.displayMetrics.heightPixels
                val now = SystemClock.uptimeMillis()
                // System insets can change between gestures. Measure the visible panel and its
                // handle now instead of comparing against a prior open's screen-space position.
                val ready = handleY != null && top != null && top < windowHeight * .10f &&
                    handleY < windowHeight * .15f && open
                if (!ready || lastY == null || kotlin.math.abs((handleY ?: 0f) - (lastY ?: 0f)) > 2f) {
                    stableSince = now
                }
                lastY = handleY
                summary = "open=$open top=$top y=$handleY held=${state { PlayerSheet.open.value }} display=$windowHeight"
                ready && now - stableSince >= 120L
            }
        } catch (error: IllegalStateException) {
            log("open did not settle $summary")
            throw error
        }
        log("settled $summary")
    }

    private fun tapVisibleClose() {
        val handle = checkNotNull(bounds("Close player"))
        log("close-target x=${handle.exactCenterX()} y=${handle.exactCenterY()}")
        tap(handle.exactCenterX(), handle.exactCenterY())
    }

    private fun event(down: Long, action: Int, x: Float, y: Float) {
        MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0).apply {
            source = InputDevice.SOURCE_TOUCHSCREEN
            try { check(ui.injectInputEvent(this, true)) { "Touch $action wasn't injected" } }
            finally { recycle() }
        }
    }

    private fun tap(x: Float, y: Float) {
        val down = SystemClock.uptimeMillis()
        event(down, MotionEvent.ACTION_DOWN, x, y)
        SystemClock.sleep(40)
        event(down, MotionEvent.ACTION_UP, x, y)
    }

    private fun pull(x: Float, y: Float, dx: Float, dy: Float, reverse: Boolean, held: (() -> Unit)? = null) {
        val d = SystemClock.uptimeMillis()
        event(d, MotionEvent.ACTION_DOWN, x, y)
        fun stroke(from: Float, to: Float) {
            for (step in 1..14) {
                SystemClock.sleep(20)
                val q = from + (to - from) * step / 14f
                event(d, MotionEvent.ACTION_MOVE, x + dx * q, y + dy * q)
            }
        }
        stroke(0f, 1f)
        SystemClock.sleep(180)
        held?.invoke()
        val end = if (reverse) {
            stroke(1f, .06f)
            .06f
        } else 1f
        SystemClock.sleep(120)
        event(d, MotionEvent.ACTION_UP, x + dx * end, y + dy * end)
    }

    private fun back() = i.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
    private fun evidence(name: String) {
        if (args.getString("capture") == "1") return
        val directory = File(i.targetContext.filesDir, "motion-evidence").apply { mkdirs() }
        val bitmap = checkNotNull(ui.takeScreenshot())
        try {
            File(directory, "$name.png").outputStream().use {
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        } finally { bitmap.recycle() }
    }
    private fun recordReady() {
        log("READY")
        if (args.getString("capture") == "1") waitFor("host recording ready", 15_000) {
            shell("cat $ready").trim() == "yes"
        }
        SystemClock.sleep(500)
    }

    @Test fun nativeMotionWithRealGestures() {
        val ctx = i.targetContext
        val cls = args.getString("previewActivity", "com.music.spotui.ui.immersive.player.MiniDockPreviewActivity")!!
        i.startActivitySync(Intent().setClassName(ctx, cls).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra("variant", args.getString("variant", "3")!!.toInt()).putExtra("fluid", true))
        closed()
        val mini = checkNotNull(bounds("spotless_mini_player"))
        val x = mini.left + mini.width() * .38f
        val y = mini.exactCenterY()
        val travel = mini.top.toFloat()
        if (args.getString("cold") == "1") {
            recordReady()
            log("cold-open-start")
            tap(x, y); opened(); SystemClock.sleep(650)
            back(); closed(); SystemClock.sleep(350)
            log("DONE")
            return
        }
        tap(x, y); opened()
        evidence("open")
        back(); closed()
        evidence("closed")
        recordReady()
        log("tap-open"); tap(x, y); opened(); SystemClock.sleep(450)
        log("drag-down-reverse")
        val reversalHandle = checkNotNull(bounds("Close player"))
        pull(reversalHandle.exactCenterX(), reversalHandle.exactCenterY(), 0f, travel * .30f, true) {
            val heldTop = checkNotNull(bounds("spotless_player")).top
            log("held reversal: start=${reversalHandle.exactCenterY()} panelTop=$heldTop")
            check(heldTop > travel * .08f) { "Downward gesture did not move the full player" }
            check(state { PlayerSheet.open.value })
            evidence("down-held")
        }
        opened(); SystemClock.sleep(500)
        log("tap-handle-close"); tapVisibleClose(); closed(); SystemClock.sleep(450)
        log("drag-up-reverse"); pull(x, y, 0f, -travel * .29f, true) {
            check(state { PlayerSheet.open.value }) { "Upward pull never opened the actual overlay" }
            evidence("up-held")
        }
        closed(); SystemClock.sleep(450)
        log("drag-up-open"); pull(x, y, 0f, -travel * .46f, false) { check(state { PlayerSheet.open.value }) }
        opened(); SystemClock.sleep(450)
        log("drag-down-close")
        val handleNow = checkNotNull(bounds("Close player"))
        log("down-close start x=${handleNow.exactCenterX()} y=${handleNow.exactCenterY()} rest=$travel")
        pull(handleNow.exactCenterX(), handleNow.exactCenterY(), 0f, travel * .62f, false) {
            evidence("down-close-held")
        }
        try { closed() } catch (error: IllegalStateException) {
            log("down-close failed open=${state { PlayerSheet.open.value }} covering=${state { PlayerSheet.covering.value }} mini=${bounds("spotless_mini_player")} player=${bounds("spotless_player")}")
            evidence("down-close-failure")
            throw error
        }; SystemClock.sleep(400)
        tap(x, y); opened(); SystemClock.sleep(400)
        if (args.getString("edge") == "1") {
            log("android-edge-cancel")
            pull(2f, travel * .45f, x * .9f, 0f, true)
            opened(); SystemClock.sleep(400)
            log("android-edge-back"); pull(2f, travel * .45f, x * .9f, 0f, false) { check(state { PlayerSheet.open.value }) }
            closed(); SystemClock.sleep(450)
            tap(x, y); opened(); SystemClock.sleep(450)
        }
        log("rapid-back-reopen")
        val backAt = SystemClock.uptimeMillis()
        back(); SystemClock.sleep(120)
        check(state { !PlayerSheet.open.value }) { "Back did not target the full player" }
        log("reopen-down ${SystemClock.uptimeMillis() - backAt}ms after Back")
        tap(x, y); opened(); SystemClock.sleep(450)
        log("final-close"); tapVisibleClose(); closed(); SystemClock.sleep(450)
        log("DONE")
    }
}
