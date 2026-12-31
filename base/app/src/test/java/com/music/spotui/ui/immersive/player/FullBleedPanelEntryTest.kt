/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.player

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.Looper
import androidx.activity.BackEventCompat
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.click
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.lifecycle.viewmodel.compose.viewModel
import app.myspoti.engine.R
import com.bumptech.glide.Glide
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.RoborazziTaskType
import com.github.takahirom.roborazzi.captureRoboImage
import com.music.spotui.data.entity.LyricLine
import com.music.spotui.data.entity.Lyrics
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.data.preferences.PlayerBackdrop as PlayerGround
import com.music.spotui.data.preferences.PlayerBackdropPref
import com.music.spotui.data.preferences.PlayerStyle
import com.music.spotui.data.preferences.Spotless13LookPref
import com.music.spotui.data.preferences.FluidMotionPref
import com.music.spotui.data.preferences.PlayerStylePref
import com.music.spotui.di.SongPlayer
import com.music.spotui.ui.look.LocalReduceMotion
import com.music.spotui.ui.viewmodel.LyricsViewModel
import java.io.File
import java.time.Duration
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.MutableStateFlow
import com.music.spotui.ui.layout.captureSpotless13
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = app.myspoti.MyspotiApplication::class)
class FullBleedPanelEntryTest {
    @get:Rule val rule = createComposeRule()

    private val title = "Evening Signal"
    private val artist = "Coastline Static"
    private lateinit var back: OnBackPressedDispatcher
    private var transportTaps = 0
    private var nextTaps = 0
    private var sheetCloses = 0
    private val shuffleMode = androidx.compose.runtime.mutableIntStateOf(0)
    private val repeatMode = androidx.compose.runtime.mutableIntStateOf(ImmersiveRepeat.OFF)
    private val seeks = mutableListOf<Long>()
    private val occurrence = androidx.compose.runtime.mutableStateOf("first")
    private lateinit var lyricsFixture: LyricsViewModel
    private lateinit var lyricState: MutableStateFlow<LyricsViewModel.State>
    private var savedQueue: SongPlayer.EngineQueue? = null
    private val queueState get() = SongPlayer.engineQueue as MutableState<SongPlayer.EngineQueue>

    @After fun restoreQueue() {
        savedQueue?.let { queueState.value = it }
        PlayerStylePref.set(RuntimeEnvironment.getApplication(), PlayerStyle.ORIGINAL)
    }

    private fun show(
        reduce: Boolean, screenshots: Boolean = false, buffering: Boolean = false,
        requested: Boolean = false, touchShield: Boolean = false, longQueue: Boolean = false, longLyrics: Boolean = false, initialShot: String = "closed", darkArtwork: Boolean = false,
        fontScale: Float? = null, previewArt: Boolean = false,
        previewLyricsSynced: Boolean = false, adPlaying: Boolean = false,
    ) {
        PlayerStylePref.set(RuntimeEnvironment.getApplication(), PlayerStyle.FULL_BLEED)
        val cover = if (screenshots || previewArt) testSleeve(darkArtwork) else ""
        savedQueue = queueState.value
        val fixture = (listOf(title, "After the Rain", "Small Hours", "Quiet Coast", "Lights Across the Bay") + if (longQueue) (1..24).map { "Extra song $it" } else emptyList()).mapIndexed { i, name ->
            SongsModel(i + 1, name, "Blue Hour", artist, cover, "local:fixture-$i")
        }
        queueState.value = SongPlayer.EngineQueue(
            current = fixture.first(),
            queued = fixture.drop(1).map { SongPlayer.QueueItem(it, it.url, it.id.toString(), SongPlayer.LOCAL) },
        )
        rule.mainClock.autoAdvance = false
        rule.setContent {
            back = checkNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
            val lyricsVm: LyricsViewModel = viewModel()
            // Populate the real lyric panel's view model with made-up lines. No network or account.
            remember(lyricsVm) {
                lyricsFixture = lyricsVm
                lyricState = lyricsVm.state as MutableStateFlow<LyricsViewModel.State>
                lyricState.value = LyricsViewModel.State.Loaded(
                    Lyrics(
                        listOf(
                            LyricLine(0, "A little light across the water"),
                            LyricLine(4_000, "We let the evening lead us home"),
                            LyricLine(8_000, "The city fades into the harbor"),
                            LyricLine(12_000, "And every window glows alone"),
                            LyricLine(16_000, "Leave a signal in the silence"),
                            LyricLine(20_000, "Let it carry through the blue"),
                        ) + if (longLyrics) (1..24).map { LyricLine(20_000L + it * 4_000, "Verse continuation $it") } else emptyList(),
                        synced = previewLyricsSynced,
                        language = "en",
                    ),
                )
            }
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalReduceMotion provides reduce,
                LocalDensity provides (fontScale?.let { Density(density.density, it) } ?: density),
            ) {
                // The exact entry the music overlay renders, with deterministic track metadata.
                ImmersivePlayer(
                    state = ImmersivePlayerState(
                        title = title,
                        artist = artist,
                        occurrenceKey = occurrence.value,
                        coverUrl = cover,
                        playing = false,
                        adPlaying = adPlaying,
                        buffering = buffering,
                        playbackRequested = requested,
                        positionMs = { 15_000L },
                        durationMs = 180_000L,
                        shuffle = shuffleMode.intValue == 1,
                        smart = shuffleMode.intValue == 2,
                        repeatMode = repeatMode.intValue,
                        liked = false,
                    ),
                    actions = ImmersivePlayerActions(
                        playPause = { transportTaps++ }, close = { sheetCloses++ }, seekTo = { seeks.add(it); Unit },
                        next = { nextTaps++ },
                        toggleShuffle = { shuffleMode.intValue = (shuffleMode.intValue + 1) % 3 },
                        cycleRepeat = { repeatMode.intValue = (repeatMode.intValue + 1) % 4 },
                    ),
                    modifier = Modifier.fillMaxSize().then(if (touchShield) Modifier.playerTouchShield() else Modifier),
                )
            }
        }
        draw(600)
        if (screenshots) {
            if (darkArtwork) awaitDarkSleeve() else awaitSharpSleeve()
            shot(initialShot)
        }
    }

    // Same real player entry and local, synthetic sharp/soft colour fixture on both revisions.
    // Export only on explicit request; never replace the golden screenshot references.
    private fun widePreview(name: String) {
        val looper = shadowOf(Looper.getMainLooper())
        repeat(50) {
            looper.idleFor(Duration.ofMillis(24))
            rule.mainClock.advanceTimeByFrame()
            Thread.sleep(10)
        }
        rule.waitForIdle()
        val capture = rule.onRoot().captureToImage()
        val pixels = capture.toPixelMap()
        val y0 = capture.height / 12
        val y1 = capture.height / 2
        val x1 = if (name == "portrait") capture.width else capture.width / 2
        var peach = 0
        for (y in y0 until y1 step 6) for (x in 0 until x1 step 6) {
            val c = pixels[x, y]
            if (c.red > .90f && c.green in .65f..0.85f && c.blue in .45f..0.65f) peach++
        }
        assertTrue("Fixture artwork must decode, not just the placeholder: $peach", peach >= 12)
        if (System.getenv("SPOTLESS_PREVIEW_EXPORT") == "1") {
            val out = File("build/reports/spotless-16-0-1-preview").apply { mkdirs() }
            rule.onRoot().captureRoboImage(File(out, "$name.png").path,
                roborazziOptions = RoborazziOptions(taskType = RoborazziTaskType.Record))
        }
    }

    @Test @Config(qualifiers = "w891dp-h411dp-land-xhdpi")
    fun wideNativePreview() {
        show(reduce = false, previewArt = true)
        widePreview("landscape")
    }

    @Test @Config(qualifiers = "w891dp-h411dp-land-xhdpi")
    fun spotless13FullBleedUsesTheWideSleeveAndKeepsTransportReachable() {
        val app = RuntimeEnvironment.getApplication()
        val old = Spotless13LookPref.on
        try {
            Spotless13LookPref.set(app, true)
            show(reduce = false, previewArt = true)
            rule.onNodeWithTag("wideFullBleedSleeve").assertIsDisplayed()
            control(R.string.immersive_player_play).assertIsDisplayed()
            widePreview("legacy-full-bleed-landscape")
            control(R.string.immersive_player_play).performTouchInput { click() }
            assertEquals(1, transportTaps)
        } finally {
            Spotless13LookPref.set(app, old)
        }
    }

    @Test @Config(qualifiers = "w891dp-h411dp-land-xhdpi")
    fun cinematicLyricsNativePreview() {
        show(reduce = false, previewArt = true, previewLyricsSynced = true)
        val fullSleeve = rule.onNodeWithTag("wideFullBleedSleeve").assertIsDisplayed().bounds()
        control(R.string.immersive_player_lyrics).performTouchInput { click() }
        draw(650)
        val art = rule.onNodeWithTag("wideFullBleedSleeve").assertIsDisplayed().bounds()
        val lyrics = rule.onNodeWithTag("wideLyrics").assertIsDisplayed().bounds()
        val play = control(R.string.immersive_player_play).assertIsDisplayed().bounds()
        assertTrue("Artwork remains square and shrinks into the listening rail", kotlin.math.abs(art.width - art.height) <= 1.5f
            && art.width < fullSleeve.width - 16 && art.right < lyrics.left)
        assertTrue("The visible transport is below the sleeve and outside the lyrics", play.top > art.bottom && play.right < lyrics.left)
        widePreview("landscape-lyrics")
        control(R.string.immersive_player_play).performTouchInput { click() }
        assertEquals(1, transportTaps)
    }

    @Test @Config(qualifiers = "w891dp-h411dp-land-xhdpi")
    fun cinematicPredictiveBackMovesTheSamePaneAndCancellationRestoresIt() = withPanelFixture(true, false) {
        control(R.string.immersive_player_lyrics).performTouchInput { click() }
        draw(760)
        val lyrics = rule.onNodeWithTag("wideLyrics").assertIsDisplayed()
        val original = lyrics.bounds().top
        val startNode = lyrics.fetchSemanticsNode().id
        val play = control(R.string.immersive_player_play).bounds()
        startBackPeek()
        assertTrue("Predictive Back moves the right panel without remeasuring it", lyrics.bounds().top > original + 5f)
        assertEquals(startNode, lyrics.fetchSemanticsNode().id)
        assertEquals(play, control(R.string.immersive_player_play).bounds())
        rule.runOnUiThread { back.dispatchOnBackCancelled() }
        draw(760)
        assertEquals(startNode, lyrics.fetchSemanticsNode().id)
        assertEquals(original, lyrics.bounds().top, 1f)
        startBackPeek()
        rule.runOnUiThread { back.onBackPressed() }
        draw(760)
        lyrics.assertDoesNotExist()
        control(R.string.immersive_player_play).assertIsDisplayed()
    }

    @Test @Config(qualifiers = "w891dp-h411dp-land-xhdpi")
    fun aTapOnTheWideSleevePutsTheControlsAwayAndBack() {
        show(reduce = true)
        rule.onNodeWithTag("wideFullBleedSleeve").performTouchInput { click() }
        draw(400)
        control(R.string.immersive_player_play).performTouchInput { click() }
        draw(400)
        assertEquals("A control out of sight is not pressed", 0, transportTaps)
        control(R.string.immersive_player_play).assertIsDisplayed().performTouchInput { click() }
        assertEquals(1, transportTaps)
    }

    @Test @Config(qualifiers = "w740dp-h320dp-land-xhdpi")
    fun cinematicShortAndLargeTextKeepAccessibleTouchAndKeyboardTransport() {
        show(reduce = true, fontScale = 1.7f)
        val seek = rule.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress), useUnmergedTree = true)
        seek.performSemanticsAction(SemanticsActions.SetProgress) { set -> assertTrue(set(.5f)) }
        assertTrue("accessibility seek updates the existing player callback", seeks.single() in 89_500L..90_500L)
        control(R.string.immersive_player_queue).performTouchInput { click() }
        draw(600)
        rule.onNodeWithTag("wideQueue").assertIsDisplayed()
        val next = control(R.string.immersive_player_next).assertIsDisplayed()
        next.performSemanticsAction(SemanticsActions.RequestFocus)
        next.performKeyInput { keyDown(Key.Enter); keyUp(Key.Enter) }
        assertEquals(1, nextTaps)
        control(R.string.immersive_player_play).assertIsDisplayed().performTouchInput { click() }
        assertEquals(1, transportTaps)
    }

    @Test @Config(qualifiers = "w590dp-h295dp-land-xhdpi")
    fun minimumTheaterWidthReservesTheFullTransportTargetAtScaledType() {
        show(reduce = false, fontScale = 1.25f)
        control(R.string.immersive_player_lyrics).performTouchInput { click() }
        val target = control(R.string.immersive_player_play)
        repeat(4) {
            draw(if (it < 3) 16 else 450)
            val play = target.assertIsDisplayed().bounds()
            val footer = control(R.string.immersive_player_lyrics_close).bounds()
            assertTrue("The 52dp target must not clip, including at the start of panel entry", play.height >= 101f)
            assertTrue("Transport sits above the separate fixed footer", play.bottom <= footer.top + 1f)
        }
        target.performTouchInput { click() }
        assertEquals(1, transportTaps)
    }

    @Test @Config(qualifiers = "w891dp-h411dp-land-xhdpi")
    fun advertisementSkipsTheCinematicLayout() {
        show(reduce = true, adPlaying = true)
        rule.onNodeWithText(RuntimeEnvironment.getApplication().getString(R.string.immersive_player_ad)).assertIsDisplayed()
        rule.onNodeWithText(RuntimeEnvironment.getApplication().getString(R.string.immersive_shell_now_playing)).assertDoesNotExist()
        control(R.string.immersive_player_play).assertIsDisplayed()
    }

    @Test fun cinemaWashPreservesTextContrastForBrightAndDarkSleeves() {
        val highlights = listOf(
            androidx.compose.ui.graphics.Color.White, androidx.compose.ui.graphics.Color.Yellow,
            androidx.compose.ui.graphics.Color.Black, androidx.compose.ui.graphics.Color.Blue,
        )
        for (art in highlights) {
            val dark = cinematicWashColor(androidx.compose.ui.graphics.Color(0xFF171522), art, .52f, false)
            val light = cinematicWashColor(androidx.compose.ui.graphics.Color(0xFFF3EEF3), art, .52f, true)
            assertTrue(dark.luminance() <= .13f)
            assertTrue(light.luminance() >= .62f)
        }
    }

    @Test @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun portraitNativePreview() {
        show(reduce = false, previewArt = true)
        widePreview("portrait")
    }

    @Test @Config(qualifiers = "w891dp-h411dp-land-xhdpi")
    fun wideSleeveIsSquareAndTransportAndCreditsAreSeparate() {
        show(reduce = true)
        val art = rule.onNodeWithTag("wideFullBleedSleeve").assertIsDisplayed().bounds()
        val credits = rule.onNodeWithTag("wideFullBleedCredits").assertIsDisplayed().bounds()
        assertTrue(kotlin.math.abs(art.width - art.height) <= 1.5f)
        assertTrue(credits.left >= art.right)
        control(R.string.immersive_player_play).assertIsDisplayed().performClick()
        assertEquals(1, transportTaps)
    }

    @Test fun slowSwipeScrollsTheInlineQueueThroughThePlayerTouchShield() {
        show(reduce = true, touchShield = true, longQueue = true)
        rule.onNodeWithContentDescription(RuntimeEnvironment.getApplication().getString(R.string.immersive_player_queue)).performClick()
        draw(500)
        val queueScroll = rule.onNode(
            hasAnyAncestor(hasTestTag("fullBleedInlineQueue")) and
                SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange),
            useUnmergedTree = true,
        )
        fun position() = queueScroll.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()
        assertEquals(0f, position(), 0.001f)
        queueScroll.performTouchInput {
            down(Offset(width * .45f, height * .78f))
            repeat(36) { moveBy(Offset(0f, -9f)) }
            up()
        }
        draw(500)
        val after = position()
        assertTrue("A slow body swipe must scroll the queue, not be consumed by the player: $after", after > 0.2f)
        queueScroll.performTouchInput {
            down(Offset(width * .45f, height * .22f))
            repeat(26) { moveBy(Offset(0f, 9f)) }
            up()
        }
        draw(500)
        assertTrue("A downward swipe scrolls back toward the top without dismissing", position() < after)
        assertEquals(0, sheetCloses)
    }

    @Test fun firstSlowSwipeScrollsInlineLyricsWhileOpeningAndDoesNotDismissPlayer() {
        show(reduce = false, touchShield = true, longLyrics = true)
        control(R.string.immersive_player_lyrics).performClick()
        draw(180)
        val lyricsTag = hasTestTag("fullBleedInlineLyrics")
        val scroll = rule.onNode(
            (lyricsTag or hasAnyAncestor(lyricsTag)) and
                SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange),
            useUnmergedTree = true,
        )
        fun position() = scroll.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()
        assertEquals(0f, position(), 0.001f)
        scroll.performTouchInput {
            down(Offset(width * .45f, height * .78f))
            repeat(36) { moveBy(Offset(0f, -9f)) }
            up()
        }
        draw(100)
        val after = position()
        assertTrue("The first slow swipe should scroll the already loaded lyric lines: $after", after > 0.2f)
        scroll.performTouchInput {
            down(Offset(width * .45f, height * .22f))
            repeat(26) { moveBy(Offset(0f, 9f)) }
            up()
        }
        draw(100)
        assertTrue("Pulling down should scroll lyrics back toward the top", position() < after)
        assertEquals(0, sheetCloses)
    }

    @Test fun lateLyricsForTheSameTrackKeepTheManualReadingPosition() {
        show(reduce = true, touchShield = true, longLyrics = true)
        control(R.string.immersive_player_lyrics).performClick()
        draw(500)
        val panel = hasTestTag("fullBleedInlineLyrics")
        val scroll = rule.onNode(
            (panel or hasAnyAncestor(panel)) and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange),
            useUnmergedTree = true,
        )
        fun position() = scroll.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()
        scroll.performTouchInput {
            down(Offset(width * .45f, height * .78f))
            repeat(36) { moveBy(Offset(0f, -9f)) }
            up()
        }
        draw(1_500)
        val before = position()
        assertTrue("The user scrolled first", before > 0.2f)
        rule.runOnIdle {
            val loaded = lyricState.value as LyricsViewModel.State.Loaded
            lyricState.value = loaded.copy(lyrics = loaded.lyrics.copy(provider = "Final answer"))
        }
        draw(500)
        assertEquals("A replacement for the same song must not rewind the lyrics", before, position(), .01f)
    }

    private fun testSleeve(dark: Boolean = false): String {
        val app = RuntimeEnvironment.getApplication()
        val file = File(app.cacheDir, "inline-panel-synthetic-sleeve-$dark.png")
        val image = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(image)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        if (dark) {
            canvas.drawColor(android.graphics.Color.BLACK)
            paint.color = android.graphics.Color.WHITE
            paint.strokeWidth = 7f
            paint.style = Paint.Style.STROKE
            listOf(15f, 256f, 497f).forEach { canvas.drawCircle(it, 236f, 84f, paint) }
        } else {
            paint.shader = LinearGradient(0f, 0f, 512f, 512f, 0xff8a3559.toInt(), 0xff101a3f.toInt(), Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, 512f, 512f, paint)
            paint.shader = null
            paint.color = 0xffffbe8e.toInt()
            canvas.drawCircle(312f, 222f, 102f, paint)
            paint.color = 0xff182644.toInt()
            canvas.drawRect(0f, 272f, 512f, 512f, paint)
        }
        file.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }

        val url = "file://${file.absolutePath}"
        val drawable = Glide.with(app).asDrawable()
        val worker = Thread {
            runCatching { drawable.load(url).override(2048, 2048).submit().get(8, TimeUnit.SECONDS) }
        }.apply { start() }
        val looper = shadowOf(Looper.getMainLooper())
        val deadline = System.currentTimeMillis() + 9_000
        while (worker.isAlive && System.currentTimeMillis() < deadline) {
            looper.idle()
            Thread.sleep(2)
        }
        return url
    }

    /**
     * The test clock does not finish Glide's background decode. Wait for the fixture's peach sun
     * in the sharp part of the actual rendered sleeve, not for an arbitrary Compose delay.
     */
    private fun awaitSharpSleeve() {
        val looper = shadowOf(Looper.getMainLooper())
        repeat(24) {
            val frame = rule.onRoot().captureToImage()
            val sun = frame.toPixelMap(
                startX = (frame.width * 0.57f).toInt(),
                startY = (frame.height * 0.25f).toInt(),
                width = 1,
                height = 1,
            )[0, 0]
            if (sun.red > 0.90f && sun.green in 0.65f..0.85f && sun.blue in 0.45f..0.65f) return
            repeat(6) {
                Thread.sleep(10)
                looper.idleFor(Duration.ofMillis(24))
                rule.mainClock.advanceTimeByFrame()
            }
        }
        error("The test sleeve did not reach the closed Full Bleed frame")
    }

    private fun awaitDarkSleeve() {
        val looper = shadowOf(Looper.getMainLooper())
        repeat(32) {
            val frame = rule.onRoot().captureToImage()
            val sample = frame.toPixelMap(startX = frame.width / 2, width = 1)
            // A bright stroke near the middle confirms it did not merely draw a black placeholder.
            val hasArt = (frame.height / 7 until frame.height * 2 / 5).any { sample[0, it].red > 0.8f }
            val join = sample[0, (frame.height * 0.595f).toInt()]
            if (hasArt && join.red < 0.065f && join.green < 0.065f && join.blue < 0.065f) return
            repeat(6) {
                Thread.sleep(10)
                looper.idleFor(Duration.ofMillis(24))
                rule.mainClock.advanceTimeByFrame()
            }
        }
        error("The cover did not retain its near-black edge at the artwork/frost join")
    }

    @Test fun blackArtAndControlsShareOneDarkBackgroundInBothModes() {
        show(reduce = false, screenshots = true, initialShot = "dark-default", darkArtwork = true)
        draw(650)
        awaitDarkSleeve()
        shot("dark-extended")
    }

    private fun shot(name: String) {
        // The first frame after the player opens depends on work off the main thread (the
        // artwork's colours) that may or may not have landed: it is kept for review, not compared.
        // Every later frame is compared with its reference.
        val firstFrame = name == "closed" || name == "dark-default"
        val node = rule.onRoot()
        if (firstFrame) node.captureRoboImage("src/test/screenshots/full-bleed-inline-$name.png", roborazziOptions = RoborazziOptions(taskType = RoborazziTaskType.Record))
        else node.captureRoboImage("src/test/screenshots/full-bleed-inline-$name.png")
    }

    private fun draw(ms: Long) {
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(ms)
        rule.onRoot().captureToImage()
    }

    private fun control(id: Int) =
        rule.onNodeWithContentDescription(RuntimeEnvironment.getApplication().getString(id))

    private fun SemanticsNodeInteraction.bounds(): Rect = fetchSemanticsNode().boundsInRoot

    private fun exercise(open: Int, close: Int, panelTag: String, motionMs: Long, screenshot: String? = null) {
        // The queue legitimately repeats the playing title in one of its own rows.
        val titleNode = rule.onNodeWithTag("fullBleedTitleHeader")
        val transport = control(R.string.immersive_player_play)
        val oldTitleTop = titleNode.bounds().top
        val oldTransport = transport.bounds()
        val panel = rule.onNodeWithTag(panelTag)
        panel.assertDoesNotExist()

        control(open).performClick()
        if (screenshot != null) {
            draw(150)
            shot("$screenshot-transition")
        }
        draw(motionMs)
        if (screenshot != null) shot(screenshot)
        val header = titleNode.bounds()
        val middle = panel.bounds()
        panel.assertIsDisplayed()
        assertTrue("now-playing title must collapse into the top of the same player", header.top < oldTitleTop)
        assertTrue("the panel goes below the song credit", middle.top >= header.bottom)
        assertTrue("the panel must not cover playback controls", middle.bottom <= oldTransport.top + 1f)
        assertEquals("transport must retain its position", oldTransport.top, transport.bounds().top, 1f)
        val taps = transportTaps
        transport.performClick()
        assertEquals(taps + 1, transportTaps)

        control(close).performClick()
        draw(motionMs)
        panel.assertDoesNotExist()
        assertEquals("title must return to its closed sleeve position", oldTitleTop, titleNode.bounds().top, 1f)
        // A physical press shrinks the glyph about its center, independently of panel motion.
        // Check its anchor immediately, then check the unscaled bounds after the press spring.
        val returningTransport = transport.bounds()
        assertEquals("transport horizontal anchor must not move", oldTransport.center.x, returningTransport.center.x, 1f)
        assertEquals("transport vertical anchor must not move", oldTransport.center.y, returningTransport.center.y, 1f)
        draw(500)
        assertEquals("settled transport top must not move", oldTransport.top, transport.bounds().top, 1f)
        assertEquals("settled transport bottom must not move", oldTransport.bottom, transport.bounds().bottom, 1f)
    }

    @Test fun spotless13HonorsFullBleedWhileOriginalStillUsesItsLegacyMeshAndQueue() {
        val app = RuntimeEnvironment.getApplication()
        val previousBackdrop = PlayerBackdropPref.style
        val previousLook = Spotless13LookPref.on
        try {
            Spotless13LookPref.set(app, false)
            PlayerBackdropPref.setStyle(app, PlayerGround.COVER)
            show(reduce = true, touchShield = true, previewArt = true)
            rule.onNodeWithTag("fullBleedTitleHeader").assertIsDisplayed()

            rule.runOnUiThread { Spotless13LookPref.set(app, true) }
            draw(600)
            rule.onNodeWithTag("fullBleedTitleHeader").assertIsDisplayed()
            assertEquals(PlayerStyle.FULL_BLEED, PlayerStylePref.style)
            assertEquals(PlayerGround.COVER, PlayerBackdropPref.style)
            if (System.getenv("SPOTLESS13_CAPTURE") == "true") awaitSharpSleeve()
            rule.captureSpotless13("player-13-full-bleed")

            // Before testing the existing retro player, choose Original explicitly.
            rule.runOnUiThread { PlayerStylePref.set(app, PlayerStyle.ORIGINAL) }
            draw(600)
            rule.onNodeWithTag("fullBleedTitleHeader").assertDoesNotExist()
            rule.onNodeWithText(title).assertIsDisplayed()
            assertEquals(PlayerGround.MESH, immersivePlayerBackdrop)
            rule.captureSpotless13("player-13")

            control(R.string.immersive_player_queue).performClick()
            draw(600)
            rule.onNodeWithText(app.getString(R.string.next_in_queue)).assertIsDisplayed()
            rule.onNodeWithText(app.getString(R.string.edition_queue_your_queue)).assertDoesNotExist()
            val actions = rule.onNodeWithText("After the Rain").fetchSemanticsNode()
                .config.getOrNull(SemanticsActions.CustomActions).orEmpty().map { it.label }
            assertTrue(app.getString(R.string.immersive_queue_remove) in actions)
            rule.runOnUiThread { back.onBackPressed() }
            draw(600)
            control(R.string.immersive_player_lyrics).performClick()
            draw(600)
            control(R.string.immersive_player_lyrics_close).assertIsDisplayed()
            rule.runOnUiThread { back.onBackPressed() }
            draw(600)

            rule.runOnUiThread { PlayerStylePref.set(app, PlayerStyle.FULL_BLEED) }
            draw(600)
            rule.onNodeWithTag("fullBleedTitleHeader").assertIsDisplayed()
            control(R.string.immersive_player_queue).performClick()
            draw(600)
            rule.onNodeWithTag("fullBleedInlineQueue").assertIsDisplayed()
            rule.runOnUiThread { back.onBackPressed() }
            draw(600)
            assertTrue(Spotless13LookPref.on)

            rule.runOnUiThread { Spotless13LookPref.set(app, false) }
            draw(600)
            rule.onNodeWithTag("fullBleedTitleHeader").assertIsDisplayed()
            assertEquals(PlayerGround.COVER, immersivePlayerBackdrop)
            rule.captureSpotless13("player-current")
            assertEquals(0, sheetCloses)
            assertEquals(0, transportTaps)
            assertTrue(seeks.isEmpty())
        } finally {
            Spotless13LookPref.set(app, previousLook)
            PlayerBackdropPref.setStyle(app, previousBackdrop)
        }
    }

    @Test fun fullBleedFooterIsEvenlySpacedAndMovesPlaybackModesIntoQueue() {
        show(reduce = true)
        val ctx = RuntimeEnvironment.getApplication()
        val lyrics = control(R.string.immersive_player_lyrics).bounds()
        val output = control(R.string.fullbleed_audio_output).bounds()
        val queue = control(R.string.immersive_player_queue)
        val queueBounds = queue.bounds()
        assertEquals(output.center.x - lyrics.center.x, queueBounds.center.x - output.center.x, 1f)

        val shuffle = control(R.string.immersive_queue_shuffle)
        val repeat = control(R.string.immersive_queue_repeat)
        shuffle.assertDoesNotExist()
        repeat.assertDoesNotExist()
        queue.performClick()
        draw(64)
        rule.onNodeWithTag("fullBleedInlineQueue").assertIsDisplayed()

        shuffle.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription,
            ctx.getString(R.string.immersive_player_shuffle_off)))
        shuffle.performClick()
        draw(64)
        shuffle.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription,
            ctx.getString(R.string.immersive_player_shuffle_on)))
        shuffle.performClick()
        draw(64)
        shuffle.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription,
            ctx.getString(R.string.smart_shuffle_title)))

        repeat.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription,
            ctx.getString(R.string.immersive_player_repeat_off)))
        repeat.performClick()
        draw(64)
        repeat.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription,
            ctx.getString(R.string.immersive_player_repeat_all)))
        repeat.performClick()
        draw(64)
        repeat.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription,
            ctx.getString(R.string.immersive_player_repeat_one)))
        control(R.string.immersive_player_queue_close).performClick()
        draw(64)
        rule.onNodeWithTag("fullBleedInlineQueue").assertDoesNotExist()
    }

    @Test fun footerLyricsAndQueueEachOpenInlineAndReturn() {
        show(reduce = false, screenshots = true)
        exercise(R.string.immersive_player_lyrics, R.string.immersive_player_lyrics_close, "fullBleedInlineLyrics", 600, "lyrics")
        exercise(R.string.immersive_player_queue, R.string.immersive_player_queue_close, "fullBleedInlineQueue", 600, "queue")
        shot("returned")
    }

    @Test fun footerLyricsAndQueueRemainInlineWithReducedMotion() {
        show(reduce = true)
        exercise(R.string.immersive_player_lyrics, R.string.immersive_player_lyrics_close, "fullBleedInlineLyrics", 64)
        exercise(R.string.immersive_player_queue, R.string.immersive_player_queue_close, "fullBleedInlineQueue", 64)
    }
    @Test fun fluidScrubPreviewsWithoutSeekingAndIgnoresCancelledTouches() {
        val app = RuntimeEnvironment.getApplication()
        val was = FluidMotionPref.on
        try {
            FluidMotionPref.set(app, true)
            show(reduce = false)
            val slider = control(R.string.playback_seek_description)
            val hint = rule.onNodeWithTag("spotless_scrub_hint", useUnmergedTree = true)
            hint.assertDoesNotExist()
            slider.performTouchInput {
                down(center)
                moveTo(center + Offset(width * .35f, 0f))
            }
            draw(250)
            hint.assertIsDisplayed()
            assertTrue("preview must be silent until UP", seeks.isEmpty())
            slider.performTouchInput { cancel() }
            draw(550)
            hint.assertDoesNotExist()
            assertTrue("a cancelled scrub must not seek", seeks.isEmpty())
            slider.performTouchInput {
                down(center)
                moveTo(center + Offset(width * .25f, 0f))
                up()
            }
            assertTrue(seeks.single() in 134_500L..135_500L)
        } finally {
            FluidMotionPref.set(app, was)
        }
    }

    @Test fun fluidPanelReversalKeepsTransportAnchoredAndOnePanel() {
        val app = RuntimeEnvironment.getApplication()
        val was = FluidMotionPref.on
        try {
            FluidMotionPref.set(app, true)
            show(reduce = false, touchShield = true)
            val transport = control(R.string.immersive_player_play)
            val anchor = transport.bounds().center
            control(R.string.immersive_player_lyrics).performClick()
            draw(145)
            control(R.string.immersive_player_queue).performClick()
            draw(100)
            control(R.string.immersive_player_lyrics).performClick()
            draw(700)
            rule.onNodeWithTag("fullBleedInlineQueue").assertDoesNotExist()
            rule.onNodeWithTag("fullBleedInlineLyrics").assertIsDisplayed()
            assertEquals(anchor, transport.bounds().center)
            control(R.string.immersive_player_return).performClick()
            draw(700)
            rule.onNodeWithTag("fullBleedInlineLyrics").assertDoesNotExist()
            assertEquals(anchor, transport.bounds().center)
            assertEquals(0, sheetCloses)
            assertEquals(0, transportTaps)
        } finally {
            FluidMotionPref.set(app, was)
        }
    }

    @Test fun scrubIgnoresVerticalGestureAndCommitsATap() {
        show(reduce = true)
        val slider = control(R.string.playback_seek_description)
        slider.performTouchInput {
            down(center)
            moveTo(center + Offset(height * 0.2f, height * 1.5f))
            up()
        }
        assertTrue("A vertical drag must not seek", seeks.isEmpty())
        slider.performTouchInput {
            down(center)
            moveTo(center + Offset(height * 1.1f, height.toFloat()))
            up()
        }
        assertTrue("A nearly diagonal drag must not seek", seeks.isEmpty())
        slider.performTouchInput { down(center); up() }
        assertEquals(1, seeks.size)
        assertTrue(seeks.single() in 89_500L..90_500L)
        slider.performTouchInput {
            down(center)
            moveTo(center + Offset(width * 0.25f, 0f))
            up()
        }
        assertEquals(2, seeks.size)
        assertTrue(seeks.last() in 134_500L..135_500L)
    }

    @Test fun releasingAScrubAfterTheSameSongStartsAgainDoesNotSeekIt() {
        show(reduce = true)
        val slider = control(R.string.playback_seek_description)
        slider.performTouchInput {
            down(center)
            moveTo(center + Offset(width * .25f, 0f))
        }
        rule.runOnIdle { occurrence.value = "second" }
        draw(64)
        slider.performTouchInput { up() }
        assertTrue(seeks.isEmpty())
        slider.performTouchInput { down(center); up() }
        assertEquals(1, seeks.size)
    }

    @Test fun pendingPlaybackCanBePausedThroughRealTransport() {
        show(reduce = true, buffering = true, requested = true)
        control(R.string.immersive_player_pause).assert(hasClickAction()).performClick()
        assertEquals(1, transportTaps)
    }

    @Test fun queueHasAccessibleActionsAndTopHandleReturnsToPlayer() {
        show(reduce = true)
        control(R.string.immersive_player_queue).performClick()
        draw(64)
        val labels = rule.onNodeWithText("Small Hours").fetchSemanticsNode().config
            .getOrNull(SemanticsActions.CustomActions).orEmpty().map { it.label }
        val app = RuntimeEnvironment.getApplication()
        assertTrue(app.getString(R.string.immersive_queue_remove) in labels)
        assertTrue(app.getString(R.string.immersive_queue_play_next) in labels)
        assertTrue(app.getString(R.string.immersive_queue_move_earlier) in labels)
        assertTrue(app.getString(R.string.immersive_queue_move_later) in labels)
        control(R.string.immersive_player_return).performClick()
        draw(64)
        rule.onNodeWithTag("fullBleedInlineQueue").assertDoesNotExist()
        assertEquals(0, sheetCloses)
        control(R.string.immersive_player_dismiss).performClick()
        assertEquals(1, sheetCloses)
    }


    private inline fun withPanelFixture(
        fluid: Boolean, reduce: Boolean, fontScale: Float? = null, test: () -> Unit,
    ) {
        val app = RuntimeEnvironment.getApplication()
        val was = FluidMotionPref.on
        try {
            FluidMotionPref.set(app, fluid)
            show(reduce, touchShield = true, longQueue = true, longLyrics = true, fontScale = fontScale)
            test()
            assertEquals("Panel navigation must not dismiss the player", 0, sheetCloses)
            assertEquals("Panel navigation must not trigger playback", 0, transportTaps)
        } finally {
            FluidMotionPref.set(app, was)
        }
    }

    private fun startBackPeek() {
        fun event(p: Float) = BackEventCompat(240f * p, 500f, p, BackEventCompat.EDGE_LEFT)
        rule.runOnUiThread { back.dispatchOnBackStarted(event(0f)) }
        rule.mainClock.advanceTimeByFrame()
        for (p in listOf(.18f, .57f, .86f)) {
            rule.runOnUiThread { back.dispatchOnBackProgressed(event(p)) }
            draw(56)
        }
    }

    @Test fun interruptedBackCannotHoldTheNextPaneOrCloseAReopenedPane() = withPanelFixture(true, false) {
        val header = rule.onNodeWithTag("fullBleedTitleHeader")
        val lyrics = rule.onNodeWithTag("fullBleedInlineLyrics")
        control(R.string.immersive_player_lyrics).performClick()
        draw(700)
        val open = header.bounds().top
        startBackPeek()
        assertTrue("Back preview must move the sleeve", header.bounds().top > open + 12f)
        control(R.string.immersive_player_queue).performClick()
        draw(700)
        rule.onNodeWithTag("fullBleedInlineQueue").assertIsDisplayed()
        assertEquals("The previous gesture must release the incoming pane", open, header.bounds().top, 1f)
        control(R.string.immersive_player_lyrics).performClick()
        draw(700)
        rule.runOnUiThread { back.onBackPressed() }
        draw(700)
        lyrics.assertIsDisplayed()
        assertEquals(open, header.bounds().top, 1f)
        startBackPeek()
        rule.runOnUiThread { back.dispatchOnBackCancelled() }
        draw(700)
        lyrics.assertIsDisplayed()
        assertEquals("Cancelled Back restores the same header", open, header.bounds().top, 1f)
        startBackPeek()
        rule.runOnUiThread { back.onBackPressed() }
        draw(700)
        lyrics.assertDoesNotExist()
    }

    private fun verifySelectionBack(fluid: Boolean, reduce: Boolean) = withPanelFixture(fluid, reduce) {
        control(R.string.immersive_player_queue).performClick()
        draw(650)
        val panel = rule.onNodeWithTag("fullBleedInlineQueue")
        control(R.string.immersive_queue_select).performClick()
        draw(64)
        control(R.string.immersive_queue_select_done).assertIsDisplayed()
        rule.runOnUiThread { back.onBackPressed() }
        draw(650)
        panel.assertIsDisplayed()
        control(R.string.immersive_queue_select).assertIsDisplayed()
        rule.runOnUiThread { back.onBackPressed() }
        draw(650)
        panel.assertDoesNotExist()
    }

    @Test fun queueBackExitsSelectionBeforeThePane() = verifySelectionBack(false, false)
    @Test fun fluidQueueBackExitsSelectionBeforeThePane() = verifySelectionBack(true, false)
    @Test fun reducedQueueBackExitsSelectionBeforeThePane() = verifySelectionBack(true, true)

    @Test fun outgoingSelectionDoesNotStealBackDuringTheTransition() = withPanelFixture(true, false) {
        val queue = rule.onNodeWithTag("fullBleedInlineQueue")
        val lyrics = rule.onNodeWithTag("fullBleedInlineLyrics")
        control(R.string.immersive_player_lyrics).performClick()
        draw(650)
        rule.runOnUiThread { lyricsFixture.startSelecting(0) }
        draw(80)
        assertTrue(lyricsFixture.selecting.value)
        control(R.string.immersive_player_queue).performClick()
        draw(32)
        assertTrue("Exiting lyrics must release selection immediately", !lyricsFixture.selecting.value)
        rule.runOnUiThread { back.onBackPressed() }
        draw(650)
        queue.assertDoesNotExist()
        lyrics.assertDoesNotExist()
        control(R.string.immersive_player_queue).performClick()
        draw(650)
        control(R.string.immersive_queue_select).performClick()
        draw(80)
        control(R.string.immersive_player_lyrics).performClick()
        draw(32)
        rule.runOnUiThread { back.onBackPressed() }
        draw(650)
        queue.assertDoesNotExist()
        lyrics.assertDoesNotExist()
    }

    @Test @Config(qualifiers = "w320dp-h600dp-xxhdpi")
    fun scaledCreditsStayBetweenArtworkAndTransportDuringRepeatedInterruptions() =
        withPanelFixture(true, false, fontScale = 1.4f) {
            val header = rule.onNodeWithTag("fullBleedTitleHeader")
            val seek = control(R.string.playback_seek_description).bounds()
            val anchor = control(R.string.immersive_player_play).bounds().center
            val start = header.bounds().top
            repeat(4) { step ->
                control(R.string.immersive_player_lyrics).performClick()
                draw(32L + 16L * step)
                assertTrue(header.bounds().bottom <= seek.top + 1f)
                control(R.string.immersive_player_queue).performClick()
                draw(112L - 16L * step)
                assertTrue(header.bounds().bottom <= seek.top + 1f)
                control(R.string.immersive_player_return).performClick()
                draw(48)
                assertEquals(anchor, control(R.string.immersive_player_play).bounds().center)
            }
            draw(750)
            assertEquals(start, header.bounds().top, 1f)
            rule.onNodeWithTag("fullBleedInlineQueue").assertDoesNotExist()
            rule.onNodeWithTag("fullBleedInlineLyrics").assertDoesNotExist()
        }

    @Test @Config(qualifiers = "w253dp-h506dp-xxhdpi")
    fun compactPlayerReservesArtworkAndRoomToScroll() = withPanelFixture(true, false) {
        val root = rule.onRoot().bounds()
        val header = rule.onNodeWithTag("fullBleedTitleHeader").bounds()
        val seek = control(R.string.playback_seek_description).bounds()
        // At rest the credits are positioned exactly at the bottom of the cover. Using
        // this anchor avoids relying on the optional placeholder's image semantics.
        val artHeight = header.top - root.top
        val previous = control(R.string.immersive_player_previous).bounds()
        val next = control(R.string.immersive_player_next).bounds()
        control(R.string.immersive_player_queue).performClick()
        draw(700)
        val queue = rule.onNodeWithTag("fullBleedInlineQueue").bounds()
        println("PANEL-GEOMETRY root=$root artHeight=$artHeight header=$header seek=$seek queue=$queue")
        assertEquals("Next must not be squeezed by Previous and Play", previous.width, next.width, 1f)
        assertTrue("The credit cannot overlap the slider", header.bottom <= seek.top + 1f)
        assertTrue("Avoid a thin strip of cover on compact screens: $artHeight", artHeight >= root.width * .68f)
        assertTrue("The queue must retain room to scroll: $queue", queue.height >= root.width * .45f)
        control(R.string.immersive_player_play).assertIsDisplayed()
        control(R.string.immersive_player_queue_close).assertIsDisplayed()
    }
}
