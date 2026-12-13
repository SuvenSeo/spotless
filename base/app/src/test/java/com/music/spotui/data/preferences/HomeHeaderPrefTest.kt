/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.preferences

import android.content.Context
import app.myspoti.engine.R
import com.music.spotui.data.settings.SettingsBackup
import com.music.spotui.ui.immersive.pages.headerTitleRes
import com.music.spotui.ui.screens.SettingsSearch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = app.myspoti.MyspotiApplication::class)
class HomeHeaderPrefTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val store get() = app.getSharedPreferences("settings_prefs", Context.MODE_PRIVATE)

    @After fun reset() {
        HomeHeaderPref.set(app, HomeHeader.CURRENT)
        HomeLayoutPref.set(app, HomeLayout.CURRENT)
        store.edit().remove("home_header").remove("home_layout").remove("previous_home_layout").commit()
    }

    @Test fun currentIsTheDefaultOnNewAndUpgradedInstallsAndBadImports() {
        store.edit().remove("home_header").remove("home_layout").remove("previous_home_layout").commit()
        assertEquals(HomeHeader.CURRENT, HomeHeaderPref.read(app))
        for (previous in listOf(false, true)) {
            store.edit().putBoolean("previous_home_layout", previous).commit()
            assertEquals(HomeHeader.CURRENT, HomeHeaderPref.read(app))
            assertFalse(store.contains("home_header"))
        }
        store.edit().putString("home_header", "FUTURE").commit()
        assertEquals(HomeHeader.CURRENT, HomeHeaderPref.read(app))
        store.edit().putBoolean("home_header", true).commit()
        assertEquals(HomeHeader.CURRENT, HomeHeaderPref.read(app))
        assertEquals(HomeLayout.PREVIOUS, HomeLayoutPref.read(app))
    }

    @Test fun eachNamedHeaderPersistsIndependentlyAcrossEveryHomeLayout() {
        assertEquals(listOf("CURRENT", "GLASS_RAIL", "UNDERLINE", "SINGLE_ROW"), HomeHeader.entries.map { it.name })
        for (header in HomeHeader.entries) {
            HomeHeaderPref.set(app, header)
            for (layout in HomeLayout.entries) {
                HomeLayoutPref.set(app, layout)
                assertEquals(header, HomeHeaderPref.current)
                assertEquals(header, HomeHeaderPref.read(app))
                assertEquals(header.name, store.getString("home_header", null))
                HomeHeaderPref.set(app, HomeHeader.CURRENT)
                assertEquals(layout, HomeLayoutPref.read(app))
                HomeHeaderPref.set(app, header)
                assertEquals(layout, HomeLayoutPref.current)
                assertEquals(layout == HomeLayout.PREVIOUS, PreviousHomeLayoutPref.read(app))
            }
        }
    }

    @Test fun restoreFromBackupPreservesTheChoiceByName() {
        HomeHeaderPref.set(app, HomeHeader.SINGLE_ROW)
        HomeLayoutPref.set(app, HomeLayout.APERTURE)
        val export = SettingsBackup.export(app)
        HomeHeaderPref.set(app, HomeHeader.CURRENT)
        HomeLayoutPref.set(app, HomeLayout.PREVIOUS)
        SettingsBackup.apply(app, export.json)
        assertEquals(HomeHeader.SINGLE_ROW, HomeHeaderPref.read(app))
        assertEquals(HomeLayout.APERTURE, HomeLayoutPref.read(app))
    }

    @Test fun oneImmersiveSearchResultPerPickerEvenWhenSearchingByStyle() {
        val queries = HomeHeader.entries.map { app.getString(it.headerTitleRes) } + listOf("top bar", "home navbar")
        for (query in queries) {
            val hits = SettingsSearch.search(SettingsSearch.immersive, query, app::getString)
                .filter { it.place == "HomeHeader" }
            assertEquals(query, listOf(R.string.home_header_title), hits.map { it.title })
        }
        assertFalse(SettingsSearch.classic.any { it.title == R.string.home_header_title })
    }
}
