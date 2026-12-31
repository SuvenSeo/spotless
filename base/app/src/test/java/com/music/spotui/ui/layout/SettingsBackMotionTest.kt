/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.layout
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.activity.BackEventCompat
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.SoftwareKeyboardController
import com.music.spotui.data.preferences.FluidMotionPref
import com.music.spotui.data.preferences.Look
import com.music.spotui.data.preferences.LookPref
import com.music.spotui.ui.look.LocalReduceMotion
import androidx.activity.OnBackPressedDispatcher
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.navigation.compose.*
import app.myspoti.engine.R
import com.music.spotui.ui.immersive.pages.ImmersiveSettingsScreen
import com.music.spotui.ui.navigation.Routes
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*
import java.io.File
import android.graphics.Bitmap
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = app.myspoti.MyspotiApplication::class)
class SettingsBackMotionTest {
 @get:Rule val rule = createComposeRule()
 private val ctx get() = RuntimeEnvironment.getApplication()
 private lateinit var back: OnBackPressedDispatcher
 private fun capture(label: String) {
  val dir = System.getenv("AUDIT_SETTINGS_CAPTURE") ?: return
  File(dir,label+".png").outputStream().use { rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG,100,it) }
 }
 private val reduce = mutableStateOf(false)
 private var hides = 0
 private val keyboard = object : SoftwareKeyboardController {
  override fun show() = Unit
  override fun hide() { hides++ }
 }
 private fun mount() {
  LookPref.set(ctx, Look.IMMERSIVE)
  FluidMotionPref.set(ctx, true)
  rule.setContent {
   val nav = rememberNavController()
   back=checkNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
   CompositionLocalProvider(LocalReduceMotion provides reduce.value, LocalSoftwareKeyboardController provides keyboard) {
    LayoutChecks.host {
     NavHost(nav,startDestination="fixture-parent") {
      composable("fixture-parent") { androidx.compose.material3.Button(onClick={nav.navigate(Routes.Settings.route)}) { Text("Fixture parent") } }
      composable(Routes.Settings.route) { ImmersiveSettingsScreen(nav) }
     }
    }
   }
  }
  rule.onNodeWithText("Fixture parent").performClick()
 }
 @org.junit.Before fun everySetting() = com.music.spotui.data.preferences.SettingsEssentialsPref.set(ctx, false)
 @After fun reset() { FluidMotionPref.set(ctx, false); com.music.spotui.data.preferences.SettingsEssentialsPref.set(ctx, true) }
 @Test fun toolbarAndSystemBackClearTheSameSearchLayer() {
  mount()
  fun search() {
   rule.onNodeWithContentDescription(ctx.getString(R.string.settings_search)).performClick()
   rule.onNode(hasSetTextAction()).performTextInput("fluid")
   rule.waitForIdle()
  }
  search()
  capture("01-settings-search")
  val firstHide = rule.runOnIdle { hides }
  rule.runOnUiThread { back.onBackPressed() }
  rule.runOnIdle { Assert.assertTrue(hides > firstHide) }
  rule.onNode(hasSetTextAction()).assertDoesNotExist()
  rule.onNodeWithContentDescription(ctx.getString(R.string.settings_search)).assertIsDisplayed()
  capture("02-system-back")
  search()
  val secondHide = rule.runOnIdle { hides }
  rule.onNodeWithContentDescription(ctx.getString(R.string.immersive_shell_back)).performClick()
  rule.runOnIdle { Assert.assertTrue(hides > secondHide) }
  rule.onNode(hasSetTextAction()).assertDoesNotExist()
  rule.onNodeWithContentDescription(ctx.getString(R.string.settings_search)).assertIsDisplayed()
  capture("03-title-up")
  rule.onNodeWithContentDescription(ctx.getString(R.string.immersive_shell_back)).performClick()
  rule.onNodeWithText("Fixture parent").assertIsDisplayed()
 }

 @Test fun rapidRepeatedBackCannotPopTheVisibleSettingsOverlay() {
  mount()
  rule.onNodeWithText(ctx.getString(R.string.settings_section_display)).performClick()
  rule.onNodeWithTag("spotless_display_settings_list").assertIsDisplayed()
  rule.mainClock.autoAdvance=false
  try {
   rule.runOnUiThread { back.onBackPressed() }
   rule.mainClock.advanceTimeBy(96)
   rule.runOnUiThread { back.onBackPressed() }
  } finally { rule.mainClock.autoAdvance=true }
  rule.onNodeWithContentDescription(ctx.getString(R.string.settings_search)).assertIsDisplayed()
  rule.onNodeWithText("Fixture parent").assertDoesNotExist()
 }

 @OptIn(ExperimentalTestApi::class)
 @Test fun nestedBackReversesCancelsThenCommitsWithoutLeavingSettings() {
  mount()
  val display = ctx.getString(R.string.settings_section_display)
  val layout = ctx.getString(R.string.settings_home_layout_title)
  rule.onNodeWithText(display).performClick()
  rule.onNodeWithTag("spotless_display_settings_list").performScrollToNode(hasText(layout))
  rule.onNodeWithText(layout).performClick()
  rule.onNodeWithText(ctx.getString(R.string.settings_previous_home_layout_title)).assertDoesNotExist()
  capture("04-nested-resting")
  fun event(p:Float) = BackEventCompat(300f*p,500f,p,BackEventCompat.EDGE_LEFT)
  fun gesture(cancel: Boolean) {
   rule.mainClock.autoAdvance=false
   try {
    rule.runOnUiThread { back.dispatchOnBackStarted(event(0f)) }
    rule.mainClock.advanceTimeByFrame()
    for (p in listOf(.22f,.67f,if(cancel) .35f else .87f)) {
     rule.runOnUiThread { back.dispatchOnBackProgressed(event(p)) }
     rule.mainClock.advanceTimeBy(48)
    }
    if(cancel) capture("05-nested-predictive")
    rule.runOnUiThread { if(cancel) back.dispatchOnBackCancelled() else back.onBackPressed() }
   } finally { rule.mainClock.autoAdvance=true }
   rule.waitForIdle()
  }
  gesture(true)
  rule.onNodeWithTag("spotless_display_settings_list").assertDoesNotExist()
  capture("06-nested-cancelled")
  gesture(false)
  rule.onNodeWithTag("spotless_display_settings_list").assertIsDisplayed()
  rule.onNodeWithText("Fixture parent").assertDoesNotExist()
  capture("07-nested-committed")
  rule.runOnIdle { reduce.value=true }
  rule.runOnUiThread { back.onBackPressed(); back.onBackPressed() }
  rule.onNodeWithContentDescription(ctx.getString(R.string.settings_search)).assertIsDisplayed()
 }
}
