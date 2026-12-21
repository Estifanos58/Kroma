package com.example.data.repository

import android.content.Context
import com.example.core.database.CollectionDao
import com.example.core.database.CollectionEntity
import com.example.core.database.CollectionItemCrossRef
import com.example.core.database.FavoriteDao
import com.example.core.database.FavoriteEntity
import com.example.core.database.HistoryDao
import com.example.core.database.HistoryEntity
import com.example.core.database.LocalMediaDao
import com.example.core.database.LocalMediaEntity
import com.example.core.database.WallpaperDao
import com.example.data.local.toDomain
import com.example.data.local.toEntity
import com.example.data.local.toWallpaper
import com.example.domain.model.HistoryType
import com.example.domain.model.LocalMedia
import com.example.domain.model.UserCollection
import com.example.domain.model.Wallpaper
import com.example.domain.model.WallpaperTarget
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

class LocalLibraryRepository(
    private val context: Context,
    private val wallpaperDao: WallpaperDao,
    private val localMediaDao: LocalMediaDao,
    private val collectionDao: CollectionDao,
    private val favoriteDao: FavoriteDao,
    private val historyDao: HistoryDao,
) {
    val allWallpapers: Flow<List<Wallpaper>> = wallpaperDao.observeAll().map { list -> list.map { it.toDomain() } }
    val allLocalMedia: Flow<List<LocalMedia>> = localMediaDao.observeAll().map { list -> list.map { it.toDomain() } }
    val favoriteIds: Flow<Set<String>> = favoriteDao.observeAll().map { list -> list.map { it.mediaId }.toSet() }

    val favoriteWallpapers: Flow<List<Wallpaper>> = combine(
        favoriteDao.observeAll(),
        wallpaperDao.observeAll(),
        localMediaDao.observeAll(),
    ) { favs, walls, locals ->
        val wallMap = walls.associateBy { it.id }
        val localMap = locals.associateBy { it.id }
        favs.mapNotNull { fav ->
            wallMap[fav.mediaId]?.toDomain() ?: localMap[fav.mediaId]?.toDomain()?.toWallpaper()
        }
    }

    val collections: Flow<List<UserCollection>> = combine(
        collectionDao.observeCollections(),
        collectionDao.observeAllCrossRefs(),
        wallpaperDao.observeAll(),
        localMediaDao.observeAll(),
    ) { cols, refs, walls, locals ->
        val refsByCol = refs.groupBy { it.collectionId }
        val thumbMap = mutableMapOf<String, String>()
        walls.forEach { thumbMap[it.id] = it.localFilePath?.let { p -> "file://$p" } ?: it.thumbnailUri }
        locals.forEach { thumbMap[it.id] = it.managedFilePath?.let { p -> "file://$p" } ?: it.sourceUri }
        cols.map { col ->
            val items = refsByCol[col.id].orEmpty().sortedByDescending { it.addedAt }
            UserCollection(
                id = col.id,
                name = col.name,
                description = col.description,
                createdAt = col.createdAt,
                updatedAt = col.updatedAt,
                sortOrder = col.sortOrder,
                isSystemCollection = col.isSystemCollection,
                itemCount = items.size,
                coverUri = items.firstNotNullOfOrNull { thumbMap[it.mediaId] },
            )
        }
    }

    val recentlyViewed: Flow<List<Wallpaper>> = historyFlow(HistoryType.VIEWED)
    val recentlyApplied: Flow<List<Wallpaper>> = historyFlow(HistoryType.APPLIED)

    private fun historyFlow(type: HistoryType): Flow<List<Wallpaper>> = combine(
        historyDao.observeByType(type.name),
        wallpaperDao.observeAll(),
        localMediaDao.observeAll(),
    ) { entries, walls, locals ->
        val wallMap = walls.associateBy { it.id }
        val localMap = locals.associateBy { it.id }
        entries.mapNotNull { entry ->
            wallMap[entry.mediaId]?.toDomain() ?: localMap[entry.mediaId]?.toDomain()?.toWallpaper()
        }.distinctBy { it.id }
    }

    suspend fun toggleFavorite(wallpaper: Wallpaper): Boolean {
        wallpaperDao.upsert(wallpaper.toEntity())
        val currentlyFav = favoriteDao.isFavorite(wallpaper.id)
        return toggleFavoriteById(wallpaper.id, wallpaper.providerId, !currentlyFav)
    }

    suspend fun setFavorite(wallpaper: Wallpaper, favorite: Boolean) {
        wallpaperDao.upsert(wallpaper.toEntity())
        if (favorite) {
            favoriteDao.insert(FavoriteEntity(wallpaper.id, wallpaper.providerId, System.currentTimeMillis()))
        } else {
            favoriteDao.delete(wallpaper.id)
        }
        localMediaDao.setFavorite(wallpaper.id, favorite)
    }

    private suspend fun toggleFavoriteById(id: String, sourceType: String, makeFav: Boolean): Boolean {
        if (makeFav) {
            favoriteDao.insert(FavoriteEntity(id, sourceType, System.currentTimeMillis()))
        } else {
            favoriteDao.delete(id)
        }
        localMediaDao.setFavorite(id, makeFav)
        return makeFav
    }

    suspend fun recordViewed(wallpaper: Wallpaper) {
        wallpaperDao.upsert(wallpaper.toEntity())
        historyDao.removePrevious(wallpaper.id, HistoryType.VIEWED.name)
        historyDao.insert(HistoryEntity(mediaId = wallpaper.id, type = HistoryType.VIEWED.name, timestamp = System.currentTimeMillis()))
    }

    suspend fun recordApplied(wallpaper: Wallpaper, target: WallpaperTarget) {
        wallpaperDao.upsert(wallpaper.toEntity())
        historyDao.insert(HistoryEntity(mediaId = wallpaper.id, type = HistoryType.APPLIED.name, target = target.name, timestamp = System.currentTimeMillis()))
    }

    suspend fun saveLocalMedia(entity: LocalMediaEntity) {
        localMediaDao.upsert(entity)
        wallpaperDao.upsert(entity.toDomain().toWallpaper().toEntity())
    }

    suspend fun deleteLocalMedia(id: String, deleteManagedFile: Boolean = true) {
        val existing = localMediaDao.getById(id)
        if (deleteManagedFile && existing?.isManagedCopy == true) {
            existing.managedFilePath?.let { path ->
                runCatching { File(path).delete() }
            }
        }
        localMediaDao.deleteById(id)
        favoriteDao.delete(id)
    }

    suspend fun createCollection(name: String, description: String = ""): String {
        val id = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        collectionDao.upsertCollection(
            CollectionEntity(
                id = id,
                name = name.trim().ifBlank { "Untitled Collection" },
                description = description.trim(),
                createdAt = now,
                updatedAt = now,
                sortOrder = 0,
                isSystemCollection = false,
            ),
        )
        return id
    }

    suspend fun renameCollection(id: String, name: String, description: String = "") {
        val now = System.currentTimeMillis()
        collectionDao.upsertCollection(
            CollectionEntity(
                id = id,
                name = name.trim().ifBlank { "Collection" },
                description = description.trim(),
                createdAt = now,
                updatedAt = now,
                sortOrder = 0,
                isSystemCollection = false,
            ),
        )
    }

    suspend fun deleteCollection(id: String) = collectionDao.deleteCollection(id)

    suspend fun addToCollection(collectionId: String, mediaIds: List<String>) {
        val now = System.currentTimeMillis()
        mediaIds.forEachIndexed { idx, mediaId ->
            collectionDao.addItem(CollectionItemCrossRef(collectionId, mediaId, now, idx))
        }
    }

    suspend fun removeFromCollection(collectionId: String, mediaId: String) {
        collectionDao.removeItem(collectionId, mediaId)
    }

    fun observeCollectionMedia(collectionId: String): Flow<List<Wallpaper>> = combine(
        collectionDao.observeItems(collectionId),
        wallpaperDao.observeAll(),
        localMediaDao.observeAll(),
    ) { refs, walls, locals ->
        val wallMap = walls.associateBy { it.id }
        val localMap = locals.associateBy { it.id }
        refs.mapNotNull { ref ->
            wallMap[ref.mediaId]?.toDomain() ?: localMap[ref.mediaId]?.toDomain()?.toWallpaper()
        }
    }

    suspend fun exportCollectionsMetadataJson(cols: List<UserCollection>, favIds: Set<String>): File {
        val root = JSONObject().apply {
            put("format", "kroma-library-metadata-v1")
            put("exportedAt", System.currentTimeMillis())
            put("favoriteCount", favIds.size)
            put("favorites", JSONArray(favIds.toList()))
            val colsArray = JSONArray()
            cols.forEach { col ->
                colsArray.put(
                    JSONObject().apply {
                        put("id", col.id)
                        put("name", col.name)
                        put("description", col.description)
                        put("itemCount", col.itemCount)
                        put("updatedAt", col.updatedAt)
                    },
                )
            }
            put("collections", colsArray)
        }
        val dir = File(context.filesDir, "exports").apply { mkdirs() }
        val file = File(dir, "kroma_collections_backup_${System.currentTimeMillis()}.json")
        file.writeText(root.toString(2))
        return file
    }

    fun computeCacheSizeBytes(): Long = directorySize(context.cacheDir)
    fun computeManagedStorageBytes(): Long {
        return directorySize(File(context.filesDir, "downloads")) +
            directorySize(File(context.filesDir, "imports")) +
            directorySize(File(context.filesDir, "exports"))
    }

    fun clearDisposableCache(): Long {
        val before = computeCacheSizeBytes()
        context.cacheDir.listFiles()?.forEach { runCatching { it.deleteRecursively() } }
        return before
    }

    private fun directorySize(dir: File): Long {
        if (!dir.exists()) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }
}
