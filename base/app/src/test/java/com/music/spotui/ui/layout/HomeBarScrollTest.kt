/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.layout

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.music.spotui.data.preferences.HideHomeBarPref
import com.music.spotui.ui.immersive.screens.HomeBarScroll
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = app.myspoti.MyspotiApplication::class)
class HomeBarScrollTest {
    @get:Rule val rule = createComposeRule()

    @Test fun scrollTucksAwayTheWholeBarAndPullRevealsWithoutReturningToTop() {
        val enabled = mutableStateOf(true)
        lateinit var listState: LazyListState
        rule.setContent {
            val scope = rememberCoroutineScope()
            val motion = remember(enabled.value) { if (enabled.value) HomeBarScroll(scope, 550f) else null }
            val list = rememberLazyListState()
            listState = list
            Box(Modifier.fillMaxSize()) {
                LazyColumn(Modifier.fillMaxSize().testTag("feed")
                    .then(if (motion == null) Modifier else Modifier.nestedScroll(motion)), state = list) {
                    items(120) { index -> Text("Track $index", Modifier.height(64.dp)) }
                }
                Box(Modifier.fillMaxWidth().then(motion?.headerModifier() ?: Modifier).height(110.dp)
                    .testTag("top")) { Text("Top bar") }
            }
        }
        val top = rule.onNodeWithTag("top")
        val feed = rule.onNodeWithTag("feed")
        top.assertIsDisplayed()
        repeat(2) { feed.performTouchInput { swipeUp(startY = height * .82f, endY = height * .30f, durationMillis = 360) } }
        top.assertIsNotDisplayed()
        feed.performTouchInput { swipeDown(startY = height * .35f, endY = height * .60f, durationMillis = 330) }
        top.assertIsDisplayed()
        rule.runOnIdle { assertTrue(listState.firstVisibleItemIndex > 0) }
        feed.performTouchInput { swipeUp(startY = height * .82f, endY = height * .30f, durationMillis = 360) }
        top.assertIsNotDisplayed()

        rule.runOnIdle { enabled.value = false }
        top.assertIsDisplayed()
        feed.performTouchInput { swipeUp(startY = height * .82f, endY = height * .30f, durationMillis = 360) }
        top.assertIsDisplayed()
    }

    @Test fun defaultIsOnAndExplicitOffIsPersisted() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val prefs = context.getSharedPreferences("settings_prefs", android.content.Context.MODE_PRIVATE)
        val key = "hide_home_bar_on_scroll"
        val hadValue = prefs.contains(key)
        val oldValue = HideHomeBarPref.read(context)
        try {
            prefs.edit().remove(key).apply()
            assertTrue(HideHomeBarPref.read(context))
            HideHomeBarPref.set(context, false)
            assertFalse(HideHomeBarPref.read(context))
            assertFalse(HideHomeBarPref.on)
        } finally {
            HideHomeBarPref.set(context, oldValue)
            if (!hadValue) prefs.edit().remove(key).apply()
        }
    }
}
