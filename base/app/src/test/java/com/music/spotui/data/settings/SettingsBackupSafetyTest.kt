/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.settings

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], manifest = Config.NONE, application = Application::class)
class SettingsBackupSafetyTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private fun prefs(name: String) = app.getSharedPreferences(name, Context.MODE_PRIVATE)
    private fun restored(raw: String) = SettingsBackup.write(app, raw)

    @Test fun portableSoundAndContentRoundTripWithoutLoginOrCalibration() {
        val sound = prefs("equalizer_prefs")
        val main = prefs("myspoti_prefs")
        val display = prefs("settings_prefs")
        val hidden = prefs("HiddenSongs")
        val filters = prefs("content_filters")
        assertTrue(sound.edit().putFloat("speed", 1f).putFloat("gain0", 0f).putBoolean("compatible_output", true).commit())
        assertTrue(main.edit().putBoolean("LoggedIn", true).putString("confirmed_library_profile", "SYNTHETIC")
            .putFloat("automix_start_lead", 120f).commit())
        assertTrue(display.edit().putLong("example_long", 7L).commit())
        assertTrue(hidden.edit().putString("songs", """[{"id":"demo","title":"Demo track"}]""").commit())
        assertTrue(filters.edit().putBoolean("hide_explicit", true).commit())
        val json = SettingsBackup.export(app).json
        assertEquals(2, JSONObject(json).getInt("version"))
        for (key in arrayOf("LoggedIn", "confirmed_library_profile", "automix_start_lead", "compatible_output")) {
            assertFalse(json.contains(key))
        }
        listOf(sound, main, display, hidden, filters).forEach { assertTrue(it.edit().clear().commit()) }
        restored(json)
        assertEquals(1f, sound.getFloat("speed", -1f), 0f)
        assertEquals(0f, sound.getFloat("gain0", -1f), 0f)
        assertFalse(sound.contains("compatible_output"))
        assertEquals(7L, display.getLong("example_long", -1L))
        assertTrue(hidden.getString("songs", "")!!.contains("Demo track"))
        assertTrue(filters.getBoolean("hide_explicit", false))
        assertTrue(main.all.isEmpty())
    }

    @Test fun legacyDocumentsOmitDeviceStateAndNormalizeKnownTypes() {
        val main = prefs("myspoti_prefs")
        assertTrue(main.edit().putFloat("automix_start_lead", 115.25f).putBoolean("LoggedIn", false).commit())
        restored("""{"app":"sonnet","version":1,"prefs":{
            "myspoti_prefs":{"automix_start_lead":120,"LoggedIn":true,"confirmed_library_profile":"SYNTHETIC"},
            "equalizer_prefs":{"speed":1,"gain0":0,"preamp":-2,"spatial_width":2.5,"crossfeed_strength":1},
            "settings_prefs":{"crossfade_seconds":4}}}""")
        assertEquals(115.25f, main.getFloat("automix_start_lead", -1f), 0f)
        assertFalse(main.getBoolean("LoggedIn", true))
        assertFalse(main.contains("confirmed_library_profile"))
        assertFalse(main.getBoolean("automix_on", true))
        assertEquals(4, prefs("settings_prefs").getInt("crossfade_seconds", -1))
        assertEquals(1f, prefs("equalizer_prefs").getFloat("speed", -1f), 0f)
        assertEquals(-2f, prefs("equalizer_prefs").getFloat("preamp", -1f), 0f)
        assertEquals(2.5f, prefs("equalizer_prefs").getFloat("spatial_width", -1f), 0f)
    }

    @Test fun secondStoreCommitFalseRollsBackEarlierAndFailedStore() {
        val first = prefs("myspoti_prefs")
        val second = prefs("settings_prefs")
        assertTrue(first.edit().putBoolean("automix_on", true).commit())
        assertTrue(second.edit().putInt("crossfade_seconds", 6).commit())
        var attempts = 0
        val failing = object : SharedPreferences by second {
            override fun edit(): SharedPreferences.Editor {
                val editor = second.edit()
                return object : SharedPreferences.Editor by editor {
                    override fun commit(): Boolean {
                        attempts++
                        val actual = editor.commit()
                        return actual && attempts > 1
                    }
                }
            }
        }
        val e = assertThrows(SettingsBackup.StorageFailure::class.java) {
            SettingsBackup.write("""{"app":"sonnet","version":2,"prefs":{
                "myspoti_prefs":{"automix_on":false,"new_pref":true},
                "settings_prefs":{"crossfade_seconds":0}}}""") { name ->
                if (name == "settings_prefs") failing else prefs(name)
            }
        }
        assertTrue(e.rollbackCompleted)
        assertEquals(2, attempts)
        assertTrue(first.getBoolean("automix_on", false))
        assertFalse(first.contains("new_pref"))
        assertEquals(6, second.getInt("crossfade_seconds", 0))
    }

    @Test fun invalidLaterStoreDoesNotTouchAnEarlierStore() {
        val main = prefs("myspoti_prefs")
        assertTrue(main.edit().putBoolean("strict_lossless", true).commit())
        for (bad in listOf("0", "2.1", "\"1\"", "{\"type\":\"float\",\"value\":\"NaN\"}")) {
            assertThrows(IllegalArgumentException::class.java) {
                restored("""{"app":"sonnet","version":1,"prefs":{
                    "myspoti_prefs":{"strict_lossless":false},
                    "equalizer_prefs":{"speed":$bad}}}""")
            }
            assertTrue(main.getBoolean("strict_lossless", false))
            assertFalse(prefs("equalizer_prefs").contains("speed"))
        }
    }
}
