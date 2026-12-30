/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.components

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.Density
import app.myspoti.engine.BuildConfig
import app.myspoti.engine.R
import com.music.spotui.data.preferences.Look
import com.music.spotui.ui.immersive.sheets.installedSourceUrl
import com.music.spotui.ui.look.LocalLook
import java.io.File
import org.junit.Assert.assertArrayEquals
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
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = Application::class)
class AboutContentTest {
    // v2 queues the real asset reader's return from Dispatchers.IO on the Compose test
    // scheduler. The old unconfined rule can resume it on the worker during a dialog frame.
    @get:Rule val rule = createComposeRule()

    @Test
    fun classicKeepsIdentityAndUpdaterWithoutCommunityOrDonationLinks() {
        val app = RuntimeEnvironment.getApplication()
        rule.setContent { AboutContent(onReviewUpdate = {}, onWhatsNew = {}) }
        rule.onNodeWithText(app.getString(R.string.spotless_update_title)).assertDoesNotExist()

        rule.onNodeWithText(app.getString(R.string.app_name)).assertIsDisplayed()
        rule.onNodeWithText(BuildConfig.VERSION_NAME, substring = true).assertIsDisplayed()
        rule.onNodeWithText(app.getString(R.string.about_free)).assertIsDisplayed()
        rule.onNodeWithText(app.getString(R.string.updates_check)).assertIsDisplayed()
        // The GPL credit and this fork's own source link (C4) are the only links About keeps.
        rule.onNodeWithText(app.getString(R.string.about_provenance)).assertIsDisplayed()
        rule.onNodeWithText(app.getString(R.string.about_source)).assertIsDisplayed()
        listOf(R.string.about_discord, R.string.about_discord_detail,
            R.string.about_github_detail,
            R.string.support_body, R.string.support_action, R.string.support_github_action,
        ).forEach { rule.onNodeWithText(app.getString(it), useUnmergedTree = true).assertDoesNotExist() }
    }

    @Test fun sourceFollowsTheInstalledReleaseNotTheLatestBranch() {
        val repo = "SuvenSeo/spotless"
        val page = "https://github.com/$repo"
        assertEquals("$page/tree/v14.1.6", installedSourceUrl(repo, "14.1.6", published = true))
        assertEquals("$page/tree/v14.1.7", installedSourceUrl(repo, "14.1.7", published = true))
        assertEquals(page, installedSourceUrl(repo, "14.1.6-beta.1", published = false))
    }

    @Test fun installedNotesMatchOnlyThisBuildsChangelogSection() {
        val log = listOf(File("../../CHANGELOG.md"), File("../CHANGELOG.md")).first { it.isFile }.readLines()
        val version = BuildConfig.VERSION_NAME
        val start = log.indexOf("## $version")
        val expected = if (start < 0) "" else log.drop(start + 1).takeWhile { !it.startsWith("## ") }
            .joinToString("\n").trim()
        if (version.matches(Regex("""\d+\.\d+\.\d+"""))) {
            assertTrue("Published versions must have release notes", expected.isNotBlank())
        }
        assertEquals(expected, BuildConfig.INSTALLED_RELEASE_NOTES)
    }

    @Test fun installedNoticesAreExactLocalCopies() {
        val assets = RuntimeEnvironment.getApplication().assets
        val root = listOf(File("../.."), File("..")).first { it.resolve("THIRD_PARTY_NOTICES.md").isFile }
        val originals = listOf(root.resolve("LICENSE"), root.resolve("THIRD_PARTY_NOTICES.md")) +
            root.resolve("base/licenses").listFiles().orEmpty().filter { it.extension == "txt" }
        assertEquals(originals.map { it.name }.toSet(), assets.list("open-source").orEmpty().toSet())
        originals.forEach { original ->
            assertArrayEquals(original.name, original.readBytes(), assets.open("open-source/${original.name}").use { it.readBytes() })
        }
    }

    @Test
    @Config(qualifiers = "en-rUS-w320dp-h640dp-xhdpi", application = app.myspoti.MyspotiApplication::class)
    fun immersiveHasOneDisclosureWithOfflineCopiesAndExplicitSourceLink() {
        val app = RuntimeEnvironment.getApplication()
        val opened = mutableListOf<String>()
        val browser = object : UriHandler {
            override fun openUri(uri: String) { opened += uri }
        }
        rule.setContent {
            CompositionLocalProvider(
                LocalLook provides Look.IMMERSIVE,
                LocalUriHandler provides browser,
                LocalDensity provides Density(LocalDensity.current.density, 2f),
            ) { AboutContent(onReviewUpdate = {}, onWhatsNew = {}) }
        }
        fun label(id: Int) = rule.onNodeWithText(app.getString(id))
        label(R.string.about_provenance).assertDoesNotExist()
        label(R.string.about_source).assertDoesNotExist()
        label(R.string.spotless_update_title).performScrollTo().assertIsDisplayed().assertHasClickAction()
        label(R.string.updates_check).performScrollTo().assertIsDisplayed()
        label(R.string.about_notices).performScrollTo().assertIsDisplayed().assertHasClickAction().performClick()
        label(R.string.about_provenance).performScrollTo().assertIsDisplayed()
        label(R.string.about_rights).performScrollTo().assertIsDisplayed()

        fun read(id: Int, heading: String) {
            label(id).performScrollTo().assertIsDisplayed().assertHasClickAction().performClick()
            rule.onNode(isDialog()).assertIsDisplayed()
            rule.waitUntil(10_000) {
                rule.onAllNodes(hasText(heading, substring = true)).fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithText(heading, substring = true).assertIsDisplayed()
            rule.onNode(hasScrollToIndexAction()).performScrollToIndex(8)
            label(R.string.done).assertIsDisplayed().performClick()
            rule.onNode(isDialog()).assertDoesNotExist()
        }
        read(R.string.about_licence, "GNU GENERAL PUBLIC LICENSE")
        read(R.string.about_credits, "Myspoti is free software")
        assertTrue(opened.isEmpty())
        rule.onNodeWithText(installedSourceUrl()).performScrollTo().assertIsDisplayed()
        label(R.string.about_source).assertHasClickAction().performClick()
        assertEquals(listOf(installedSourceUrl()), opened)
        label(R.string.about_notices).performScrollTo().performClick()
        label(R.string.about_provenance).assertDoesNotExist()
        label(R.string.updates_check).performScrollTo().assertIsDisplayed()
    }
}
