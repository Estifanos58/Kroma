package com.example.app

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.KromaApplication
import com.example.core.coroutines.runCatchingCancellable
import com.example.data.local.toDomain
import com.example.data.local.toWallpaper
import com.example.domain.model.DownloadRecord
import com.example.domain.model.LocalMedia
import com.example.domain.model.MediaType
import com.example.domain.model.UserCollection
import com.example.domain.model.Wallpaper
import com.example.platform.media.ImportResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Screen-scoped ViewModel owning favorites, downloads, imported local media, collections,
 * history, and backup/restore flows.
 */
class LibraryViewModel(app: Application) : AndroidViewModel(app) {
    private val container = (app as KromaApplication).container

    val favoriteIds: StateFlow<Set<String>> = container.libraryRepository.favoriteIds
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    val favoriteWallpapers: StateFlow<List<Wallpaper>> = container.libraryRepository.favoriteWallpapers
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val localMedia: StateFlow<List<LocalMedia>> = container.libraryRepository.allLocalMedia
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val downloads: StateFlow<List<DownloadRecord>> = container.downloadManager.downloads
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val downloadedWallpapers: StateFlow<List<Wallpaper>> = container.database.wallpaperDao().observeDownloadedImages()
        .map { list -> list.map { it.toDomain() } }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val collections: StateFlow<List<UserCollection>> = container.libraryRepository.collections
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val recentlyViewed: StateFlow<List<Wallpaper>> = container.libraryRepository.recentlyViewed
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val recentlyApplied: StateFlow<List<Wallpaper>> = container.libraryRepository.recentlyApplied
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val allKnownWallpapers: StateFlow<List<Wallpaper>> = combine(
        container.libraryRepository.allWallpapers,
        localMedia,
    ) { dbWallpapers, locals ->
        (locals.map { it.toWallpaper() } + dbWallpapers).distinctBy { it.id }
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _openCollectionId = MutableStateFlow<String?>(null)
    val openCollectionId: StateFlow<String?> = _openCollectionId.asStateFlow()

    private val _isDownloadingCollection = MutableStateFlow(false)
    val isDownloadingCollection: StateFlow<Boolean> = _isDownloadingCollection.asStateFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    val openCollectionMedia: StateFlow<List<Wallpaper>> = _openCollectionId
        .flatMapLatest { id ->
            if (id.isNullOrBlank()) flowOf(emptyList())
            else container.libraryRepository.observeCollectionMedia(id)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun toggleFavorite(wallpaper: Wallpaper) {
        viewModelScope.launch {
            container.libraryRepository.toggleFavorite(wallpaper)
        }
    }

    fun importLocalUris(uris: List<Uri>, onStorageChanged: () -> Unit = {}) {
        viewModelScope.launch {
            var imported = 0
            var rejected = 0
            var lastMsg = ""
            uris.forEach { uri ->
                when (val res = container.mediaImporter.importUri(uri)) {
                    is ImportResult.Success -> {
                        container.libraryRepository.saveLocalMedia(res.entity, res.dominantColorHex)
                        imported++
                        res.warning?.let { lastMsg = it }
                    }
                    is ImportResult.Rejected -> {
                        rejected++
                        lastMsg = res.reason
                    }
                }
            }
            onStorageChanged()
            container.messageBus.emit(
                when {
                    imported > 0 && rejected == 0 -> "Imported $imported item(s) privately." + if (lastMsg.isNotBlank()) " $lastMsg" else ""
                    imported > 0 -> "Imported $imported, skipped $rejected ($lastMsg)."
                    else -> lastMsg.ifBlank { "No items imported." }
                },
            )
        }
    }

    fun removeDownload(record: DownloadRecord, onStorageChanged: () -> Unit = {}) {
        viewModelScope.launch {
            container.downloadManager.removeDownload(record, deleteFile = true)
            onStorageChanged()
        }
    }

    fun deleteLocalMedia(item: LocalMedia, onStorageChanged: () -> Unit = {}) {
        viewModelScope.launch {
            container.libraryRepository.deleteLocalMedia(item.id, deleteManagedFile = true)
            onStorageChanged()
        }
    }

    fun createCollection(name: String, desc: String) {
        viewModelScope.launch { container.libraryRepository.createCollection(name, desc) }
    }

    fun openCollection(collectionId: String) {
        _openCollectionId.value = collectionId
    }

    fun closeCollection() {
        _openCollectionId.value = null
    }

    fun deleteCollection(id: String, onDeletedLinkedPlaylist: (String) -> Unit = {}) {
        viewModelScope.launch {
            container.libraryRepository.deleteCollection(id)
            if (_openCollectionId.value == id) {
                _openCollectionId.value = null
            }
            val linkedPlaylistId = CollectionRotationPlanner.playlistIdFor(id)
            onDeletedLinkedPlaylist(linkedPlaylistId)
        }
    }

    fun addWallpaperToCollection(collectionId: String, wallpaper: Wallpaper, onAdded: () -> Unit = {}) {
        viewModelScope.launch {
            container.libraryRepository.addWallpapersToCollection(collectionId, listOf(wallpaper))
            onAdded()
            container.messageBus.emit("Added \"${wallpaper.title}\" to collection.")
        }
    }

    fun addWallpapersToCollection(collectionId: String, wallpapers: List<Wallpaper>) {
        if (wallpapers.isEmpty()) return
        viewModelScope.launch {
            container.libraryRepository.addWallpapersToCollection(collectionId, wallpapers)
            container.messageBus.emit("Added ${wallpapers.size} wallpaper(s) to collection.")
        }
    }

    fun removeFromCollection(collectionId: String, mediaId: String) {
        viewModelScope.launch {
            container.libraryRepository.removeFromCollection(collectionId, mediaId)
            container.messageBus.emit("Removed from collection.")
        }
    }

    fun downloadCollectionForOffline(collectionId: String, onStorageChanged: () -> Unit = {}) {
        if (_isDownloadingCollection.value) return
        viewModelScope.launch {
            _isDownloadingCollection.value = true
            try {
                val items = container.libraryRepository.observeCollectionMedia(collectionId).first()
                val pending = items.filter {
                    it.mediaType == MediaType.IMAGE &&
                        (it.localFilePath.isNullOrBlank() || !File(it.localFilePath).exists())
                }
                if (pending.isEmpty()) {
                    container.messageBus.emit("All collection images are already ready offline.")
                    return@launch
                }
                var downloaded = 0
                var failed = 0
                pending.forEach { wp ->
                    val detailed = container.discoveryRepository.getDetails(wp)
                    val res = container.downloadManager.downloadWallpaper(detailed)
                    if (res.isSuccess) downloaded++ else failed++
                }
                onStorageChanged()
                val msg = when {
                    failed == 0 -> "Downloaded $downloaded wallpaper(s) for offline & auto-rotation."
                    downloaded > 0 -> "Downloaded $downloaded wallpaper(s); $failed failed."
                    else -> "Could not download collection wallpapers ($failed failed)."
                }
                container.messageBus.emit(msg)
            } finally {
                _isDownloadingCollection.value = false
            }
        }
    }

    fun exportCollectionsJson() {
        viewModelScope.launch {
            val file = container.libraryRepository.exportCollectionsMetadataJson(collections.value, favoriteIds.value)
            container.messageBus.emit("Backup exported to ${file.name}")
        }
    }

    fun exportCollectionsToUri(uri: Uri) {
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatchingCancellable {
                    val json = container.libraryRepository.buildBackupJsonString(collections.value, favoriteIds.value)
                    getApplication<Application>().contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(json.toByteArray(Charsets.UTF_8))
                    } ?: error("Could not open backup destination.")
                }
            }
            if (res.isSuccess) {
                container.messageBus.emit("Library backup JSON saved.")
            } else {
                container.messageBus.emit("Backup export failed: ${res.exceptionOrNull()?.message}")
            }
        }
    }

    fun restoreCollectionsFromUri(uri: Uri) {
        viewModelScope.launch {
            val readRes = withContext(Dispatchers.IO) {
                runCatching {
                    getApplication<Application>().contentResolver.openInputStream(uri)?.use { input ->
                        input.bufferedReader(Charsets.UTF_8).readText()
                    } ?: error("Could not read selected backup file.")
                }
            }
            val json = readRes.getOrElse { err ->
                container.messageBus.emit("Restore failed: ${err.message}")
                return@launch
            }
            val restoreRes = container.libraryRepository.importCollectionsMetadataJson(json)
            if (restoreRes.isSuccess) {
                val summary = restoreRes.getOrThrow()
                val missingNote = if (summary.missingMediaIds.isNotEmpty()) {
                    " Skipped ${summary.missingMediaIds.size} missing media reference(s) (metadata-only backup)."
                } else {
                    ""
                }
                container.messageBus.emit(
                    "Restored ${summary.collectionsRestored} collection(s), ${summary.itemsLinked} link(s), ${summary.favoritesRestored} favorite(s).$missingNote",
                )
            } else {
                container.messageBus.emit("Invalid backup JSON: ${restoreRes.exceptionOrNull()?.message}")
            }
        }
    }
}
