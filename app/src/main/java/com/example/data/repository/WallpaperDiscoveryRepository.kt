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
    ): ProviderPage<Wallpaper> = coroutineScope {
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

        val issues = mutableListOf<ProviderIssue>()
        coolingDown.forEach { provider ->
            val waitSec = ((circuitBreaker.remainingCooldownMs(provider.providerId) + 999L) / 1000L).coerceAtLeast(1L)
            issues += ProviderIssue(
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
            return@coroutineScope ProviderPage(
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
                    issues
                },
            )
        }

        val results = targets.map { provider ->
            async {
                runCatching {
                    val page = provider.search(query)
                    circuitBreaker.recordSuccess(provider.providerId)
                    page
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
            }
        }.awaitAll()

        val merged = mutableListOf<Wallpaper>()
        var hasMore = false
        var anySucceeded = false
        results.forEach { page ->
            if (page.errors.isEmpty()) {
                anySucceeded = true
            }
            merged += page.items
            issues += page.errors
            if (page.hasMore) hasMore = true
        }

        // Only keep isOffline=true on issues when every attempted provider failed with a network IOException
        val allAttemptedOffline = !anySucceeded &&
            targets.isNotEmpty() &&
            results.all { page -> page.items.isEmpty() && page.errors.any { it.isOffline } }
        val normalizedIssues = if (anySucceeded) {
            issues.map { issue -> if (issue.isOffline) issue.copy(isOffline = false) else issue }
        } else if (allAttemptedOffline) {
            issues
        } else {
            issues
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
            errors = normalizedIssues.distinctBy { it.providerId },
        )
    }

    suspend fun getCachedWallpapers(limit: Int = 40): List<Wallpaper> =
        runCatching { wallpaperDao.getRecent(limit).map { it.toDomain() } }.getOrDefault(emptyList())

    fun resetCircuitBreaker(providerId: String? = null) {
        if (providerId.isNullOrBlank()) circuitBreaker.resetAll()
        else circuitBreaker.reset(providerId)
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
