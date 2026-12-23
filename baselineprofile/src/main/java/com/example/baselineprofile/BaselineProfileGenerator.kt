package com.example.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Generates Baseline Profile rules for Kroma cold startup, Home feed scrolling,
 * tab switching to Explore, and Explore grid scrolling.
 *
 * Run on a rooted device or API 33+ device/emulator with:
 * `./gradlew :app:generateReleaseBaselineProfile`
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {

    @get:Rule
    val baselineProfileRule = BaselineProfileRule()

    @Test
    fun generateStartupAndScrollProfile() {
        baselineProfileRule.collect(
            packageName = TARGET_PACKAGE,
            includeInStartupProfile = true,
        ) {
            pressHome()
            startActivityAndWait()

            // Dismiss onboarding if shown on fresh install
            device.findObject(By.text("Get Started"))?.click()
            device.findObject(By.text("Skip"))?.click()
            device.waitForIdle()

            // Scroll the Home feed
            val homeFeed = device.wait(Until.findObject(By.res("home_feed_list")), TIMEOUT_MS)
            if (homeFeed != null) {
                homeFeed.setGestureMargin(device.displayWidth / 5)
                homeFeed.fling(Direction.DOWN)
                device.waitForIdle()
            }

            // Switch to Explore tab and scroll the wallpaper grid
            val exploreTab = device.wait(Until.findObject(By.res("nav_explore")), TIMEOUT_MS)
                ?: device.findObject(By.desc("Explore"))
            exploreTab?.click()
            device.waitForIdle()

            val exploreGrid = device.wait(Until.findObject(By.res("explore_grid")), TIMEOUT_MS)
            if (exploreGrid != null) {
                exploreGrid.setGestureMargin(device.displayWidth / 5)
                exploreGrid.fling(Direction.DOWN)
                device.waitForIdle()
                exploreGrid.fling(Direction.UP)
                device.waitForIdle()
            }
        }
    }

    private companion object {
        const val TARGET_PACKAGE = "com.aistudio.kroma.vqnzxk"
        const val TIMEOUT_MS = 5_000L
    }
}
