package com.example.core.network

import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

object NetworkClientFactory {
    const val KROMA_USER_AGENT = "KromaWallpaperApp/1.0 (Android; open-media wallpaper client; https://github.com/kroma-app)"

    val moshi: Moshi by lazy {
        Moshi.Builder()
            .addLast(KotlinJsonAdapterFactory())
            .build()
    }

    fun createOkHttpClient(enableDebugLogs: Boolean = false): OkHttpClient {
        val builder = OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .addInterceptor { chain ->
                val req = chain.request().newBuilder()
                    .header("User-Agent", KROMA_USER_AGENT)
                    .header("Accept", "application/json")
                    .build()
                chain.proceed(req)
            }

        if (enableDebugLogs) {
            // BASIC only: never log Authorization tokens, private signed URLs, or full response bodies.
            val logger = HttpLoggingInterceptor().apply {
                level = HttpLoggingInterceptor.Level.BASIC
                redactHeader("Authorization")
                redactHeader("apikey")
            }
            builder.addInterceptor(logger)
        }
        return builder.build()
    }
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
}
