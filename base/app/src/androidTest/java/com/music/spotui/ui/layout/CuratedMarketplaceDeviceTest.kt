package com.music.spotui.ui.layout

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.myspoti.engine.BuildConfig
import app.myspoti.engine.R
import app.myspoti.extensions.CuratedMarket
import com.music.spotui.extensions.CuratedAppearance
import com.music.spotui.ui.screens.CuratedShelf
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
        rule.onNodeWithText(context.getString(R.string.extensions_cancel)).assertIsDisplayed().performClick()
        rule.onNodeWithTag("curatedFittingRoot").assertDoesNotExist()
        rule.runOnIdle {
            assertNull(prefs.getString("current", null))
            assertNull(CuratedAppearance.selection.current)
        }
        rule.onNodeWithTag(openNord).assertIsDisplayed().performClick()
        rule.onNodeWithTag("applyCuratedPalette").assertIsDisplayed().performClick()
        rule.waitUntil(8_000) { prefs.getString("current", null) == nord.key && CuratedAppearance.selection.current == nord.key }
        rule.onNodeWithTag("curatedFittingRoot").assertDoesNotExist()
        rule.runOnIdle { assertEquals(nord.key, prefs.getString("current", null)) }
        rule.onNodeWithTag("curatedUndo").assertIsDisplayed().performClick()
        rule.waitUntil(8_000) { prefs.getString("current", null) == null && CuratedAppearance.selection.current == null }
        rule.runOnIdle { assertNull(prefs.getString("current", null)) }
    }
}
