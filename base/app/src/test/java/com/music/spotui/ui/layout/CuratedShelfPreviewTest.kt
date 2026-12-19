package com.music.spotui.ui.layout

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import com.music.spotui.data.preferences.Look
import com.music.spotui.data.preferences.ThemeMode
import com.music.spotui.data.preferences.ThemeModePref
import com.music.spotui.ui.look.LocalLook
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.theme.SpotuiTheme

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performClick
import app.myspoti.engine.R
import app.myspoti.extensions.CuratedMarket
import app.myspoti.extensions.CuratedTool
import app.myspoti.extensions.CuratedToolAction
import com.music.spotui.extensions.CuratedAppearance
import com.music.spotui.ui.screens.CuratedShelf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class CuratedShelfPreviewTest {
    @get:Rule val rule = createComposeRule()

    @Test
    @Config(qualifiers = "w320dp-h640dp-xxhdpi")
    fun previewAndCancelDoNotCommitThenApplyAndUndoRestoreOriginal() {
        val raw = RuntimeEnvironment.getApplication()
        val context = raw.applicationContext ?: raw
        val kv = context.getSharedPreferences("spotless.curated.appearance.v1", Context.MODE_PRIVATE)
        kv.edit().clear().commit()
        CuratedAppearance.init(context)
        kotlinx.coroutines.runBlocking { CuratedAppearance.restore() }
        val resource = { id: Int -> context.getString(id) }
        rule.setContent { MaterialTheme { CuratedShelf("Nord") } }
        val nord = CuratedMarket.palettes.single { it.name == "Nord" }
        rule.onNodeWithTag("preview:" + nord.id).performClick()
        rule.onNodeWithText(resource(R.string.curated_compare)).performScrollTo().assertIsDisplayed().performClick()
        rule.onNodeWithText(resource(R.string.curated_original_preview)).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(resource(R.string.extensions_cancel)).performClick()
        rule.onNodeWithTag("curatedFittingRoot").assertDoesNotExist()
        rule.runOnIdle {
            assertNull(CuratedAppearance.selection.current)
            assertNull(kv.getString("current", null))
        }
        rule.onNodeWithTag("preview:" + nord.id).performClick()
        // Validate Robolectric's actual button callback, not its cross-window touch injector.
        // CuratedMarketplaceDeviceTest separately exercises the Android touch targets.
        rule.onNodeWithTag("applyCuratedPalette").assertIsDisplayed().performSemanticsAction(SemanticsActions.OnClick)
        awaitSave("Apply Nord", { "stored=${kv.getString("current", null)}; visibleState=${CuratedAppearance.selection.current}" }) {
            kv.getString("current", null) == nord.key && CuratedAppearance.selection.current == nord.key
        }
        rule.onNodeWithTag("curatedFittingRoot").assertDoesNotExist()
        rule.runOnIdle {
            assertEquals(nord.key, CuratedAppearance.selection.current)
            assertEquals(nord.key, kv.getString("current", null))
        }
        rule.onNodeWithTag("curatedUndo").assertIsDisplayed().performSemanticsAction(SemanticsActions.OnClick)
        awaitSave("Undo Nord", { "stored=${kv.getString("current", null)}; visibleState=${CuratedAppearance.selection.current}" }) {
            kv.getString("current", null) == null && CuratedAppearance.selection.current == null
        }
        rule.runOnIdle {
            assertNull(CuratedAppearance.selection.current)
            assertNull(kv.getString("current", null))
        }
    }
    @Test fun installedFilterReflectsTheRealIndependentQueueToolSettings() {
        val app = RuntimeEnvironment.getApplication()
        val context = object : ContextWrapper(app) {
            override fun getApplicationContext(): Context = this
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
                baseContext.getSharedPreferences("$name.market-installed-qa", mode)
        }
        val store = context.getSharedPreferences("spotless.curated.appearance.v1", Context.MODE_PRIVATE)
        assertTrue(store.edit().clear().putString("queue-time", CuratedTool.QueueTime.key).commit())
        CuratedAppearance.init(context)
        rule.setContent { MaterialTheme { CuratedShelf("") } }
        val filter = "curated-section:Installed"
        rule.onNodeWithTag(filter).performScrollTo().performClick()
        rule.onNodeWithTag("curated-tool:" + CuratedTool.QueueTime.id).assertIsDisplayed()
        rule.onNodeWithTag("curated-tool:" + CuratedTool.QueueDuplicates.id).assertDoesNotExist()
        // Category browsing belongs to Discover, not the separate Installed tab.
        rule.onNodeWithTag("curated-section:Discover").performScrollTo().performClick()
        val tools = "curated-section:Tools"
        rule.onNodeWithTag("curatedShelfFilters").performScrollToNode(hasTestTag(tools))
        rule.onNodeWithTag(tools).performClick()
        rule.onNodeWithTag("curated-tool:" + CuratedTool.QueueDuplicates.id).performClick()
        rule.onNodeWithTag("toggleCuratedQueueDuplicates").performSemanticsAction(SemanticsActions.OnClick)
        awaitSave("Enable Queue Duplicates", { "stored=${store.getString("queue-duplicates", null)}" }) {
            store.getString("queue-duplicates", null) == CuratedTool.QueueDuplicates.key && CuratedAppearance.queueDuplicates
        }
        rule.onNodeWithContentDescription(context.getString(R.string.accessibility_navigate_back)).performClick()
        rule.onNodeWithTag(filter).performScrollTo().performClick()
        rule.onNodeWithTag("curated-tool:" + CuratedTool.QueueTime.id).assertIsDisplayed()
        rule.onNodeWithTag("curated-tool:" + CuratedTool.QueueDuplicates.id).assertIsDisplayed()
        rule.onNodeWithTag("curated-tool:" + CuratedTool.QueueDuplicates.id).performClick()
        rule.onNodeWithTag("toggleCuratedQueueDuplicates").performSemanticsAction(SemanticsActions.OnClick)
        val marker = "installed:${CuratedTool.QueueDuplicates.id}"
        awaitSave("Disable Queue Duplicates", { "enabled=${CuratedAppearance.queueDuplicates}" }) {
            !CuratedAppearance.queueDuplicates && store.getString("queue-duplicates", null) == null &&
                store.getString(marker, null) == CuratedTool.QueueDuplicates.key
        }
        rule.onNodeWithTag("curated-remove:" + CuratedTool.QueueDuplicates.id).performSemanticsAction(SemanticsActions.OnClick)
        awaitSave("Remove Queue Duplicates", { "installed=${CuratedAppearance.installedTools}" }) {
            CuratedTool.QueueDuplicates !in CuratedAppearance.installedTools && store.getString(marker, null) == null
        }
        rule.onNodeWithTag("curated-tool:" + CuratedTool.QueueTime.id).assertIsDisplayed()
        rule.onNodeWithTag("curated-tool:" + CuratedTool.QueueDuplicates.id).assertDoesNotExist()
        rule.runOnIdle { assertEquals(CuratedTool.QueueTime.key, store.getString("queue-time", null)) }
    }

    @Test fun rebindingApplicationStoreKeepsTransactionsInThatStore() {
        val original = RuntimeEnvironment.getApplication()
        fun scopedContext(suffix: String): Context = object : ContextWrapper(original) {
            override fun getApplicationContext(): Context = this
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
                baseContext.getSharedPreferences("$name.$suffix", mode)
        }
        val first = scopedContext("qa-first")
        val second = scopedContext("qa-second")
        val name = "spotless.curated.appearance.v1"
        val a = first.getSharedPreferences(name, Context.MODE_PRIVATE)
        val b = second.getSharedPreferences(name, Context.MODE_PRIVATE)
        assertTrue(a.edit().clear().commit())
        assertTrue(b.edit().clear().commit())
        val nord = CuratedMarket.palettes.single { it.name == "Nord" }
        try {
            CuratedAppearance.init(first)
            assertTrue(kotlinx.coroutines.runBlocking { CuratedAppearance.apply(nord) })
            assertEquals(nord.key, a.getString("current", null))
            assertNull(b.getString("current", null))
            CuratedAppearance.init(second)
            assertNull(CuratedAppearance.selection.current)
            CuratedAppearance.init(first)
            assertEquals(nord.key, CuratedAppearance.selection.current)
            assertTrue(kotlinx.coroutines.runBlocking { CuratedAppearance.undo() })
            assertNull(a.getString("current", null))
            assertNull(b.getString("current", null))
        } finally {
            CuratedAppearance.init(original)
            a.edit().clear().commit()
            b.edit().clear().commit()
        }
    }

    @Test fun marketplaceCopyUsesAndroidLocaleAndEnglishFallback() {
        val context = RuntimeEnvironment.getApplication()
        fun previewLabel(tag: String): String {
            val config = android.content.res.Configuration(context.resources.configuration)
            config.setLocales(android.os.LocaleList(java.util.Locale.forLanguageTag(tag)))
            return context.createConfigurationContext(config).getString(R.string.curated_preview)
        }
        assertEquals("Palette ausprobieren", previewLabel("de-DE"))
        assertEquals("நிறத் தொகுப்பை முயன்று பார்", previewLabel("ta-IN"))
        assertEquals("Try palette", previewLabel("ja-JP"))
    }

    private fun awaitSave(phase: String, snapshot: () -> String, condition: () -> Boolean) {
        try {
            rule.waitUntil(5_000, condition)
        } catch (e: ComposeTimeoutException) {
            throw AssertionError("Marketplace did not finish the \"$phase\" transaction (${snapshot()})", e)
        }
    }

    private fun setUpActualImmersiveShelf(storage: Context = RuntimeEnvironment.getApplication()) {
        CuratedAppearance.init(storage)
        rule.setContent {
            CompositionLocalProvider(LocalLook provides Look.IMMERSIVE) {
                SpotuiTheme { Box(Modifier.fillMaxSize().background(Immersive.Page)) { CuratedShelf("") } }
            }
        }
    }

    private fun openRecordShopTheme(id: String) {
        val section = "curated-section:Themes"
        rule.onNodeWithTag("curatedShelfFilters").performScrollToNode(hasTestTag(section))
        rule.onNodeWithTag(section).performClick()
        val item = "preview:" + id
        rule.onNodeWithTag("curatedPaletteShelf").performScrollToNode(hasTestTag(item))
        rule.onNodeWithTag(item).performClick()
    }

    @Test fun recordShopFeaturedLayoutUsesTheWorkingPresentationDetail() {
        val context = RuntimeEnvironment.getApplication()
        setUpActualImmersiveShelf()
        val layouts = mutableListOf<TextLayoutResult>()
        rule.onNodeWithTag("curatedFeaturedLayout:label", useUnmergedTree = true)
            .assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { action -> action(layouts) }
        assertEquals("The cream Preview button must keep dark ink in either app appearance",
            Color(0xFF071513).toArgb(), layouts.single().layoutInput.style.color.toArgb())
        rule.onNodeWithTag("curatedFeaturedLayout").performClick()
        rule.onNodeWithTag("curatedItem:" + CuratedTool.TextFirstQueue.id).assertIsDisplayed()
        rule.onNodeWithText(context.getString(R.string.curated_compare)).performScrollTo().performClick()
        rule.onNodeWithText(context.getString(R.string.curated_show_package_preview)).assertIsDisplayed()
        rule.onNodeWithContentDescription(context.getString(R.string.accessibility_navigate_back)).performClick()
        rule.onNodeWithTag("curatedFeaturedLayout").assertIsDisplayed()
    }

    @Test fun fittingSleeveLeavesExactPageColorAtTheJoinInDarkAndLight() {
        val app = RuntimeEnvironment.getApplication()
        val before = ThemeModePref.mode
        val rose = CuratedMarket.palettes.single { it.id == "spotless.palette.rose-pine" }
        try {
            ThemeModePref.set(app, ThemeMode.DARK)
            setUpActualImmersiveShelf()
            openRecordShopTheme("spotless.palette.rose-pine")
            fun checkJoin(light: Boolean) {
                val dialog = rule.onNodeWithTag("curatedFittingRoot").assertIsDisplayed()
                val art = rule.onNodeWithTag("curatedFittingArtwork").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
                val bounds = dialog.fetchSemanticsNode().boundsInRoot
                val pixels = dialog.captureToImage().toPixelMap()
                val top = (art.top - bounds.top).toInt()
                val y = (art.bottom - bounds.top).toInt()
                assertTrue("Both joins must be inside the captured fitting room",
                    top >= 2 && top + 1 < y && y + 1 < pixels.height)
                val masthead = Color(0xFF082229).toArgb()
                val expected = Color(rose.roles(light).background).toArgb()
                for (percent in listOf(.12f, .36f, .68f, .90f)) {
                    val x = (pixels.width * percent).toInt()
                    assertEquals("Last masthead row ($percent, light=$light)", masthead, pixels[x, top - 2].toArgb())
                    assertEquals("First artwork row ($percent, light=$light)", masthead, pixels[x, top + 1].toArgb())
                    assertEquals("Last row of fading artwork ($percent, light=$light)", expected, pixels[x, y - 2].toArgb())
                    assertEquals("Artwork must not paint outside its bounds ($percent, light=$light)", expected, pixels[x, y + 1].toArgb())
                }
            }
            checkJoin(false)
            rule.onNodeWithText(app.getString(R.string.curated_light)).performScrollTo().performClick()
            checkJoin(true)
        } finally {
            ThemeModePref.set(app, before)
        }
    }

    @Test fun revisedMobileArtworkFixtures() {
        val out = System.getProperty("spotless.curated.screenshots") ?: return
        val app = RuntimeEnvironment.getApplication()
        val dir = java.io.File(out).apply { mkdirs() }
        val before = ThemeModePref.mode
        try {
            ThemeModePref.set(app, ThemeMode.DARK)
            val fixture = object : ContextWrapper(app) {
                override fun getApplicationContext(): Context = this
                override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
                    baseContext.getSharedPreferences("$name.record-shop-fixture", mode)
            }
            assertTrue(fixture.getSharedPreferences("spotless.curated.appearance.v1", Context.MODE_PRIVATE).edit().clear().commit())
            CuratedAppearance.init(fixture)
            kotlinx.coroutines.runBlocking {
                assertTrue(CuratedAppearance.apply(CuratedMarket.palettes.first()))
                assertTrue(CuratedAppearance.manageTool(CuratedTool.QueueTime, CuratedToolAction.Install))
                assertTrue(CuratedAppearance.manageTool(CuratedTool.QueueDuplicates, CuratedToolAction.Install))
                assertTrue(CuratedAppearance.manageTool(CuratedTool.QueueDuplicates, CuratedToolAction.Disable))
            }
            setUpActualImmersiveShelf(fixture)
            fun save(node: SemanticsNodeInteraction, name: String) {
                val bitmap = node.captureToImage().asAndroidBitmap()
                java.io.File(dir, name).outputStream().use {
                    assertTrue(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it))
                }
            }
            save(rule.onRoot(), "spotless-android-market-discover.png")
            rule.onNodeWithTag("curatedFeaturedLayout").performClick()
            save(rule.onNodeWithTag("curatedItem:" + CuratedTool.TextFirstQueue.id), "spotless-android-market-layout.png")
            rule.onNodeWithContentDescription(app.getString(R.string.accessibility_navigate_back)).performClick()
            rule.onNodeWithTag("curated-section:Installed").performScrollTo().performClick()
            save(rule.onRoot(), "spotless-android-market-installed.png")
            rule.onNodeWithTag("curated-section:Discover").performScrollTo().performClick()
            openRecordShopTheme("spotless.palette.rose-pine")
            save(rule.onNodeWithTag("curatedFittingRoot"), "spotless-android-market-fitting-room.png")
            rule.onNodeWithText(app.getString(R.string.curated_light)).performScrollTo().performClick()
            rule.onNodeWithText(app.getString(R.string.curated_dark)).assertIsDisplayed()
            save(rule.onNodeWithTag("curatedFittingRoot"), "spotless-android-market-fitting-light.png")
            rule.onNodeWithText(app.getString(R.string.extensions_cancel)).performClick()
            rule.onNodeWithTag("curated-section:Discover").performScrollTo().performClick()
            rule.runOnIdle { ThemeModePref.set(app, ThemeMode.LIGHT) }
            save(rule.onRoot(), "spotless-android-market-discover-light.png")
            rule.onNodeWithTag("curated-section:Installed").performScrollTo().performClick()
            save(rule.onRoot(), "spotless-android-market-installed-light.png")
        } finally {
            CuratedAppearance.init(app)
            ThemeModePref.set(app, before)
        }
    }
}
