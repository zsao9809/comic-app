package com.baimiao.reader.data.source.ehentai

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Suspending request pacing gate.
 *
 * [acquire] serializes callers with a [Mutex] and suspends until [minIntervalMs] has elapsed since
 * the previous granted start. Waiting uses the injected [sleep] (defaults to [delay]), so
 * coroutine cancellation releases the mutex without recording a new start and never leaves a
 * waiter stuck. [reset] forgets the last granted start, allowing the next caller to proceed
 * immediately.
 */
internal class EhRequestGate(
    private val minIntervalMs: Long,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000L },
    private val sleep: suspend (Long) -> Unit = { delay(it) },
) {
    private val mutex = Mutex()

    @Volatile
    private var lastGrantedAt: Long? = null

    @Volatile
    private var generation: Long = 0L

    suspend fun acquire() {
        val observedGeneration = generation
        mutex.withLock {
            if (minIntervalMs <= 0L) return@withLock
            val last = if (observedGeneration == generation) lastGrantedAt else null
            if (last != null) {
                val waitMs = minIntervalMs - (clock() - last)
                if (waitMs > 0L) {
                    sleep(waitMs)
                    if (observedGeneration != generation) {
                        // Reset while sleeping: forget the pre-reset schedule and count this
                        // request as the new start so the next caller still waits the interval.
                        lastGrantedAt = clock()
                        return@withLock
                    }
                    val scheduled = if (last > Long.MAX_VALUE - minIntervalMs) {
                        Long.MAX_VALUE
                    } else {
                        last + minIntervalMs
                    }
                    lastGrantedAt = maxOf(clock(), scheduled)
                    return@withLock
                }
            }
            lastGrantedAt = clock()
        }
    }

    fun reset() {
        generation++
        lastGrantedAt = null
    }
}
