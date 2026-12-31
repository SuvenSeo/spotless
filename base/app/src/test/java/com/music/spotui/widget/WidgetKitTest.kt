/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.widget

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import com.music.spotui.shortcuts.HomeShortcuts
import com.music.spotui.ui.navigation.Routes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class)
class WidgetKitTest {
    @Test fun aRestartKeepsTheSongAndShowsItPaused() {
        val app = RuntimeEnvironment.getApplication()
        assertTrue(WidgetKit.saved(app).idle)
        WidgetKit.save(app, QueueWidgetContent.of("Nightcall", "Kavinsky", "https://i/cover", playing = true, queue = emptyList()))
        val back = WidgetKit.saved(app)
        assertEquals("Nightcall", back.title)
        assertEquals("https://i/cover", back.coverUrl)
        assertFalse(back.playing)
    }

    @Test fun aRoundedCoverHasClearCorners() {
        val red = Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        val round = WidgetKit.rounded(red, 8f / 48f)
        assertEquals(0, Color.alpha(round.getPixel(0, 0)))
        assertEquals(Color.RED, round.getPixel(24, 24))
    }

    @Test fun aCardWithASongOpensThePlayer() {
        val open = checkNotNull(WidgetKit.openCard(RuntimeEnvironment.getApplication(), idle = false))
        assertEquals(Routes.Player.route, HomeShortcuts.intentRoute(shadowOf(open).savedIntent))
    }
}
