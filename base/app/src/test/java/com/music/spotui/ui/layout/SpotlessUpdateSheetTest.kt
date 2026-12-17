/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.layout

import android.content.Context
import android.text.format.Formatter
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import app.myspoti.engine.BuildConfig
import app.myspoti.engine.R
import app.myspoti.extensions.ProtectedSurface
import app.myspoti.extensions.SurfaceGuard
import com.music.spotui.UpdatePrompt
import com.music.spotui.ui.components.AboutSheet
import com.music.spotui.data.api.AppUpdater
import com.music.spotui.data.api.UpdateChecker
import com.music.spotui.data.preferences.AutoUpdateCheckPref
import com.music.spotui.data.preferences.Look
import com.music.spotui.ui.immersive.sheets.InstalledReleaseSheet
import com.music.spotui.ui.immersive.sheets.SpotlessUpdateSheet
import com.music.spotui.ui.immersive.sheets.updateNotes
import com.music.spotui.ui.immersive.shell.immersiveHazeSource
import com.music.spotui.ui.look.LocalLook
import com.music.spotui.updateRelease
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w390dp-h844dp-xhdpi", application = app.myspoti.MyspotiApplication::class)
class SpotlessUpdateSheetTest {
    @get:Rule val rule = createComposeRule()
    private val app get() = RuntimeEnvironment.getApplication()
    private val release = UpdateChecker.Release(
        "99.2.3", "https://example.invalid/releases/99.2.3",
        "• Playback: Skipped songs stay skipped.\n• FLAC only: Skip unavailable tracks.\n• Library search: Search scrolls into view.",
        "https://example.invalid/arm.apk", apkBytes = 45_001_229L,
    )

    @After fun reset() {
        updateRelease.value = null
        AppUpdater.reset()
        AutoUpdateCheckPref.set(app, true)
    }

    private fun open(release: UpdateChecker.Release, look: Look = Look.IMMERSIVE) {
        AutoUpdateCheckPref.set(app, false)
        updateRelease.value = release
        rule.setContent {
            CompositionLocalProvider(LocalLook provides look) {
                LayoutChecks.host {
                    Box(Modifier.fillMaxSize().immersiveHazeSource())
                    UpdatePrompt()
                }
            }
        }
    }

    @Test fun entryUsesDeviceMetadataAndKeepsPermissionAndDismissalGuards() {
        shadowOf(app.packageManager).setCanRequestPackageInstalls(false)
        open(release)
        val title = app.getString(R.string.spotless_update_title)
        rule.onNodeWithText(title).assertIsDisplayed()
        rule.onNodeWithText(BuildConfig.VERSION_NAME, substring = true).assertIsDisplayed()
        rule.onNodeWithText(release.version, substring = true).assertIsDisplayed()
        rule.onNodeWithText("Playback").assertIsDisplayed()
        rule.onNodeWithText("Library search").assertIsDisplayed()
        assertTrue(ProtectedSurface.UPDATE in SurfaceGuard.app.state.value)
        assertFullPlanThenUpdate(R.string.spotless_update_now)
        rule.onNodeWithText(app.getString(R.string.update_allow)).assertIsDisplayed()
        assertEquals(AppUpdater.State.NeedsPermission, AppUpdater.state.value)
        rule.onNodeWithText(app.getString(R.string.age_assurance_intro_cta_not_now)).performClick()
        rule.onNodeWithText(title).assertDoesNotExist()
        assertNull(updateRelease.value)
        assertEquals(AppUpdater.State.Idle, AppUpdater.state.value)
        assertEquals(release.version, app.getSharedPreferences("updates", Context.MODE_PRIVATE).getString("dismissed", null))
        assertFalse(ProtectedSurface.UPDATE in SurfaceGuard.app.state.value)
    }

    private fun assertFullPlanThenUpdate(labelId: Int) {
        val size = Formatter.formatShortFileSize(app, release.apkBytes)
        // The download and space may legitimately have equal numbers. The plan label must be
        // truthful, but only the separately named action can advance to the installer gate.
        val plan = app.getString(R.string.update_plan_full, size)
        rule.waitUntil(timeoutMillis = 5_000) {
            rule.onAllNodes(hasText(plan)).fetchSemanticsNodes().size == 1
        }
        rule.onNodeWithText(plan).assertIsDisplayed()
        rule.onNodeWithText(app.getString(labelId)).assertIsDisplayed().assertHasClickAction().performClick()
    }

    @Test fun classicShowsTheSameFullPlanAndHonorsInstallPermission() {
        shadowOf(app.packageManager).setCanRequestPackageInstalls(false)
        open(release, Look.CLASSIC)
        assertFullPlanThenUpdate(R.string.version_sunsetting_dialog_cta_update)
        rule.onNodeWithText(app.getString(R.string.update_allow)).assertIsDisplayed()
        assertEquals(AppUpdater.State.NeedsPermission, AppUpdater.state.value)
    }

    @Test fun skippedVersionNotesCanExpandWithoutStartingAnInstall() {
        val grouped = com.music.spotui.data.api.ReleaseHistoryView(
            "15.0.0",
            listOf(
                com.music.spotui.data.api.VersionNotes("15.0.3", "Latest change"),
                com.music.spotui.data.api.VersionNotes("15.0.2", "One skipped change"),
                com.music.spotui.data.api.VersionNotes("15.0.1", "Earlier skipped change"),
            ),
        )
        rule.setContent {
            CompositionLocalProvider(LocalLook provides Look.IMMERSIVE) {
                LayoutChecks.host { InstalledReleaseSheet("Latest change", history = grouped) {} }
            }
        }
        rule.onNodeWithText(app.getString(R.string.spotless_notes_since, "15.0.0")).assertIsDisplayed()
        rule.onNodeWithText("Latest change").assertIsDisplayed()
        rule.onNodeWithText("One skipped change").assertIsDisplayed()
        rule.onNodeWithText("Earlier skipped change").assertDoesNotExist()
        val expand = app.getString(R.string.spotless_notes_show_earlier)
        rule.onNode(hasScrollAction()).performScrollToNode(hasText(expand))
        rule.onNodeWithText(expand).performClick()
        rule.onNode(hasScrollAction()).performScrollToNode(hasText("Earlier skipped change"))
        rule.onNodeWithText("Earlier skipped change").assertIsDisplayed()
        assertEquals(AppUpdater.State.Idle, AppUpdater.state.value)
    }

    @Test fun installedNotesNeverBorrowOrDismissAnAvailableUpdate() {
        AutoUpdateCheckPref.set(app, false)
        val prefs = app.getSharedPreferences("updates", Context.MODE_PRIVATE)
        prefs.edit().putString("version", release.version).putString("url", release.pageUrl)
            .putString("notes", "Unrelated pending release").putString("apk", release.apkUrl)
            .putLong("checked_at", System.currentTimeMillis() - 300_000).apply()
        val before = prefs.all
        try {
            rule.setContent {
                CompositionLocalProvider(LocalLook provides Look.IMMERSIVE) {
                    LayoutChecks.host {
                        Box(Modifier.fillMaxSize().immersiveHazeSource())
                        AboutSheet(onDismiss = { error("Reading notes must return to About") })
                    }
                }
            }
            val row = rule.onNodeWithText(app.getString(R.string.spotless_update_title))
            val available = rule.onNodeWithText(app.getString(R.string.updates_available, release.version))
            available.assertIsDisplayed()
            val notes = updateNotes(UpdateChecker.cleanNotes(BuildConfig.INSTALLED_RELEASE_NOTES))
            when (BuildConfig.VERSION_NAME) {
                "16.0.1" -> assertEquals(listOf("Landscape player", "Spotify backup", "Artist pages", "Scrolling and lyrics", "Network playback"), notes.map { it.title })
                "16.0.0" -> assertEquals(listOf("Offline downloads", "Playback", "Liked Songs", "Settings"), notes.map { it.title })
                "14.1.9" -> assertEquals(listOf("Home top bar", "About"), notes.map { it.title })
                "15.0.13" -> assertEquals(listOf("Lyrics and Queue glass"), notes.map { it.title })
                "15.0.14" -> assertEquals(listOf("Smaller update downloads"), notes.map { it.title })
                "15.0.12" -> assertEquals(listOf("Aperture Home", "Album and playlist glass", "Bottom navigation"), notes.map { it.title })
                "15.0.11" -> assertEquals(listOf("Aperture Home", "Fluid Motion and Back", "Scrolling", "Liquid Glass", "Diagnostics"), notes.map { it.title })
                "15.0.10" -> assertEquals(listOf("Lossless recovery", "Fluid Motion", "Aperture Home", "Haptics"), notes.map { it.title })
                "15.0.9" -> assertEquals(listOf("Keep the queue playing"), notes.map { it.title })
                "15.0.8" -> assertEquals(listOf("Studio layout", "Your previous look stays saved"), notes.map { it.title })
                "15.0.7" -> assertEquals(listOf("Spotless 13 look", "Your settings stay put"), notes.map { it.title })
                "15.0.6" -> assertEquals(listOf("Mini-player", "Navigation", "Lyrics and Queue", "Compact layouts", "Feedback"), notes.map { it.title })
                "15.0.5" -> assertEquals(listOf("Original Home"), notes.map { it.title })
                "15.0.4" -> assertEquals(listOf("What’s new"), notes.map { it.title })
                "15.0.3" -> assertEquals(listOf("Fluid Motion"), notes.map { it.title })
                "15.0.2" -> assertEquals(listOf("Home layout"), notes.map { it.title })
                "15.0.1" -> assertEquals(listOf("Aperture", "Recommendations"), notes.map { it.title })
                "15.0.0" -> {
                    assertEquals("Aperture", notes.firstOrNull()?.title)
                    assertTrue("Spotless 15 must contain more than one shipped change",
                        notes.count { it.title.isNotBlank() } >= 2)
                }
            }
            if (notes.isEmpty()) {
                // Local builds need not have a changelog section. Never substitute the cached offer.
                row.assertDoesNotExist()
            } else {
                row.assertIsDisplayed().assertHasClickAction().performClick()
                available.assertDoesNotExist()
                rule.onNodeWithText(app.getString(R.string.about_notices)).assertDoesNotExist()
                val installedLabel = "${app.getString(R.string.app_name)} ${BuildConfig.VERSION_NAME}  ·  " +
                    app.getString(R.string.spotless_update_installed)
                rule.onNodeWithText(installedLabel).assertIsDisplayed()
                // The sheet and a note may have the same heading; assert the shipped note text.
                rule.onNodeWithText(notes.first().let { it.detail.ifBlank { it.title } }).assertIsDisplayed()
                if (BuildConfig.VERSION_NAME == "14.1.9") {
                    rule.onNodeWithText("Home top bar").assertIsDisplayed()
                    rule.onNodeWithText("About").assertIsDisplayed()
                }
                rule.onNodeWithText("Unrelated pending release").assertDoesNotExist()
                rule.onNodeWithText(app.getString(R.string.spotless_update_now), substring = true).assertDoesNotExist()
                assertTrue(ProtectedSurface.ABOUT in SurfaceGuard.app.state.value)
                assertFalse(ProtectedSurface.UPDATE in SurfaceGuard.app.state.value)
                rule.onNodeWithText(app.getString(R.string.done)).assertIsDisplayed().assertHasClickAction().performClick()
                available.assertIsDisplayed().assertHasClickAction()
                rule.onNodeWithText(app.getString(R.string.updates_check)).assertIsDisplayed()
            }
            assertEquals(before, prefs.all)
            assertNull(updateRelease.value)
            assertEquals(AppUpdater.State.Idle, AppUpdater.state.value)
        } finally {
            prefs.edit().clear().apply()
        }
    }

    @Test fun aboutHandsOffToTheSameGlassPromptWithoutStartingAnInstall() {
        AutoUpdateCheckPref.set(app, false)
        shadowOf(app.packageManager).setCanRequestPackageInstalls(false)
        val prefs = app.getSharedPreferences("updates", Context.MODE_PRIVATE)
        prefs.edit().putString("version", release.version).putString("url", release.pageUrl)
            .putString("notes", release.notes).putString("apk", release.apkUrl)
            .putLong("apk_bytes", release.apkBytes).apply()

        try {
            rule.setContent {
                CompositionLocalProvider(LocalLook provides Look.IMMERSIVE) {
                    LayoutChecks.host {
                        var about by remember { mutableStateOf(true) }
                        Box(Modifier.fillMaxSize().immersiveHazeSource())
                        if (about) AboutSheet(onDismiss = { about = false })
                        UpdatePrompt()
                    }
                }
            }

            val title = app.getString(R.string.spotless_update_title)
            // The installed notes row may use the same title; the update action is not yet open.
            rule.onNodeWithText(app.getString(R.string.spotless_update_now), substring = true).assertDoesNotExist()
            rule.onNodeWithText(app.getString(R.string.updates_changes)).assertDoesNotExist()
            val notices = rule.onNodeWithText(app.getString(R.string.about_notices))
            notices.assertIsDisplayed().performClick()
            rule.onNodeWithText(app.getString(R.string.about_provenance)).assertIsDisplayed()
            notices.performClick()
            rule.onNodeWithText(app.getString(R.string.updates_available, release.version))
                .assertIsDisplayed().assertHasClickAction().performClick()
            rule.onNodeWithText(title).assertIsDisplayed()
            rule.onNodeWithText("Playback").assertIsDisplayed()
            notices.assertDoesNotExist()
            assertEquals(AppUpdater.State.Idle, AppUpdater.state.value)
            assertTrue(ProtectedSurface.UPDATE in SurfaceGuard.app.state.value)
            assertFalse(ProtectedSurface.ABOUT in SurfaceGuard.app.state.value)

            assertFullPlanThenUpdate(R.string.spotless_update_now)
            rule.onNodeWithText(app.getString(R.string.update_allow)).assertIsDisplayed()
            assertEquals(AppUpdater.State.NeedsPermission, AppUpdater.state.value)
        } finally {
            prefs.edit().clear().apply()
        }
    }

    @Test fun noApkOpensTheReleasePageWithoutClaimingADownloadSize() {
        open(release.copy(apkUrl = "", notes = ""))
        rule.onNodeWithText(app.getString(R.string.spotless_update_now)).assertIsDisplayed().performClick()
        rule.waitForIdle()
        assertEquals(release.pageUrl, shadowOf(app).nextStartedActivity.dataString)
        assertNull(updateRelease.value)
    }

    @Test fun transferCanBeHiddenAndCheckedUpdateWaitsForExplicitInstall() {
        val state = mutableStateOf<AppUpdater.State>(AppUpdater.State.Downloading(10_000L, 40_000L))
        var hides = 0
        var installs = 0
        rule.setContent {
            SpotlessUpdateSheet(release.copy(apkSha256 = "a".repeat(64)), state.value,
                onUpdate = { installs++ }, onLater = { hides++ })
        }
        rule.onNodeWithText(app.getString(R.string.updater_pause)).assertHasClickAction()
        rule.onNodeWithText(app.getString(R.string.updater_hide)).performClick()
        rule.runOnIdle {
            assertEquals(1, hides)
            assertEquals(0, installs)
            state.value = AppUpdater.State.Paused
        }
        rule.onNodeWithText(app.getString(R.string.updater_resume)).assertHasClickAction()
        rule.runOnIdle { state.value = AppUpdater.State.Ready }
        rule.onNodeWithText(app.getString(R.string.updater_install)).performClick()
        rule.runOnIdle { assertEquals(1, installs) }
    }

    @Test fun eachFailureExplainsTheNextStepWithoutLeakingExceptionText() {
        val messages = AppUpdater.Problem.values().map {
            AppUpdater.statusText(app, AppUpdater.State.Failed("private exception text", it))!!
        }
        assertFalse(messages.any { "private exception text" in it })
        assertEquals(messages.size, messages.distinct().size)
        assertTrue(AppUpdater.State.Pausing.busy)
        assertFalse(AppUpdater.State.Paused.busy)
        assertFalse(AppUpdater.State.Installing.canHide)
    }

    @Test fun busyShowsTheTransferInsteadOfActionsAndFailureHasASafeRetry() {
        val state = mutableStateOf<AppUpdater.State>(AppUpdater.State.Downloading(10_000L, 40_000L))
        var retried = false
        rule.setContent {
            SpotlessUpdateSheet(release, state.value, onUpdate = { retried = true }, onLater = {})
        }
        rule.onNodeWithText(AppUpdater.statusText(app, state.value)!!).assertIsDisplayed()
        rule.onNodeWithText(app.getString(R.string.age_assurance_intro_cta_not_now)).assertDoesNotExist()
        rule.onNodeWithText(app.getString(R.string.spotless_update_now), substring = true).assertDoesNotExist()
        rule.runOnIdle { state.value = AppUpdater.State.Failed("private exception text") }
        rule.onNodeWithText("private exception text", substring = true).assertDoesNotExist()
        rule.onNodeWithText(app.getString(R.string.spotless_update_failed)).assertIsDisplayed()
        rule.onNodeWithText(app.getString(R.string.update_retry)).performClick()
        rule.runOnIdle { assertTrue(retried) }
    }

}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w390dp-h844dp-xhdpi", application = app.myspoti.MyspotiApplication::class)
class LargeFontUpdateSheetTest {
    // Apply Android's real configuration before the activity and the sheet's separate window are created.
    @get:Rule(order = 0) val largeText = object : ExternalResource() {
        override fun before() = RuntimeEnvironment.setFontScale(2f)
        override fun after() = RuntimeEnvironment.setFontScale(1f)
    }
    @get:Rule(order = 1) val rule = createComposeRule()

    @Test fun installedNotesKeepDoneReachableAtDoubleFontScale() {
        val app = RuntimeEnvironment.getApplication()
        val notes = (1..24).joinToString("\n") { "• Item $it: A change in the installed version." }
        var done = 0
        rule.setContent { InstalledReleaseSheet(notes) { done++ } }
        val scroll = rule.onNode(hasScrollAction())
        scroll.performScrollToNode(hasText("Item 24"))
        rule.onNodeWithText("Item 24").assertIsDisplayed()
        val label = app.getString(R.string.done)
        val button = rule.onNodeWithText(label)
        if (!button.isDisplayed()) scroll.performScrollToNode(hasText(label))
        button.assertIsDisplayed().assertHasClickAction().performClick()
        rule.runOnIdle { assertEquals(1, done) }
    }

    @Test fun meteredFallbackShowsItsCostWhenNotesAreScrolled() {
        val app = RuntimeEnvironment.getApplication()
        val release = UpdateChecker.Release("99.2.3", "https://example.invalid/release",
            (1..24).joinToString("\n") { "• Item $it: One more release note." },
            apkUrl = "https://example.invalid/arm.apk", apkBytes = 45_001_229L)
        val state = mutableStateOf<AppUpdater.State>(AppUpdater.State.Idle)
        var approvals = 0
        rule.setContent {
            SpotlessUpdateSheet(release, state.value, onUpdate = { approvals++ }, onLater = {})
        }
        rule.onNode(hasScrollAction()).performScrollToNode(hasText("Item 24"))
        rule.onNodeWithText("Item 24").assertIsDisplayed()
        val consent = AppUpdater.State.ConfirmFull(release.apkBytes, spaceWasShort = true)
        rule.runOnIdle { state.value = consent }
        rule.onNodeWithText(checkNotNull(AppUpdater.statusText(app, consent))).assertIsDisplayed()
        rule.runOnIdle { assertEquals(0, approvals) }
        rule.onNodeWithText(app.getString(R.string.update_use_full))
            .assertIsDisplayed().assertHasClickAction().performClick()
        rule.runOnIdle { assertEquals(1, approvals) }
    }

    @Test fun longNotesAndLargeTextStillReachBothActions() {
        val app = RuntimeEnvironment.getApplication()
        val long = UpdateChecker.Release("99.2.3", "https://example.invalid/release",
            (1..24).joinToString("\n") { "• Item $it: Longer notes for this release." },
            apkUrl = "https://example.invalid/arm.apk", apkBytes = 45_001_229L)
        var updates = 0
        var dismissals = 0
        rule.setContent {
            SpotlessUpdateSheet(long, AppUpdater.State.Idle, onUpdate = { updates++ }, onLater = { dismissals++ })
        }
        val scroll = rule.onNode(hasScrollAction())
        scroll.performScrollToNode(hasText("Item 24"))
        rule.onNodeWithText("Item 24").assertIsDisplayed()
        for (id in listOf(R.string.spotless_update_now, R.string.age_assurance_intro_cta_not_now)) {
            val label = app.getString(id)
            val button = rule.onNodeWithText(label, substring = true)
            // Prefetched semantics are not proof that the preceding row has been scrolled.
            if (!button.isDisplayed()) scroll.performScrollToNode(hasText(label, substring = true))
            button.assertIsDisplayed().assertHasClickAction()
            button.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { getLayout ->
                val results = mutableListOf<TextLayoutResult>()
                assertTrue(getLayout(results))
                val layout = results.single()
                assertEquals(2f, layout.layoutInput.density.fontScale, .001f)
                assertFalse(layout.didOverflowWidth)
                assertFalse(layout.isLineEllipsized(layout.lineCount - 1))
            }
            button.performClick()
        }
        rule.runOnIdle { assertEquals(1, updates); assertEquals(1, dismissals) }
    }
}
