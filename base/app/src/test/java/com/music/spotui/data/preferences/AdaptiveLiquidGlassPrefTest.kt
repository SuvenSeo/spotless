/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.preferences

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.music.spotui.data.settings.SettingsBackup
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AdaptiveLiquidGlassPrefTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val values = ctx.getSharedPreferences("settings_prefs", Context.MODE_PRIVATE)

    @After fun reset() {
        values.edit().clear().commit()
        AdaptiveLiquidGlassPref.init(ctx)
    }

    @Test fun defaultsOnWithoutChangingTheExistingMaterialChoice() {
        values.edit().putBoolean("immersive_liquid_glass", false).commit()
        AdaptiveLiquidGlassPref.init(ctx)
        assertTrue(AdaptiveLiquidGlassPref.on)
        assertFalse(values.getBoolean("immersive_liquid_glass", true))
        assertFalse(values.contains(AdaptiveLiquidGlassPref.KEY))
        AdaptiveLiquidGlassPref.set(ctx, false)
        AdaptiveLiquidGlassPref.init(ctx)
        assertFalse(AdaptiveLiquidGlassPref.on)
        assertFalse(values.getBoolean("immersive_liquid_glass", true))
        AdaptiveLiquidGlassPref.set(ctx, true)
        AdaptiveLiquidGlassPref.init(ctx)
        assertTrue(AdaptiveLiquidGlassPref.on)
    }

    @Test fun importsAndExportsRestoreTheExplicitOptOutImmediately() {
        AdaptiveLiquidGlassPref.set(ctx, false)
        val previous = SettingsBackup.export(ctx).json
        AdaptiveLiquidGlassPref.set(ctx, true)
        assertTrue(AdaptiveLiquidGlassPref.on)
        SettingsBackup.apply(ctx, previous)
        assertFalse(AdaptiveLiquidGlassPref.on)
        assertFalse(AdaptiveLiquidGlassPref.read(ctx))
    }

    @Test fun oldOrMalformedBackupDoesNotOverturnAnExplicitOptOut() {
        AdaptiveLiquidGlassPref.set(ctx, false)
        SettingsBackup.apply(ctx, """{"app":"sonnet","version":1,"prefs":{"settings_prefs":{"immersive_liquid_glass":true}}}""")
        assertFalse(AdaptiveLiquidGlassPref.on)
        val corrupt = """{"app":"sonnet","version":1,"prefs":{"settings_prefs":{"example":true,
            "adaptive_liquid_glass":"yes"}}}"""
        assertThrows(IllegalArgumentException::class.java) { SettingsBackup.apply(ctx, corrupt) }
        assertFalse(values.contains("example"))
        AdaptiveLiquidGlassPref.init(ctx)
        assertFalse(AdaptiveLiquidGlassPref.on)
    }
}
