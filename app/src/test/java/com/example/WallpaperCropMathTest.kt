package com.example

import com.example.domain.policy.WallpaperCropMath
import com.example.domain.policy.WallpaperCropSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class WallpaperCropMathTest {

    @Test
    fun landscapeOnPortrait_zoom1_panPositionsMatchEdgesAndCenter() {
        val srcW = 4000
        val srcH = 2000
        val screenW = 1080
        val screenH = 2160 // 1:2 portrait

        val leftCrop = WallpaperCropMath.computeSourceCropRect(
            srcW, srcH, WallpaperCropSpec(zoom = 1f, normPanX = -1f, normPanY = 0f, targetWidthPx = screenW, targetHeightPx = screenH),
        )
        val centerCrop = WallpaperCropMath.computeSourceCropRect(
            srcW, srcH, WallpaperCropSpec(zoom = 1f, normPanX = 0f, normPanY = 0f, targetWidthPx = screenW, targetHeightPx = screenH),
        )
        val rightCrop = WallpaperCropMath.computeSourceCropRect(
            srcW, srcH, WallpaperCropSpec(zoom = 1f, normPanX = 1f, normPanY = 0f, targetWidthPx = screenW, targetHeightPx = screenH),
        )

        assertEquals(0, leftCrop.left)
        assertEquals(1000, leftCrop.width)
        assertEquals(2000, leftCrop.height)

        assertEquals(1500, centerCrop.left)
        assertEquals(3000, rightCrop.left)

        val expectedRatio = screenW.toFloat() / screenH.toFloat()
        val cropRatio = centerCrop.width.toFloat() / centerCrop.height.toFloat()
        assertTrue("Crop ratio $cropRatio must match screen ratio $expectedRatio", abs(cropRatio - expectedRatio) < 0.005f)
    }

    @Test
    fun portraitOnTallPhone_zoom2_verticalPanHitsTopAndBottom() {
        val srcW = 1200
        val srcH = 2400
        val screenW = 1080
        val screenH = 2160

        val topCrop = WallpaperCropMath.computeSourceCropRect(
            srcW, srcH, WallpaperCropSpec(zoom = 2f, normPanX = 0f, normPanY = -1f, targetWidthPx = screenW, targetHeightPx = screenH),
        )
        val bottomCrop = WallpaperCropMath.computeSourceCropRect(
            srcW, srcH, WallpaperCropSpec(zoom = 2f, normPanX = 0f, normPanY = 1f, targetWidthPx = screenW, targetHeightPx = screenH),
        )

        assertEquals(0, topCrop.top)
        assertEquals(600, topCrop.width)
        assertEquals(1200, topCrop.height)
        assertEquals(srcH - bottomCrop.height, bottomCrop.top)
    }

    @Test
    fun applyPanDelta_draggingRightShiftsNormPanNegativeToRevealLeftEdge() {
        val transform = WallpaperCropMath.computePreviewTransform(
            srcWidth = 4000f,
            srcHeight = 2000f,
            viewportWidth = 1000f,
            viewportHeight = 2000f,
            zoom = 1f,
            normPanX = 0f,
            normPanY = 0f,
        )
        // Displayed width = 4000, overflow = 3000, half overflow = 1500
        assertEquals(3000f, transform.maxOverflowX, 0.01f)

        val (nextX, nextY) = WallpaperCropMath.applyPanDelta(
            currentNormPanX = 0f,
            currentNormPanY = 0f,
            dragDeltaX = 750f, // finger drags image RIGHT
            dragDeltaY = 0f,
            transform = transform,
        )
        assertEquals(-0.5f, nextX, 0.001f)
        assertEquals(0f, nextY, 0.001f)

        // Confirm preview translation moves image RIGHT (+750f) by exact drag delta
        val shifted = WallpaperCropMath.computePreviewTransform(
            srcWidth = 4000f,
            srcHeight = 2000f,
            viewportWidth = 1000f,
            viewportHeight = 2000f,
            zoom = 1f,
            normPanX = nextX,
            normPanY = nextY,
        )
        assertEquals(750f, shifted.translationX, 0.5f)
    }

    @Test
    fun previewTransformAndCropRect_areScaleInvariantForSameAspectRatio() {
        val srcW = 3000
        val srcH = 2000
        val phoneSpec = WallpaperCropSpec(zoom = 1.6f, normPanX = 0.35f, normPanY = -0.25f, targetWidthPx = 1080, targetHeightPx = 2340)
        val previewSpec = phoneSpec.copy(targetWidthPx = 360, targetHeightPx = 780) // exact 1:3 scale

        val phoneRect = WallpaperCropMath.computeSourceCropRect(srcW, srcH, phoneSpec)
        val previewRect = WallpaperCropMath.computeSourceCropRect(srcW, srcH, previewSpec)

        assertTrue(abs(phoneRect.left - previewRect.left) <= 1)
        assertTrue(abs(phoneRect.top - previewRect.top) <= 1)
        assertTrue(abs(phoneRect.width - previewRect.width) <= 1)
        assertTrue(abs(phoneRect.height - previewRect.height) <= 1)
    }

    @Test
    fun computeOutputDimensions_capsLongestEdgeWhilePreservingAspectRatio() {
        val (outW, outH) = WallpaperCropMath.computeOutputDimensions(
            targetWidthPx = 1440,
            targetHeightPx = 3200,
            maxDimension = 2560,
        )
        assertEquals(2560, outH)
        assertEquals(1152, outW)

        val (smallW, smallH) = WallpaperCropMath.computeOutputDimensions(
            targetWidthPx = 1080,
            targetHeightPx = 2400,
            maxDimension = 2560,
        )
        assertEquals(1080, smallW)
        assertEquals(2400, smallH)
    }
}
