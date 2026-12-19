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
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.semantics.SemanticsActions
import com.github.takahirom.roborazzi.captureRoboImage
import com.music.spotui.data.preferences.Look
import com.music.spotui.ui.look.LocalLook
import com.music.spotui.ui.immersive.Immersive

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.myspoti.engine.R
import app.myspoti.extensions.CuratedMarket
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

    @Test fun revisedMobileArtworkFixtures() {
        val out = System.getProperty("spotless.curated.screenshots") ?: return
        val dir = java.io.File(out).apply { mkdirs() }
        CuratedAppearance.init(RuntimeEnvironment.getApplication())
        rule.setContent {
            CompositionLocalProvider(LocalLook provides Look.IMMERSIVE) {
                MaterialTheme { Box(Modifier.fillMaxSize().background(Immersive.Page)) { CuratedShelf("") } }
            }
        }
        rule.onRoot().captureRoboImage(java.io.File(dir, "spotless-android-market-discover.png"))
        rule.onNodeWithTag("curatedFeaturedPreview").performClick()
        rule.onNodeWithTag("curatedFittingRoot").captureRoboImage(java.io.File(dir, "spotless-android-market-fitting-room.png"))
    }
}
