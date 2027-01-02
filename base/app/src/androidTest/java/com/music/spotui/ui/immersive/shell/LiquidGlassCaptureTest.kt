/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.shell

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.MotionEvent
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Text
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.runtime.remember
import com.music.spotui.ui.immersive.shell.backdrop.backdrops.LocalBackdropSourceAlpha
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.myspoti.engine.R
import com.music.spotui.data.preferences.Look
import com.music.spotui.data.preferences.LookPref
import com.music.spotui.data.preferences.FullScreenPref
import com.music.spotui.data.preferences.OneDockPref
import com.music.spotui.data.preferences.PlayerStyle
import com.music.spotui.data.preferences.PlayerStylePref
import com.music.spotui.data.preferences.ThemeMode
import com.music.spotui.data.preferences.ThemeModePref
import com.music.spotui.data.preferences.Transparency
import com.music.spotui.data.preferences.TransparencyPref
import com.music.spotui.di.Graph
import com.music.spotui.ui.components.ProvideWindowSize
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.pages.ImmersiveSettingsScreen
import com.music.spotui.ui.immersive.player.ImmersiveMiniPlayer
import com.music.spotui.ui.immersive.screens.ImmersiveSearchScreen
import com.music.spotui.ui.immersive.sheets.ImmersiveSheet
import com.music.spotui.ui.immersive.sheets.ImmersiveSheetDivider
import com.music.spotui.ui.immersive.sheets.ImmersiveSheetHeader
import com.music.spotui.ui.immersive.sheets.ImmersiveSheetRow
import com.music.spotui.ui.look.ProvideLook
import com.music.spotui.ui.navigation.Routes
import com.music.spotui.ui.theme.SpotuiTheme
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters

/**
 * Pictures and recordings of Liquid Glass, for looking at: the real floating chrome over generated
 * pages, and the app's own screens ([screens]) on made-up data. It asserts only that the glass is on
 * and that every screen could be shown. Needs Android 13 or later, for the lens.
 *
 * It runs without the Compose test rule on purpose: the rule drives animations from its own clock,
 * and a screen recording needs them at their real speed. Everything goes to [FOLDER], which belongs
 * to the shell, so the files are still there once the test app has been removed. The screens come last
 * (the tests run by name), so nothing in them can cost the chrome's own files.
 */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class LiquidGlassCaptureTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app: Context = instrumentation.targetContext.applicationContext
    private var stage = Stage()
    private val fixture by lazy { CaptureFixture(app) }

    /** The main thread's first crash while [guarded]. */
    private val crash = AtomicReference<Throwable?>()

    @Test fun picturesDark() = withStage(ThemeMode.DARK) { pictures("dark") }

    @Test fun picturesLight() = withStage(ThemeMode.LIGHT) { pictures("light") }

    /** The bars over pages laid out like Apple Music's, on a screen as many points as an iPhone's. */
    @Test fun picturesApple() = atSize("1206x2622", 480) {
        for ((mode, theme) in listOf(ThemeMode.LIGHT to "light", ThemeMode.DARK to "dark")) {
            for ((page, name) in listOf(CaptureScreen.APPLE_SEARCH to "search", CaptureScreen.APPLE_NEW to "new")) {
                withStage(mode, {
                    screen = page
                    // The same words and a like cover, so the capsule reads as Apple's.
                    Graph.currentSongState.updateSongState(coverFile(), "Cruel World", "Holly Humberstone", true, 4243, 0, "Colour Study")
                }) { shoot("$theme-apple-$name") }
            }
        }
    }

    @Test fun motionDark() = atRecordingSize { withStage(ThemeMode.DARK) { motion("dark") } }

    @Test fun motionLight() = atRecordingSize { withStage(ThemeMode.LIGHT) { motion("light") } }

    /** The one-piece dock parting and joining again: a setting, off unless asked for. */
    @Test fun motionOneDock() = atRecordingSize {
        withStage(ThemeMode.DARK, { OneDockPref.set(app, true) }) { motion("dark-one-dock") }
    }

    @Test fun screensDark() = screens(ThemeMode.DARK, "dark", everything = true)

    /** The player apart from the other screens: its art and shaders are the heaviest to draw. */
    @Test fun screensDarkPlayer() = playerScreens(ThemeMode.DARK, "dark", fullBleed = true)

    @Test fun screensLight() {
        screens(ThemeMode.LIGHT, "light", everything = false)
        playerScreens(ThemeMode.LIGHT, "light", fullBleed = false)
    }

    /** The pages, sheets and states the other screens leave out. Each is a picture or two, so "-e screens" can take a few at a time. */
    @Test fun screensExtraDark() = extraScreens(ThemeMode.DARK, "dark")

    @Test fun screensExtraLight() = extraScreens(ThemeMode.LIGHT, "light")

    private fun extraScreens(mode: ThemeMode, theme: String) = eachScreen(mode, theme) { visit ->
        for ((name, page) in listOf(
            "library" to CaptureScreen.LIBRARY, "album" to CaptureScreen.ALBUM, "artist" to CaptureScreen.ARTIST,
        )) {
            visit(name, { screen = page }) {
                shoot("$theme-$name")
                scrollPage()
                shoot("$theme-$name-scrolled")
            }
        }
        for ((name, page) in listOf(
            "home-loading" to CaptureScreen.HOME_LOADING, "home-error" to CaptureScreen.HOME_ERROR,
            "playlist-loading" to CaptureScreen.PLAYLIST_LOADING, "playlist-error" to CaptureScreen.PLAYLIST_ERROR,
            "playlist-empty" to CaptureScreen.PLAYLIST_EMPTY, "search-typed" to CaptureScreen.SEARCH_TYPED,
        )) {
            visit(name, { screen = page }) { shoot("$theme-$name") }
        }
        for ((name, opened) in listOf(
            "song-menu" to CaptureOver.SONG_MENU, "sleep-timer" to CaptureOver.SLEEP_TIMER,
            "update-sheet" to CaptureOver.UPDATE, "welcome" to CaptureOver.WELCOME,
        )) {
            visit(name, { screen = CaptureScreen.HOME; over = opened }) { shoot("$theme-$name") }
        }
    }

    private fun screens(mode: ThemeMode, theme: String, everything: Boolean) = eachScreen(mode, theme) { visit ->
        visit("one-dock", { OneDockPref.set(app, true) }) {
            shoot("$theme-one-dock")
            scrollPage()
            shoot("$theme-one-dock-parted")
        }
        visit("playlist", { screen = CaptureScreen.PLAYLIST }) {
            shoot("$theme-playlist")
            scrollPage()
            shoot("$theme-playlist-scrolled")
        }
        visit("dialog", { dialog = true }) { shoot("$theme-dialog") }
        visit("home", { screen = CaptureScreen.HOME }) {
            shoot("$theme-home")
            scrollPage()
            shoot("$theme-home-scrolled")
        }
        if (everything) {
            visit("search", { screen = CaptureScreen.SEARCH }) { shoot("$theme-search") }
            visit("settings", { screen = CaptureScreen.SETTINGS }) {
                shoot("$theme-settings")
                press(R.string.settings_section_display)
                reveal(R.string.settings_one_dock_title)
                shoot("$theme-settings-display")
            }
        }
    }

    private fun playerScreens(mode: ThemeMode, theme: String, fullBleed: Boolean) = eachScreen(mode, theme) { visit ->
        visit("player", { openPlayer(PlayerStyle.ORIGINAL) }) {
            onMain { CaptureFixture.unnameSong() }
            shoot("$theme-player")
            press(R.string.immersive_player_queue)
            shoot("$theme-player-queue")
            // Back closes the queue and leaves the player up.
            shell("input keyevent 4")
            settle()
            press(R.string.immersive_player_lyrics)
            shoot("$theme-player-lyrics")
        }
        if (fullBleed) visit("player-full-bleed", { openPlayer(PlayerStyle.FULL_BLEED) }) { shoot("$theme-player-full-bleed") }
    }

    /**
     * The app's own screens, offline, each in an activity of its own: one that fails is named at the
     * end and the others still leave their files.
     */
    private fun eachScreen(mode: ThemeMode, theme: String, block: ((String, Stage.() -> Unit, () -> Unit) -> Unit) -> Unit) {
        val failed = mutableListOf<String>()
        // "-e screens playlist,home" takes just those, so each can be a run of its own.
        val only = InstrumentationRegistry.getArguments().getString("screens")?.split(',')
        fun screen(name: String, setUp: Stage.() -> Unit, shots: () -> Unit) {
            if (only != null && name !in only) return
            crash.set(null)
            Log.i("LiquidGlassCapture", "$theme-$name starting")
            try {
                withStage(mode, setUp, shots)
                throwCrash()
            } catch (error: Throwable) {
                val cause = crash.getAndSet(null) ?: error
                Log.e("LiquidGlassCapture", "$theme-$name failed", cause)
                failed += "$theme-$name: $cause"
            }
        }
        fixture // The covers are drawn here, off the main thread.
        guarded { block(::screen) }
        assertTrue(failed.joinToString("\n"), failed.isEmpty())
    }

    private fun Stage.openPlayer(style: PlayerStyle) {
        PlayerStylePref.set(app, style)
        player = true
    }

    /** A slow pull up the page, let go at rest: the floating chrome folds. */
    private fun scrollPage() {
        drag(pagePoint(0.66f), pagePoint(0.30f), 1_600, holdMs = 200)
        settle()
    }

    /**
     * Runs [block] with the main thread kept alive through a crash, which would otherwise end the
     * process and every capture still to come. The crash is kept in [crash]; the activity it broke is
     * closed by [withStage] and the next one starts afresh.
     */
    private fun guarded(block: () -> Unit) {
        val before = Thread.getDefaultUncaughtExceptionHandler()
        val done = RuntimeException("The guard is over")
        val main = Handler(Looper.getMainLooper())
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            // One in the background takes no picture with it.
            if (thread === main.looper.thread) crash.compareAndSet(null, error)
            else Log.w("LiquidGlassCapture", "Crash on ${thread.name}", error)
        }
        main.post {
            var guarding = true
            while (guarding) {
                try {
                    Looper.loop()
                } catch (error: Throwable) {
                    if (error === done) guarding = false else crash.compareAndSet(null, error)
                }
            }
        }
        try {
            onMain { CaptureFixture.showOnline(true) }
            block()
        } finally {
            onMain { CaptureFixture.showOnline(false) }
            main.post { throw done }
            onMain { }
            Thread.setDefaultUncaughtExceptionHandler(before)
        }
    }

    private fun throwCrash() {
        crash.get()?.let { throw it }
    }

    private fun pictures(theme: String) {
        shoot("$theme-1-dock")

        // Another part of the page behind the open dock (a jump is not a scroll, so it stays open).
        onMain { stage.scrolled = true }
        settle()
        shoot("$theme-2-dock-scrolled")

        // The selection pill lifted, half way between Home and Library, then put back.
        val home = homeTab()
        val between = Offset(home.x + tabStep() * 0.5f, home.y)
        drag(home, between, 700, holdMs = 900) { shoot("$theme-3-pill-lifted") }
        drag(home, home, 100)
        settle()

        drag(pagePoint(0.62f), pagePoint(0.34f), 1_800, holdMs = 200)
        settle()
        shoot("$theme-4-dock-parted")
        drag(pagePoint(0.34f), pagePoint(0.62f), 1_800, holdMs = 200)
        settle()

        tap(searchTab())
        settle()
        shoot("$theme-5-search")
        tap(homeTab())
        settle()

        onMain { stage.sheet = true }
        settle()
        shoot("$theme-6-sheet")
        onMain { stage.sheet = false }
        settle()
    }

    private fun motion(theme: String) {
        val recording = instrumentation.uiAutomation.executeShellCommand(
            "screenrecord --bit-rate 12000000 --time-limit 60 $FOLDER/$theme-motion.mp4",
        )
        SystemClock.sleep(2_000)
        // Down the page: the dock parts. Up again: it rejoins.
        drag(pagePoint(0.66f), pagePoint(0.28f), 3_000, holdMs = 200)
        SystemClock.sleep(700)
        drag(pagePoint(0.66f), pagePoint(0.28f), 3_000, holdMs = 200)
        SystemClock.sleep(700)
        drag(pagePoint(0.28f), pagePoint(0.66f), 3_000, holdMs = 200)
        SystemClock.sleep(1_200)
        // The pill carried to Library by the finger, and back to Home by a tap.
        val home = homeTab()
        drag(home, Offset(home.x + tabStep(), home.y), 1_600, holdMs = 300)
        SystemClock.sleep(1_300)
        tap(homeTab())
        SystemClock.sleep(1_500)
        onMain { stage.sheet = true }
        SystemClock.sleep(2_500)
        onMain { stage.sheet = false }
        SystemClock.sleep(1_200)
        // An interrupt lets screenrecord finish the file; the time limit is only a net.
        shell("pkill -2 screenrecord")
        ParcelFileDescriptor.AutoCloseInputStream(recording).use { it.readBytes() }
    }

    // The app under the camera.

    private var activity: ComponentActivity? = null

    /** Shows the app in [mode], prepared by [setUp] on the main thread, and runs [block] once it stands. */
    private fun withStage(mode: ThemeMode, setUp: Stage.() -> Unit = {}, block: () -> Unit) {
        shell("mkdir -p $FOLDER")
        val cover = coverFile()
        val scene = Stage()
        stage = scene
        onMain {
            LookPref.set(app, Look.IMMERSIVE)
            // The status bar stays, in the pages' window and the sheet's alike: the app hides it in
            // both, and hiding it in the sheet's alone would move the page under the sheet.
            FullScreenPref.set(app, false)
            // "-e glass solid" is for finding out what the glass itself does to a screen.
            val solid = InstrumentationRegistry.getArguments().getString("glass") == "solid"
            TransparencyPref.set(app, if (solid) Transparency.SOLID else Transparency.GLASS)
            ThemeModePref.set(app, mode)
            Graph.currentSongState.updateSongState(cover, SONG, ARTIST, true, 4242, 0, "Colour Study")
            scene.setUp()
            val generated = scene.screen in setOf(CaptureScreen.BUSY, CaptureScreen.APPLE_SEARCH, CaptureScreen.APPLE_NEW)
            if (!generated || scene.player) scene.fixture = fixture
            if (scene.queued) fixture.fillQueue()
            if (scene.screen == CaptureScreen.SEARCH || scene.screen == CaptureScreen.SEARCH_TYPED) fixture.fillBrowse()
        }
        val shown = instrumentation.startActivitySync(
            Intent(app, ComponentActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        ) as ComponentActivity
        activity = shown
        try {
            onMain {
                val window = shown.window
                WindowCompat.setDecorFitsSystemWindows(window, false)
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                val bars = WindowCompat.getInsetsController(window, window.decorView)
                bars.isAppearanceLightStatusBars = mode == ThemeMode.LIGHT
                bars.isAppearanceLightNavigationBars = mode == ThemeMode.LIGHT
                shown.setContent { SpotuiTheme { ProvideLook { ProvideWindowSize { CaptureShell(scene, cover) } } } }
            }
            val until = SystemClock.uptimeMillis() + 30_000
            while (stage.mini == null && crash.get() == null && SystemClock.uptimeMillis() < until) SystemClock.sleep(200)
            throwCrash()
            assertNotNull("The mini player never appeared", stage.mini)
            // First frames: fonts, the cover, the shaders.
            SystemClock.sleep(5_000)
            assertTrue("Liquid Glass is off on this device", stage.glass || TransparencyPref.current == Transparency.SOLID)
            block()
        } finally {
            onMain {
                shown.finish()
                ThemeModePref.set(app, ThemeMode.DARK)
                OneDockPref.set(app, false)
                FullScreenPref.set(app, true)
                PlayerStylePref.set(app, PlayerStyle.ORIGINAL)
                if (scene.queued) CaptureFixture.emptyQueue()
            }
            activity = null
            SystemClock.sleep(1_000)
        }
    }

    /** Fewer pixels while recording, same layout: a software GPU keeps up better. */
    private fun atRecordingSize(block: () -> Unit) = atSize("720x1560", 293, block)

    private fun atSize(size: String, density: Int, block: () -> Unit) {
        shell("wm size $size")
        shell("wm density $density")
        SystemClock.sleep(4_000)
        try {
            block()
        } finally {
            shell("wm size reset")
            shell("wm density reset")
            SystemClock.sleep(4_000)
        }
    }

    /** On the main thread; what [block] throws is thrown here, not there. */
    private fun onMain(block: () -> Unit) {
        val thrown = AtomicReference<Throwable?>()
        instrumentation.runOnMainSync {
            try {
                block()
            } catch (error: Throwable) {
                thrown.set(error)
            }
        }
        thrown.get()?.let { throw it }
    }

    private fun settle() = SystemClock.sleep(2_500)

    /** The composed frame off the display, GPU shaders included, written by the shell itself. */
    private fun shoot(name: String) {
        throwCrash()
        shell("screencap -p $FOLDER/$name.png")
    }

    /** Runs [command] as the shell and waits for it to end. */
    private fun shell(command: String): String {
        val out = instrumentation.uiAutomation.executeShellCommand(command)
        return ParcelFileDescriptor.AutoCloseInputStream(out).use { it.readBytes().decodeToString() }
    }

    // Where things are, in pixels of the screen (the window fills it).

    private fun px(dp: Float): Float = dp * checkNotNull(activity).resources.displayMetrics.density

    private fun pagePoint(share: Float): Offset {
        val decor = checkNotNull(activity).window.decorView
        return Offset(decor.width * 0.5f, decor.height * share)
    }

    /**
     * The tab bar lies 8 dp under the mini player (right under it in the one dock), as wide as it: a pill
     * of two tabs, 8 dp, the Search circle.
     */
    private fun barMiddle(): Float = checkNotNull(stage.mini).bottom + px((if (OneDockPref.on) 0f else 8f) + BAR_HEIGHT / 2f)
    private fun tabStep(): Float = (checkNotNull(stage.mini).width - px(BAR_HEIGHT + 8f)) / 2f
    private fun homeTab(): Offset = Offset(checkNotNull(stage.mini).left + tabStep() / 2f, barMiddle())
    private fun searchTab(): Offset = Offset(checkNotNull(stage.mini).right - px(BAR_HEIGHT / 2f), barMiddle())

    // The finger.

    private fun tap(at: Offset) = drag(at, at, 60)

    /** Taps the control called [label] once it is there, and waits for what it opens. */
    private fun press(label: Int) {
        val name = app.getString(label)
        val until = SystemClock.uptimeMillis() + 10_000
        var at = find(name)
        while (at == null && SystemClock.uptimeMillis() < until) {
            SystemClock.sleep(300)
            at = find(name)
        }
        tap(checkNotNull(at) { "No \"$name\" on the screen" })
        settle()
    }

    /** Scrolls the page until the words [label] stand clear of the floating chrome. */
    private fun reveal(label: Int) {
        val name = app.getString(label)
        val lowest = pagePoint(0.7f).y
        repeat(14) {
            SystemClock.sleep(600)
            val at = find(name)
            if (at != null && at.y < lowest) return settle()
            drag(pagePoint(0.68f), pagePoint(0.40f), 500, holdMs = 200)
        }
        shoot("missing-$label")
        error("\"$name\" never came up")
    }

    /** The middle of what says [name], in words or to TalkBack, in the window in front. */
    private fun find(name: String): Offset? {
        fun look(node: AccessibilityNodeInfo?): android.graphics.Rect? {
            if (node == null) return null
            if (node.isVisibleToUser && (node.text?.toString() == name || node.contentDescription?.toString() == name)) {
                val box = android.graphics.Rect()
                node.getBoundsInScreen(box)
                if (!box.isEmpty) return box
            }
            for (i in 0 until node.childCount) look(node.getChild(i))?.let { return it }
            return null
        }
        return look(instrumentation.uiAutomation.rootInActiveWindow)?.let { Offset(it.exactCenterX(), it.exactCenterY()) }
    }

    /** One finger from [from] to [to] in [durationMs] of real time, held there for [holdMs] so that it lets go at rest. */
    private fun drag(from: Offset, to: Offset, durationMs: Long, holdMs: Long = 0, whileHeld: () -> Unit = {}) {
        val down = SystemClock.uptimeMillis()
        touch(MotionEvent.ACTION_DOWN, down, from)
        while (true) {
            SystemClock.sleep(16)
            val share = ((SystemClock.uptimeMillis() - down).toFloat() / durationMs).coerceAtMost(1f)
            if (from != to) touch(MotionEvent.ACTION_MOVE, down, from + (to - from) * share)
            if (share >= 1f) break
        }
        if (holdMs > 0) {
            SystemClock.sleep(holdMs)
            whileHeld()
            touch(MotionEvent.ACTION_MOVE, down, to)
        }
        touch(MotionEvent.ACTION_UP, down, to)
    }

    private fun touch(action: Int, down: Long, at: Offset) {
        val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, at.x, at.y, 0)
        event.source = InputDevice.SOURCE_TOUCHSCREEN
        try {
            instrumentation.uiAutomation.injectInputEvent(event, action != MotionEvent.ACTION_MOVE)
        } finally {
            event.recycle()
        }
    }

    /** The song's cover, drawn here: the mini player and the sheet load it from this file. */
    private fun coverFile(): String {
        val side = 480
        val bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = LinearGradient(
            0f, 0f, side.toFloat(), side.toFloat(),
            Color(0xFFFF6A3D).toArgb(), Color(0xFF6A1BFF).toArgb(), Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, side.toFloat(), side.toFloat(), paint)
        paint.shader = null
        paint.color = Color(0xFFFFE27A).toArgb()
        canvas.drawCircle(side * 0.64f, side * 0.38f, side * 0.2f, paint)
        val file = File(app.cacheDir, "capture-cover.png")
        FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
        return file.absolutePath
    }

    private companion object {
        const val FOLDER = "/data/local/tmp/spotless-shots"

        /** About the tab bar's height at the default text size, in dp: enough to aim at its middle. */
        const val BAR_HEIGHT = 62f
    }
}

internal const val SONG = "Paper Lanterns"
internal const val ARTIST = "The Night Kiosk"

/** What the test changes on the screen and reads back from it. */
private class Stage {
    var sheet by mutableStateOf(false)

    /** Home further down its list, without a finger. */
    var scrolled by mutableStateOf(false)

    /** The page under the chrome: generated, or one of the app's own. */
    var screen = CaptureScreen.BUSY

    /** What the app's own pages show; set with [screen] or [player]. */
    var fixture: CaptureFixture? = null

    /** The full-screen player over everything. */
    var player by mutableStateOf(false)

    var dialog by mutableStateOf(false)

    /** A sheet of the app's own, or its first screen, over the page. */
    var over by mutableStateOf<CaptureOver?>(null)

    /** The player and the sleep timer both read the queue. */
    val queued get() = player || over == CaptureOver.SLEEP_TIMER

    @Volatile var mini: Rect? = null
    @Volatile var glass = false
}

/** What App.kt puts around the pages, with the real bottom chrome, mini player and sheet, over generated pages. */
@Composable
private fun CaptureShell(stage: Stage, cover: String) {
    val nav = rememberNavController()
    val haze = rememberImmersiveHazeState()
    val page = rememberImmersiveBackdrop()
    val glass = rememberLiquidGlassActive()
    val chrome = rememberImmersiveChromeState()
    SideEffect { stage.glass = glass }
    CompositionLocalProvider(
        LocalImmersiveHaze provides haze,
        LocalImmersiveBackdrop provides if (glass) page else null,
        LocalImmersiveChrome provides chrome,
    ) {
        Box(Modifier.fillMaxSize().background(Immersive.Page)) {
            // Pages fade into each other as the app's do, and tell the glass how far they are.
            NavHost(
                nav, startDestination = stage.screen.route, modifier = Modifier.fillMaxSize(),
                enterTransition = { fadeIn(tween(PAGE_FADE_MS)) }, exitTransition = { fadeOut(tween(PAGE_FADE_MS)) },
            ) {
                composable(CaptureScreen.PLAYLIST.route) { Faded { stage.fixture?.let { CaptureCollection(nav, it, stage.screen) } } }
                composable(CaptureScreen.ALBUM.route) { Faded { stage.fixture?.let { CaptureCollection(nav, it, stage.screen) } } }
                composable(CaptureScreen.ARTIST.route) { Faded { stage.fixture?.let { CaptureArtist(nav, it) } } }
                composable(CaptureScreen.SETTINGS.route) { Faded { ImmersiveSettingsScreen(nav) } }
                composable(Routes.Home.route) { Faded {
                    val made = stage.fixture
                    if (stage.screen == CaptureScreen.APPLE_NEW) {
                        AppleNewScene()
                    } else if (stage.screen == CaptureScreen.HOME && made != null) {
                        CaptureHome(nav, made)
                    } else if (stage.screen == CaptureScreen.HOME_LOADING || stage.screen == CaptureScreen.HOME_ERROR) {
                        CaptureHomeState(nav, failed = stage.screen == CaptureScreen.HOME_ERROR)
                    } else {
                        val list = rememberLazyListState()
                        val further = with(LocalDensity.current) { 80.dp.roundToPx() }
                        LaunchedEffect(stage.scrolled) { if (stage.scrolled) list.scrollToItem(2, further) }
                        BusyPage("Good evening", 0, list)
                    }
                } }
                composable(Routes.Library.route) { Faded {
                    val made = stage.fixture
                    if (stage.screen == CaptureScreen.LIBRARY && made != null) CaptureLibrary(nav, made)
                    else BusyPage("Library", 5, rememberLazyListState())
                } }
                composable(Routes.Search.route) { Faded {
                    if (stage.screen == CaptureScreen.APPLE_SEARCH) AppleSearchScene()
                    else if (stage.screen == CaptureScreen.SEARCH) ImmersiveSearchScreen(nav)
                    else if (stage.screen == CaptureScreen.SEARCH_TYPED) CaptureSearchTyped(nav)
                    else BusyPage("Search", 9, rememberLazyListState())
                } }
            }
            ImmersiveBottomChrome(
                nav,
                miniPlayer = { modifier ->
                    ImmersiveMiniPlayer(modifier.onGloballyPositioned { stage.mini = it.boundsInWindow() })
                },
                modifier = Modifier.align(Alignment.BottomCenter),
            )
            if (stage.sheet) {
                ImmersiveSheet(onDismiss = { stage.sheet = false }) {
                    ImmersiveSheetHeader(SONG, ARTIST, cover)
                    ImmersiveSheetDivider()
                    ImmersiveSheetRow(Icons.Rounded.Favorite, "Save to Liked Songs", onClick = {})
                    ImmersiveSheetRow(Icons.Rounded.Add, "Add to playlist", onClick = {})
                    ImmersiveSheetRow(Icons.Rounded.Album, "Go to album", onClick = {})
                    ImmersiveSheetRow(Icons.Rounded.Person, "Go to artist", onClick = {})
                    ImmersiveSheetRow(Icons.Rounded.Share, "Share", onClick = {})
                }
            }
            if (stage.dialog) CaptureDialog(onDismiss = { stage.dialog = false })
            val made = stage.fixture
            if (stage.player && made != null) CapturePlayer(nav, made, glass)
            val over = stage.over
            if (over != null && made != null) CaptureOverlay(over, nav, made, onDismiss = { stage.over = null })
        }
    }
}

private const val PAGE_FADE_MS = 220

/** A page as MyNavHost wraps it: the glass samples it at the opacity it has on screen. */
@Composable
private fun AnimatedVisibilityScope.Faded(content: @Composable () -> Unit) {
    val fade = transition.animateFloat({ tween(PAGE_FADE_MS) }, label = "captureFade") {
        if (it == EnterExitState.Visible) 1f else 0f
    }
    val alpha = remember(fade) { { fade.value } }
    CompositionLocalProvider(LocalBackdropSourceAlpha provides alpha, content = content)
}

/** Shelves of bright covers between rows of words, as the glass meets on a real page. */
@Composable
private fun BusyPage(title: String, seed: Int, list: LazyListState) {
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            state = list,
            modifier = Modifier.fillMaxSize().immersiveHazeSource().immersiveChromeScroll(),
            contentPadding = PaddingValues(top = immersiveTopContentPadding(), bottom = Immersive.BottomChrome),
        ) {
            item {
                Text(title, style = Immersive.LargeTitle, modifier = Modifier.padding(horizontal = Immersive.Gutter, vertical = 8.dp))
            }
            items(40) { index ->
                if (index % 4 == 1) CoverPair(seed + index) else SongLine(seed + index)
            }
        }
        ImmersiveTopBar(title, list) {
            ImmersiveBarAction(Icons.Rounded.Add, "Add", onClick = {})
            ImmersiveBarAction(Icons.Rounded.Settings, "Settings", onClick = {})
        }
    }
}

@Composable
private fun CoverPair(seed: Int) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = Immersive.Gutter, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        repeat(2) { column ->
            val at = seed * 2 + column
            Column(Modifier.weight(1f)) {
                Box(Modifier.fillMaxWidth().height(168.dp).clip(RoundedCornerShape(14.dp)).generatedCover(at))
                Text(NAMES[at % NAMES.size], style = Immersive.BodyStrong, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
                Text(PEOPLE[at % PEOPLE.size], style = Immersive.Subhead, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun SongLine(seed: Int) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = Immersive.Gutter, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(52.dp).clip(RoundedCornerShape(8.dp)).generatedCover(seed + 3))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(NAMES[(seed * 5 + 2) % NAMES.size], style = Immersive.BodyStrong, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(PEOPLE[(seed * 3 + 1) % PEOPLE.size], style = Immersive.Subhead, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text("${2 + seed % 4}:${10 + seed * 7 % 50}", style = Immersive.Subhead)
    }
}

/** A cover out of two colours, a disc and stripes: straight and curved edges show how the glass bends. */
private fun Modifier.generatedCover(seed: Int): Modifier {
    val (from, to) = PALETTE[seed % PALETTE.size]
    val mark = PALETTE[(seed + 4) % PALETTE.size].first
    return drawBehind {
        drawRect(Brush.linearGradient(listOf(from, to)))
        val stripe = size.width / 9f
        repeat(3) { n ->
            drawRect(mark.copy(alpha = 0.75f), topLeft = Offset(stripe * (1 + n * 2), 0f), size = Size(stripe * 0.6f, size.height))
        }
        drawCircle(Color.White.copy(alpha = 0.85f), radius = size.minDimension * 0.18f, center = Offset(size.width * 0.72f, size.height * 0.62f))
    }
}

internal val PALETTE = listOf(
    Color(0xFFFF5F6D) to Color(0xFFFFC371),
    Color(0xFF2193B0) to Color(0xFF6DD5ED),
    Color(0xFF8E2DE2) to Color(0xFF4A00E0),
    Color(0xFF11998E) to Color(0xFF38EF7D),
    Color(0xFFF7971E) to Color(0xFFFFD200),
    Color(0xFFEE0979) to Color(0xFFFF6A00),
    Color(0xFF1C92D2) to Color(0xFFF2FCFE),
    Color(0xFFDA22FF) to Color(0xFF9733EE),
)

internal val NAMES = listOf(
    "Paper Lanterns", "Harbour Lights", "Slow Orange", "Monsoon Radio", "Glass Garden",
    "Seven Trains", "Violet Hours", "Low Tide Choir", "Copper Moon", "Kites at Noon", "Northern Arcade",
)

internal val PEOPLE = listOf(
    "The Night Kiosk", "Mira Fields", "Tidewater Club", "Orla and the Maps", "Static Palms", "June Avenue", "Little Engines",
)
