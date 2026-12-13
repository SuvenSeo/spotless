/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.preferences

import android.content.Context
import app.myspoti.engine.R
import com.music.spotui.ui.immersive.pages.homeTitleRes
import com.music.spotui.ui.screens.SettingsSearch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = app.myspoti.MyspotiApplication::class)
class HomeLayoutPrefTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val store get() = app.getSharedPreferences("settings_prefs", Context.MODE_PRIVATE)

    @After fun reset() {
        HomeLayoutPref.set(app, HomeLayout.CURRENT)
        store.edit().remove("home_layout").remove("previous_home_layout").commit()
    }

    @Test fun newInstallAndBothLegacySwitchStatesStayPut() {
        store.edit().remove("home_layout").remove("previous_home_layout").commit()
        assertEquals(HomeLayout.CURRENT, HomeLayoutPref.read(app))
        store.edit().putBoolean("previous_home_layout", false).commit()
        assertEquals(HomeLayout.CURRENT, HomeLayoutPref.read(app))
        store.edit().putBoolean("previous_home_layout", true).commit()
        assertEquals(HomeLayout.PREVIOUS, HomeLayoutPref.read(app))
        assertFalse(store.contains("home_layout"))
        HomeLayoutPref.set(app, HomeLayout.PRISM)
        assertEquals(HomeLayout.PRISM, HomeLayoutPref.read(app))
        assertFalse(PreviousHomeLayoutPref.on)
        assertFalse(store.getBoolean("previous_home_layout", true))
    }

    @Test fun allChoicesPersistByNameAndTheOldSwitchStillMapsBothWays() {
        assertEquals(listOf("CURRENT", "APERTURE", "RECORD_DESK", "REWIND", "PRISM", "LISTENING_ROOM", "PREVIOUS"),
            HomeLayout.entries.map { it.name })
        HomeLayout.entries.forEach { layout ->
            HomeLayoutPref.set(app, layout)
            assertEquals(layout.name, store.getString("home_layout", null))
            assertEquals(layout, HomeLayoutPref.current)
            assertEquals(layout, HomeLayoutPref.read(app))
            assertEquals(layout == HomeLayout.PREVIOUS, PreviousHomeLayoutPref.on)
            assertEquals(layout == HomeLayout.PREVIOUS, PreviousHomeLayoutPref.read(app))
        }
        PreviousHomeLayoutPref.set(app, false)
        assertEquals(HomeLayout.CURRENT, HomeLayoutPref.current)
        PreviousHomeLayoutPref.set(app, true)
        assertTrue(PreviousHomeLayoutPref.on)
        assertEquals(HomeLayout.PREVIOUS, HomeLayoutPref.read(app))
    }

    @Test fun unknownOrMalformedImportsDoNotBreakHome() {
        store.edit().putBoolean("previous_home_layout", true).putString("home_layout", "FUTURE").commit()
        assertEquals(HomeLayout.CURRENT, HomeLayoutPref.read(app))
        store.edit().putInt("home_layout", 42).commit()
        assertEquals(HomeLayout.CURRENT, HomeLayoutPref.read(app))
        store.edit().remove("home_layout").putString("previous_home_layout", "broken").commit()
        assertEquals(HomeLayout.CURRENT, HomeLayoutPref.read(app))
    }

    @Test fun settingsSearchFindsPickerByStyleNameAndFormerSwitchTitle() {
        val titles = HomeLayout.entries.map { it.homeTitleRes } + R.string.settings_previous_home_layout_title
        titles.forEach { id ->
            val hits = SettingsSearch.search(SettingsSearch.immersive, app.getString(id)) { app.getString(it) }
                .filter { it.place == "HomeLayout" }
            assertEquals(listOf(R.string.settings_home_layout_title), hits.map { it.title })
        }
    }
}
