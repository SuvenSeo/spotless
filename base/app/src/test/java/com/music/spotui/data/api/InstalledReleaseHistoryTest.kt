/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.api

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class InstalledReleaseHistoryTest {
    @Test fun recordsOnlyObservedStableVersionsAndKeepsPriorAcrossRestarts() {
        val app = RuntimeEnvironment.getApplication()
        app.getSharedPreferences("spotless_release_history", Context.MODE_PRIVATE).edit().clear().commit()
        InstalledReleaseHistory.observe(app, "15.0.1")
        assertNull(InstalledReleaseHistory.previous(app, "15.0.1"))
        InstalledReleaseHistory.observe(app, "15.0.3-beta.1")
        InstalledReleaseHistory.observe(app, "15.0.4")
        InstalledReleaseHistory.observe(app, "15.0.4")
        assertEquals("15.0.1", InstalledReleaseHistory.previous(app, "15.0.4"))
        assertNull(InstalledReleaseHistory.previous(app, "15.0.5"))
        InstalledReleaseHistory.observe(app, "15.0.3")
        assertNull(InstalledReleaseHistory.previous(app, "15.0.3"))
    }
}
