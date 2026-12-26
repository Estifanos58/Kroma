package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.core.database.EditRecipeEntity
import com.example.core.database.KromaDatabase
import com.example.domain.model.AppliedHistoryEntry
import com.example.domain.model.EditorFilterPreset
import com.example.domain.model.EditorParams
import com.example.domain.model.LicenseInfo
import com.example.domain.model.MediaType
import com.example.domain.model.RotationTriggerMode
import com.example.domain.model.ThemeMode
import com.example.domain.model.Wallpaper
import com.example.domain.model.WallpaperTarget
import com.example.feature.detail.WallpaperFitPreviewScreen
import com.example.feature.rotation.BatteryHealthCard
import com.example.feature.rotation.RotationHistoryUndoCard
import com.example.feature.rotation.SmartRotationTriggersCard
import com.example.feature.studio.ProceduralGeneratorScreen
import com.example.platform.media.DominantColorExtractor
import com.example.platform.media.EditRecipeCodec
import com.example.platform.media.ImageEditorRenderer
import com.example.platform.media.ProceduralParams
import com.example.platform.media.ProceduralPreset
import com.example.platform.media.ProceduralWallpaperGenerator
import com.example.platform.scheduling.RotationTriggerEvaluator
import com.example.ui.theme.KromaTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class Phase3And4FeatureTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun testContext(): Context = ApplicationProvider.getApplicationContext()

    private fun sampleWallpaper(localPath: String): Wallpaper = Wallpaper(
        id = "wp_phase3_1",
        providerId = "wikimedia",
        providerItemId = "1001",
        mediaType = MediaType.IMAGE,
        title = "Obsidian Peaks",
        previewUri = "file://$localPath",
        thumbnailUri = "file://$localPath",
        downloadUri = null,
        localFilePath = localPath,
        license = LicenseInfo(
            licenseId = "cc0",
            licenseName = "CC0",
            licenseUri = "https://creativecommons.org/publicdomain/zero/1.0/",
            rightsStatement = "Public domain",
            attributionText = "Test Artist",
            isDownloadAllowed = true,
            isEditableAllowed = true,
            isRedistributionAllowed = true,
            isAttributionRequired = false,
            isShareAlike = false,
            isNoDerivatives = false,
        ),
        width = 120,
        height = 240,
    )

    private fun createTempPng(name: String, color: Int = Color.rgb(30, 180, 140)): File {
        val file = File(testContext().cacheDir, name)
        val bmp = Bitmap.createBitmap(120, 240, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(color)
        FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()
        return file
    }

    @Test
    fun dominantColorExtractor_extractsVividAndDarkPalettes() {
        val vivid = Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(32, 160, 240))
        }
        val vividPalette = DominantColorExtractor.extractPalette(vivid)
        assertNotNull(vividPalette)
        assertFalse(vividPalette!!.isDark)
        assertTrue(vividPalette.primaryHex.startsWith("#"))
        vivid.recycle()

        val dark = Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(6, 8, 12))
        }
        val darkPalette = DominantColorExtractor.extractPalette(dark)
        assertNotNull(darkPalette)
        assertTrue(darkPalette!!.isDark)
        dark.recycle()
    }

    @Test
    fun imageEditorRenderer_pairedHomeBitmap_preservesSizeAndDimsBrightness() {
        val src = Bitmap.createBitmap(120, 240, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(220, 220, 220))
        }
        val paired = ImageEditorRenderer.renderPairedHomeBitmap(
            source = src,
            dimAmount = 0.45f,
            blurRadius = 4f,
        )
        assertEquals(src.width, paired.width)
        assertEquals(src.height, paired.height)
        val srcLuma = Color.red(src.getPixel(60, 120))
        val pairedLuma = Color.red(paired.getPixel(60, 120))
        assertTrue("Expected paired Home bitmap ($pairedLuma) to be darker than source ($srcLuma)", pairedLuma < srcLuma)
        src.recycle()
        paired.recycle()
    }

    @Test
    fun editRecipeCodec_roundTripsAllFieldsAndFallsBackSafely() {
        val params = EditorParams(
            rotationDegrees = 90f,
            flipHorizontal = true,
            flipVertical = false,
            cropZoom = 2.25f,
            panX = -0.35f,
            panY = 0.4f,
            brightness = 0.15f,
            contrast = 1.3f,
            saturation = 0.7f,
            warmth = -0.2f,
            blurRadius = 10f,
            filterPreset = EditorFilterPreset.AMOLED_CRISP,
            overlayColorHex = 0xFF112233L,
            overlayAlpha = 0.35f,
            gradientOverlay = true,
            overlayText = "Kroma Studio",
            textSizeSp = 36f,
            textColorHex = 0xFF7DF9C6L,
            textAlignment = 2,
            textVerticalBias = 0.25f,
        )
        val decoded = EditRecipeCodec.decode(EditRecipeCodec.encode(params))
        assertEquals(params, decoded)
        assertEquals(EditorParams(), EditRecipeCodec.decode(null))
        assertEquals(EditorParams(), EditRecipeCodec.decode("{invalid json"))
    }

    @Test
    fun rotationTriggerEvaluator_checksAllModesAndOemTips() {
        assertTrue(RotationTriggerEvaluator.isTriggerSatisfied(RotationTriggerMode.ALWAYS, 12, false))
        assertFalse(RotationTriggerEvaluator.isTriggerSatisfied(RotationTriggerMode.DARK_MODE_ONLY, 22, false))
        assertTrue(RotationTriggerEvaluator.isTriggerSatisfied(RotationTriggerMode.DARK_MODE_ONLY, 12, true))
        assertTrue(RotationTriggerEvaluator.isTriggerSatisfied(RotationTriggerMode.NIGHT_HOURS, 21, false))
        assertTrue(RotationTriggerEvaluator.isTriggerSatisfied(RotationTriggerMode.NIGHT_HOURS, 5, false))
        assertFalse(RotationTriggerEvaluator.isTriggerSatisfied(RotationTriggerMode.NIGHT_HOURS, 13, false))
        assertTrue(RotationTriggerEvaluator.isTriggerSatisfied(RotationTriggerMode.DAY_HOURS, 10, false))
        assertFalse(RotationTriggerEvaluator.isTriggerSatisfied(RotationTriggerMode.DAY_HOURS, 22, false))

        assertTrue(RotationTriggerEvaluator.oemTipFor("Samsung", false).contains("Deep Sleeping"))
        assertTrue(RotationTriggerEvaluator.oemTipFor("Xiaomi", false).contains("Autostart"))
        assertTrue(RotationTriggerEvaluator.oemTipFor("OnePlus", false).contains("OnePlus"))
        assertTrue(RotationTriggerEvaluator.oemTipFor("GenericPhone", false).contains("unrestricted"))
        assertTrue(RotationTriggerEvaluator.oemTipFor("Samsung", true).contains("Unrestricted background"))

        assertTrue(RotationTriggerEvaluator.isTranssionOem("TECNO MOBILE LIMITED", "TECNO"))
        assertTrue(RotationTriggerEvaluator.isTranssionOem("Infinix", "Infinix"))
        assertTrue(RotationTriggerEvaluator.isTranssionOem("TRANSSION", "itel"))
        assertFalse(RotationTriggerEvaluator.isTranssionOem("Google", "google"))

        assertEquals("Tecno · HiOS", RotationTriggerEvaluator.oemDisplayNameFor("TECNO MOBILE LIMITED", "TECNO"))
        assertEquals("Infinix · XOS", RotationTriggerEvaluator.oemDisplayNameFor("TRANSSION", "Infinix"))
        assertEquals("itel · itelOS", RotationTriggerEvaluator.oemDisplayNameFor("itel", "itel"))

        assertTrue(RotationTriggerEvaluator.oemTipFor("TECNO", false).contains("Phone Master"))
        assertTrue(RotationTriggerEvaluator.oemTipFor("Infinix", false).contains("Battery Lab"))
        assertTrue(RotationTriggerEvaluator.oemTipFor("TRANSSION", false, brand = "itel").contains("itelOS"))
        assertTrue(RotationTriggerEvaluator.oemTipFor("TECNO", true).contains("Phone Master"))

        val tecnoChecklist = RotationTriggerEvaluator.checklistFor("TECNO", "TECNO", ignoringOptimizations = false)
        assertTrue(tecnoChecklist.any { it.contains("Unrestricted") })
        assertTrue(tecnoChecklist.any { it.contains("Phone Master") })
        assertTrue(tecnoChecklist.any { it.contains("Recents") })

        val transsionIntents = RotationTriggerEvaluator.buildBatterySettingsIntents("com.aistudio.kroma.vqnzxk", "TECNO", "TECNO")
        assertTrue(transsionIntents.any { it.component?.packageName?.contains("transsion") == true })
        assertTrue(transsionIntents.any { it.action == android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS })
        assertTrue(transsionIntents.any { it.action == android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS })
        assertTrue(transsionIntents.none { it.action == android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS })
    }

    @Test
    fun liveWallpaperRotationLogic_checksDueTimeDelayAndPoolWrap() {
        val now = 10_000_000L
        assertFalse(
            com.example.platform.livewallpaper.LiveWallpaperRotationLogic.isRotationDue(
                enabled = false,
                mode = com.example.domain.model.LiveWallpaperMode.PARALLAX_IMAGE,
                intervalMinutes = 60L,
                lastRotatedAtMs = 0L,
                nowMs = now,
            ),
        )
        assertFalse(
            com.example.platform.livewallpaper.LiveWallpaperRotationLogic.isRotationDue(
                enabled = true,
                mode = com.example.domain.model.LiveWallpaperMode.VIDEO,
                intervalMinutes = 60L,
                lastRotatedAtMs = 0L,
                nowMs = now,
            ),
        )
        assertTrue(
            com.example.platform.livewallpaper.LiveWallpaperRotationLogic.isRotationDue(
                enabled = true,
                mode = com.example.domain.model.LiveWallpaperMode.PARALLAX_IMAGE,
                intervalMinutes = 60L,
                lastRotatedAtMs = 0L,
                nowMs = now,
            ),
        )
        assertFalse(
            com.example.platform.livewallpaper.LiveWallpaperRotationLogic.isRotationDue(
                enabled = true,
                mode = com.example.domain.model.LiveWallpaperMode.PARALLAX_IMAGE,
                intervalMinutes = 60L,
                lastRotatedAtMs = now - 30 * 60_000L,
                nowMs = now,
            ),
        )
        assertTrue(
            com.example.platform.livewallpaper.LiveWallpaperRotationLogic.isRotationDue(
                enabled = true,
                mode = com.example.domain.model.LiveWallpaperMode.PARALLAX_IMAGE,
                intervalMinutes = 60L,
                lastRotatedAtMs = now - 60 * 60_000L,
                nowMs = now,
            ),
        )
        assertEquals(
            30 * 60_000L,
            com.example.platform.livewallpaper.LiveWallpaperRotationLogic.remainingDelayMs(
                intervalMinutes = 60L,
                lastRotatedAtMs = now - 30 * 60_000L,
                nowMs = now,
            ),
        )
        assertEquals(
            "/b.jpg",
            com.example.platform.livewallpaper.LiveWallpaperRotationLogic.selectNextPoolPath(
                listOf("/a.jpg", "/b.jpg", "/c.jpg"),
                "/a.jpg",
            ),
        )
        assertEquals(
            "/a.jpg",
            com.example.platform.livewallpaper.LiveWallpaperRotationLogic.selectNextPoolPath(
                listOf("/a.jpg", "/b.jpg", "/c.jpg"),
                "/c.jpg",
            ),
        )
    }

    @Test
    fun proceduralGenerator_rendersDistinctSeedsViaCanvasFallback() {
        val aura1 = ProceduralWallpaperGenerator.render(
            width = 160,
            height = 320,
            params = ProceduralParams(preset = ProceduralPreset.OBSIDIAN_AURA, seed = 11),
            forceCanvasFallback = true,
        )
        val aura2 = ProceduralWallpaperGenerator.render(
            width = 160,
            height = 320,
            params = ProceduralParams(preset = ProceduralPreset.OBSIDIAN_AURA, seed = 77),
            forceCanvasFallback = true,
        )
        val grid = ProceduralWallpaperGenerator.render(
            width = 160,
            height = 320,
            params = ProceduralParams(preset = ProceduralPreset.BRUTALIST_GRID, seed = 11),
            forceCanvasFallback = true,
        )
        assertEquals(160, aura1.width)
        assertEquals(320, grid.height)
        var differences = 0
        for (y in 20 until 300 step 20) {
            for (x in 20 until 140 step 20) {
                if (aura1.getPixel(x, y) != aura2.getPixel(x, y)) differences++
            }
        }
        assertTrue("Expected distinct seeds to produce different pixels", differences > 0)
        assertNotEquals(aura1.getPixel(80, 160), Color.TRANSPARENT)
        aura1.recycle()
        aura2.recycle()
        grid.recycle()
    }

    @Test
    fun roomMigration5To6_createsEditRecipesTableAndIndex() {
        val context = testContext()
        val dbName = "kroma_migration_5_6_test.db"
        context.deleteDatabase(dbName)

        val callback = object : SupportSQLiteOpenHelper.Callback(5) {
            override fun onCreate(db: SupportSQLiteDatabase) {
                // Minimal v5 schema baseline (only validating additive v5 -> v6 migration)
                db.execSQL("CREATE TABLE IF NOT EXISTS favorites (mediaId TEXT NOT NULL PRIMARY KEY, savedAt INTEGER NOT NULL)")
            }

            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(callback)
                .build(),
        )
        val db = helper.writableDatabase
        KromaDatabase.MIGRATION_5_6.migrate(db)

        db.query("SELECT name FROM sqlite_master WHERE type='table' AND name='edit_recipes'").use { c ->
            assertTrue("edit_recipes table should exist after MIGRATION_5_6", c.moveToFirst())
        }
        db.query("SELECT name FROM sqlite_master WHERE type='index' AND name='index_edit_recipes_updatedAt'").use { c ->
            assertTrue("index_edit_recipes_updatedAt should exist after MIGRATION_5_6", c.moveToFirst())
        }
        helper.close()
        context.deleteDatabase(dbName)
    }

    @Test
    fun editRecipeDao_upsertGetAndDeleteRoundTrip() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(testContext(), KromaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val dao = db.editRecipeDao()
            val encoded = EditRecipeCodec.encode(EditorParams(contrast = 1.4f, filterPreset = EditorFilterPreset.NOIR))
            dao.upsert(EditRecipeEntity(mediaId = "wp_1", paramsJson = encoded, updatedAt = 100L))
            val loaded = dao.getByMediaId("wp_1")
            assertNotNull(loaded)
            assertEquals(EditorFilterPreset.NOIR, EditRecipeCodec.decode(loaded!!.paramsJson).filterPreset)
            assertEquals(1.4f, EditRecipeCodec.decode(loaded.paramsJson).contrast, 0.001f)
            dao.deleteByMediaId("wp_1")
            assertNull(dao.getByMediaId("wp_1"))
        } finally {
            db.close()
        }
    }

    @Test
    fun fitPreviewScreen_togglesPaletteAndPairedApplyLabel() {
        val tmp = createTempPng("phase3_preview.png")
        val wp = sampleWallpaper(tmp.absolutePath)
        var pairedConfirmed = false

        composeRule.setContent {
            KromaTheme(themeMode = ThemeMode.DARK, dynamicColor = false) {
                WallpaperFitPreviewScreen(
                    wallpaper = wp,
                    screenWidthPx = 1080,
                    screenHeightPx = 2400,
                    isApplying = false,
                    statusMessage = null,
                    onBack = {},
                    onConfirmApply = { _, _ -> },
                    onConfirmPairedApply = { pairedConfirmed = true },
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("fit_palette_preview_toggle").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("fit_paired_mode_toggle").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Apply Paired Lock & Soft Home").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertTrue(pairedConfirmed)
        tmp.delete()
    }

    @Test
    fun proceduralGeneratorScreen_randomizesSeedAndSaves() {
        var savedParams: ProceduralParams? = null
        composeRule.setContent {
            KromaTheme(themeMode = ThemeMode.DARK, dynamicColor = false) {
                ProceduralGeneratorScreen(
                    isSaving = false,
                    onBack = {},
                    onSave = { savedParams = it },
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("procedural_preset_MINT_MESH").performClick()
        composeRule.onNodeWithTag("procedural_randomize_button").performClick()
        composeRule.onNodeWithTag("procedural_save_button").performClick()
        composeRule.waitForIdle()
        assertNotNull(savedParams)
        assertEquals(ProceduralPreset.MINT_MESH, savedParams!!.preset)
    }

    @Test
    fun smartRotationCards_handleTriggerSelectionUndoAndBatteryCard() {
        var selectedMode: RotationTriggerMode? = null
        var prefetchToggled = false
        var undoClicked = false
        val history = listOf(
            AppliedHistoryEntry(rowId = 1L, mediaId = "wp_a", target = WallpaperTarget.HOME, timestamp = 1_700_000_000_000L),
            AppliedHistoryEntry(rowId = 2L, mediaId = "wp_b", target = WallpaperTarget.HOME, timestamp = 1_700_000_100_000L),
        )
        val tmp = createTempPng("phase3_card.png")
        val wpMap = mapOf("wp_a" to sampleWallpaper(tmp.absolutePath).copy(id = "wp_a", title = "Dusk"))

        composeRule.setContent {
            KromaTheme(themeMode = ThemeMode.DARK, dynamicColor = false) {
                androidx.compose.foundation.layout.Column(
                    modifier = androidx.compose.ui.Modifier.verticalScroll(rememberScrollState()),
                ) {
                    SmartRotationTriggersCard(
                        triggerMode = RotationTriggerMode.ALWAYS,
                        prefetchWifiCharging = false,
                        onSelectTriggerMode = { selectedMode = it },
                        onSetPrefetchWifiCharging = { prefetchToggled = it },
                    )
                    RotationHistoryUndoCard(
                        history = history,
                        wallpapersById = wpMap,
                        activeSlotLabel = "Home",
                        canUndo = true,
                        onUndo = { undoClicked = true },
                    )
                    BatteryHealthCard()
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("rotation_trigger_NIGHT_HOURS").performScrollTo().performClick()
        composeRule.onNodeWithTag("rotation_prefetch_switch").performScrollTo().performClick()
        composeRule.onNodeWithTag("rotation_undo_button").performScrollTo().assertIsEnabled().performClick()
        composeRule.onNodeWithTag("battery_health_card").performScrollTo().assertIsDisplayed()
        composeRule.waitForIdle()

        assertEquals(RotationTriggerMode.NIGHT_HOURS, selectedMode)
        assertTrue(prefetchToggled)
        assertTrue(undoClicked)
        tmp.delete()
    }

    @Test
    fun rotationHistoryUndoCard_disablesUndoWhenInsufficientHistory() {
        composeRule.setContent {
            KromaTheme(themeMode = ThemeMode.DARK, dynamicColor = false) {
                RotationHistoryUndoCard(
                    history = emptyList(),
                    wallpapersById = emptyMap(),
                    activeSlotLabel = "Lock",
                    canUndo = false,
                    onUndo = {},
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("rotation_undo_button").assertIsNotEnabled()
    }
}
