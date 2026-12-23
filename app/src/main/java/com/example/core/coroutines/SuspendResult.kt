package com.example.core.coroutines

import kotlinx.coroutines.CancellationException

/**
 * Like Kotlin's [runCatching], but always rethrows [CancellationException] so coroutine
 * cancellation is never swallowed or misreported as a failure.
 */
inline fun <T> runCatchingCancellable(block: () -> T): Result<T> =
    try {
        Result.success(block())
    } catch (ce: CancellationException) {
        throw ce
    } catch (e: Throwable) {
        Result.failure(e)
    }
