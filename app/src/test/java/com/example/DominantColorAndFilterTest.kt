package com.example

import android.graphics.Bitmap
import android.graphics.Color
import com.example.domain.model.LicenseInfo
import com.example.domain.model.MediaType
import com.example.domain.model.Wallpaper
import com.example.domain.model.WallpaperOrientation
import com.example.domain.model.WallpaperQuery
import com.example.domain.policy.DiscoveryLogic
import com.example.domain.policy.DominantColorBucket
import com.example.domain.policy.DominantColorHelper
import com.example.platform.media.DominantColorExtractor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DominantColorAndFilterTest {

    @Test
    fun parseRgb_supports3_6_8DigitHexAndRejectsInvalid() {
        assertEquals(Triple(0, 255, 136), DominantColorHelper.parseRgb("#00FF88"))
        assertEquals(Triple(255, 0, 170), DominantColorHelper.parseRgb("#F0A"))
        assertEquals(Triple(16, 32, 48), DominantColorHelper.parseRgb("#FF102030"))
        assertNull(DominantColorHelper.parseRgb("invalid"))
        assertNull(DominantColorHelper.parseRgb("#12"))
    }

    @Test
    fun classifyBucket_assignsExpectedColorFamilies() {
        assertEquals(DominantColorBucket.OBSIDIAN, DominantColorHelper.classifyBucket("#08090C"))
        assertEquals(DominantColorBucket.SILVER, DominantColorHelper.classifyBucket("#E5E7EB"))
        assertEquals(DominantColorBucket.EMERALD, DominantColorHelper.classifyBucket("#10B981"))
        assertEquals(DominantColorBucket.OCEAN, DominantColorHelper.classifyBucket("#0EA5E9"))
        assertEquals(DominantColorBucket.VIOLET, DominantColorHelper.classifyBucket("#8B5CF6"))
        assertEquals(DominantColorBucket.CRIMSON, DominantColorHelper.classifyBucket("#EF4444"))
        assertEquals(DominantColorBucket.AMBER, DominantColorHelper.classifyBucket("#F59E0B"))
    }

    @Test
    fun filterAndSort_filtersByDominantColorBucket() {
        val emerald = wallpaper("1", "#10B981")
        val obsidian = wallpaper("2", "#050608")
        val crimson = wallpaper("3", "#DC2626")

        val onlyEmerald = DiscoveryLogic.filterAndSort(
            listOf(emerald, obsidian, crimson),
            WallpaperQuery(text = "", dominantColor = DominantColorBucket.EMERALD.key),
        )
        assertEquals(listOf("1"), onlyEmerald.map { it.id })

        assertTrue(DominantColorHelper.matchesFilter("#050608", "obsidian"))
        assertFalse(DominantColorHelper.matchesFilter("#EF4444", "ocean"))
    }

    @Test
    fun dominantColorExtractor_detectsAmoledAndSaturatedColors() {
        val darkBmp = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(4, 5, 8))
        }
        assertEquals("#08090C", DominantColorExtractor.extractFromBitmap(darkBmp))
        darkBmp.recycle()

        val emeraldBmp = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(16, 185, 129))
        }
        val hex = DominantColorExtractor.extractFromBitmap(emeraldBmp)
        assertEquals(DominantColorBucket.EMERALD, DominantColorHelper.classifyBucket(hex))
        emeraldBmp.recycle()
    }

    private fun wallpaper(id: String, hex: String) = Wallpaper(
        id = id,
        providerId = "openverse",
        providerItemId = id,
        mediaType = MediaType.IMAGE,
        title = "Item $id",
        previewUri = "https://example.org/$id.jpg",
        thumbnailUri = "https://example.org/$id-t.jpg",
        downloadUri = "https://example.org/$id.jpg",
        dominantColor = hex,
        license = LicenseInfo("cc0", "CC0", "", "", "", true, true, true, false, false, false),
        orientation = WallpaperOrientation.PORTRAIT,
    )
}
