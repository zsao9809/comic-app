package com.baimiao.reader.data.source.mangadex

import okhttp3.Interceptor
import okhttp3.Response

/**
 * MangaDex asks clients to stay at or below roughly 5 requests per second. A small client-side
 * window keeps bursts from multiple screens and WorkManager jobs from tripping the shared limit.
 */
class ApiRateLimiter(
    private val maxRequestsPerWindow: Int = 4,
    private val windowMillis: Long = 1_000L,
) : Interceptor {
    private val lock = Any()
    private val starts = ArrayDeque<Long>()

    override fun intercept(chain: Interceptor.Chain): Response {
        awaitSlot()
        return chain.proceed(chain.request())
    }

    private fun awaitSlot() {
        while (true) {
            val sleepFor = synchronized(lock) {
                val now = System.currentTimeMillis()
                while (starts.isNotEmpty() && now - starts.first() >= windowMillis) {
                    starts.removeFirst()
                }
                if (starts.size < maxRequestsPerWindow) {
                    starts.addLast(now)
                    0L
                } else {
                    (starts.first() + windowMillis - now).coerceIn(8L, windowMillis)
                }
            }
            if (sleepFor <= 0L) return
            try {
                Thread.sleep(sleepFor)
            } catch (interrupted: InterruptedException) {
                Thread.currentThread().interrupt()
                return
            }
        }
    }
}
