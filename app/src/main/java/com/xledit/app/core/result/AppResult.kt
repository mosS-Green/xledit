package com.xledit.app.core.result

import kotlinx.coroutines.CancellationException

sealed interface AppResult<out T> {
    data class Success<T>(val data: T, val warnings: List<String> = emptyList()) : AppResult<T>
    data class Failure(val error: AppError) : AppResult<Nothing>
}

inline fun <T, R> AppResult<T>.map(transform: (T) -> R): AppResult<R> = when (this) {
    is AppResult.Success -> AppResult.Success(transform(data), warnings)
    is AppResult.Failure -> this
}

inline fun <T> AppResult<T>.onSuccess(action: (T) -> Unit): AppResult<T> {
    if (this is AppResult.Success) action(data)
    return this
}

inline fun <T> AppResult<T>.onFailure(action: (AppError) -> Unit): AppResult<T> {
    if (this is AppResult.Failure) action(error)
    return this
}

fun <T> AppResult<T>.getOrNull(): T? = (this as? AppResult.Success)?.data

inline fun <T> runAppCatching(
    errorMapper: (Throwable) -> AppError = { AppError.Unexpected(it.message ?: "Unexpected error", it.stackTraceToString()) },
    block: () -> T
): AppResult<T> {
    return try {
        AppResult.Success(block())
    } catch (ce: CancellationException) {
        throw ce
    } catch (oom: OutOfMemoryError) {
        AppResult.Failure(AppError.FileTooLarge("File too large for this device's memory."))
    } catch (t: Throwable) {
        AppResult.Failure(errorMapper(t))
    }
}
