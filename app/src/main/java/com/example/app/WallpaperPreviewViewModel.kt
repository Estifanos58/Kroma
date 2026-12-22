package com.example.app

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.KromaApplication
import com.example.domain.model.AppSettings
import com.example.domain.model.EditorParams
import com.example.domain.model.LiveWallpaperConfig
import com.example.domain.model.LiveWallpaperMode
import com.example.domain.model.Wallpaper
import com.example.domain.model.WallpaperTarget
import com.example.domain.policy.WallpaperCropSpec
import com.example.platform.media.EditRecipeCodec
import com.example.platform.media.ImageEditorRenderer
import com.example.platform.media.MediaInspectorAndImporter
import com.example.platform.media.ProceduralParams
import com.example.platform.media.ProceduralWallpaperGenerator
import com.example.platform.wallpaper.ApplyWallpaperResult
import com.example.platform.widget.KromaWallpaperWidgetProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

data class WallpaperPreviewUiState(
    val selectedWallpaper: Wallpaper? = null,
    val fitPreviewWallpaper: Wallpaper? = null,
    val isDownloadingFitPreview: Boolean = false,
    val fitPreviewError: String? = null,
    val isApplyingWallpaper: Boolean = false,
    val downloadProgress: Int? = null,
    val statusMessage: String? = null,
    val editingTarget: Pair<File, Wallpaper>? = null,
    val editingInitialParams: EditorParams = EditorParams(),
    val isSavingProcedural: Boolean = false,
)

/**
 * Screen-scoped ViewModel owning wallpaper detail, fit preview, apply/export/share,
 * live wallpaper preparation, and non-destructive editor modal state.
 */
class WallpaperPreviewViewModel(app: Application) : AndroidViewModel(app) {
    private val container = (app as KromaApplication).container

    private val _ui = MutableStateFlow(WallpaperPreviewUiState())
    val ui: StateFlow<WallpaperPreviewUiState> = _ui.asStateFlow()

    fun openWallpaper(wallpaper: Wallpaper) {
        _ui.update { it.copy(selectedWallpaper = wallpaper, statusMessage = null, downloadProgress = null) }
        viewModelScope.launch {
            container.libraryRepository.recordViewed(wallpaper)
            val detailed = container.discoveryRepository.getDetails(wallpaper)
            _ui.update { state ->
                if (state.selectedWallpaper?.id == wallpaper.id) state.copy(selectedWallpaper = detailed) else state
            }
        }
    }

    fun closeDetail() {
        _ui.update { it.copy(selectedWallpaper = null, statusMessage = null, downloadProgress = null) }
    }

    fun markAddedToCollection() {
        _ui.update { it.copy(statusMessage = "Added to collection.") }
    }

    fun downloadSelectedWallpaper(settings: AppSettings, onStorageChanged: () -> Unit = {}) {
        val wp = _ui.value.selectedWallpaper ?: return
        viewModelScope.launch {
            _ui.update { it.copy(downloadProgress = 10, statusMessage = "Downloading…") }
            val res = container.downloadManager.downloadWallpaper(
                wallpaper = wp,
                onCompleted = { file ->
                    container.notificationHelper.notifyDownloadCompleted(settings, wp.title)
                    _ui.update { s ->
                        s.copy(
                            selectedWallpaper = s.selectedWallpaper?.copy(localFilePath = file.absolutePath),
                            downloadProgress = null,
                            statusMessage = "Saved offline for fast apply & live playback.",
                        )
                    }
                    onStorageChanged()
                },
                onFailed = { msg ->
                    container.notificationHelper.notifyDownloadFailed(settings, wp.title, msg)
                    _ui.update { it.copy(downloadProgress = null, statusMessage = msg) }
                },
            )
            if (res.isFailure) {
                _ui.update {
                    it.copy(
                        downloadProgress = null,
                        statusMessage = res.exceptionOrNull()?.message ?: "Download failed.",
                    )
                }
            }
        }
    }

    fun openFitPreview(wallpaper: Wallpaper, onStorageChanged: () -> Unit = {}) {
        val hasLocal = wallpaper.localFilePath?.let { File(it).exists() } == true
        if (hasLocal) {
            _ui.update {
                it.copy(
                    fitPreviewWallpaper = wallpaper,
                    isDownloadingFitPreview = false,
                    fitPreviewError = null,
                    statusMessage = null,
                )
            }
            return
        }
        _ui.update {
            it.copy(
                fitPreviewWallpaper = wallpaper,
                isDownloadingFitPreview = true,
                fitPreviewError = null,
                statusMessage = "Downloading canonical full-resolution image…",
            )
        }
        viewModelScope.launch {
            val detailed = container.discoveryRepository.getDetails(wallpaper)
            val dl = container.downloadManager.downloadWallpaper(detailed)
            if (dl.isSuccess) {
                val file = dl.getOrThrow()
                val updated = detailed.copy(localFilePath = file.absolutePath)
                onStorageChanged()
                _ui.update { state ->
                    if (state.fitPreviewWallpaper?.id == wallpaper.id) {
                        state.copy(
                            fitPreviewWallpaper = updated,
                            selectedWallpaper = if (state.selectedWallpaper?.id == wallpaper.id) updated else state.selectedWallpaper,
                            isDownloadingFitPreview = false,
                            fitPreviewError = null,
                            statusMessage = null,
                        )
                    } else {
                        state
                    }
                }
            } else {
                val msg = dl.exceptionOrNull()?.message ?: "Could not download full-resolution image."
                _ui.update { state ->
                    if (state.fitPreviewWallpaper?.id == wallpaper.id) {
                        state.copy(
                            isDownloadingFitPreview = false,
                            fitPreviewError = msg,
                            statusMessage = msg,
                        )
                    } else {
                        state
                    }
                }
                container.messageBus.emit(msg)
            }
        }
    }

    fun retryFitPreviewDownload(onStorageChanged: () -> Unit = {}) {
        val wp = _ui.value.fitPreviewWallpaper ?: return
        openFitPreview(wp, onStorageChanged)
    }

    fun closeFitPreview() {
        _ui.update {
            it.copy(
                fitPreviewWallpaper = null,
                isDownloadingFitPreview = false,
                fitPreviewError = null,
                isApplyingWallpaper = false,
            )
        }
    }

    fun getRealScreenSizePx(): Pair<Int, Int> = container.wallpaperApplyManager.getRealScreenSizePx()

    fun applySelectedStatic(target: WallpaperTarget, cropSpec: WallpaperCropSpec) {
        val wp = _ui.value.fitPreviewWallpaper ?: _ui.value.selectedWallpaper ?: return
        val localPath = wp.localFilePath
        val file = localPath?.let { File(it) }?.takeIf { it.exists() }
        if (file == null) {
            val msg = "Canonical full-resolution image is not downloaded yet. Retry download before applying."
            _ui.update {
                it.copy(
                    isApplyingWallpaper = false,
                    fitPreviewError = msg,
                    statusMessage = msg,
                )
            }
            container.messageBus.emit(msg)
            return
        }
        viewModelScope.launch {
            _ui.update { it.copy(isApplyingWallpaper = true, statusMessage = null, fitPreviewError = null) }
            when (val res = container.wallpaperApplyManager.applyStaticWallpaper(file, target, cropSpec = cropSpec)) {
                is ApplyWallpaperResult.Success -> {
                    val updatedWp = wp.copy(localFilePath = localPath)
                    container.libraryRepository.recordApplied(updatedWp, res.appliedTarget)
                    KromaWallpaperWidgetProvider.requestRefresh(getApplication(), wp.title, file.absolutePath)
                    _ui.update {
                        it.copy(
                            selectedWallpaper = if (it.selectedWallpaper?.id == wp.id) updatedWp else it.selectedWallpaper,
                            fitPreviewWallpaper = null,
                            isApplyingWallpaper = false,
                            statusMessage = res.message,
                        )
                    }
                    container.messageBus.emit(res.message)
                }
                is ApplyWallpaperResult.Error -> {
                    _ui.update {
                        it.copy(
                            isApplyingWallpaper = false,
                            statusMessage = res.message,
                        )
                    }
                    container.messageBus.emit(res.message)
                }
            }
        }
    }

    fun applySelectedPaired(cropSpec: WallpaperCropSpec) {
        val wp = _ui.value.fitPreviewWallpaper ?: _ui.value.selectedWallpaper ?: return
        val localPath = wp.localFilePath
        val file = localPath?.let { File(it) }?.takeIf { it.exists() }
        if (file == null) {
            val msg = "Canonical full-resolution image is not downloaded yet. Retry download before applying."
            _ui.update {
                it.copy(isApplyingWallpaper = false, fitPreviewError = msg, statusMessage = msg)
            }
            container.messageBus.emit(msg)
            return
        }
        viewModelScope.launch {
            _ui.update { it.copy(isApplyingWallpaper = true, statusMessage = null, fitPreviewError = null) }
            when (val res = container.wallpaperApplyManager.applyPairedLockAndHome(file, cropSpec = cropSpec)) {
                is ApplyWallpaperResult.Success -> {
                    val updatedWp = wp.copy(localFilePath = localPath)
                    container.libraryRepository.recordApplied(updatedWp, res.appliedTarget)
                    KromaWallpaperWidgetProvider.requestRefresh(getApplication(), wp.title, file.absolutePath)
                    _ui.update {
                        it.copy(
                            selectedWallpaper = if (it.selectedWallpaper?.id == wp.id) updatedWp else it.selectedWallpaper,
                            fitPreviewWallpaper = null,
                            isApplyingWallpaper = false,
                            statusMessage = res.message,
                        )
                    }
                    container.messageBus.emit(res.message)
                }
                is ApplyWallpaperResult.Error -> {
                    _ui.update { it.copy(isApplyingWallpaper = false, statusMessage = res.message) }
                    container.messageBus.emit(res.message)
                }
            }
        }
    }

    fun saveSelectedToGallery() {
        val wp = _ui.value.selectedWallpaper ?: return
        viewModelScope.launch {
            var localPath = wp.localFilePath
            if (localPath == null || !File(localPath).exists()) {
                val dl = container.downloadManager.downloadWallpaper(wp)
                localPath = dl.getOrNull()?.absolutePath
            }
            val file = localPath?.let { File(it) } ?: run {
                _ui.update { it.copy(statusMessage = "Download failed; cannot save to gallery.") }
                return@launch
            }
            val res = container.wallpaperApplyManager.exportToGalleryDetailed(file, "${wp.title}.${file.extension}", wp.mimeType)
            _ui.update {
                it.copy(
                    statusMessage = if (res.isSuccess) {
                        val info = res.getOrThrow()
                        when {
                            info.isJpeg && info.gpsStrippedVerified -> "Saved to gallery (GPS EXIF removal verified)."
                            info.isJpeg -> "Saved to gallery (GPS EXIF could not be verified as removed)."
                            else -> "Saved to gallery."
                        }
                    } else {
                        "Gallery export failed: ${res.exceptionOrNull()?.message}"
                    },
                )
            }
        }
    }

    fun shareSelected() {
        val wp = _ui.value.selectedWallpaper ?: return
        val localFile = wp.localFilePath?.takeIf { File(it).exists() }?.let { File(it) }
        if (localFile != null) {
            container.wallpaperApplyManager.shareFile(localFile, wp.mimeType, wp.license.attributionText)
        } else if (wp.sourcePageUri.isNotBlank()) {
            container.wallpaperApplyManager.shareText("${wp.title}\n${wp.license.attributionText}\n${wp.sourcePageUri}")
        }
    }

    fun prepareLiveWallpaper(config: LiveWallpaperConfig) {
        viewModelScope.launch {
            var updatedConfig = config
            if (config.mode == LiveWallpaperMode.VIDEO && config.posterPath.isBlank()) {
                val videoFile = File(config.mediaPath)
                if (videoFile.exists()) {
                    val posterFile = MediaInspectorAndImporter.posterFileFor(getApplication(), config.mediaPath.hashCode().toString())
                    if (MediaInspectorAndImporter.extractVideoPoster(videoFile, posterFile)) {
                        updatedConfig = config.copy(posterPath = posterFile.absolutePath)
                    }
                }
            }
            container.settingsRepository.saveLiveWallpaperConfig(updatedConfig)
            container.messageBus.emit("Live wallpaper configured. Confirm in Android's system preview.")
        }
    }

    fun openEditorForWallpaper(wallpaper: Wallpaper) {
        viewModelScope.launch {
            var localPath = wallpaper.localFilePath
            if (localPath == null || !File(localPath).exists()) {
                val dl = container.downloadManager.downloadWallpaper(wallpaper)
                localPath = dl.getOrNull()?.absolutePath
            }
            val file = localPath?.let { File(it) } ?: run {
                container.messageBus.emit("Download image first to open the editor.")
                return@launch
            }
            val savedRecipe = container.database.editRecipeDao().getByMediaId(wallpaper.id)
            val initialParams = EditRecipeCodec.decode(savedRecipe?.paramsJson)
            _ui.update { it.copy(editingTarget = file to wallpaper, editingInitialParams = initialParams) }
        }
    }

    fun closeEditor() {
        _ui.update { it.copy(editingTarget = null, editingInitialParams = EditorParams()) }
    }

    fun saveEditorRecipe(params: EditorParams) {
        val wp = _ui.value.editingTarget?.second ?: return
        viewModelScope.launch {
            container.database.editRecipeDao().upsert(
                com.example.core.database.EditRecipeEntity(
                    mediaId = wp.id,
                    paramsJson = EditRecipeCodec.encode(params),
                    updatedAt = System.currentTimeMillis(),
                ),
            )
        }
    }

    fun resetEditorRecipe() {
        val wp = _ui.value.editingTarget?.second ?: return
        viewModelScope.launch {
            container.database.editRecipeDao().deleteByMediaId(wp.id)
            _ui.update { it.copy(editingInitialParams = EditorParams()) }
        }
    }

    fun exportEdit(params: EditorParams, onStorageChanged: () -> Unit = {}) {
        val (srcFile, wp) = _ui.value.editingTarget ?: return
        viewModelScope.launch {
            container.database.editRecipeDao().upsert(
                com.example.core.database.EditRecipeEntity(
                    mediaId = wp.id,
                    paramsJson = EditRecipeCodec.encode(params),
                    updatedAt = System.currentTimeMillis(),
                ),
            )
            val res = ImageEditorRenderer.exportToNewLocalFile(
                context = getApplication(),
                sourceFile = srcFile,
                params = params,
                title = wp.title,
                originalAttribution = wp.license.attributionText,
                originalSourcePage = wp.sourcePageUri,
                applyManager = container.wallpaperApplyManager,
            )
            if (res.isSuccess) {
                val entity = res.getOrThrow()
                container.libraryRepository.saveLocalMedia(entity)
                onStorageChanged()
                _ui.update { it.copy(editingTarget = null, editingInitialParams = EditorParams()) }
                container.messageBus.emit("Saved edited copy & non-destructive recipe (original untouched).")
            } else {
                container.messageBus.emit("Export failed: ${res.exceptionOrNull()?.message}")
            }
        }
    }

    fun saveProceduralWallpaper(
        params: ProceduralParams,
        onStorageChanged: () -> Unit = {},
        onSaved: () -> Unit = {},
    ) {
        if (_ui.value.isSavingProcedural) return
        viewModelScope.launch {
            _ui.update { it.copy(isSavingProcedural = true) }
            val (screenW, screenH) = container.wallpaperApplyManager.getRealScreenSizePx()
            val res = ProceduralWallpaperGenerator.exportToLocalMedia(
                context = getApplication(),
                params = params,
                width = screenW,
                height = screenH,
            )
            if (res.isSuccess) {
                val entity = res.getOrThrow()
                container.libraryRepository.saveLocalMedia(entity)
                onStorageChanged()
                _ui.update { it.copy(isSavingProcedural = false) }
                container.messageBus.emit("Saved \"${entity.title}\" to your library.")
                onSaved()
            } else {
                _ui.update { it.copy(isSavingProcedural = false) }
                container.messageBus.emit("Could not save procedural wallpaper: ${res.exceptionOrNull()?.message}")
            }
        }
    }
}
