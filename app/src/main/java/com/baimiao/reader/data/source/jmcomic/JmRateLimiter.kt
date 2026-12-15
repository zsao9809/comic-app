package com.baimiao.reader.data.source.jmcomic

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Suspending sliding-window rate limiter.
 *
 * Only records when a request starts; waiting uses [delay] so coroutine cancellation releases the
 * waiter without consuming a permit. API metadata and image downloads each own an instance.
 */
internal class JmRateLimiter(
    private val permits: Int,
    private val windowMillis: Long = JmConstants.RATE_WINDOW_MS,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000L },
) {
    private val mutex = Mutex()
    private val starts = ArrayDeque<Long>()

    init {
        require(permits > 0) { "permits must be positive" }
        require(windowMillis > 0L) { "windowMillis must be positive" }
    }

    suspend fun acquire() {
        while (true) {
            val waitMillis = mutex.withLock {
                val now = clock()
                while (starts.isNotEmpty() && now - starts.first() >= windowMillis) {
                    starts.removeFirst()
                }
                if (starts.size < permits) {
                    starts.addLast(now)
                    0L
                } else {
                    (starts.first() + windowMillis - now).coerceAtLeast(1L)
                }
            }
            if (waitMillis == 0L) return
            delay(waitMillis)
        }
    }
}
