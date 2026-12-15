package com.example.core.util

import androidx.compose.runtime.Immutable
import kotlin.coroutines.cancellation.CancellationException

inline fun Throwable.rethrowIfCancellation(): Throwable {
    if (this is CancellationException) throw this
    return this
}

inline fun <T> Result<T>.rethrowIfCancellation(): Result<T> = onFailure {
    if (it is CancellationException) throw it
}

suspend inline fun <T> suspendRunCatching(crossinline block: suspend () -> T): Result<T> {
    return try {
        Result.success(block())
    } catch (t: Throwable) {
        t.rethrowIfCancellation()
        Result.failure(t)
    }
}

@Immutable
sealed interface UiPhase {
    data object Loading : UiPhase
    data object Success : UiPhase
    data object Empty : UiPhase
    data class Error(val message: String) : UiPhase
}
