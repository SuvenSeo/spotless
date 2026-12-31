/* SPDX-License-Identifier: GPL-3.0-only */
package app.myspoti

import com.music.spotui.data.preferences.Look
import com.music.spotui.data.preferences.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Test

class SplashForTest {
    @Test fun theLaunchScreenHasTheColourOfThePageAfterIt() {
        assertEquals(Splash.DARK, splashFor(Look.IMMERSIVE, ThemeMode.DARK))
        assertEquals(Splash.LIGHT, splashFor(Look.IMMERSIVE, ThemeMode.LIGHT))
        assertEquals(Splash.SYSTEM, splashFor(Look.IMMERSIVE, ThemeMode.SYSTEM))
    }

    @Test fun classicStaysDark() {
        ThemeMode.entries.forEach { assertEquals(Splash.DARK, splashFor(Look.CLASSIC, it)) }
    }
}
