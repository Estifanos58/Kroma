package com.example

import android.app.Application
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.example.app.SettingsViewModel
import com.example.core.datastore.SettingsRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OnboardingPersistenceTest {

    @Test
    fun onboardingShownOnlyOnFreshInstall_andSkippedAfterCompletion() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val repo = SettingsRepository(app)

        // Fresh install state: onboarding not completed
        repo.setOnboardingCompleted(false)
        assertFalse(repo.settingsFlow.first().onboardingCompleted)

        val firstLaunchVm = SettingsViewModel(app)
        assertFalse(firstLaunchVm.isSettingsLoaded.value)
        waitUntil { firstLaunchVm.isSettingsLoaded.value }
        assertTrue(firstLaunchVm.isSettingsLoaded.value)
        assertFalse(firstLaunchVm.settings.value.onboardingCompleted)

        // User completes onboarding (Skip or Enter Kroma)
        firstLaunchVm.completeOnboarding()
        waitUntil { firstLaunchVm.settings.value.onboardingCompleted }
        assertTrue(repo.settingsFlow.first().onboardingCompleted)

        // Subsequent cold start with a new ViewModel instance
        val nextLaunchVm = SettingsViewModel(app)
        assertFalse(nextLaunchVm.isSettingsLoaded.value)
        waitUntil { nextLaunchVm.isSettingsLoaded.value }
        assertTrue(nextLaunchVm.isSettingsLoaded.value)
        assertTrue(nextLaunchVm.settings.value.onboardingCompleted)
    }

    private fun waitUntil(timeoutMs: Long = 5_000L, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!predicate() && System.currentTimeMillis() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(15)
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }
}
