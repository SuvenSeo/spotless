/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.layout

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.music.spotui.data.entity.HomeSubChips
import com.music.spotui.data.preferences.HomeHeader
import com.music.spotui.ui.immersive.screens.AlternateHomeHeader
import com.music.spotui.ui.immersive.screens.headerFilters
import com.music.spotui.ui.look.LocalReduceMotion
import org.junit.Assert.assertEquals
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
class HomeTopBarTest {
    @get:Rule val rule = createComposeRule()
    private val labels = mapOf(
        "" to "All", "music-chip" to "Music", "podcasts-chip" to "Podcasts", "audiobooks-chip" to "Audiobooks",
    )

    @Test fun liveChildrenStayWithTheirParentAndRespectDisabledPodcastFeatures() {
        val saved = HomeSubChips.byParent.toMap()
        try {
            HomeSubChips.byParent["music-chip"] = listOf("new" to "New", "new" to "New", " " to "Empty", "missing" to "")
            HomeSubChips.byParent["podcasts-chip"] = listOf("episodes" to "Episodes")
            assertEquals(listOf("", "music-chip"), headerFilters("episodes", labels, false).map { it.key })
            assertEquals(listOf("", "music-chip", "new"), headerFilters("new", labels, false).map { it.key })
            assertEquals(labels.keys.toList(), headerFilters("", labels, true).map { it.key })
            assertEquals("episodes", headerFilters("podcasts-chip", labels, true).last().key)
        } finally {
            HomeSubChips.byParent.clear()
            HomeSubChips.byParent.putAll(saved)
        }
    }

    @Test fun changingStylesRetainsFacetAndAllThreeNavigationActions() {
        val header = mutableStateOf(HomeHeader.GLASS_RAIL)
        val selected = mutableStateOf("")
        val actions = mutableListOf<String>()
        var height = 0
        rule.setContent {
            LayoutChecks.host {
                AlternateHomeHeader(header.value, "Spotless", false, selected.value, labels, true,
                    { selected.value = it }, { 0f }, false, false, { actions += "friends" }, { actions += "inbox" },
                    { actions += "profile" }, { height = it })
            }
        }
        for (variant in listOf(HomeHeader.GLASS_RAIL, HomeHeader.UNDERLINE, HomeHeader.SINGLE_ROW)) {
            rule.runOnIdle { header.value = variant }
            for (action in listOf("friends", "inbox", "profile")) {
                rule.onNodeWithTag("home_header_$action").assertIsDisplayed()
                    .assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp).assertHasClickAction().performClick()
                rule.runOnIdle { assertEquals(action, actions.last()) }
            }
            if (variant == HomeHeader.SINGLE_ROW) rule.onNodeWithTag("home_header_select").performClick()
            val music = rule.onNodeWithTag("home_header_filter_music-chip")
            if (variant != HomeHeader.GLASS_RAIL) music.assertIsSelected()
            music.assertIsDisplayed().performClick()
            if (variant == HomeHeader.SINGLE_ROW) rule.onNodeWithTag("home_header_menu").assertDoesNotExist()
            rule.runOnIdle {
                assertEquals("music-chip", selected.value)
                assertTrue(height > 0)
            }
        }
        assertEquals(9, actions.size)
    }

    @Config(qualifiers = "w320dp-h700dp-xhdpi")
    @Test fun doubleSizeRtlCanReachEveryFilterWithoutMotion() {
        val header = mutableStateOf(HomeHeader.GLASS_RAIL)
        val selected = mutableStateOf("")
        rule.setContent {
            val density = LocalDensity.current
            LayoutChecks.host {
                CompositionLocalProvider(
                    LocalDensity provides Density(density.density, 2f),
                    LocalLayoutDirection provides LayoutDirection.Rtl,
                    LocalReduceMotion provides true,
                ) {
                    AlternateHomeHeader(header.value, "Spotless", false, selected.value, labels, true,
                        { selected.value = it }, { 0f }, false, true, {}, {}, {}, {})
                }
            }
        }
        for (style in listOf(HomeHeader.GLASS_RAIL, HomeHeader.UNDERLINE, HomeHeader.SINGLE_ROW)) {
            rule.runOnIdle { header.value = style }
            for (target in listOf("music-chip", "podcasts-chip", "audiobooks-chip", "")) {
                if (style == HomeHeader.SINGLE_ROW) rule.onNodeWithTag("home_header_select").assertIsDisplayed().performClick()
                rule.onNodeWithTag("home_header_filter_" + target.ifEmpty { "all" }).performScrollTo()
                    .assertIsDisplayed().assertHasClickAction().performClick()
                rule.runOnIdle { assertEquals(target, selected.value) }
            }
        }
    }
}
