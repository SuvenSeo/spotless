package app.myspoti.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The paths every session takes: a cold start to Home, a scroll down Home, and the player opened
 * from the mini player. Run on a phone that is signed in, so Home has content:
 * ./gradlew -Pbaselineprofile :baselineprofile:connectedBenchmarkAndroidTest
 */
@RunWith(AndroidJUnit4::class)
class StartupProfile {
    @get:Rule val rule = BaselineProfileRule()

    private val target: String
        get() = requireNotNull(InstrumentationRegistry.getArguments().getString("spotlessProfileTarget"))
            .also { require(it in setOf("app.spotless.music", "app.spotless.music.dev",
                "app.spotless.music.beta", "app.spotless.music.beta.dev")) }

    // Keep player/scroll classes out of the startup-only DEX layout.
    @Test
    fun startup() = rule.collect(packageName = target, includeInStartupProfile = true) {
        pressHome()
        startActivityAndWait()
        check(device.wait(Until.hasObject(By.res(HOME)), 20_000)) { "Requires a populated Immersive Home fixture." }
    }

    @Test
    fun homeAndPlayer() = rule.collect(packageName = target, includeInStartupProfile = false) {
        pressHome()
        startActivityAndWait()
        val list = checkNotNull(device.wait(Until.findObject(By.res(HOME)), 20_000))
        list.setGestureMargin(device.displayWidth / 12)
        require(list.isScrollable) { "Use a long Home fixture." }
        // A false result means there is no more in this direction, not necessarily no movement.
        list.fling(Direction.UP)
        device.waitForIdle()
        val before = list.children.map { it.visibleBounds }
        list.scroll(Direction.DOWN, 0.7f)
        device.waitForIdle()
        val after = checkNotNull(device.findObject(By.res(HOME))).children.map { it.visibleBounds }
        check(before.isNotEmpty() && after.isNotEmpty() && before != after) { "No verified feed movement." }
        list.fling(Direction.UP)
        device.waitForIdle()
        checkNotNull(device.wait(Until.findObject(By.res("spotless_mini_player")), 5_000)) {
            "A paused test track is required."
        }.click()
        check(device.wait(Until.hasObject(By.res("spotless_player")), 5_000)) { "Player did not open." }
        device.waitForIdle()
        device.pressBack()
        check(device.wait(Until.gone(By.res("spotless_player")), 5_000))
    }

    private companion object {
        const val HOME = "sonnet_home_scroll"
    }
}
