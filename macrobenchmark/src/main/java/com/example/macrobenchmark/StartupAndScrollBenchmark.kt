package com.example.macrobenchmark

import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Macrobenchmarks measuring Kroma cold startup and feed/grid scrolling.
 *
 * Requires a physical Android device (recommended) or emulator:
 * `./gradlew :macrobenchmark:connectedBenchmarkAndroidTest`
 */
@RunWith(AndroidJUnit4::class)
class StartupAndScrollBenchmark {

    @get:Rule
    val benchmarkRule = MacrobenchmarkRule()

    @Test
    fun coldStartupNoCompilation() = startup(CompilationMode.None())

    @Test
    fun coldStartupBaselineProfile() = startup(CompilationMode.Partial())

    @Test
    fun scrollHomeFeed() = benchmarkRule.measureRepeated(
        packageName = TARGET_PACKAGE,
        metrics = listOf(FrameTimingMetric()),
        compilationMode = CompilationMode.Partial(),
        iterations = 5,
        startupMode = StartupMode.WARM,
        setupBlock = {
            pressHome()
            startActivityAndWait()
            dismissOnboardingIfVisible()
        },
    ) {
        val homeFeed = device.wait(Until.findObject(By.res("home_feed_list")), TIMEOUT_MS)
        if (homeFeed != null) {
            homeFeed.setGestureMargin(device.displayWidth / 5)
            repeat(3) {
                homeFeed.fling(Direction.DOWN)
                device.waitForIdle()
            }
        }
    }

    @Test
    fun scrollExploreGrid() = benchmarkRule.measureRepeated(
        packageName = TARGET_PACKAGE,
        metrics = listOf(FrameTimingMetric()),
        compilationMode = CompilationMode.Partial(),
        iterations = 5,
        startupMode = StartupMode.WARM,
        setupBlock = {
            pressHome()
            startActivityAndWait()
            dismissOnboardingIfVisible()
            val exploreTab = device.wait(Until.findObject(By.res("nav_explore")), TIMEOUT_MS)
                ?: device.findObject(By.desc("Explore"))
            exploreTab?.click()
            device.waitForIdle()
        },
    ) {
        val exploreGrid = device.wait(Until.findObject(By.res("explore_grid")), TIMEOUT_MS)
        if (exploreGrid != null) {
            exploreGrid.setGestureMargin(device.displayWidth / 5)
            repeat(3) {
                exploreGrid.fling(Direction.DOWN)
                device.waitForIdle()
            }
        }
    }

    private fun startup(compilationMode: CompilationMode) = benchmarkRule.measureRepeated(
        packageName = TARGET_PACKAGE,
        metrics = listOf(StartupTimingMetric()),
        compilationMode = compilationMode,
        iterations = 5,
        startupMode = StartupMode.COLD,
        setupBlock = {
            pressHome()
        },
    ) {
        startActivityAndWait()
    }

    private fun androidx.benchmark.macro.MacrobenchmarkScope.dismissOnboardingIfVisible() {
        device.findObject(By.text("Get Started"))?.click()
        device.findObject(By.text("Skip"))?.click()
        device.waitForIdle()
    }

    private companion object {
        const val TARGET_PACKAGE = "com.aistudio.kroma.vqnzxk"
        const val TIMEOUT_MS = 5_000L
    }
}
