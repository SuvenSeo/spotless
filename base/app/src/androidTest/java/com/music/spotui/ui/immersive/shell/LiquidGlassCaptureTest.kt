/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.shell

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.WindowManager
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
import com.music.spotui.data.preferences.Look
import com.music.spotui.data.preferences.LookPref
import com.music.spotui.data.preferences.ThemeMode
import com.music.spotui.data.preferences.ThemeModePref
import com.music.spotui.data.preferences.Transparency
import com.music.spotui.data.preferences.TransparencyPref
import com.music.spotui.di.Graph
import com.music.spotui.ui.components.ProvideWindowSize
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.player.ImmersiveMiniPlayer
import com.music.spotui.ui.immersive.sheets.ImmersiveSheet
import com.music.spotui.ui.immersive.sheets.ImmersiveSheetDivider
import com.music.spotui.ui.immersive.sheets.ImmersiveSheetHeader
import com.music.spotui.ui.immersive.sheets.ImmersiveSheetRow
import com.music.spotui.ui.look.ProvideLook
import com.music.spotui.ui.navigation.Routes
import com.music.spotui.ui.theme.SpotuiTheme
import java.io.File
import java.io.FileOutputStream
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Pictures and recordings of the real floating chrome in Liquid Glass, for looking at: it asserts
 * only that the glass is on. Needs Android 13 or later, for the lens.
 *
 * It runs without the Compose test rule on purpose: the rule drives animations from its own clock,
 * and a screen recording needs them at their real speed. Everything goes to [FOLDER], which belongs
 * to the shell, so the files are still there once the test app has been removed.
 */
@RunWith(AndroidJUnit4::class)
class LiquidGlassCaptureTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app: Context = instrumentation.targetContext.applicationContext
    private val stage = Stage()

    @Test fun picturesDark() = withStage(ThemeMode.DARK) { pictures("dark") }

    @Test fun picturesLight() = withStage(ThemeMode.LIGHT) { pictures("light") }

    @Test fun motionDark() = atRecordingSize { withStage(ThemeMode.DARK) { motion("dark") } }

    @Test fun motionLight() = atRecordingSize { withStage(ThemeMode.LIGHT) { motion("light") } }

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

    private fun withStage(mode: ThemeMode, block: () -> Unit) {
        shell("mkdir -p $FOLDER")
        val cover = coverFile()
        onMain {
            LookPref.set(app, Look.IMMERSIVE)
            TransparencyPref.set(app, Transparency.GLASS)
            ThemeModePref.set(app, mode)
            Graph.currentSongState.updateSongState(cover, SONG, ARTIST, true, 4242, 0, "Colour Study")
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
                shown.setContent { SpotuiTheme { ProvideLook { ProvideWindowSize { CaptureShell(stage, cover) } } } }
            }
            val until = SystemClock.uptimeMillis() + 30_000
            while (stage.mini == null && SystemClock.uptimeMillis() < until) SystemClock.sleep(200)
            assertNotNull("The mini player never appeared", stage.mini)
            // First frames: fonts, the cover, the shaders.
            SystemClock.sleep(5_000)
            assertTrue("Liquid Glass is off on this device", stage.glass)
            block()
        } finally {
            onMain {
                shown.finish()
                ThemeModePref.set(app, ThemeMode.DARK)
            }
            activity = null
            SystemClock.sleep(1_000)
        }
    }

    /** Fewer pixels while recording, same layout: a software GPU keeps up better. */
    private fun atRecordingSize(block: () -> Unit) {
        shell("wm size 720x1560")
        shell("wm density 293")
        SystemClock.sleep(4_000)
        try {
            block()
        } finally {
            shell("wm size reset")
            shell("wm density reset")
            SystemClock.sleep(4_000)
        }
    }

    private fun onMain(block: () -> Unit) = instrumentation.runOnMainSync { block() }

    private fun settle() = SystemClock.sleep(2_500)

    /** The composed frame off the display, GPU shaders included, written by the shell itself. */
    private fun shoot(name: String) {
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

    /** The tab bar lies 8 dp under the mini player, as wide as it: a pill of two tabs, 8 dp, the Search circle. */
    private fun barMiddle(): Float = checkNotNull(stage.mini).bottom + px(8f + BAR_HEIGHT / 2f)
    private fun tabStep(): Float = (checkNotNull(stage.mini).width - px(BAR_HEIGHT + 8f)) / 2f
    private fun homeTab(): Offset = Offset(checkNotNull(stage.mini).left + tabStep() / 2f, barMiddle())
    private fun searchTab(): Offset = Offset(checkNotNull(stage.mini).right - px(BAR_HEIGHT / 2f), barMiddle())

    // The finger.

    private fun tap(at: Offset) = drag(at, at, 60)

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
        const val BAR_HEIGHT = 70f
    }
}

private const val SONG = "Paper Lanterns"
private const val ARTIST = "The Night Kiosk"

/** What the test changes on the screen and reads back from it. */
private class Stage {
    var sheet by mutableStateOf(false)

    /** Home further down its list, without a finger. */
    var scrolled by mutableStateOf(false)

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
            NavHost(nav, startDestination = Routes.Home.route, modifier = Modifier.fillMaxSize()) {
                composable(Routes.Home.route) {
                    val list = rememberLazyListState()
                    val further = with(LocalDensity.current) { 80.dp.roundToPx() }
                    LaunchedEffect(stage.scrolled) { if (stage.scrolled) list.scrollToItem(2, further) }
                    BusyPage("Good evening", 0, list)
                }
                composable(Routes.Library.route) { BusyPage("Library", 5, rememberLazyListState()) }
                composable(Routes.Search.route) { BusyPage("Search", 9, rememberLazyListState()) }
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
        }
    }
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

private val PALETTE = listOf(
    Color(0xFFFF5F6D) to Color(0xFFFFC371),
    Color(0xFF2193B0) to Color(0xFF6DD5ED),
    Color(0xFF8E2DE2) to Color(0xFF4A00E0),
    Color(0xFF11998E) to Color(0xFF38EF7D),
    Color(0xFFF7971E) to Color(0xFFFFD200),
    Color(0xFFEE0979) to Color(0xFFFF6A00),
    Color(0xFF1C92D2) to Color(0xFFF2FCFE),
    Color(0xFFDA22FF) to Color(0xFF9733EE),
)

private val NAMES = listOf(
    "Paper Lanterns", "Harbour Lights", "Slow Orange", "Monsoon Radio", "Glass Garden",
    "Seven Trains", "Violet Hours", "Low Tide Choir", "Copper Moon", "Kites at Noon", "Northern Arcade",
)

private val PEOPLE = listOf(
    "The Night Kiosk", "Mira Fields", "Tidewater Club", "Orla and the Maps", "Static Palms", "June Avenue", "Little Engines",
)
