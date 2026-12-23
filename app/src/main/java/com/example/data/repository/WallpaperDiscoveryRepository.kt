package com.example.data.repository

import com.example.core.coroutines.runCatchingCancellable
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
import com.example.domain.policy.DominantColorHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import com.example.core.network.NetworkClientFactory
import com.squareup.moshi.Types
import retrofit2.HttpException
import java.io.IOException

class WallpaperDiscoveryRepository(
    val providers: List<WallpaperProvider>,
    private val wallpaperDao: WallpaperDao,
    private val circuitBreaker: ProviderCircuitBreaker = ProviderCircuitBreaker(),
) {

    private companion object {
        val API_KEY_PARAM_REGEX = Regex("(?i)(api_key|wskey|x-api-key)=([^&\\s]+)")
        val WHITESPACE_REGEX = Regex("\\s+")
    }

    suspend fun search(
        query: WallpaperQuery,
        forceRetry: Boolean = false,
    ): ProviderPage<Wallpaper> = searchProgressive(query, forceRetry).last()

    fun searchProgressive(
        query: WallpaperQuery,
        forceRetry: Boolean = false,
    ): Flow<ProviderPage<Wallpaper>> = channelFlow {
        if (forceRetry) {
            if (!query.providerFilter.isNullOrBlank()) {
                circuitBreaker.reset(query.providerFilter)
            } else {
                circuitBreaker.resetAll()
            }
        }

        val matchingConfigured = providers.filter { provider ->
            val matchesFilter = query.providerFilter.isNullOrBlank() || provider.providerId == query.providerFilter
            matchesFilter && provider.isConfigured
        }
        val coolingDown = matchingConfigured.filter { !circuitBreaker.isAllowed(it.providerId) }
        val targets = matchingConfigured.filter { circuitBreaker.isAllowed(it.providerId) }

        val initialIssues = mutableListOf<ProviderIssue>()
        coolingDown.forEach { provider ->
            val waitSec = ((circuitBreaker.remainingCooldownMs(provider.providerId) + 999L) / 1000L).coerceAtLeast(1L)
            initialIssues += ProviderIssue(
                providerId = provider.providerId,
                message = "${provider.displayName} is pausing briefly (${waitSec}s). Tap Retry to probe now.",
                isRateLimited = true,
            )
        }

        if (targets.isEmpty()) {
            val allDisabled = matchingConfigured.isEmpty()
            val explicitFilter = query.providerFilter?.takeIf { it.isNotBlank() }
            val disabledMessage = when {
                explicitFilter != null -> {
                    val targetProvider = providers.firstOrNull { it.providerId == explicitFilter }
                    if (targetProvider?.requiresApiKey == true) {
                        "Add your optional ${targetProvider.displayName} API key in Settings > Provider API Keys."
                    } else {
                        "No matching providers configured."
                    }
                }
                else -> "No matching providers configured."
            }
            send(
                ProviderPage(
                    items = emptyList(),
                    page = query.page,
                    hasMore = false,
                    providerId = explicitFilter ?: "aggregated",
                    errors = if (allDisabled) {
                        listOf(
                            ProviderIssue(
                                providerId = explicitFilter ?: "aggregated",
                                message = disabledMessage,
                                isNotConfigured = true,
                            ),
                        )
                    } else {
                        initialIssues
                    },
                ),
            )
            return@channelFlow
        }

        val providerQuery = if (!query.dominantColor.isNullOrBlank()) {
            query.copy(text = DominantColorHelper.appendColorTermsToQuery(query.text, query.dominantColor))
        } else {
            query
        }

        val completedPages = mutableListOf<ProviderPage<Wallpaper>>()
        val emittedItems = mutableListOf<Wallpaper>()
        val emittedIds = mutableSetOf<String>()
        val emitMutex = Mutex()

        coroutineScope {
            targets.forEach { provider ->
                launch {
                    val page = try {
                        runCatchingCancellable {
                            val res = provider.search(providerQuery)
                            circuitBreaker.recordSuccess(provider.providerId)
                            res
                        }.getOrElse { error ->
                            val httpError = error as? HttpException
                            val httpCode = httpError?.code()
                            val isRateLimit = httpCode == 429
                            val isOffline = error is IOException
                            val upstreamMessage = httpError?.let { extractUpstreamErrorMessage(it) }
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
                                            isRateLimit -> "${provider.displayName} rate limit reached (HTTP 429)."
                                            isOffline -> "${provider.displayName} could not be reached."
                                            httpCode == 401 || httpCode == 403 -> {
                                                val suffix = upstreamMessage?.let { " $it" }.orEmpty()
                                                "${provider.displayName} rejected the API key (HTTP $httpCode). Check Settings > Provider API Keys.$suffix"
                                            }
                                            httpCode != null && upstreamMessage != null ->
                                                "${provider.displayName} returned HTTP $httpCode: $upstreamMessage"
                                            httpCode != null -> "${provider.displayName} returned HTTP $httpCode."
                                            else -> "${provider.displayName} temporarily unavailable."
                                        },
                                        isRateLimited = isRateLimit,
                                        isOffline = isOffline,
                                    ),
                                ),
                            )
                        }
                    } catch (ce: CancellationException) {
                        close(ce)
                        throw ce
                    }

                    val newFiltered = withContext(Dispatchers.Default) {
                        DiscoveryLogic.filterAndSortRemote(page.items, query)
                    }
                    val newEntities = withContext(Dispatchers.Default) {
                        newFiltered.map { it.toEntity() }
                    }
                    if (newEntities.isNotEmpty()) {
                        withContext(Dispatchers.IO) {
                            wallpaperDao.upsertAllPreservingLocal(newEntities)
                        }
                    }

                    emitMutex.withLock {
                        completedPages += page
                        newFiltered.forEach { item ->
                            if (emittedIds.add(item.id)) {
                                emittedItems += item
                            }
                        }
                        val isFinal = completedPages.size == targets.size
                        val issues = initialIssues.toMutableList()
                        var hasMore = false
                        var anySucceeded = false
                        completedPages.forEach { p ->
                            if (p.errors.isEmpty()) anySucceeded = true
                            issues += p.errors
                            if (p.hasMore) hasMore = true
                        }
                        val normalizedIssues = if (anySucceeded || !isFinal) {
                            issues.map { issue -> if (issue.isOffline) issue.copy(isOffline = false) else issue }
                        } else {
                            issues
                        }
                        send(
                            ProviderPage(
                                items = emittedItems.toList(),
                                page = query.page,
                                hasMore = hasMore,
                                providerId = query.providerFilter ?: "aggregated",
                                errors = normalizedIssues.distinctBy { it.providerId },
                            ),
                        )
                    }
                }
            }
        }
    }

    suspend fun getCachedWallpapers(limit: Int = 40): List<Wallpaper> = withContext(Dispatchers.IO) {
        runCatchingCancellable {
            val rows = wallpaperDao.getRecent(limit)
            withContext(Dispatchers.Default) { rows.map { it.toDomain() } }
        }.getOrDefault(emptyList())
    }

    fun resetCircuitBreaker(providerId: String? = null) {
        if (providerId.isNullOrBlank()) circuitBreaker.resetAll()
        else circuitBreaker.reset(providerId)
    }

    suspend fun getDetails(wallpaper: Wallpaper): Wallpaper {
        val cached = withContext(Dispatchers.IO) {
            wallpaperDao.getById(wallpaper.id)?.toDomain()
        } ?: wallpaper
        val provider = providers.firstOrNull { it.providerId == wallpaper.providerId } ?: return cached
        if (!provider.isConfigured || !circuitBreaker.isAllowed(provider.providerId)) return cached
        return runCatchingCancellable {
            provider.getDetails(wallpaper.providerItemId)?.let { detailed ->
                val merged = detailed.copy(localFilePath = cached.localFilePath ?: detailed.localFilePath)
                withContext(Dispatchers.IO) {
                    wallpaperDao.upsertPreservingLocal(merged.toEntity())
                }
                merged
            } ?: cached
        }.getOrDefault(cached)
    }

    suspend fun getCachedById(id: String): Wallpaper? = withContext(Dispatchers.IO) {
        wallpaperDao.getById(id)?.toDomain()
    }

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

    private fun extractUpstreamErrorMessage(httpException: HttpException): String? {
        val raw = runCatching { httpException.response()?.errorBody()?.string() }.getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: return null
        val extracted = runCatching {
            val mapType = Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
            val adapter = NetworkClientFactory.moshi.adapter<Map<String, Any?>>(mapType)
            val map = adapter.fromJson(raw)
            val errVal = map?.get("error")
            val errMapMsg = (errVal as? Map<*, *>)?.get("message")?.toString()?.takeIf { it.isNotBlank() }
            val errStr = (errVal as? String)?.takeIf { it.isNotBlank() }
            val msgStr = (map?.get("message") as? String)?.takeIf { it.isNotBlank() }
            val detailStr = (map?.get("detail") as? String)?.takeIf { it.isNotBlank() }
            listOfNotNull(errMapMsg, errStr, msgStr, detailStr).firstOrNull()
        }.getOrNull() ?: raw.takeIf { !it.trimStart().startsWith("<") }
        return extracted
            ?.replace(API_KEY_PARAM_REGEX, "$1=[redacted]")
            ?.replace(WHITESPACE_REGEX, " ")
            ?.trim()
            ?.take(160)
            ?.takeIf { it.isNotBlank() }
    }
}
