package com.music.spotui.ui.layout

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Looper
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import com.music.spotui.data.preferences.PlayerStyle
import com.music.spotui.data.preferences.PlayerStylePref
import com.music.spotui.data.preferences.ThemeMode
import com.music.spotui.data.preferences.ThemeModePref
import com.music.spotui.di.Graph
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.components.ImmersiveSearchField
import com.music.spotui.ui.immersive.components.ImmersiveShelfCard
import com.music.spotui.ui.immersive.components.ImmersiveShelfRow
import com.music.spotui.ui.immersive.components.SectionHeader
import com.music.spotui.ui.immersive.pages.ImmersiveGroupRow
import com.music.spotui.ui.immersive.pages.ImmersiveSegmentedControl
import com.music.spotui.ui.immersive.pages.ImmersiveSwitchRow
import com.music.spotui.ui.immersive.player.ImmersivePlayer
import com.music.spotui.ui.immersive.player.ImmersivePlayerActions
import com.music.spotui.ui.immersive.player.ImmersivePlayerState
import com.music.spotui.ui.immersive.player.ImmersiveRepeat
import com.music.spotui.ui.immersive.screens.FrontRowAtmosphere
import com.music.spotui.ui.immersive.screens.FrontRowGlassContinueCard
import com.music.spotui.ui.immersive.screens.FrontRowSession
import com.music.spotui.ui.immersive.screens.HomeFacetsBar
import com.music.spotui.ui.immersive.screens.rememberFrontRowFrost
import com.music.spotui.ui.immersive.shell.ImmersiveFloatingHeader
import com.music.spotui.ui.immersive.shell.LocalImmersiveBackdrop
import com.music.spotui.ui.immersive.shell.LocalImmersiveHaze
import com.music.spotui.ui.immersive.shell.immersiveHazeSource
import com.music.spotui.ui.immersive.shell.rememberImmersiveBackdrop
import com.music.spotui.ui.immersive.shell.rememberImmersiveHazeState
import com.music.spotui.ui.immersive.shell.immersiveHeaderContentPadding
import com.music.spotui.ui.immersive.shell.ImmersiveLargeTitle
import com.music.spotui.ui.immersive.shell.TabBarContent
import com.music.spotui.ui.navigation.Routes
import java.time.Duration
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The Immersive look's reachable surfaces drawn on the computer at phone size with made-up data
 * and no network: Home, Search and Library, and the three players, in both appearances. Run with
 * `./gradlew :app:testDebugUnitTest --tests '*ScreenShotsTest*'`; the images land in
 * app/build/outputs/roborazzi/ as `immersive-<surface>-<dark|light>.png`.
 *
 * The shots are for looking at, not for comparing against a stored golden: dark is the look as it
 * always was, and the light ones are there to catch white-on-white or black-on-black. The players'
 * shots draw a made-up sleeve ([sleeve]) and one of them asserts that it reached the frame
 * ([assertSleeveShown]): Glide decodes off the test's clock, so without [settleCovers] every player
 * shot showed the loading tile (#282828) instead of the artwork and proved nothing.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = Application::class)
class ScreenShotsTest {
    @get:Rule val rule = createComposeRule()

    private val app: Application get() = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        // The players' bridge is built from the graph outside App.onCreate: give it an Application.
        Graph::class.java.getDeclaredField("app").apply { isAccessible = true }.set(Graph, app)
        // The sleeve decoded before anything is drawn, so the players' own requests find it instead
        // of waiting on a thread the test clock never runs.
        warmSleeve(sleeve())
    }

    @After
    fun tearDown() {
        ThemeModePref.set(app, ThemeMode.DARK)
        PlayerStylePref.set(app, PlayerStyle.ORIGINAL)
        com.music.spotui.data.preferences.PlayerBackdropPref.setStyle(
            app, com.music.spotui.data.preferences.PlayerBackdrop.MESH,
        )
    }

    /**
     * Draws [content], lets its covers decode, shoots it to `immersive-<name>.png`, and hands the
     * saved frame's pixels to [check], for the shots that must prove what is in them.
     */
    private fun shoot(
        name: String,
        mode: ThemeMode,
        check: ((Bitmap) -> Unit)? = null,
        content: @Composable () -> Unit,
    ) {
        ThemeModePref.set(app, mode)
        // Nothing idles on its own (the player's clock, the marquee): time is moved by hand.
        rule.mainClock.autoAdvance = false
        rule.setContent(content)
        rule.mainClock.advanceTimeBy(1_000)
        settleCovers()
        val shot = java.io.File("src/test/screenshots/immersive-$name.png")
        rule.onRoot().captureRoboImage(shot)
        // Read back as a stream, not `decodeFile`: that one closes through libcore's IoBridge,
        // which Robolectric cannot reach without `--add-opens java.base/java.io`.
        if (check != null) {
            val frame = java.io.FileInputStream(shot).use { BitmapFactory.decodeStream(it) } ?: error("no frame in $shot")
            check(frame)
        }
    }

    private fun dark(name: String, check: ((Bitmap) -> Unit)? = null, content: @Composable () -> Unit) =
        shoot("$name-dark", ThemeMode.DARK, check, content)

    private fun light(name: String, check: ((Bitmap) -> Unit)? = null, content: @Composable () -> Unit) =
        shoot("$name-light", ThemeMode.LIGHT, check, content)

    /**
     * Glide's work happens off the test's clock: the file is decoded on Glide's own threads and the
     * answer is posted to the main thread's handler, and with `autoAdvance` off nothing here runs
     * either, so the arriving drawable never reached a frame. Idle the looper (real time for the
     * decode, the looper's clock for Glide's crossfade) and step the frame the recomposition needs,
     * then run the animations that the cover started (the Cover ground's dissolve) out to their end.
     */
    private fun settleCovers() {
        val looper = shadowOf(Looper.getMainLooper())
        repeat(40) {
            Thread.sleep(10)
            looper.idleFor(Duration.ofMillis(24))
            rule.mainClock.advanceTimeByFrame()
        }
        rule.mainClock.advanceTimeBy(1_500)
    }

    @Composable
    private fun page(content: @Composable BoxScope.() -> Unit) {
        Box(Modifier.fillMaxSize().background(Immersive.Page), content = content)
    }

    @Composable
    private fun profileDisc() {
        Box(
            Modifier.size(36.dp).clip(CircleShape).background(Immersive.Accent.copy(alpha = 0.24f)),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.Person, contentDescription = null, tint = Immersive.Accent, modifier = Modifier.size(20.dp)) }
    }

    @Composable
    private fun shelf(prefix: String, sampleCover: String? = null) {
        ImmersiveShelfRow {
            items(6) { i ->
                val photo = sampleCover?.let { if (i == 0) it else sleeve() }
                ImmersiveShelfCard("$prefix ${i + 1}", if (sampleCover == null) "M83, Tame Impala" else "Preview library", photo, {})
            }
        }
    }

    @Composable
    private fun homePage() = page {
        Column(Modifier.fillMaxSize()) {
            ImmersiveLargeTitle("Good evening", trailing = { profileDisc() })
            SectionHeader("Made for you", onSeeAll = {})
            shelf("Daily Mix")
            SectionHeader("Recently played")
            shelf("Night Drive")
            Column(
                Modifier.fillMaxWidth().padding(horizontal = Immersive.Gutter)
                    .clip(Immersive.Card).background(Immersive.Raised),
            ) {
                ImmersiveSwitchRow("Bubbly motion", checked = true, onChecked = {})
                ImmersiveSwitchRow("Radio in the bar", checked = false, onChecked = {}, detail = "Adds Radio to the tab bar")
            }
        }
        TabBarContent(Routes.Home.route, {}, Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = Immersive.Gutter).padding(bottom = 28.dp))
    }

    /**
     * Candidate-only visual review uses the production Home rows, title/facets, mini player
     * and the complete native bottom chrome. Sample album covers may be supplied by the
     * local reviewer; CI uses a generated sleeve and never downloads or packages artwork.
     */
    @Test
    fun spotlessWelcomeReview() {
        var askedToSignIn = false
        dark("spotless-v14-welcome-review") {
            com.music.spotui.ui.screens.WelcomeScreen(onLogin = { askedToSignIn = true })
        }
        rule.onNodeWithText("Continue with Spotify").assertIsDisplayed().performClick()
        rule.runOnIdle { check(askedToSignIn) }
    }

    @Test
    fun spotlessHomeReview() {
        val folder = System.getenv("SPOTLESS_HOME_PREVIEW_ART")?.let { java.io.File(it) }
        fun sample(name: String): String = folder?.resolve("$name.jpg")
            ?.takeIf { it.isFile }?.toURI()?.toString() ?: sleeve()
        val now = sample("after")
        Graph.currentSongState.updateSongState(now, "Blinding Lights", "The Weeknd", false, 1, 0, "After Hours")
        val shortcuts = listOf(
            com.music.spotui.data.entity.HomeItem.Album("sour", "SOUR", sample("sour"), "Olivia Rodrigo"),
            com.music.spotui.data.entity.HomeItem.Album("vaar", "Vaaranam", sample("vaar"), "Harris Jayaraj"),
            com.music.spotui.data.entity.HomeItem.Album("ram", "Daft Punk", sample("ram"), "Daft Punk"),
            com.music.spotui.data.entity.HomeItem.Album("rock", "Rockstar", sample("rock"), "A.R. Rahman"),
            com.music.spotui.data.entity.HomeItem.Album("param", "Paramore", sample("param"), "Paramore"),
        )
        dark("spotless-v14-home-review") {
            val nav = androidx.navigation.compose.rememberNavController()
            val backdrop = rememberImmersiveBackdrop()
            val haze = rememberImmersiveHazeState()
            val playing = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf("") }
            val mode = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf("") }
            val session = FrontRowSession("spotify:track:fixture", "Blinding Lights", "The Weeknd", now, false)
            CompositionLocalProvider(LocalImmersiveBackdrop provides backdrop, LocalImmersiveHaze provides haze) {
                Box(Modifier.fillMaxSize().background(Immersive.Page)) {
                    Column(Modifier.fillMaxSize().immersiveHazeSource().padding(top = immersiveHeaderContentPadding() + 62.dp)) {
                        com.music.spotui.ui.immersive.screens.HomeShortcutRail(nav, shortcuts, playing)
                        com.music.spotui.ui.immersive.screens.HomeFrontRow(nav, listOf(
                            com.music.spotui.data.entity.HomeItem.Album("leo", "Leo", sample("leo"), "Anirudh Ravichander", "Anirudh"),
                            shortcuts[3],
                        ), session, {}, {}, {}, playing)
                        com.music.spotui.ui.immersive.screens.ShelfSection(nav,
                            com.music.spotui.data.entity.HomeSection("Albums for you", listOf(shortcuts[3], shortcuts[0], shortcuts[1])),
                            playing, compact = true)
                    }
                    ImmersiveFloatingHeader("Spotless", collapse = { 0f }, titleContent = {
                        com.music.spotui.ui.immersive.screens.HomeBrandTitle("Spotless", Modifier.weight(1f))
                    }) { profileDisc() }
                    HomeFacetsBar(
                        mode.value,
                        mapOf("" to "All", "music-chip" to "Music", "podcasts-chip" to "Podcasts", "audiobooks-chip" to "Audiobooks"),
                        podcasts = true, select = { mode.value = it }, visible = { 0f }, homeGlass = true, spotlight = true,
                    )
                    com.music.spotui.ui.immersive.shell.ImmersiveBottomChrome(nav, miniPlayer = { chromeModifier ->
                        com.music.spotui.ui.immersive.player.ImmersiveMiniPlayer(chromeModifier)
                    }, modifier = Modifier.align(Alignment.BottomCenter))
                }
            }
        }
        rule.onNodeWithText("All").assertIsSelected()
        rule.onNodeWithText("Music").performClick()
        rule.mainClock.advanceTimeByFrame()
        rule.onNodeWithText("Music").assertIsSelected()
        Graph.currentSongState.updateSongState("", "", "", false, 0, 0, "")
    }

    @Test
    fun homeGlassDark() = dark("home-glass", ::assertHomeGlass) { homeGlassFixture() }

    @Test
    fun homeGlassLight() = light("home-glass", ::assertHomeGlass) { homeGlassFixture() }

    @Test
    fun homeGlassFacetsSelectAndClear() {
        rule.setContent {
            val facet = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf("") }
            page {
                HomeFacetsBar(
                    facet = facet.value,
                    labels = mapOf("" to "All", "music-chip" to "Music",
                        "podcasts-chip" to "Podcasts", "audiobooks-chip" to "Audiobooks"),
                    podcasts = true, select = { facet.value = it }, visible = { 1f }, homeGlass = true,
                )
            }
        }
        rule.onNodeWithText("All").assertIsSelected().assertWidthIsEqualTo(56.dp)
        rule.onNodeWithText("Music").performClick().assertIsSelected()
        rule.onNodeWithContentDescription("All").performClick()
        rule.onNodeWithText("All").assertIsSelected()
    }

    @Test
    fun homeGlassFitsAudiobooksAt360Dp() = checkHomeGlassLabels(360, 1f, sameRow = true)

    @Test
    fun homeGlassWrapsFullWordsAtLargeText() = checkHomeGlassLabels(320, 1.7f, sameRow = false)

    private fun checkHomeGlassLabels(width: Int, scale: Float, sameRow: Boolean) {
        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale)) {
                Box(Modifier.width(width.dp)) {
                    HomeFacetsBar(
                        facet = "", labels = mapOf("" to "All", "music-chip" to "Music",
                            "podcasts-chip" to "Podcasts", "audiobooks-chip" to "Audiobooks"),
                        podcasts = true, select = {}, visible = { 1f }, homeGlass = true,
                    )
                }
            }
        }
        // Against another unpicked chip: the picked one sits a little higher.
        val music = rule.onNodeWithText("Music").assertIsDisplayed().getUnclippedBoundsInRoot()
        val books = rule.onNodeWithText("Audiobooks").assertIsDisplayed()
        val bounds = books.getUnclippedBoundsInRoot()
        assertTrue("Keep the last chip clear of the outer rim", bounds.right <= (width - 20).dp)
        assertTrue("Only a tight layout should wrap to another row", (music.top == bounds.top) == sameRow)
        rule.onNodeWithText("Audiobooks", useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { getLayout ->
                val results = mutableListOf<TextLayoutResult>()
                assertTrue(getLayout(results))
                val layout = results.single()
                val text = layout.layoutInput.text.text
                val last = layout.lineCount - 1
                val finalGlyph = layout.getBoundingBox(text.lastIndex)
                // A Compose layout can reserve a little more line height than the Text node
                // receives. Check actual painted text, not that optional line-height reservation.
                assertTrue("Full label is painted: lines=${layout.lineCount} size=${layout.size} last=$finalGlyph",
                    !layout.isLineEllipsized(last) &&
                        layout.getLineEnd(last, visibleEnd = true) == text.length &&
                        finalGlyph.right <= layout.size.width + 1f &&
                        layout.getLineBaseline(last) <= layout.size.height.toFloat())
            }
        rule.onRoot().captureRoboImage(
            java.io.File("src/test/screenshots/immersive-home-glass-fit-$width.png"),
        )
    }

    @Test
    fun calSansHomeGlassDark() = withCalSans {
        dark("cal-sans-home-glass", ::assertHomeGlass) {
            homeGlassFixture(title = "Café del Mar", artist = "José Padilla")
        }
    }

    @Test
    fun calSansPlayerDark() = withCalSans {
        dark("cal-sans-player") { player(PlayerStyle.FULL_BLEED) }
    }

    private fun withCalSans(block: () -> Unit) {
        val pref = com.music.spotui.data.preferences.AppFontPref
        val before = pref.current(com.music.spotui.data.preferences.Look.IMMERSIVE)
        pref.set(app, com.music.spotui.data.preferences.AppFont.CAL_SANS)
        try {
            block()
        } finally {
            pref.set(app, before)
        }
    }

    @Test
    fun homeGlassPhotographyDark() {
        val file = java.io.File(app.cacheDir, "cassini-home-preview.jpg")
        requireNotNull(javaClass.getResourceAsStream("/preview/cassini-pia17172.jpg")).use { source ->
            file.outputStream().use { sink -> source.copyTo(sink) }
        }
        val photo = "file://" + file.absolutePath
        dark("home-glass-photography", { frame ->
            val highlight = (frame.width / 5..frame.width * 4 / 5 step 12).sumOf { x ->
                (frame.height / 6..frame.height / 3 step 12).count { y ->
                    val pixel = frame.getPixel(x, y)
                    android.graphics.Color.blue(pixel) > 50 &&
                        android.graphics.Color.blue(pixel) > android.graphics.Color.red(pixel) + 16
                }
            }
            assertTrue("Dark photographic art did not load", highlight > 10)
        }) { homeGlassFixture(photo, "Night Rings", "Cassini", photo) }
    }

    private fun assertHomeGlass(frame: Bitmap) {
        val width = frame.width
        val height = frame.height
        // Fixture's sharp reds must survive; all-gray placeholder is not a passing shot.
        val coverRed = (width / 5..width * 4 / 5 step 12).sumOf { x ->
            (height / 6..height / 3 step 12).count { y ->
                val c = frame.getPixel(x, y)
                android.graphics.Color.red(c) > 125 &&
                    android.graphics.Color.red(c) > android.graphics.Color.green(c) + 50
            }
        }
        assertTrue("Source art never reached the Home card", coverRed > 12)
        val corner = frame.getPixel(width / 50, height / 18)
        assertTrue("Artwork did not reach the atmosphere above the card",
            android.graphics.Color.red(corner) > android.graphics.Color.green(corner) + 8)
    }

    /** Test-only layout with the production Home stage, controls and exact sharp/frost request. */
    @Composable
    private fun homeGlassFixture(
        artwork: String = sleeve(),
        title: String = "Afterglow",
        artist: String = "North Coast",
        sampleCover: String? = null,
    ) = page {
        val session = FrontRowSession("spotify:track:fixture", title, artist, artwork, false)
        val ready = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
        val frost = rememberFrontRowFrost(session.cover.takeIf { ready.value })
        val backdrop = rememberImmersiveBackdrop()
        val haze = rememberImmersiveHazeState()
        CompositionLocalProvider(LocalImmersiveBackdrop provides backdrop, LocalImmersiveHaze provides haze) {
            Box(Modifier.fillMaxSize().immersiveHazeSource()) {
                FrontRowAtmosphere(frost, Modifier.fillMaxWidth().height(545.dp))
                Column(Modifier.fillMaxWidth().padding(top = immersiveHeaderContentPadding() + 56.dp)) {
                    FrontRowGlassContinueCard(session, frost, { ready.value = true }, {}, {})
                    SectionHeader("Recently opened")
                    shelf("Recently opened", sampleCover)
                    SectionHeader("For your library")
                    shelf("For your library", sampleCover)
                }
            }
            ImmersiveFloatingHeader("Good evening", collapse = { 0f }) { profileDisc() }
            HomeFacetsBar(
                facet = "", labels = mapOf("" to "All", "music-chip" to "Music",
                    "podcasts-chip" to "Podcasts", "audiobooks-chip" to "Audiobooks"),
                podcasts = true, select = {}, visible = { 0f }, homeGlass = true,
                modifier = Modifier.align(Alignment.TopCenter),
            )
            TabBarContent(Routes.Home.route, {}, Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .padding(horizontal = Immersive.Gutter).padding(bottom = 28.dp))
        }
    }

    @Composable
    private fun searchPage() = page {
        Column(Modifier.fillMaxSize().padding(horizontal = Immersive.Gutter)) {
            Spacer(Modifier.height(28.dp))
            ImmersiveSearchField(query = "tame impala", onQueryChange = {}, onSubmit = {})
            Spacer(Modifier.height(18.dp))
            SectionHeader("Browse all")
            shelf("Made for you")
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                for (i in 1..2) {
                    Box(
                        Modifier.weight(1f).height(78.dp).clip(Immersive.Card)
                            .background(if (i == 1) Immersive.Accent else Immersive.Raised),
                        contentAlignment = Alignment.CenterStart,
                    ) { Text(if (i == 1) "New Releases" else "Podcasts", style = Immersive.Headline, modifier = Modifier.padding(14.dp)) }
                }
            }
        }
        TabBarContent(Routes.Search.route, {}, Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = Immersive.Gutter).padding(bottom = 28.dp))
    }

    @Composable
    private fun libraryPage() = page {
        Column(Modifier.fillMaxSize().padding(horizontal = Immersive.Gutter)) {
            ImmersiveLargeTitle("Your Library")
            ImmersiveSegmentedControl(listOf("Playlists", "Albums", "Artists"), 0, {})
            Spacer(Modifier.height(14.dp))
            Column(Modifier.fillMaxWidth().clip(Immersive.Card).background(Immersive.Raised)) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(14.dp)) {
                    Box(Modifier.size(52.dp).clip(Immersive.CoverSmall).background(Immersive.Accent.copy(alpha = 0.3f)))
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Night Drive", style = Immersive.Body)
                        Text("Myspoti · 42 songs", style = Immersive.Subhead)
                    }
                }
                Box(Modifier.fillMaxWidth().height(0.5.dp).padding(horizontal = 16.dp).background(Immersive.Separator))
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(14.dp)) {
                    Box(Modifier.size(52.dp).clip(Immersive.CoverSmall).background(Immersive.Raised))
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Liked Songs", style = Immersive.Body)
                        Text("1,204 songs", style = Immersive.Subhead)
                    }
                }
            }
        }
        TabBarContent(Routes.Library.route, {}, Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = Immersive.Gutter).padding(bottom = 28.dp))
    }

    private fun songState(title: String) = ImmersivePlayerState(
        // A blank artist deliberately makes Artwork.lookup return null. Invented metadata alone
        // still queries the catalogue; never let a real cover replace these file-backed fixtures.
        title = title, artist = "", album = "Full Bleed screenshot fixture",
        playing = true, positionMs = { 74_000L }, durationMs = 372_000L,
        shuffle = true, repeatMode = ImmersiveRepeat.ALL, liked = true, explicit = true,
    )

    @Composable
    private fun player(
        style: PlayerStyle, cover: Boolean = false, artwork: String? = null, title: String = "Offline sleeve fixture",
    ) {
        PlayerStylePref.set(app, style)
        com.music.spotui.data.preferences.PlayerBackdropPref.setStyle(
            app,
            if (cover || artwork != null) com.music.spotui.data.preferences.PlayerBackdrop.COVER
            else com.music.spotui.data.preferences.PlayerBackdrop.MESH,
        )
        ImmersivePlayer(
            songState(title).copy(coverUrl = artwork ?: if (cover) sleeve() else ""),
            ImmersivePlayerActions(),
            Modifier.fillMaxSize(),
        )
    }

    /**
     * A sleeve to draw, as a file Glide can load: four colour fields with a hard edge through the
     * middle, so a shot proves whether the artwork reaches the edges of the window or sits in a card.
     */
    private fun sleeve(): String {
        val file = java.io.File(app.cacheDir, "shot-sleeve-frost.png")
        if (!file.exists()) {
            val bmp = android.graphics.Bitmap.createBitmap(512, 512, android.graphics.Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(bmp)
            val paint = android.graphics.Paint()
            paint.color = android.graphics.Color.rgb(196, 30, 58)
            canvas.drawRect(0f, 0f, 512f, 256f, paint)
            paint.color = android.graphics.Color.rgb(24, 46, 110)
            canvas.drawRect(0f, 256f, 512f, 512f, paint)
            // A second lower colour makes it possible to distinguish real blur from a flat tint.
            paint.color = android.graphics.Color.rgb(45, 146, 123)
            canvas.drawRect(256f, 256f, 512f, 512f, paint)
            paint.color = android.graphics.Color.WHITE
            paint.textSize = 96f
            canvas.drawText("SLEEVE", 90f, 290f, paint)
            file.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
        return "file://" + file.absolutePath
    }

    /**
     * The sleeve decoded into Glide's memory cache before any content is composed, at the three
     * sizes the players ask for: the full-bleed page (`SleeveRequest`, 2048), the Original style's
     * card (640) and the Cover ground's sharp copy (1024, a Bitmap). The composable's own request
     * is then answered from the cache on the frame it is first drawn in, rather than on a thread
     * that is only driven once the shot has been taken.
     *
     * `submit()` answers on the main thread's handler, so the wait for it idles the looper: asking
     * on this thread would deadlock, and a miss here is not a failure (`settleCovers` waits for the
     * real requests, and the players' shots assert on their pixels).
     */
    private fun warmSleeve(url: String) {
        val drawer = com.bumptech.glide.Glide.with(app).asDrawable()
        val bitmap = com.bumptech.glide.Glide.with(app).asBitmap()
        val worker = Thread {
            for (px in intArrayOf(2048, 640)) {
                runCatching { drawer.load(url).override(px, px).submit().get(20, TimeUnit.SECONDS) }
            }
            runCatching {
                bitmap.load(url).override(1024, 1024).disallowHardwareConfig().submit().get(20, TimeUnit.SECONDS)
            }
        }
        val looper = shadowOf(Looper.getMainLooper())
        val deadline = System.currentTimeMillis() + 20_000
        worker.start()
        while (worker.isAlive && System.currentTimeMillis() < deadline) {
            looper.idle()
            Thread.sleep(2)
        }
        worker.join(1_000)
    }

    /**
     * What [sleeve] looks like once it reaches the frame: red (196, 30, 58) over its top half and
     * navy (24, 46, 110) under its bottom one, so a page that draws it has red-dominant pixels
     * across its top band — the full-bleed sleeve itself, or the Cover ground's crop of it. A
     * player whose cover never decoded draws its own loading tile (#282828, every channel equal)
     * or the page, which is what every player shot showed before: the channels still agree there.
     */
    private fun assertSleeveShown(shot: Bitmap) {
        val points = listOf(0.5f, 0.33f, 0.67f).flatMap { fx ->
            listOf(0.10f, 0.17f, 0.25f).map { fy ->
                shot.getPixel((shot.width * fx).toInt(), (shot.height * fy).toInt())
            }
        }
        val red = points.count { px ->
            val r = android.graphics.Color.red(px)
            r > 60 && r - maxOf(android.graphics.Color.green(px), android.graphics.Color.blue(px)) > 25
        }
        assertTrue(
            "the sleeve never reached the frame (${points.size - red} of ${points.size} samples not red): " +
                points.joinToString { "#%08x".format(it) },
            red >= points.size * 2 / 3,
        )
    }

    /**
     * The pieces the pages are made of that a light page can lose: chips, a row whose title is in
     * the accent with a download badge, the round toggles, a grouped row and the bar over a page.
     */
    @Composable
    private fun controlsPage() = page {
        Column(Modifier.fillMaxSize().padding(horizontal = Immersive.Gutter)) {
            Spacer(Modifier.height(24.dp))
            com.music.spotui.ui.immersive.screens.ImmersiveChipRow(horizontalPadding = 0.dp) {
                com.music.spotui.ui.immersive.screens.ImmersiveChip("All", selected = true, onClick = {})
                com.music.spotui.ui.immersive.screens.ImmersiveChip("Made for you", selected = false, onClick = {})
            }
            com.music.spotui.ui.immersive.components.ImmersiveListRow(
                title = "Midnight City", subtitle = "M83 · Album", imageUrl = null, round = false,
                onClick = {}, playing = true,
                trailing = { com.music.spotui.ui.components.DownloadBadge(com.music.spotui.data.offline.OfflineStatus.Done) },
            )
            com.music.spotui.ui.immersive.components.ImmersiveListRow(
                title = "Nightcall", subtitle = "Kavinsky · Album", imageUrl = null, round = false,
                onClick = {},
                trailing = { com.music.spotui.ui.components.DownloadBadge(com.music.spotui.data.offline.OfflineStatus.Queued) },
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                com.music.spotui.ui.immersive.components.ImmersiveToggleChip(
                    Icons.Rounded.Favorite, "Like", on = false, onClick = {},
                )
                com.music.spotui.ui.immersive.components.ImmersiveToggleChip(
                    Icons.Rounded.Favorite, "Liked", on = true, onClick = {},
                )
                com.music.spotui.ui.immersive.components.ImmersiveCircleButton(
                    Icons.Rounded.Person, "Follow", onClick = {},
                )
            }
            Spacer(Modifier.height(8.dp))
            Column(Modifier.fillMaxWidth().clip(Immersive.Card).background(Immersive.Raised)) {
                com.music.spotui.ui.immersive.pages.ImmersiveGroupRow("Downloaded albums", value = "42", chevron = true, onClick = {})
                Box(Modifier.fillMaxWidth().height(0.5.dp).padding(horizontal = 16.dp).background(Immersive.Separator))
                com.music.spotui.ui.immersive.pages.ImmersiveGroupRow("Clear cache", value = "1.2 GB", onClick = {})
            }
        }
        com.music.spotui.ui.immersive.shell.ImmersiveTopBar(
            title = "Night Drive",
            collapse = { 1f },
            onBack = {},
            modifier = Modifier.align(Alignment.TopCenter),
        )
    }

    @Test fun controlsDark() = dark("controls") { controlsPage() }
    @Test fun controlsLight() = light("controls") { controlsPage() }

    @Test fun homeDark() = dark("home") { homePage() }
    @Test fun homeLight() = light("home") { homePage() }
    @Test fun searchDark() = dark("search") { searchPage() }
    @Test fun searchLight() = light("search") { searchPage() }
    @Test fun libraryDark() = dark("library") { libraryPage() }
    @Test fun libraryLight() = light("library") { libraryPage() }
    @Test fun playerOriginalDark() = dark("player-original") { player(PlayerStyle.ORIGINAL) }
    @Test fun playerOriginalLight() = light("player-original") { player(PlayerStyle.ORIGINAL) }
    @Test fun playerFullBleedDark() = dark("player-fullbleed") { player(PlayerStyle.FULL_BLEED) }
    @Test fun playerFullBleedLight() = light("player-fullbleed") { player(PlayerStyle.FULL_BLEED) }
    @Test fun playerCoverOriginalDark() = dark("player-cover-original", ::assertSleeveShown) { player(PlayerStyle.ORIGINAL, cover = true) }
    private fun frostArt(warm: Boolean): String {
        val file = java.io.File(app.cacheDir, if (warm) "frost-art-warm.png" else "frost-art-cool.png")
        if (!file.exists()) {
            val scheme = (if (warm) listOf("#253721", "#9D9A61", "#BE9B72", "#654738")
                else listOf("#071537", "#244E7E", "#619FA5", "#27475B")).map { android.graphics.Color.parseColor(it) }
            val bitmap = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(bitmap)
            val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
            paint.shader = android.graphics.LinearGradient(0f, 0f, 512f, 512f,
                scheme.toIntArray(), null, android.graphics.Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, 512f, 512f, paint)
            paint.shader = null
            paint.color = android.graphics.Color.parseColor(if (warm) "#E7CB96" else "#BAD5D4")
            canvas.drawCircle(288f, 157f, 71f, paint)
            val horizon = android.graphics.Path().apply {
                moveTo(0f, 345f); cubicTo(103f, 281f, 185f, 347f, 279f, 288f)
                cubicTo(402f, 222f, 476f, 268f, 512f, 248f)
                lineTo(512f, 512f); lineTo(0f, 512f); close()
            }
            paint.alpha = 255
            paint.shader = android.graphics.LinearGradient(0f, 512f, 512f, 256f,
                scheme[0], scheme[2], android.graphics.Shader.TileMode.CLAMP)
            canvas.drawPath(horizon, paint)
            paint.shader = null
            paint.color = scheme[0]
            paint.alpha = 130
            canvas.drawOval(-165f, 365f, 452f, 580f, paint)
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        return "file://" + file.absolutePath
    }

    private fun assertFrostJoin(shot: Bitmap, warm: Boolean) {
        fun pixel(x: Float, y: Float) = shot.getPixel((shot.width * x).toInt(), (shot.height * y).toInt())
        fun delta(a: Int, b: Int) = maxOf(
            kotlin.math.abs(android.graphics.Color.red(a) - android.graphics.Color.red(b)),
            kotlin.math.abs(android.graphics.Color.green(a) - android.graphics.Color.green(b)),
            kotlin.math.abs(android.graphics.Color.blue(a) - android.graphics.Color.blue(b)),
        )
        val lower = pixel(0.93f, 0.85f)
        val namedHue = if (warm) android.graphics.Color.red(lower) - android.graphics.Color.blue(lower)
            else android.graphics.Color.blue(lower) - android.graphics.Color.red(lower)
        assertTrue("retain the album hue below the image", namedHue >= 8)
        assertTrue("avoid a flat control background", delta(lower, pixel(0.04f, 0.85f)) >= 8)
        for (edge in listOf(0.04f, 0.96f)) {
            assertTrue("no hard seam at the artwork's foot, x=$edge",
                delta(pixel(edge, 0.597f), pixel(edge, 0.603f)) <= 18)
        }
    }

    @Test fun playerFullBleedWarmFrost() {
        val cover = frostArt(warm = true)
        warmSleeve(cover)
        dark("player-fullbleed-warm-frost", { assertFrostJoin(it, warm = true) }) {
            player(PlayerStyle.FULL_BLEED, artwork = cover, title = "Olive Horizon")
        }
    }

    @Test fun playerFullBleedCoolFrost() {
        val cover = frostArt(warm = false)
        warmSleeve(cover)
        dark("player-fullbleed-cool-frost", { assertFrostJoin(it, warm = false) }) {
            player(PlayerStyle.FULL_BLEED, artwork = cover, title = "Blue Hour")
        }
    }

    @Test fun playerCoverFullBleedDark() = dark("player-cover-fullbleed", { shot ->
        assertSleeveShown(shot)
        val y = (shot.height * 0.85f).toInt()
        val left = shot.getPixel((shot.width * 0.03f).toInt(), y)
        val right = shot.getPixel((shot.width * 0.97f).toInt(), y)
        assertTrue("the artwork must still reach behind the controls: left=$left right=$right",
            android.graphics.Color.green(right) - android.graphics.Color.green(left) >= 15)
    }) { player(PlayerStyle.FULL_BLEED, cover = true) }
    @Test fun playerCoverOriginalMeshDark() = dark("player-mesh-original") { player(PlayerStyle.ORIGINAL, cover = false) }
}
