package com.example

import androidx.compose.material3.Text
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.example.app.navigation.KromaKeepAliveTabHost
import com.example.domain.model.ThemeMode
import com.example.ui.theme.KromaTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TabNavigationPerformanceTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun keepAliveTabHost_composesLazily_preservesVisitedTabs_andTracksActiveFlag() {
        var currentTab by mutableIntStateOf(0)
        val mounts = IntArray(5)
        val disposes = IntArray(5)
        val activeStates = BooleanArray(5)

        composeRule.setContent {
            KromaTheme(themeMode = ThemeMode.DARK, dynamicColor = false) {
                KromaKeepAliveTabHost(currentTab = currentTab) { tabIndex, isActive ->
                    activeStates[tabIndex] = isActive
                    DisposableEffect(tabIndex) {
                        mounts[tabIndex]++
                        onDispose { disposes[tabIndex]++ }
                    }
                    Text(
                        text = "Tab $tabIndex",
                        modifier = Modifier.testTag("tab_content_$tabIndex"),
                    )
                }
            }
        }

        composeRule.waitForIdle()
        // Only initial tab is composed
        assertEquals(1, mounts[0])
        assertEquals(0, mounts[1])
        assertEquals(true, activeStates[0])
        composeRule.onNodeWithTag("tab_content_0").assertIsDisplayed()

        // Switch to tab 1: tab 0 stays mounted (not disposed), becomes inactive, semantics cleared
        currentTab = 1
        composeRule.waitForIdle()
        assertEquals(1, mounts[0])
        assertEquals(0, disposes[0])
        assertEquals(1, mounts[1])
        assertEquals(false, activeStates[0])
        assertEquals(true, activeStates[1])
        composeRule.onNodeWithTag("tab_content_1").assertIsDisplayed()
        composeRule.onNodeWithTag("tab_content_0").assertDoesNotExist()

        // Switch back to tab 0: zero re-mount, instant reactivation
        currentTab = 0
        composeRule.waitForIdle()
        assertEquals(1, mounts[0])
        assertEquals(0, disposes[0])
        assertEquals(1, mounts[1])
        assertEquals(0, disposes[1])
        assertEquals(true, activeStates[0])
        assertEquals(false, activeStates[1])
        composeRule.onNodeWithTag("tab_content_0").assertIsDisplayed()
        composeRule.onNodeWithTag("tab_content_1").assertDoesNotExist()
    }
}
