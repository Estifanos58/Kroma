package com.example.data.repository

import android.content.Context
import androidx.room.withTransaction
import com.example.core.coroutines.runCatchingCancellable
import com.example.core.database.CollectionDao
import com.example.core.database.CollectionEntity
import com.example.core.database.CollectionItemCrossRef
import com.example.core.database.DownloadDao
import com.example.core.database.FavoriteDao
import com.example.core.database.FavoriteEntity
import com.example.core.database.HistoryDao
import com.example.core.database.HistoryEntity
import com.example.core.database.KromaDatabase
import com.example.core.database.LocalMediaDao
import com.example.core.database.LocalMediaEntity
import com.example.core.database.ScreenWallpaperStateDao
import com.example.core.database.ScreenWallpaperStateEntity
import com.example.core.database.WallpaperDao
import com.example.data.local.toDomain
import com.example.data.local.toEntity
import com.example.data.local.toWallpaper
import com.example.domain.model.HistoryType
import com.example.domain.model.LocalMedia
import com.example.domain.model.ScreenWallpaperState
import com.example.domain.model.UserCollection
import com.example.domain.model.Wallpaper
import com.example.domain.model.WallpaperTarget
import com.example.platform.media.MediaInspectorAndImporter
import com.example.platform.wallpaper.WallpaperApplyManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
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
    private val downloadDao: DownloadDao? = null,
    private val database: KromaDatabase? = null,
    private val screenWallpaperStateDao: ScreenWallpaperStateDao? = database?.screenWallpaperStateDao(),
) {
    val allWallpapers: Flow<List<Wallpaper>> = wallpaperDao.observeAll()
        .map { list -> list.map { it.toDomain() } }
        .flowOn(Dispatchers.Default)
    val allLocalMedia: Flow<List<LocalMedia>> = localMediaDao.observeAll()
        .map { list -> list.map { it.toDomain() } }
        .flowOn(Dispatchers.Default)
    val favoriteIds: Flow<Set<String>> = favoriteDao.observeAll()
        .map { list -> list.map { it.mediaId }.toSet() }
        .flowOn(Dispatchers.Default)

    val homeWallpaperState: Flow<ScreenWallpaperState> =
        (screenWallpaperStateDao?.observeByScreen(WallpaperTarget.HOME.name) ?: flowOf(null))
            .map { it?.toDomain() ?: ScreenWallpaperState(screen = WallpaperTarget.HOME) }

    val lockWallpaperState: Flow<ScreenWallpaperState> =
        (screenWallpaperStateDao?.observeByScreen(WallpaperTarget.LOCK.name) ?: flowOf(null))
            .map { it?.toDomain() ?: ScreenWallpaperState(screen = WallpaperTarget.LOCK) }

    val favoriteWallpapers: Flow<List<Wallpaper>> = combine(
        favoriteDao.observeAll(),
        wallpaperDao.observeFavoriteWallpapers(),
        localMediaDao.observeFavoriteLocalMedia(),
    ) { favs, walls, locals ->
        val wallMap = walls.associateBy { it.id }
        val localMap = locals.associateBy { it.id }
        favs.mapNotNull { fav ->
            wallMap[fav.mediaId]?.toDomain() ?: localMap[fav.mediaId]?.toDomain()?.toWallpaper()
        }
    }.flowOn(Dispatchers.Default)

    val collections: Flow<List<UserCollection>> = combine(
        collectionDao.observeCollections(),
        collectionDao.observeCollectionThumbRows(),
    ) { cols, thumbRows ->
        val rowsByCol = thumbRows.groupBy { it.collectionId }
        cols.map { col ->
            val items = rowsByCol[col.id].orEmpty()
            val cover = items.firstNotNullOfOrNull { row ->
                val raw = row.rawPath?.takeIf { it.isNotBlank() } ?: return@firstNotNullOfOrNull null
                if (row.isLocalFile && !raw.startsWith("file://") && !raw.startsWith("content://") && !raw.startsWith("http")) {
                    "file://$raw"
                } else {
                    raw
                }
            }
            UserCollection(
                id = col.id,
                name = col.name,
                description = col.description,
                createdAt = col.createdAt,
                updatedAt = col.updatedAt,
                sortOrder = col.sortOrder,
                isSystemCollection = col.isSystemCollection,
                itemCount = items.size,
                coverUri = cover,
            )
        }
    }.flowOn(Dispatchers.Default)

    val recentlyViewed: Flow<List<Wallpaper>> = historyFlow(HistoryType.VIEWED)
    val recentlyApplied: Flow<List<Wallpaper>> = historyFlow(HistoryType.APPLIED)

    private fun historyFlow(type: HistoryType): Flow<List<Wallpaper>> = combine(
        historyDao.observeByType(type.name),
        wallpaperDao.observeHistoryWallpapers(type.name),
        localMediaDao.observeHistoryLocalMedia(type.name),
    ) { entries, walls, locals ->
        val wallMap = walls.associateBy { it.id }
        val localMap = locals.associateBy { it.id }
        entries.mapNotNull { entry ->
            wallMap[entry.mediaId]?.toDomain() ?: localMap[entry.mediaId]?.toDomain()?.toWallpaper()
        }.distinctBy { it.id }
    }.flowOn(Dispatchers.Default)

    suspend fun toggleFavorite(wallpaper: Wallpaper): Boolean {
        wallpaperDao.upsertPreservingLocal(wallpaper.toEntity())
        val currentlyFav = favoriteDao.isFavorite(wallpaper.id)
        return toggleFavoriteById(wallpaper.id, wallpaper.providerId, !currentlyFav)
    }

    suspend fun setFavorite(wallpaper: Wallpaper, favorite: Boolean) {
        wallpaperDao.upsertPreservingLocal(wallpaper.toEntity())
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
        wallpaperDao.upsertPreservingLocal(wallpaper.toEntity())
        historyDao.removePrevious(wallpaper.id, HistoryType.VIEWED.name)
        historyDao.insert(HistoryEntity(mediaId = wallpaper.id, type = HistoryType.VIEWED.name, timestamp = System.currentTimeMillis()))
    }

    suspend fun recordApplied(
        wallpaper: Wallpaper,
        target: WallpaperTarget,
        timestamp: Long = System.currentTimeMillis(),
    ) {
        runInTransaction {
            wallpaperDao.upsertPreservingLocal(wallpaper.toEntity())
            historyDao.insert(
                HistoryEntity(
                    mediaId = wallpaper.id,
                    type = HistoryType.APPLIED.name,
                    target = target.name,
                    timestamp = timestamp,
                ),
            )
            updateScreenWallpaperState(target, wallpaper.id, timestamp)
        }
    }

    suspend fun updateScreenWallpaperState(
        target: WallpaperTarget,
        wallpaperId: String,
        timestamp: Long = System.currentTimeMillis(),
    ) {
        val dao = screenWallpaperStateDao ?: return
        when (target) {
            WallpaperTarget.HOME -> {
                dao.upsert(ScreenWallpaperStateEntity(WallpaperTarget.HOME.name, wallpaperId, timestamp))
            }
            WallpaperTarget.LOCK -> {
                dao.upsert(ScreenWallpaperStateEntity(WallpaperTarget.LOCK.name, wallpaperId, timestamp))
            }
            WallpaperTarget.BOTH -> {
                dao.upsert(ScreenWallpaperStateEntity(WallpaperTarget.HOME.name, wallpaperId, timestamp))
                dao.upsert(ScreenWallpaperStateEntity(WallpaperTarget.LOCK.name, wallpaperId, timestamp))
            }
        }
    }

    suspend fun getScreenWallpaperState(screen: WallpaperTarget): ScreenWallpaperState? {
        if (screen == WallpaperTarget.BOTH) return null
        return screenWallpaperStateDao?.getByScreen(screen.name)?.toDomain()
    }

    suspend fun saveLocalMedia(entity: LocalMediaEntity, dominantColorHex: String? = null) {
        localMediaDao.upsert(entity)
        val wp = entity.toDomain().toWallpaper().copy(dominantColor = dominantColorHex)
        wallpaperDao.upsertPreservingLocal(wp.toEntity())
    }

    private suspend fun <T> runInTransaction(block: suspend () -> T): T =
        if (database != null) database.withTransaction { block() } else block()

    suspend fun deleteLocalMedia(id: String, deleteManagedFile: Boolean = true) {
        val managedPathToDelete = runInTransaction {
            val existing = localMediaDao.getById(id)
            localMediaDao.deleteById(id)
            favoriteDao.delete(id)
            collectionDao.removeMediaFromAllCollections(id)
            historyDao.deleteByMediaId(id)
            downloadDao?.deleteByMediaId(id)
            val cachedWp = wallpaperDao.getById(id)
            if (cachedWp != null && cachedWp.providerId in setOf("local", "editor")) {
                wallpaperDao.deleteById(id)
            } else if (cachedWp != null && deleteManagedFile) {
                wallpaperDao.updateLocalPath(id, null)
            }
            if (deleteManagedFile && existing?.isManagedCopy == true) existing.managedFilePath else null
        }
        if (deleteManagedFile) {
            WallpaperApplyManager.deleteManagedFileAndOriginal(managedPathToDelete)
            runCatching { MediaInspectorAndImporter.posterFileFor(context, id).delete() }
        }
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
        val existingRefs = collectionDao.getAllCrossRefs().filter { it.collectionId == collectionId }
        val existingIds = existingRefs.map { it.mediaId }.toSet()
        var nextOrder = (existingRefs.maxOfOrNull { it.sortOrder } ?: -1) + 1
        mediaIds.distinct().forEach { mediaId ->
            if (mediaId !in existingIds) {
                collectionDao.addItem(CollectionItemCrossRef(collectionId, mediaId, now, nextOrder++))
            }
        }
    }

    suspend fun addWallpapersToCollection(collectionId: String, wallpapers: List<Wallpaper>) {
        if (wallpapers.isEmpty()) return
        runInTransaction {
            wallpapers.forEach { wp ->
                wallpaperDao.upsertPreservingLocal(wp.toEntity())
            }
            addToCollection(collectionId, wallpapers.map { it.id })
        }
    }

    suspend fun removeFromCollection(collectionId: String, mediaId: String) {
        collectionDao.removeItem(collectionId, mediaId)
    }

    fun observeCollectionMedia(collectionId: String): Flow<List<Wallpaper>> = combine(
        collectionDao.observeItems(collectionId),
        wallpaperDao.observeCollectionWallpapers(collectionId),
        localMediaDao.observeCollectionLocalMedia(collectionId),
    ) { refs, walls, locals ->
        val wallMap = walls.associateBy { it.id }
        val localMap = locals.associateBy { it.id }
        refs.mapNotNull { ref ->
            wallMap[ref.mediaId]?.toDomain() ?: localMap[ref.mediaId]?.toDomain()?.toWallpaper()
        }
    }.flowOn(Dispatchers.Default)

    /**
     * Deletes cached wallpaper rows older than [olderThanMs] only when unreferenced by
     * favorites, collections, history, playlists, rotation schedules, downloads, local media,
     * screen wallpaper state, edit recipes, or a non-empty localFilePath.
     */
    suspend fun pruneUnreferencedWallpapers(olderThanMs: Long): Int = runInTransaction {
        val candidates = wallpaperDao.findPrunableIds(olderThanMs)
        if (candidates.isEmpty()) return@runInTransaction 0
        val protectedByPlaylists = mutableSetOf<String>()
        database?.playlistDao()?.let { playlistDao ->
            playlistDao.getAll().forEach { playlist ->
                playlist.itemIdsCsv.split(',').forEach { id -> if (id.isNotBlank()) protectedByPlaylists += id.trim() }
                playlist.excludedIdsCsv.split(',').forEach { id -> if (id.isNotBlank()) protectedByPlaylists += id.trim() }
            }
            playlistDao.getAllSchedules().forEach { schedule ->
                schedule.lastAppliedId?.takeIf { it.isNotBlank() }?.let { protectedByPlaylists += it }
                schedule.lastHomeAppliedId?.takeIf { it.isNotBlank() }?.let { protectedByPlaylists += it }
                schedule.lastLockAppliedId?.takeIf { it.isNotBlank() }?.let { protectedByPlaylists += it }
                schedule.recentAppliedIdsCsv.split(',').forEach { id -> if (id.isNotBlank()) protectedByPlaylists += id.trim() }
            }
        }
        val toDelete = candidates.filterNot { it in protectedByPlaylists }
        if (toDelete.isEmpty()) return@runInTransaction 0
        var deleted = 0
        toDelete.chunked(500).forEach { chunk ->
            deleted += wallpaperDao.deleteByIds(chunk)
        }
        deleted
    }

    data class RestoreSummary(
        val collectionsRestored: Int,
        val itemsLinked: Int,
        val favoritesRestored: Int,
        val format: String,
        val missingMediaIds: List<String> = emptyList(),
        val missingFavoritesCount: Int = 0,
    )

    suspend fun exportCollectionsMetadataJson(cols: List<UserCollection>, favIds: Set<String>): File {
        val json = buildBackupJsonString(cols, favIds)
        val dir = File(context.filesDir, "exports").apply { mkdirs() }
        val file = File(dir, "kroma_collections_backup_${System.currentTimeMillis()}.json")
        file.writeText(json)
        return file
    }

    suspend fun buildBackupJsonString(
        cols: List<UserCollection>? = null,
        favIds: Set<String>? = null,
    ): String {
        val dbCols = collectionDao.getAllCollections()
        val allRefs = collectionDao.getAllCrossRefs().groupBy { it.collectionId }
        val allFavs = favIds ?: favoriteDao.getAll().map { it.mediaId }.toSet()

        val root = JSONObject().apply {
            put("format", "kroma-library-metadata-v2")
            put("exportedAt", System.currentTimeMillis())
            put("favoriteCount", allFavs.size)
            put("favorites", JSONArray(allFavs.toList()))
            val colsArray = JSONArray()
            val colEntities = if (dbCols.isNotEmpty() || cols == null) {
                dbCols
            } else {
                cols.map {
                    CollectionEntity(
                        id = it.id,
                        name = it.name,
                        description = it.description,
                        createdAt = it.createdAt,
                        updatedAt = it.updatedAt,
                        sortOrder = it.sortOrder,
                        isSystemCollection = it.isSystemCollection,
                    )
                }
            }
            colEntities.forEach { col ->
                val refs = allRefs[col.id].orEmpty().sortedBy { it.sortOrder }
                colsArray.put(
                    JSONObject().apply {
                        put("id", col.id)
                        put("name", col.name)
                        put("description", col.description)
                        put("createdAt", col.createdAt)
                        put("updatedAt", col.updatedAt)
                        put("sortOrder", col.sortOrder)
                        put("isSystemCollection", col.isSystemCollection)
                        put("itemCount", refs.size)
                        put("itemIds", JSONArray(refs.map { it.mediaId }))
                    },
                )
            }
            put("collections", colsArray)
        }
        return root.toString(2)
    }

    /**
     * Non-destructively merges a kroma-library-metadata-v1 or v2 backup JSON into Room.
     * Validates every referenced mediaId against local `wallpapers` / `local_media` tables so
     * dangling references are never silently created, and reports missing IDs in [RestoreSummary].
     *
     * Note: Backups are metadata-only (collections, item order, favorites) and do not embed media files.
     */
    suspend fun importCollectionsMetadataJson(jsonString: String): Result<RestoreSummary> = runCatchingCancellable {
        val root = JSONObject(jsonString)
        val format = root.optString("format", "").trim()
        require(format == "kroma-library-metadata-v1" || format == "kroma-library-metadata-v2") {
            "Unsupported backup format: '${format.ifBlank { "missing" }}'."
        }

        val favArray = root.optJSONArray("favorites")
        val colsArray = root.optJSONArray("collections")

        // Gather all referenced media IDs upfront and validate them in chunks
        val referencedIds = linkedSetOf<String>()
        if (favArray != null) {
            for (i in 0 until favArray.length()) {
                favArray.optString(i).trim().takeIf { it.isNotBlank() }?.let { referencedIds.add(it) }
            }
        }
        if (colsArray != null) {
            for (i in 0 until colsArray.length()) {
                val itemIds = colsArray.optJSONObject(i)?.optJSONArray("itemIds") ?: continue
                for (j in 0 until itemIds.length()) {
                    itemIds.optString(j).trim().takeIf { it.isNotBlank() }?.let { referencedIds.add(it) }
                }
            }
        }

        runInTransaction {
            val existingIds = mutableSetOf<String>()
            referencedIds.chunked(500).forEach { chunk ->
                existingIds.addAll(wallpaperDao.getExistingIds(chunk))
                existingIds.addAll(localMediaDao.getExistingIds(chunk))
            }
            val missingIds = linkedSetOf<String>()

            val now = System.currentTimeMillis()
            var favoritesRestored = 0
            var missingFavoritesCount = 0
            if (favArray != null) {
                for (i in 0 until favArray.length()) {
                    val mediaId = favArray.optString(i).trim()
                    if (mediaId.isBlank()) continue
                    if (mediaId !in existingIds) {
                        missingIds.add(mediaId)
                        missingFavoritesCount++
                        continue
                    }
                    if (!favoriteDao.isFavorite(mediaId)) {
                        val sourceType = mediaId.substringBefore(":", "restored")
                        favoriteDao.insert(FavoriteEntity(mediaId, sourceType, now))
                        localMediaDao.setFavorite(mediaId, true)
                        favoritesRestored++
                    }
                }
            }

            val existingLinks = collectionDao.getAllCrossRefs()
                .map { it.collectionId to it.mediaId }
                .toMutableSet()

            var collectionsRestored = 0
            var itemsLinked = 0
            if (colsArray != null) {
                val existingByName = collectionDao.getAllCollections().associateBy { it.name.lowercase() }.toMutableMap()
                for (i in 0 until colsArray.length()) {
                    val obj = colsArray.optJSONObject(i) ?: continue
                    val rawName = obj.optString("name").trim()
                    if (rawName.isBlank()) continue
                    val rawId = obj.optString("id").trim().ifBlank { UUID.randomUUID().toString() }
                    val desc = obj.optString("description", "").trim()
                    val createdAt = obj.optLong("createdAt", now).takeIf { it > 0L } ?: now
                    val updatedAt = obj.optLong("updatedAt", now).takeIf { it > 0L } ?: now
                    val sortOrder = obj.optInt("sortOrder", i)
                    val isSystem = obj.optBoolean("isSystemCollection", false)

                    val existingById = collectionDao.getCollectionById(rawId)
                    val matchedExisting = existingById ?: existingByName[rawName.lowercase()]
                    val targetId = matchedExisting?.id ?: rawId

                    if (matchedExisting == null) {
                        val entity = CollectionEntity(
                            id = targetId,
                            name = rawName,
                            description = desc,
                            createdAt = createdAt,
                            updatedAt = updatedAt,
                            sortOrder = sortOrder,
                            isSystemCollection = isSystem,
                        )
                        collectionDao.upsertCollection(entity)
                        existingByName[rawName.lowercase()] = entity
                        collectionsRestored++
                    }

                    val itemIds = obj.optJSONArray("itemIds")
                    if (itemIds != null) {
                        var sortIdx = 0
                        for (j in 0 until itemIds.length()) {
                            val mediaId = itemIds.optString(j).trim()
                            if (mediaId.isBlank()) continue
                            if (mediaId !in existingIds) {
                                missingIds.add(mediaId)
                                continue
                            }
                            val linkKey = targetId to mediaId
                            if (existingLinks.add(linkKey)) {
                                collectionDao.addItem(
                                    CollectionItemCrossRef(
                                        collectionId = targetId,
                                        mediaId = mediaId,
                                        addedAt = now,
                                        sortOrder = sortIdx,
                                    ),
                                )
                                itemsLinked++
                            }
                            sortIdx++
                        }
                    }
                }
            }
            RestoreSummary(
                collectionsRestored = collectionsRestored,
                itemsLinked = itemsLinked,
                favoritesRestored = favoritesRestored,
                format = format,
                missingMediaIds = missingIds.toList(),
                missingFavoritesCount = missingFavoritesCount,
            )
        }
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
