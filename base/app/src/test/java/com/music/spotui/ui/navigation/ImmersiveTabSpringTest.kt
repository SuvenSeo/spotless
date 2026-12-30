package com.music.spotui.ui.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.rememberNavController
import app.myspoti.engine.R
import com.github.takahirom.roborazzi.captureRoboImage
import com.music.spotui.data.preferences.Look
import com.music.spotui.ui.immersive.motion.ImmersiveMotion.Pages
import com.music.spotui.ui.immersive.shell.ImmersiveBottomChrome
import com.music.spotui.ui.look.LocalLook
import com.music.spotui.ui.look.LocalReduceMotion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = app.myspoti.MyspotiApplication::class)
class ImmersiveTabSpringTest {
    @get:Rule val rule = createComposeRule()
    private val app get() = RuntimeEnvironment.getApplication()
    private val home = Color(0xff103236)
    private val library = Color(0xff29233c)

    @Test fun directionFollowsDockAndDetailsDoNotJoinTheTabSlide() {
        assertEquals(1, Pages.springTabStep(Routes.Home.route, Routes.Library.route))
        assertEquals(-1, Pages.springTabStep(Routes.Library.route, Routes.Home.route))
        assertEquals(1, Pages.springTabStep(Routes.Library.route, Routes.Search.route))
        assertEquals(0, Pages.springTabStep(Routes.Library.route, Routes.Library.route))
        assertEquals(0, Pages.springTabStep(Routes.Home.route, Routes.Queue.route))
    }

    private fun show(reduce: Boolean, rtl: Boolean = false) {
        // Historical frame goldens use dark legacy glass. The adaptive material has its own tests.
        rule.runOnUiThread {
            com.music.spotui.data.preferences.ThemeModePref.set(app, com.music.spotui.data.preferences.ThemeMode.DARK)
            com.music.spotui.data.preferences.AdaptiveLiquidGlassPref.set(app, false)
        }
        rule.setContent {
            CompositionLocalProvider(
                LocalLook provides Look.IMMERSIVE,
                LocalReduceMotion provides reduce,
                androidx.compose.ui.platform.LocalLayoutDirection provides
                    if (rtl) androidx.compose.ui.unit.LayoutDirection.Rtl else androidx.compose.ui.unit.LayoutDirection.Ltr,
            ) {
                val nav = rememberNavController()
                Box(Modifier.fillMaxSize().background(Color.Black)) {
                    NavHost(
                        nav,
                        startDestination = Routes.Home.route,
                        modifier = Modifier.fillMaxSize(),
                        enterTransition = Pages.enter(reduce, true, direction = if (rtl) -1 else 1),
                        exitTransition = Pages.exit(reduce, true, direction = if (rtl) -1 else 1),
                        popEnterTransition = Pages.popEnter(reduce, true, direction = if (rtl) -1 else 1),
                        popExitTransition = Pages.popExit(reduce, true, direction = if (rtl) -1 else 1),
                    ) {
                        page(Routes.Home.route, tabHost = nav) {
                            Fixture("home-page", "Good evening", home, listOf("Recently played", "For your evening"))
                        }
                        page(Routes.Library.route, tabHost = nav) {
                            Fixture("library-page", "Your Library", library, listOf("Liked Songs", "Albums", "Playlists"))
                        }
                        page(Routes.Search.route, tabHost = nav) {
                            Fixture("search-page", "Find music", Color(0xff253041), listOf("Browse"))
                        }
                    }
                    ImmersiveBottomChrome(nav, miniPlayer = {}, modifier = Modifier.align(Alignment.BottomCenter))
                }
            }
        }
        rule.waitForIdle()
    }

    @Composable private fun Fixture(tag: String, heading: String, tint: Color, rows: List<String>) {
        Column(
            Modifier.fillMaxSize().testTag(tag).background(tint).padding(horizontal = 24.dp, vertical = 70.dp),
            verticalArrangement = Arrangement.spacedBy(26.dp),
        ) {
            Text(heading, color = Color.White, fontSize = 32.sp)
            rows.forEachIndexed { index, label ->
                Row(
                    Modifier.fillMaxWidth().height(76.dp)
                        .background(Color.White.copy(alpha = 0.12f + index * 0.04f), RoundedCornerShape(14.dp)).padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) { Text(label, color = Color.White, fontSize = 19.sp) }
            }
        }
    }

    @Test fun actualPageMovesWithoutDissolvingAndThenSettles() {
        show(reduce = false)
        rule.mainClock.autoAdvance = false
        val root = rule.onRoot()
        fun frame(n: Int) {
            root.captureRoboImage("src/test/screenshots/spring-tabs-%02d.png".format(java.util.Locale.ROOT, n))
        }
        frame(0)
        rule.onNode(hasText(app.getString(R.string.aa_library)) or hasContentDescription(app.getString(R.string.navigationbar_musicappitems_yourlibrary_title))).performClick()
        var sawBothOpaque = false
        for (i in 1..20) {
            rule.mainClock.advanceTimeByFrame()
            val pixels = root.captureToImage().toPixelMap()
            val y = (pixels.height * 0.75f).toInt()
            if (pixels[(pixels.width * 0.08f).toInt(), y] == home &&
                pixels[(pixels.width * 0.87f).toInt(), y] == library
            ) sawBothOpaque = true
            frame(i)
        }
        assertTrue("the opaque Home and Library pages should share the screen mid-slide", sawBothOpaque)
        rule.mainClock.advanceTimeBy(600)
        val settled = rule.onNodeWithTag("library-page").fetchSemanticsNode().boundsInRoot
        assertEquals(0f, settled.left, 2f)
    }
    @Test fun rtlTabArrivesFromTheOppositeSideWithoutDissolving() {
        show(reduce = false, rtl = true)
        rule.mainClock.autoAdvance = false
        try {
            rule.onNode(hasText(app.getString(R.string.aa_library)) or
                hasContentDescription(app.getString(R.string.navigationbar_musicappitems_yourlibrary_title))).performClick()
            var mirrored = false
            repeat(20) {
                rule.mainClock.advanceTimeByFrame()
                val pixels = rule.onRoot().captureToImage().toPixelMap()
                val y = (pixels.height * .75f).toInt()
                if (pixels[(pixels.width * .08f).toInt(), y] == library &&
                    pixels[(pixels.width * .87f).toInt(), y] == home) mirrored = true
            }
            assertTrue("RTL Library should enter from the left with an opaque surface", mirrored)
        } finally {
            rule.mainClock.autoAdvance = true
        }
        rule.onNodeWithTag("library-page").assertExists()
    }
}
