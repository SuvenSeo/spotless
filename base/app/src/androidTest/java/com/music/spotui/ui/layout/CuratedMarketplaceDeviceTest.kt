package com.music.spotui.ui.layout

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import app.myspoti.engine.BuildConfig
import app.myspoti.engine.R
import app.myspoti.extensions.CuratedMarket
import app.myspoti.extensions.CuratedTool
import app.myspoti.extensions.CuratedToolState
import com.music.spotui.extensions.CuratedAppearance
import com.music.spotui.ui.screens.CuratedShelf
import com.music.spotui.ui.screens.MarketplaceScreen
import com.music.spotui.ui.screens.MarketplaceSettingsEntry
import com.music.spotui.ui.navigation.Routes
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Real Android UI and local preferences; a QA build with no music, account or network dependency. */
@RunWith(AndroidJUnit4::class)
class CuratedMarketplaceDeviceTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Test fun fittingRoomAppliesPersistsAndUndoesATheme() {
        assumeTrue(BuildConfig.SPOTLESS_MARKETPLACE_ENABLED)
        val activity = rule.activity
        val context = activity.applicationContext
        val prefs = context.getSharedPreferences("spotless.curated.appearance.v1", Context.MODE_PRIVATE)
        CuratedAppearance.init(context)
        assertTrue(runBlocking { CuratedAppearance.restore() })
        val nord = CuratedMarket.palettes.single { it.name == "Nord" }
        val openNord = "preview:" + nord.id
        rule.setContent { MaterialTheme { CuratedShelf("Nord") } }
        rule.onNodeWithTag(openNord).assertIsDisplayed().performClick()
        rule.onNodeWithText(context.getString(R.string.curated_compare)).performScrollTo().assertIsDisplayed().performClick()
        rule.onNodeWithText(context.getString(R.string.extensions_cancel))
            .also { if (!it.isDisplayed()) it.performScrollTo() }.assertIsDisplayed().performClick()
        rule.onNodeWithTag("curatedFittingRoot").assertDoesNotExist()
        rule.runOnIdle {
            assertNull(prefs.getString("current", null))
            assertNull(CuratedAppearance.selection.current)
        }
        rule.onNodeWithTag(openNord).assertIsDisplayed().performClick()
        rule.onNodeWithTag("applyCuratedPalette")
            .also { if (!it.isDisplayed()) it.performScrollTo() }.assertIsDisplayed().performClick()
        rule.waitUntil(8_000) { prefs.getString("current", null) == nord.key && CuratedAppearance.selection.current == nord.key }
        rule.onNodeWithTag("curatedFittingRoot").assertDoesNotExist()
        rule.runOnIdle { assertEquals(nord.key, prefs.getString("current", null)) }
        rule.onNodeWithTag("curatedUndo").performScrollTo().assertIsDisplayed().performClick()
        rule.waitUntil(8_000) { prefs.getString("current", null) == null && CuratedAppearance.selection.current == null }
        rule.runOnIdle { assertNull(prefs.getString("current", null)) }
    }
    @Test fun opensMarketplaceDestinationAndManagesOnlyTheLayoutPackage() {
        assumeTrue(BuildConfig.SPOTLESS_MARKETPLACE_ENABLED)
        val context = rule.activity.applicationContext
        CuratedAppearance.init(context)
        val tool = CuratedTool.TextFirstQueue
        assertTrue(runBlocking {
            CuratedAppearance.manageTool(tool, app.myspoti.extensions.CuratedToolAction.Remove)
        })
        rule.setContent {
            MaterialTheme {
                val nav = rememberNavController()
                NavHost(nav, startDestination = Routes.Settings.route) {
                    composable(Routes.Settings.route) { MarketplaceSettingsEntry(nav) }
                    composable(Routes.Marketplace.route) { MarketplaceScreen(nav) }
                }
            }
        }
        rule.onNodeWithTag("curated-open-marketplace").assertIsDisplayed().performClick()
        rule.onNodeWithTag("curatedShelf").assertIsDisplayed()
        val filter = "curated-section:Layouts"
        rule.onNodeWithTag("curatedShelfFilters").performScrollToNode(hasTestTag(filter))
        rule.onNodeWithTag(filter).performClick()
        rule.onNodeWithTag("curated-tool:" + tool.id).performClick()
        rule.onNodeWithText(context.getString(R.string.curated_compare)).performScrollTo().performClick()
        rule.onNodeWithText(context.getString(R.string.curated_show_package_preview)).assertIsDisplayed()
        rule.onNodeWithTag("curated-presentation:" + tool.id).performScrollTo().performClick()
        rule.waitUntil(8_000) { CuratedAppearance.enabled(tool) }
        rule.onNodeWithTag("curated-presentation:" + tool.id).performScrollTo().performClick()
        rule.waitUntil(8_000) { !CuratedAppearance.enabled(tool) && tool in CuratedAppearance.installedTools }
        rule.onNodeWithTag("curated-remove:" + tool.id).performScrollTo().performClick()
        rule.waitUntil(8_000) { tool !in CuratedAppearance.installedTools }
        rule.onNodeWithContentDescription(context.getString(R.string.accessibility_navigate_back)).performClick()
        rule.onNodeWithTag("curated-open-marketplace").assertIsDisplayed()
    }

    @Test fun legacyThemeAndQueueTimeSurviveTheNewMarketplace() {
        assertTrue(BuildConfig.SPOTLESS_MARKETPLACE_ENABLED)
        val app = rule.activity.applicationContext
        val isolated = object : ContextWrapper(app) {
            override fun getApplicationContext(): Context = this
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
                super.getSharedPreferences("$name.test-v16.1.1-baseline", mode)
        }
        val prefs = isolated.getSharedPreferences("spotless.curated.appearance.v1", Context.MODE_PRIVATE)
        val previous = CuratedMarket.palettes.single { it.name == "Nord" }
        val selected = CuratedMarket.palettes.single { it.name == "Catppuccin" }
        assertTrue(prefs.edit().clear()
            .putString("queue-time", "spotless.tool.queue-time@1")
            .putString("current", selected.key)
            .putString("previous", previous.key)
            .putBoolean("undo", true).commit())
        try {
            rule.setContent { MaterialTheme { CuratedShelf("Nord") } }
            rule.runOnIdle {
                CuratedAppearance.init(isolated)
                assertEquals(selected.key, CuratedAppearance.selection.current)
                assertEquals(previous.key, CuratedAppearance.selection.previous)
                assertEquals(setOf(previous.key, selected.key), CuratedAppearance.installedPalettes)
                assertEquals(mapOf(CuratedTool.QueueTime to CuratedToolState.Enabled), CuratedAppearance.installedTools)
            }
            assertTrue(runBlocking { CuratedAppearance.undo() })
            rule.runOnIdle {
                assertEquals(previous.key, CuratedAppearance.selection.current)
                assertEquals(previous.key, prefs.getString("current", null))
                assertTrue(CuratedAppearance.queueTime)
                assertEquals("spotless.tool.queue-time@1", prefs.getString("queue-time", null))
            }
        } finally {
            rule.runOnIdle { CuratedAppearance.init(app) }
            assertTrue(prefs.edit().clear().commit())
        }
    }
}
