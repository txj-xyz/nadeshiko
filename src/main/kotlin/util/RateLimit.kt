package util

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow

private const val DEFAULT_DELAY_MS = 500L

/**
 * Collects a Flow sequentially, inserting a delay after each action to stay within Discord's rate limits.
 */
suspend fun <T> Flow<T>.collectRateLimited(
    delayMs: Long = DEFAULT_DELAY_MS,
    action: suspend (T) -> Unit
) {
    collect {
        action(it)
        delay(delayMs)
    }
}
