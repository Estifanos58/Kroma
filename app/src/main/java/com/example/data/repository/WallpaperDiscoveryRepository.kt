package com.example.data.repository

import com.example.core.database.WallpaperDao
import com.example.core.network.ProviderCircuitBreaker
import com.example.data.local.toDomain
import com.example.data.local.toEntity
import com.example.data.provider.WallpaperProvider
import com.example.domain.model.ProviderIssue
import com.example.domain.model.ProviderPage
import com.example.domain.model.Wallpaper
import com.example.domain.model.WallpaperQuery
import com.example.domain.policy.DiscoveryLogic
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import retrofit2.HttpException
import java.io.IOException

class WallpaperDiscoveryRepository(
    val providers: List<WallpaperProvider>,
    private val wallpaperDao: WallpaperDao,
    private val circuitBreaker: ProviderCircuitBreaker = ProviderCircuitBreaker(),
) {

    suspend fun search(query: WallpaperQuery): ProviderPage<Wallpaper> = coroutineScope {
        val targets = providers.filter { provider ->
            val matchesFilter = query.providerFilter.isNullOrBlank() || provider.providerId == query.providerFilter
            val allowedByCircuit = circuitBreaker.isAllowed(provider.providerId)
            matchesFilter && provider.isConfigured && allowedByCircuit
        }

        val issues = mutableListOf<ProviderIssue>()
        if (targets.isEmpty()) {
            val allDisabled = providers.none { it.isConfigured }
            return@coroutineScope ProviderPage(
                items = emptyList(),
                page = query.page,
                hasMore = false,
                providerId = "aggregated",
                errors = listOf(
                    ProviderIssue(
                        providerId = "aggregated",
                        message = if (allDisabled) "No providers configured." else "Sources are cooling down after errors. Retry shortly.",
                        isRateLimited = !allDisabled,
                    ),
                ),
            )
        }

        val results = targets.map { provider ->
            async {
                runCatching {
                    val page = provider.search(query)
                    circuitBreaker.recordSuccess(provider.providerId)
                    page
                }.getOrElse { error ->
                    val isRateLimit = (error is HttpException && error.code() == 429)
                    val isOffline = error is IOException
                    circuitBreaker.recordFailure(provider.providerId, isRateLimit = isRateLimit)
                    ProviderPage(
                        items = emptyList(),
                        page = query.page,
                        hasMore = false,
                        providerId = provider.providerId,
                        errors = listOf(
                            ProviderIssue(
                                providerId = provider.providerId,
                                message = when {
                                    isRateLimit -> "${provider.displayName} rate limit reached. Showing other sources."
                                    isOffline -> "${provider.displayName} unavailable offline."
                                    else -> "${provider.displayName} temporarily unavailable."
                                },
                                isRateLimited = isRateLimit,
                                isOffline = isOffline,
                            ),
                        ),
                    )
                }
            }
        }.awaitAll()

        val merged = mutableListOf<Wallpaper>()
        var hasMore = false
        results.forEach { page ->
            merged += page.items
            issues += page.errors
            if (page.hasMore) hasMore = true
        }

        val interleaved = interleaveByProvider(merged)
        val filtered = DiscoveryLogic.filterAndSort(interleaved, query)
        if (filtered.isNotEmpty()) {
            wallpaperDao.upsertAll(filtered.map { it.toEntity() })
        }

        ProviderPage(
            items = filtered,
            page = query.page,
            hasMore = hasMore,
            providerId = query.providerFilter ?: "aggregated",
            errors = issues,
        )
    }

    suspend fun getDetails(wallpaper: Wallpaper): Wallpaper {
        val cached = wallpaperDao.getById(wallpaper.id)?.toDomain() ?: wallpaper
        val provider = providers.firstOrNull { it.providerId == wallpaper.providerId } ?: return cached
        if (!provider.isConfigured || !circuitBreaker.isAllowed(provider.providerId)) return cached
        return runCatching {
            provider.getDetails(wallpaper.providerItemId)?.let { detailed ->
                val merged = detailed.copy(localFilePath = cached.localFilePath ?: detailed.localFilePath)
                wallpaperDao.upsert(merged.toEntity())
                merged
            } ?: cached
        }.getOrDefault(cached)
    }

    suspend fun getCachedById(id: String): Wallpaper? = wallpaperDao.getById(id)?.toDomain()

    private fun interleaveByProvider(items: List<Wallpaper>): List<Wallpaper> {
        val grouped = items.groupBy { it.providerId }.values.map { it.toMutableList() }
        val result = mutableListOf<Wallpaper>()
        var index = 0
        while (true) {
            var added = false
            for (list in grouped) {
                if (index < list.size) {
                    result += list[index]
                    added = true
                }
            }
            if (!added) break
            index++
        }
        return result.distinctBy { it.id }
    }
}
