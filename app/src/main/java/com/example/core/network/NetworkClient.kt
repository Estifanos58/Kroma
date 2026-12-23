package com.example.core.network

import com.squareup.moshi.Moshi
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

object NetworkClientFactory {
    const val KROMA_USER_AGENT = "KromaWallpaperApp/1.0 (Android; open-media wallpaper client; https://github.com/kroma-app)"

    val moshi: Moshi by lazy {
        Moshi.Builder()
            .build()
    }

    /**
     * OkHttp client for JSON REST APIs (Openverse, Wikimedia, NASA, Smithsonian, Europeana, Community Worker).
     */
    fun createApiOkHttpClient(enableDebugLogs: Boolean = false): OkHttpClient {
        val builder = OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .addInterceptor { chain ->
                val original = chain.request()
                val reqBuilder = original.newBuilder()
                    .header("User-Agent", KROMA_USER_AGENT)
                if (original.header("Accept") == null) {
                    reqBuilder.header("Accept", "application/json")
                }
                chain.proceed(reqBuilder.build())
            }

        if (enableDebugLogs) {
            // BASIC only: never log Authorization tokens, private signed URLs, or full response bodies.
            val logger = HttpLoggingInterceptor().apply {
                level = HttpLoggingInterceptor.Level.BASIC
                redactHeader("Authorization")
                redactHeader("apikey")
                redactHeader("X-Api-Key")
            }
            builder.addInterceptor(logger)
        }
        return builder.build()
    }

    /**
     * OkHttp client for wallpaper search APIs with an 8-second call timeout so a slow
     * provider never stalls progressive discovery feeds. Never used for media downloads.
     */
    fun createSearchOkHttpClient(baseApiClient: OkHttpClient): OkHttpClient =
        baseApiClient.newBuilder()
            .callTimeout(8, TimeUnit.SECONDS)
            .build()

    /**
     * Dedicated OkHttp client for Coil image loading and full-resolution media downloads.
     * Deliberately omits `Accept: application/json` because Wikimedia, Flickr, and other CDNs
     * reject or return HTTP 406 when asked for JSON on binary image/video endpoints.
     */
    fun createMediaOkHttpClient(enableDebugLogs: Boolean = false): OkHttpClient {
        val builder = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
            .addInterceptor { chain ->
                val original = chain.request()
                val reqBuilder = original.newBuilder()
                    .header("User-Agent", KROMA_USER_AGENT)
                if (original.header("Accept") == null) {
                    reqBuilder.header("Accept", "image/*,video/*,*/*;q=0.8")
                }
                chain.proceed(reqBuilder.build())
            }

        if (enableDebugLogs) {
            val logger = HttpLoggingInterceptor().apply {
                level = HttpLoggingInterceptor.Level.BASIC
                redactHeader("Authorization")
            }
            builder.addInterceptor(logger)
        }
        return builder.build()
    }

    fun createOkHttpClient(enableDebugLogs: Boolean = false): OkHttpClient =
        createApiOkHttpClient(enableDebugLogs)
}

/**
 * Lightweight per-provider circuit breaker with exponential backoff so a failing or rate-limited
 * external source never crashes or slows down the entire discovery feed.
 */
class ProviderCircuitBreaker(
    private val failureThreshold: Int = 3,
    private val baseCooldownMs: Long = 30_000L,
    private val maxCooldownMs: Long = 5 * 60_000L,
) {
    private data class State(
        val consecutiveFailures: Int = 0,
        val openUntilMs: Long = 0L,
    )

    private val states = ConcurrentHashMap<String, State>()

    fun isAllowed(providerId: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val state = states[providerId] ?: return true
        return nowMs >= state.openUntilMs
    }

    fun remainingCooldownMs(providerId: String, nowMs: Long = System.currentTimeMillis()): Long {
        val state = states[providerId] ?: return 0L
        return (state.openUntilMs - nowMs).coerceAtLeast(0L)
    }

    fun recordSuccess(providerId: String) {
        states.remove(providerId)
    }

    fun recordFailure(providerId: String, isRateLimit: Boolean = false, nowMs: Long = System.currentTimeMillis()) {
        val prev = states[providerId] ?: State()
        val count = prev.consecutiveFailures + 1
        val cooldown = if (isRateLimit || count >= failureThreshold) {
            val multiplier = 1L shl (count - 1).coerceAtMost(5)
            (baseCooldownMs * multiplier).coerceAtMost(maxCooldownMs)
        } else {
            0L
        }
        states[providerId] = State(count, nowMs + cooldown)
    }

    fun reset(providerId: String) {
        states.remove(providerId)
    }

    fun resetAll() {
        states.clear()
    }
}
