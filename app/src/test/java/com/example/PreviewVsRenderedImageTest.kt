package com.example

import android.graphics.Bitmap
import android.graphics.Color
import androidx.exifinterface.media.ExifInterface
import com.example.domain.policy.WallpaperCropMath
import com.example.domain.policy.WallpaperCropSpec
import com.example.platform.wallpaper.WallpaperApplyManager
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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
class PreviewVsRenderedImageTest {

    private fun buildFourQuadrantBitmap(width: Int = 800, height: Int = 400): Bitmap {
        val pixels = IntArray(width * height)
        val halfW = width / 2
        val halfH = height / 2
        for (y in 0 until height) {
            val rowOffset = y * width
            val top = y < halfH
            for (x in 0 until width) {
                val left = x < halfW
                pixels[rowOffset + x] = when {
                    top && left -> Color.RED
                    top && !left -> Color.GREEN
                    !top && left -> Color.BLUE
                    else -> Color.YELLOW
                }
            }
        }
        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
            setPixels(pixels, 0, width, 0, 0, width, height)
        }
    }

    @Test
    fun renderExactCropBitmap_leftAndRightPanMatchPreviewSourcePixels() {
        val src = buildFourQuadrantBitmap(width = 800, height = 400)
        val leftSpec = WallpaperCropSpec(zoom = 1f, normPanX = -1f, normPanY = 0f, targetWidthPx = 200, targetHeightPx = 400)
        val rightSpec = WallpaperCropSpec(zoom = 1f, normPanX = 1f, normPanY = 0f, targetWidthPx = 200, targetHeightPx = 400)

        val leftOut = WallpaperApplyManager.renderExactCropBitmap(src, leftSpec, maxDimension = 2560).getOrThrow()
        val rightOut = WallpaperApplyManager.renderExactCropBitmap(src, rightSpec, maxDimension = 2560).getOrThrow()

        assertEquals(200, leftOut.width)
        assertEquals(400, leftOut.height)
        assertEquals(Color.RED, leftOut.getPixel(100, 100))
        assertEquals(Color.BLUE, leftOut.getPixel(100, 300))

        assertEquals(200, rightOut.width)
        assertEquals(400, rightOut.height)
        assertEquals(Color.GREEN, rightOut.getPixel(100, 100))
        assertEquals(Color.YELLOW, rightOut.getPixel(100, 300))

        val rectLeft = WallpaperCropMath.computeSourceCropRect(800, 400, leftSpec)
        val rectRight = WallpaperCropMath.computeSourceCropRect(800, 400, rightSpec)
        assertEquals(0, rectLeft.left)
        assertEquals(600, rectRight.left)

        leftOut.recycle()
        rightOut.recycle()
        src.recycle()
    }

    @Test
    fun renderExactCropBitmap_zoomedTopRightQuadrantMatchesPreviewRect() {
        val src = buildFourQuadrantBitmap(width = 800, height = 800)
        val spec = WallpaperCropSpec(zoom = 2f, normPanX = 1f, normPanY = -1f, targetWidthPx = 300, targetHeightPx = 300)

        val rect = WallpaperCropMath.computeSourceCropRect(800, 800, spec)
        assertEquals(400, rect.left)
        assertEquals(0, rect.top)
        assertEquals(400, rect.width)
        assertEquals(400, rect.height)

        val out = WallpaperApplyManager.renderExactCropBitmap(src, spec, maxDimension = 2560).getOrThrow()
        assertEquals(300, out.width)
        assertEquals(300, out.height)
        assertEquals(Color.GREEN, out.getPixel(150, 150))

        out.recycle()
        src.recycle()
    }

    @Test
    fun renderExactCropBitmap_failsExplicitlyForRecycledBitmap() {
        val bmp = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
        bmp.recycle()
        val result = WallpaperApplyManager.renderExactCropBitmap(
            bmp,
            WallpaperCropSpec(zoom = 1f, targetWidthPx = 100, targetHeightPx = 200),
        )
        assertTrue(result.isFailure)
    }

    @Test
    fun ensureUprightKeepingOriginal_preservesOriginalBytesAndSkipsRecompressionWhenNormal() {
        val normalFile = File.createTempFile("kroma_exif_normal_", ".jpg")
        val rotatedFile = File.createTempFile("kroma_exif_rot_", ".jpg")
        val normalOrig = WallpaperApplyManager.originalSiblingFileFor(normalFile)
        val rotatedOrig = WallpaperApplyManager.originalSiblingFileFor(rotatedFile)
        try {
            val raw = Bitmap.createBitmap(400, 200, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.CYAN) }
            FileOutputStream(normalFile).use { raw.compress(Bitmap.CompressFormat.JPEG, 95, it) }
            FileOutputStream(rotatedFile).use { raw.compress(Bitmap.CompressFormat.JPEG, 95, it) }
            raw.recycle()

            val normalBytesBefore = normalFile.readBytes()
            val normalSize = WallpaperApplyManager.ensureUprightKeepingOriginal(normalFile, "image/jpeg").getOrThrow()
            assertEquals(400 to 200, normalSize)
            assertFalse(normalOrig.exists())
            assertArrayEquals(normalBytesBefore, normalFile.readBytes())

            ExifInterface(rotatedFile).apply {
                setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString())
                saveAttributes()
            }
            val rotatedBytesBefore = rotatedFile.readBytes()

            val uprightSize = WallpaperApplyManager.ensureUprightKeepingOriginal(rotatedFile, "image/jpeg").getOrThrow()
            assertEquals(200 to 400, uprightSize)
            assertTrue(rotatedOrig.exists())
            assertArrayEquals(rotatedBytesBefore, rotatedOrig.readBytes())

            val origOrientation = ExifInterface(rotatedOrig).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            val uprightOrientation = ExifInterface(rotatedFile).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            assertEquals(ExifInterface.ORIENTATION_ROTATE_90, origOrientation)
            assertEquals(ExifInterface.ORIENTATION_NORMAL, uprightOrientation)
        } finally {
            WallpaperApplyManager.deleteManagedFileAndOriginal(normalFile.absolutePath)
            WallpaperApplyManager.deleteManagedFileAndOriginal(rotatedFile.absolutePath)
        }
    }

    @Test
    fun normalizeImageOrientationInPlace_rotatesExif90AndClearsTag() {
        val tempFile = File.createTempFile("kroma_exif_test_", ".jpg")
        try {
            val raw = Bitmap.createBitmap(400, 200, Bitmap.Config.ARGB_8888).apply {
                eraseColor(Color.CYAN)
            }
            FileOutputStream(tempFile).use { out ->
                raw.compress(Bitmap.CompressFormat.JPEG, 95, out)
            }
            raw.recycle()

            val exifBefore = ExifInterface(tempFile)
            exifBefore.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString())
            exifBefore.saveAttributes()

            val preSize = WallpaperApplyManager.readImageSizeWithExif(tempFile)
            assertEquals(200 to 400, preSize)

            val normRes = WallpaperApplyManager.normalizeImageOrientationInPlace(tempFile, "image/jpeg").getOrThrow()
            assertEquals(200 to 400, normRes)

            val exifAfter = ExifInterface(tempFile)
            val orientationAfter = exifAfter.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            assertEquals(ExifInterface.ORIENTATION_NORMAL, orientationAfter)
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun renderExactCropBitmap_appliesDimmingScrimAndSoftBlurDeterministically() {
        val white = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        val clamped = WallpaperCropSpec(dimAmount = 2f, blurAmount = -1f).clamped()
        assertEquals(WallpaperCropMath.MAX_DIM_AMOUNT, clamped.dimAmount, 0.0001f)
        assertEquals(0f, clamped.blurAmount, 0.0001f)

        val dimSpec = WallpaperCropSpec(
            targetWidthPx = 200,
            targetHeightPx = 200,
            dimAmount = 0.5f,
            blurAmount = 0f,
        )
        val dimmed = WallpaperApplyManager.renderExactCropBitmap(white, dimSpec).getOrThrow()
        val px = dimmed.getPixel(100, 100)
        // 50% black scrim over pure white (255) yields ~127-128 per channel
        assertTrue("Expected dimmed red ~128, got ${Color.red(px)}", Color.red(px) in 120..136)
        assertTrue("Expected dimmed green ~128, got ${Color.green(px)}", Color.green(px) in 120..136)
        assertTrue("Expected dimmed blue ~128, got ${Color.blue(px)}", Color.blue(px) in 120..136)
        dimmed.recycle()
        white.recycle()

        // Split black/white bitmap: blur must soften the hard edge into mid-gray
        val split = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888)
        for (y in 0 until 200) {
            for (x in 0 until 200) {
                split.setPixel(x, y, if (x < 100) Color.BLACK else Color.WHITE)
            }
        }
        val blurSpec = WallpaperCropSpec(
            targetWidthPx = 200,
            targetHeightPx = 200,
            dimAmount = 0f,
            blurAmount = 0.8f,
        )
        val blurred = WallpaperApplyManager.renderExactCropBitmap(split, blurSpec).getOrThrow()
        val edgeGray = Color.red(blurred.getPixel(100, 100))
        assertTrue("Expected soft mid-gray edge pixel after blur, got $edgeGray", edgeGray in 40..215)
        blurred.recycle()
        split.recycle()
    }

    @Test
    fun renderExactCropBitmap_preserveOriginal_rendersFullImageOnScreenSizedCanvasWithBorders() {
        val src = buildFourQuadrantBitmap(width = 800, height = 400)

        // 1. BLACK border mode: 800x400 image fits inside 200x400 canvas at y=150..250
        val blackSpec = WallpaperCropSpec(
            zoom = 1f,
            targetWidthPx = 200,
            targetHeightPx = 400,
            preserveOriginal = true,
            borderMode = com.example.domain.policy.OriginalBorderMode.BLACK,
        )
        val blackOut = WallpaperApplyManager.renderExactCropBitmap(src, blackSpec, maxDimension = 2560).getOrThrow()
        assertEquals(200, blackOut.width)
        assertEquals(400, blackOut.height)
        assertEquals(Color.BLACK, blackOut.getPixel(100, 20))
        assertEquals(Color.BLACK, blackOut.getPixel(100, 380))
        assertEquals(Color.RED, blackOut.getPixel(50, 175))
        assertEquals(Color.GREEN, blackOut.getPixel(150, 175))
        assertEquals(Color.BLUE, blackOut.getPixel(50, 225))
        assertEquals(Color.YELLOW, blackOut.getPixel(150, 225))
        blackOut.recycle()

        // 2. COLOR border mode: solid opaque custom border color
        val customBorder = 0xFF334455L
        val colorSpec = blackSpec.copy(
            borderMode = com.example.domain.policy.OriginalBorderMode.COLOR,
            borderColorHex = customBorder,
        )
        val colorOut = WallpaperApplyManager.renderExactCropBitmap(src, colorSpec, maxDimension = 2560).getOrThrow()
        assertEquals(200, colorOut.width)
        assertEquals(400, colorOut.height)
        assertEquals(customBorder.toInt(), colorOut.getPixel(100, 20))
        assertEquals(customBorder.toInt(), colorOut.getPixel(100, 380))
        assertEquals(Color.RED, colorOut.getPixel(50, 175))
        assertEquals(Color.YELLOW, colorOut.getPixel(150, 225))
        colorOut.recycle()

        // 3. BLUR border mode: non-black blurred border + crisp uncropped center
        val blurSpec = blackSpec.copy(borderMode = com.example.domain.policy.OriginalBorderMode.BLUR)
        val blurOut = WallpaperApplyManager.renderExactCropBitmap(src, blurSpec, maxDimension = 2560).getOrThrow()
        assertEquals(200, blurOut.width)
        assertEquals(400, blurOut.height)
        val borderPx = blurOut.getPixel(100, 20)
        assertTrue(
            "Expected blurred non-black border pixel, got r=${Color.red(borderPx)} g=${Color.green(borderPx)} b=${Color.blue(borderPx)}",
            Color.red(borderPx) + Color.green(borderPx) + Color.blue(borderPx) > 30,
        )
        assertEquals(Color.RED, blurOut.getPixel(50, 175))
        assertEquals(Color.YELLOW, blurOut.getPixel(150, 225))
        blurOut.recycle()

        // 4. Downscales canvas proportionally if target exceeds maxDimension
        val capped = WallpaperApplyManager.renderExactCropBitmap(src, blackSpec, maxDimension = 200).getOrThrow()
        assertEquals(100, capped.width)
        assertEquals(200, capped.height)
        assertEquals(Color.BLACK, capped.getPixel(50, 10))
        capped.recycle()

        // Source bitmap remains untouched and unrecycled
        assertFalse(src.isRecycled)
        assertEquals(800, src.width)
        assertEquals(400, src.height)
        assertEquals(Color.RED, src.getPixel(100, 100))
        src.recycle()
    }
}
