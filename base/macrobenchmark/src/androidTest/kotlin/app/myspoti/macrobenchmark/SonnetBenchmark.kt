package app.myspoti.macrobenchmark

import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.ExperimentalMacrobenchmarkApi
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalMacrobenchmarkApi::class)
@RunWith(AndroidJUnit4::class)
class SonnetBenchmark {
    @get:Rule val benchmark = MacrobenchmarkRule()

    private val target: String
        get() = (InstrumentationRegistry.getArguments().getString("sonnetPackage")
            ?: "app.spotless.music.beta.dev").also {
            require(it in setOf("app.spotless.music.beta.dev", "app.spotless.music.beta",
                "app.spotless.music", "app.spotless.music.dev"))
        }

    private val compilation: CompilationMode
        get() = when (InstrumentationRegistry.getArguments().getString("spotlessCompilation")) {
            null, "installed" -> CompilationMode.Ignore()
            "requireProfile" -> CompilationMode.Partial(
                baselineProfileMode = androidx.benchmark.macro.BaselineProfileMode.Require,
            )
            "none" -> CompilationMode.None()
            else -> error("Use installed, requireProfile or none.")
        }

    @Test fun coldLaunch() = benchmark.measureRepeated(
        packageName = target,
        metrics = listOf(StartupTimingMetric()),
        compilationMode = compilation,
        startupMode = StartupMode.COLD,
        iterations = 10,
        setupBlock = { pressHome() },
    ) { startActivityAndWait() }

    @Test fun homeScroll() = benchmark.measureRepeated(
        packageName = target,
        metrics = listOf(FrameTimingMetric()),
        compilationMode = compilation,
        iterations = 10,
        setupBlock = {
            startActivityAndWait()
            val home = checkNotNull(device.wait(Until.findObject(By.res(HOME)), 20_000)) {
                "Open Immersive Home with a populated test feed before running this benchmark."
            }
            // Restore one end of the same long feed outside the measured window.
            home.setGestureMargin(device.displayWidth / 12)
            check(home.isScrollable)
            var swipes = 0
            while (home.fling(androidx.test.uiautomator.Direction.UP, 5_000)) {
                check(++swipes < 8) { "Could not restore the start of the test fixture." }
            }
            device.waitForIdle()
            // Verify movement outside the measured block, not merely that input was injected.
            val before = home.children.map { it.visibleBounds }
            home.scroll(androidx.test.uiautomator.Direction.DOWN, 0.5f)
            device.waitForIdle()
            val after = checkNotNull(device.findObject(By.res(HOME))).children.map { it.visibleBounds }
            check(before.isNotEmpty() && after.isNotEmpty() && before != after) { "Home did not visibly scroll." }
            home.fling(androidx.test.uiautomator.Direction.UP, 5_000)
            device.waitForIdle()
        },
    ) {
        val home = checkNotNull(device.findObject(By.res(HOME)))
        val bounds = home.visibleBounds
        val x = bounds.centerX()
        val low = bounds.top + bounds.height() * 7 / 10
        val high = bounds.top + bounds.height() * 3 / 10
        repeat(3) {
            check(device.swipe(x, low, x, high, 24))
            check(device.swipe(x, high, x, low, 24))
        }
    }

    @Test fun openAndClosePlayer() = benchmark.measureRepeated(
        packageName = target,
        metrics = listOf(FrameTimingMetric()),
        compilationMode = compilation,
        iterations = 10,
        setupBlock = {
            startActivityAndWait()
            check(device.wait(Until.hasObject(By.res(HOME)), 20_000))
            check(device.wait(Until.hasObject(By.res("spotless_mini_player")), 5_000)) {
                "Load a paused local test track first."
            }
            device.waitForIdle()
        },
    ) {
        checkNotNull(device.findObject(By.res("spotless_mini_player"))).click()
        check(device.wait(Until.hasObject(By.res("spotless_player")), 5_000))
        device.waitForIdle()
        device.pressBack()
        check(device.wait(Until.gone(By.res("spotless_player")), 5_000))
        device.waitForIdle()
    }

    private companion object {
        const val HOME = "sonnet_home_scroll"
    }
}
