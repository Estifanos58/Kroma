package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.app.CommunityViewModel
import com.example.app.DiscoveryViewModel
import com.example.app.LibraryViewModel
import com.example.app.RotationViewModel
import com.example.app.SettingsViewModel
import com.example.app.WallpaperPreviewViewModel
import com.example.app.navigation.KromaDeepLinks
import com.example.app.navigation.KromaRootApp
import com.example.ui.theme.KromaTheme

class MainActivity : ComponentActivity() {
    private val discoveryViewModel: DiscoveryViewModel by viewModels()
    private val libraryViewModel: LibraryViewModel by viewModels()
    private val rotationViewModel: RotationViewModel by viewModels()
    private val settingsViewModel: SettingsViewModel by viewModels()
    private val previewViewModel: WallpaperPreviewViewModel by viewModels()
    private val communityViewModel: CommunityViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val messageBus = (application as KromaApplication).container.messageBus
        val shortcutDestination = KromaDeepLinks.parseShortcut(intent)
        setContent {
            val settings by settingsViewModel.settings.collectAsStateWithLifecycle()
            KromaTheme(
                themeMode = settings.themeMode,
                dynamicColor = settings.dynamicColor,
            ) {
                KromaRootApp(
                    discoveryViewModel = discoveryViewModel,
                    libraryViewModel = libraryViewModel,
                    rotationViewModel = rotationViewModel,
                    settingsViewModel = settingsViewModel,
                    previewViewModel = previewViewModel,
                    communityViewModel = communityViewModel,
                    messageBus = messageBus,
                    shortcutDestination = shortcutDestination,
                )
            }
        }
    }
}
