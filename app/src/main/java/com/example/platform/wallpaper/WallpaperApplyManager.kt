package com.example.platform.wallpaper

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.util.DisplayMetrics
import android.view.WindowManager
import com.example.domain.model.WallpaperTarget
import com.example.domain.policy.WallpaperCropMath
import com.example.domain.policy.WallpaperCropSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

sealed class ApplyWallpaperResult {
    data class Success(
        val message: String,
        val appliedTarget: WallpaperTarget,
        val partialError: String? = null,
    ) : ApplyWallpaperResult()
    data class Error(val message: String) : ApplyWallpaperResult()
}

data class GalleryExportResult(
    val uri: Uri,
    val gpsStrippedVerified: Boolean,
    val isJpeg: Boolean,
)

/**
 * Coordinates applying wallpapers to Home/Lock/Both screens via [WallpaperManager].
 * Delegates image processing to [WallpaperImageProcessor] and exports/sharing to [GalleryExporter].
 */
class WallpaperApplyManager(
    private val context: Context,
    private val galleryExporter: GalleryExporter = GalleryExporter(context),
) {

    private val wallpaperManager: WallpaperManager
        get() = WallpaperManager.getInstance(context)

    fun getRealScreenSizePx(): Pair<Int, Int> {
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        if (wm != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = wm.maximumWindowMetrics.bounds
            if (bounds.width() > 0 && bounds.height() > 0) {
                return bounds.width() to bounds.height()
            }
        }
        val dm = DisplayMetrics()
        @Suppress("DEPRECATION")
        wm?.defaultDisplay?.getRealMetrics(dm)
        return if (dm.widthPixels > 0 && dm.heightPixels > 0) {
            dm.widthPixels to dm.heightPixels
        } else {
            val resDm = context.resources.displayMetrics
            resDm.widthPixels.coerceAtLeast(1080) to resDm.heightPixels.coerceAtLeast(2400)
        }
    }

    fun getWallpaperDesiredSizePx(preferExactScreen: Boolean = true): Pair<Int, Int> {
        val screen = getRealScreenSizePx()
        if (preferExactScreen) return screen
        val desiredW = wallpaperManager.desiredMinimumWidth
        val desiredH = wallpaperManager.desiredMinimumHeight
        return if (desiredW >= screen.first && desiredH >= screen.second && desiredW <= 8192 && desiredH <= 8192) {
            desiredW to desiredH
        } else {
            screen
        }
    }

    suspend fun applyStaticWallpaper(
        file: File,
        target: WallpaperTarget,
        cropZoom: Float = 1f,
        panX: Float = 0f,
        panY: Float = 0f,
        cropSpec: WallpaperCropSpec? = null,
    ): ApplyWallpaperResult = withContext(Dispatchers.IO) {
        if (!file.exists()) {
            return@withContext ApplyWallpaperResult.Error("Local file not found. Download or import it first.")
        }
        val (screenW, screenH) = getRealScreenSizePx()
        val defaultPreserveOriginal = cropSpec == null && cropZoom <= 1.005f && panX == 0f && panY == 0f
        val effectiveSpec = (cropSpec ?: WallpaperCropSpec(
            zoom = cropZoom,
            normPanX = panX,
            normPanY = panY,
            targetWidthPx = screenW,
            targetHeightPx = screenH,
            preserveOriginal = defaultPreserveOriginal,
        )).clamped()

        val windowMaxDim = maxOf(screenW, screenH).coerceAtLeast(1080)
        val maxDim = if (effectiveSpec.isUncroppedOriginal) {
            minOf(WallpaperCropMath.MAX_HIGH_RES_CAP, (windowMaxDim * 2).coerceAtLeast(2560))
        } else {
            minOf(
                WallpaperCropMath.computeSafeMaxDimension(
                    effectiveSpec.targetWidthPx,
                    effectiveSpec.targetHeightPx,
                ),
                (windowMaxDim * 1.5f).toInt().coerceAtLeast(1920),
            )
        }

        val decodedResult = decodeBoundedBitmapWithExifResult(file, maxDimension = maxDim)
        val decoded = decodedResult.getOrElse { err ->
            return@withContext ApplyWallpaperResult.Error(
                "Unable to decode or normalize image orientation: ${err.message ?: "invalid image"}",
            )
        }

        val renderedResult = renderExactCropBitmap(decoded, effectiveSpec, maxDimension = maxDim)
        val finalBitmap = renderedResult.getOrElse { err ->
            decoded.recycle()
            return@withContext ApplyWallpaperResult.Error(
                "Wallpaper rendering failed: ${err.message ?: "insufficient memory or invalid bounds"}",
            )
        }

        try {
            if (!wallpaperManager.isWallpaperSupported) {
                return@withContext ApplyWallpaperResult.Error("Wallpaper changes are disabled on this device.")
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && !wallpaperManager.isSetWallpaperAllowed) {
                return@withContext ApplyWallpaperResult.Error("Device policy prevents changing the wallpaper.")
            }

            val exactHint = Rect(0, 0, finalBitmap.width, finalBitmap.height)
            runCatching { wallpaperManager.suggestDesiredDimensions(finalBitmap.width, finalBitmap.height) }

            val modeLabel = if (effectiveSpec.isUncroppedOriginal) "original" else "exact fit"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                applyWithFlags(finalBitmap, exactHint, target, modeLabel)
            } else {
                wallpaperManager.setBitmap(finalBitmap)
                ApplyWallpaperResult.Success(
                    "Applied $modeLabel wallpaper (${finalBitmap.width}×${finalBitmap.height}).",
                    WallpaperTarget.HOME,
                )
            }
        } catch (_: SecurityException) {
            ApplyWallpaperResult.Error("Permission denied by system wallpaper manager.")
        } catch (_: OutOfMemoryError) {
            ApplyWallpaperResult.Error("Image is too large for device memory.")
        } catch (e: Exception) {
            ApplyWallpaperResult.Error(e.message ?: "Failed to apply wallpaper.")
        } finally {
            if (finalBitmap !== decoded) finalBitmap.recycle()
            decoded.recycle()
        }
    }

    suspend fun applyPairedLockAndHome(
        file: File,
        cropSpec: WallpaperCropSpec? = null,
        homeDimAmount: Float = 0.34f,
        homeBlurRadius: Float = 9f,
    ): ApplyWallpaperResult = withContext(Dispatchers.IO) {
        if (!file.exists()) {
            return@withContext ApplyWallpaperResult.Error("Local file not found. Download or import it first.")
        }
        val (screenW, screenH) = getRealScreenSizePx()
        val effectiveSpec = (cropSpec ?: WallpaperCropSpec(
            zoom = 1f,
            normPanX = 0f,
            normPanY = 0f,
            targetWidthPx = screenW,
            targetHeightPx = screenH,
            preserveOriginal = true,
        )).copy(dimAmount = 0f, blurAmount = 0f).clamped()

        val windowMaxDim = maxOf(screenW, screenH).coerceAtLeast(1080)
        val maxDim = if (effectiveSpec.isUncroppedOriginal) {
            minOf(WallpaperCropMath.MAX_HIGH_RES_CAP, (windowMaxDim * 2).coerceAtLeast(2560))
        } else {
            minOf(
                WallpaperCropMath.computeSafeMaxDimension(
                    effectiveSpec.targetWidthPx,
                    effectiveSpec.targetHeightPx,
                ),
                (windowMaxDim * 1.5f).toInt().coerceAtLeast(1920),
            )
        }

        val decoded = decodeBoundedBitmapWithExifResult(file, maxDimension = maxDim).getOrElse { err ->
            return@withContext ApplyWallpaperResult.Error(
                "Unable to decode image: ${err.message ?: "invalid image"}",
            )
        }
        val lockBitmap = renderExactCropBitmap(decoded, effectiveSpec, maxDimension = maxDim).getOrElse { err ->
            decoded.recycle()
            return@withContext ApplyWallpaperResult.Error(
                "Paired wallpaper rendering failed: ${err.message ?: "invalid bounds"}",
            )
        }
        val homeBitmap = try {
            com.example.platform.media.ImageEditorRenderer.renderPairedHomeBitmap(
                source = lockBitmap,
                dimAmount = homeDimAmount,
                blurRadius = homeBlurRadius,
            )
        } catch (e: Throwable) {
            if (lockBitmap !== decoded) lockBitmap.recycle()
            decoded.recycle()
            return@withContext ApplyWallpaperResult.Error(
                "Home companion blur failed: ${e.message ?: "insufficient memory"}",
            )
        }

        try {
            if (!wallpaperManager.isWallpaperSupported) {
                return@withContext ApplyWallpaperResult.Error("Wallpaper changes are disabled on this device.")
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && !wallpaperManager.isSetWallpaperAllowed) {
                return@withContext ApplyWallpaperResult.Error("Device policy prevents changing the wallpaper.")
            }

            val hint = Rect(0, 0, lockBitmap.width, lockBitmap.height)
            runCatching { wallpaperManager.suggestDesiredDimensions(lockBitmap.width, lockBitmap.height) }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                val homeRes = runCatching {
                    wallpaperManager.setBitmap(homeBitmap, hint, true, WallpaperManager.FLAG_SYSTEM)
                }
                val lockRes = runCatching {
                    wallpaperManager.setBitmap(lockBitmap, hint, true, WallpaperManager.FLAG_LOCK)
                }
                val sizeTag = "${lockBitmap.width}×${lockBitmap.height}"
                when {
                    homeRes.isSuccess && lockRes.isSuccess -> ApplyWallpaperResult.Success(
                        "Applied Paired Mode: crisp Lock & soft blurred Home ($sizeTag).",
                        WallpaperTarget.BOTH,
                    )
                    homeRes.isSuccess -> ApplyWallpaperResult.Success(
                        message = "Applied blurred Home screen ($sizeTag). Device blocked direct Lock update.",
                        appliedTarget = WallpaperTarget.HOME,
                        partialError = lockRes.exceptionOrNull()?.message ?: "Device blocked direct Lock updates.",
                    )
                    lockRes.isSuccess -> ApplyWallpaperResult.Success(
                        message = "Applied crisp Lock screen ($sizeTag). Device blocked Home update.",
                        appliedTarget = WallpaperTarget.LOCK,
                        partialError = homeRes.exceptionOrNull()?.message ?: "Device blocked Home updates.",
                    )
                    else -> ApplyWallpaperResult.Error(
                        homeRes.exceptionOrNull()?.message
                            ?: lockRes.exceptionOrNull()?.message
                            ?: "Failed to apply paired wallpapers.",
                    )
                }
            } else {
                wallpaperManager.setBitmap(homeBitmap)
                ApplyWallpaperResult.Success(
                    "Applied soft Home wallpaper (${homeBitmap.width}×${homeBitmap.height}).",
                    WallpaperTarget.HOME,
                )
            }
        } finally {
            if (homeBitmap !== lockBitmap && homeBitmap !== decoded) homeBitmap.recycle()
            if (lockBitmap !== decoded) lockBitmap.recycle()
            decoded.recycle()
        }
    }

    private fun applyWithFlags(
        finalBitmap: Bitmap,
        exactHint: Rect,
        target: WallpaperTarget,
        modeLabel: String = "original",
    ): ApplyWallpaperResult {
        val sizeTag = "${finalBitmap.width}×${finalBitmap.height}"
        return when (target) {
            WallpaperTarget.HOME -> {
                val res = runCatching {
                    wallpaperManager.setBitmap(finalBitmap, exactHint, true, WallpaperManager.FLAG_SYSTEM)
                }
                if (res.isSuccess) {
                    ApplyWallpaperResult.Success("Applied $modeLabel to Home screen ($sizeTag).", WallpaperTarget.HOME)
                } else {
                    ApplyWallpaperResult.Error(res.exceptionOrNull()?.message ?: "Failed to apply Home screen wallpaper.")
                }
            }
            WallpaperTarget.LOCK -> {
                val res = runCatching {
                    wallpaperManager.setBitmap(finalBitmap, exactHint, true, WallpaperManager.FLAG_LOCK)
                }
                if (res.isSuccess) {
                    ApplyWallpaperResult.Success("Applied $modeLabel to Lock screen ($sizeTag).", WallpaperTarget.LOCK)
                } else {
                    ApplyWallpaperResult.Error(
                        "This device blocked direct Lock screen updates (${res.exceptionOrNull()?.message ?: "unsupported"}). Choose Home or Both to apply instead.",
                    )
                }
            }
            WallpaperTarget.BOTH -> {
                val combined = runCatching {
                    wallpaperManager.setBitmap(
                        finalBitmap,
                        exactHint,
                        true,
                        WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK,
                    )
                }
                if (combined.isSuccess) {
                    return ApplyWallpaperResult.Success(
                        "Applied $modeLabel to Home & Lock screens ($sizeTag).",
                        WallpaperTarget.BOTH,
                    )
                }
                val homeRes = runCatching {
                    wallpaperManager.setBitmap(finalBitmap, exactHint, true, WallpaperManager.FLAG_SYSTEM)
                }
                val lockRes = runCatching {
                    wallpaperManager.setBitmap(finalBitmap, exactHint, true, WallpaperManager.FLAG_LOCK)
                }
                when {
                    homeRes.isSuccess && lockRes.isSuccess -> ApplyWallpaperResult.Success(
                        "Applied $modeLabel to Home & Lock screens ($sizeTag).",
                        WallpaperTarget.BOTH,
                    )
                    homeRes.isSuccess -> ApplyWallpaperResult.Success(
                        message = "Applied to Home screen only ($sizeTag). This device blocked direct Lock screen updates.",
                        appliedTarget = WallpaperTarget.HOME,
                        partialError = lockRes.exceptionOrNull()?.message ?: "Device blocked direct Lock screen updates.",
                    )
                    lockRes.isSuccess -> ApplyWallpaperResult.Success(
                        message = "Applied to Lock screen only ($sizeTag). This device blocked Home screen updates.",
                        appliedTarget = WallpaperTarget.LOCK,
                        partialError = homeRes.exceptionOrNull()?.message ?: "Device blocked Home screen updates.",
                    )
                    else -> ApplyWallpaperResult.Error(
                        combined.exceptionOrNull()?.message
                            ?: homeRes.exceptionOrNull()?.message
                            ?: "Failed to apply wallpaper to Home or Lock screen.",
                    )
                }
            }
        }
    }

    suspend fun exportToGallery(file: File, displayName: String, mimeType: String): Result<Uri> =
        galleryExporter.exportToGalleryDetailed(file, displayName, mimeType).map { it.uri }

    suspend fun exportToGalleryDetailed(
        file: File,
        displayName: String,
        mimeType: String,
    ): Result<GalleryExportResult> = galleryExporter.exportToGalleryDetailed(file, displayName, mimeType)

    fun shareFile(file: File, mimeType: String, attribution: String) =
        galleryExporter.shareFile(file, mimeType, attribution)

    fun shareText(text: String, title: String = "Share source link") =
        galleryExporter.shareText(text, title)

    fun stripGpsExif(jpegFile: File): Boolean = galleryExporter.stripGpsExifAndVerify(jpegFile)

    fun stripGpsExifAndVerify(jpegFile: File): Boolean = galleryExporter.stripGpsExifAndVerify(jpegFile)

    companion object {
        fun renderExactCropBitmap(
            decoded: Bitmap,
            spec: WallpaperCropSpec,
            maxDimension: Int = if (spec.isUncroppedOriginal) {
                WallpaperCropMath.MAX_HIGH_RES_CAP
            } else {
                WallpaperCropMath.computeSafeMaxDimension(spec.targetWidthPx, spec.targetHeightPx)
            },
        ): Result<Bitmap> = WallpaperImageProcessor.renderExactCropBitmap(decoded, spec, maxDimension)

        fun applyReadabilityEffects(source: Bitmap, dimAmount: Float, blurAmount: Float): Bitmap =
            WallpaperImageProcessor.applyReadabilityEffects(source, dimAmount, blurAmount)

        fun applySoftBlur(source: Bitmap, blurAmount: Float): Bitmap =
            WallpaperImageProcessor.applySoftBlur(source, blurAmount)

        fun originalSiblingFileFor(managedFile: File): File =
            WallpaperImageProcessor.originalSiblingFileFor(managedFile)

        fun deleteManagedFileAndOriginal(path: String?) =
            WallpaperImageProcessor.deleteManagedFileAndOriginal(path)

        fun createNormalizedOrientationCopy(sourceFile: File, destFile: File, mimeType: String): Result<Pair<Int, Int>> =
            WallpaperImageProcessor.createNormalizedOrientationCopy(sourceFile, destFile, mimeType)

        fun ensureUprightKeepingOriginal(workingFile: File, mimeType: String): Result<Pair<Int, Int>> =
            WallpaperImageProcessor.ensureUprightKeepingOriginal(workingFile, mimeType)

        fun normalizeImageOrientationInPlace(file: File, mimeType: String): Result<Pair<Int, Int>> =
            WallpaperImageProcessor.normalizeImageOrientationInPlace(file, mimeType)

        fun readImageSizeWithExif(file: File): Pair<Int, Int>? =
            WallpaperImageProcessor.readImageSizeWithExif(file)

        fun decodeBoundedBitmapWithExifResult(file: File, maxDimension: Int = 2560): Result<Bitmap> =
            WallpaperImageProcessor.decodeBoundedBitmapWithExifResult(file, maxDimension)

        fun decodeBoundedBitmapWithExif(file: File, maxDimension: Int = 2560): Bitmap? =
            WallpaperImageProcessor.decodeBoundedBitmapWithExif(file, maxDimension)

        fun decodeBoundedBitmap(file: File, maxDimension: Int = 2048): Bitmap? =
            WallpaperImageProcessor.decodeBoundedBitmap(file, maxDimension)
    }
}
