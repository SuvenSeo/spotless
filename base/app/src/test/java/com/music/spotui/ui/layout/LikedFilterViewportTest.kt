/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.layout

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.data.preferences.Look
import com.music.spotui.ui.immersive.screens.*
import com.music.spotui.ui.look.LocalLook
import com.music.spotui.ui.look.LocalReduceMotion
import java.time.Instant
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xhdpi", application = app.myspoti.MyspotiApplication::class)
class LikedFilterViewportTest {
    @get:Rule val rule = createComposeRule()
    private val track = SongsModel(1,"A Song","Night Drive","First Artist","","spotify:track:sample",
        spotifyTrackId="sample",durationMs=300_000,albumId="album",artistIds=listOf("artist"))
    private val catalog = LikedFacetIndex.build(listOf(track),emptyMap(),emptySet(), Instant.EPOCH)

    @Test @Config(qualifiers = "w320dp-h480dp-xhdpi", fontScale = 2f)
    fun shortWideTypeCanScrollChoicesAndApply() = sizedChooser()

    @Test @Config(qualifiers = "w740dp-h360dp-land-xhdpi", fontScale = 1.7f)
    fun landscapeCanScrollChoicesAndApply() = sizedChooser()

    @Test @Config(qualifiers = "w320dp-h350dp-xhdpi", fontScale = 2f)
    fun reducedViewportStillHasSeparateApplyAndScrollableBody() = sizedChooser()

    private fun sizedChooser() {
        var applied: Set<LikedFacetKey>? = null
        rule.setContent {
            CompositionLocalProvider(LocalLook provides Look.IMMERSIVE, LocalReduceMotion provides true) {
                LayoutChecks.host {
                    Box(Modifier.fillMaxSize()) {
                        var draft by remember { mutableStateOf(emptySet<LikedFacetKey>()) }
                        var query by remember { mutableStateOf("") }
                        var facet by remember { mutableStateOf<LikedFacet?>(null) }
                        LikedFilterSheet(catalog, draft, query, facet, { draft = it }, { query = it },
                            { facet = it }, onDismiss = {}, onApply = { applied = draft })
                    }
                }
            }
        }
        val search = rule.onNodeWithTag("liked-filter-search")
        search.assertIsDisplayed().performTextInput("First Artist")
        search.performImeAction()
        val options = rule.onNodeWithTag("liked-filter-options")
        val match = hasText("First Artist") and hasClickAction() and !hasSetTextAction()
        options.assertHeightIsAtLeast(48.dp).performScrollToNode(match)
        rule.onNode(match).assertIsDisplayed().performSemanticsAction(SemanticsActions.OnClick).assertIsOn()
        rule.onNodeWithText("Apply").assertIsDisplayed().assertHeightIsAtLeast(48.dp).performSemanticsAction(SemanticsActions.OnClick)
        rule.runOnIdle { assertEquals(setOf(LikedFacetKey(LikedFacet.ARTIST, "id:artist")), applied) }
    }

    @Test fun ownerScopedRestoreKeepsDraftButNeverAppliesItOrShowsItToAnotherOwner() {
        val state = StateRestorationTester(rule)
        val owner = mutableStateOf("111111111111111111111111")
        lateinit var read: () -> LikedFilterState
        lateinit var set: (LikedFilterState) -> Unit
        state.setContent {
            val current = owner.value
            val remembered = rememberLikedFilterState("spotify:collection:tracks", current)
            read = { remembered.value.forScope("spotify:collection:tracks", owner.value) }
            set = { remembered.value = it }
        }
        val selection = LikedFilterState("spotify:collection:tracks", owner.value, setOf(RecentLikes),
            draft = setOf(DownloadedLikes), query = "downloads", group = LikedFacet.DOWNLOAD)
        rule.runOnIdle { set(selection) }
        state.emulateSavedInstanceStateRestore()
        rule.runOnIdle {
            assertEquals(selection, read())
            owner.value = "222222222222222222222222"
        }
        rule.runOnIdle {
            assertTrue(read().applied.isEmpty())
            assertNull(read().draft)
            assertEquals("", read().query)
        }
    }
}
