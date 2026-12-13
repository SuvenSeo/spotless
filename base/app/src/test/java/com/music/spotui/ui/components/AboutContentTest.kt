/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.components

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import app.myspoti.engine.BuildConfig
import app.myspoti.engine.R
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
    @get:Rule val rule = createComposeRule()

    @Test
    fun keepsIdentityAndUpdaterWithoutCommunityOrDonationLinks() {
        val app = RuntimeEnvironment.getApplication()
        rule.setContent { AboutContent(onReviewUpdate = {}) }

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
}
