package com.example.app.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CollectionsBookmark
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.CollectionsBookmark
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.example.ui.components.FloatingNavItem

const val TAB_HOME = 0
const val TAB_EXPLORE = 1
const val TAB_STUDIO = 2
const val TAB_LIBRARY = 3
const val TAB_SETTINGS = 4

val kromaTabs = listOf(
    FloatingNavItem("Home", Icons.Filled.Home, Icons.Outlined.Home, "nav_home"),
    FloatingNavItem("Explore", Icons.Filled.Explore, Icons.Outlined.Explore, "nav_explore"),
    FloatingNavItem("Studio", Icons.Filled.Palette, Icons.Outlined.Palette, "nav_studio"),
    FloatingNavItem("Library", Icons.Filled.CollectionsBookmark, Icons.Outlined.CollectionsBookmark, "nav_library"),
    FloatingNavItem("Settings", Icons.Filled.Settings, Icons.Outlined.Settings, "nav_settings"),
)

@Stable
class KromaNavState {
    var currentTab by mutableIntStateOf(TAB_HOME)
        private set

    var libraryInitialTab by mutableIntStateOf(0)
        private set

    var showCommunity by mutableStateOf(false)
        private set

    var showAutoRotation by mutableStateOf(false)
        private set

    var showProceduralStudio by mutableStateOf(false)
        private set

    fun selectTab(index: Int) {
        currentTab = index
    }

    fun openFavoritesInLibrary() {
        currentTab = TAB_LIBRARY
        libraryInitialTab = 0
    }

    fun openCommunity() {
        showCommunity = true
    }

    fun closeCommunity() {
        showCommunity = false
    }

    fun openAutoRotation() {
        showAutoRotation = true
    }

    fun closeAutoRotation() {
        showAutoRotation = false
    }

    fun openProceduralStudio() {
        showProceduralStudio = true
    }

    fun closeProceduralStudio() {
        showProceduralStudio = false
    }
}

@Composable
fun rememberKromaNavState(): KromaNavState = remember { KromaNavState() }
