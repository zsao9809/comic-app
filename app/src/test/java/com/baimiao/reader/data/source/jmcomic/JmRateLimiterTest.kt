package com.baimiao.reader.data.source.jmcomic

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class JmRateLimiterTest {

    @Test
    fun `allows permits up to the window limit without waiting`() = runTest {
        val limiter = JmRateLimiter(permits = 2, windowMillis = 1_000L, clock = { testScheduler.currentTime })

        limiter.acquire()
        limiter.acquire()

        assertEquals(0L, testScheduler.currentTime)
    }

    @Test
    fun `request beyond the window limit waits until the window slides`() = runTest {
        val limiter = JmRateLimiter(permits = 2, windowMillis = 1_000L, clock = { testScheduler.currentTime })

        limiter.acquire()
        limiter.acquire()
        val startedAt = testScheduler.currentTime
        limiter.acquire()

        assertEquals(1_000L, testScheduler.currentTime - startedAt)
    }

    @Test
    fun `expired starts do not delay the next request`() = runTest {
        val limiter = JmRateLimiter(permits = 2, windowMillis = 1_000L, clock = { testScheduler.currentTime })

        limiter.acquire()
        limiter.acquire()
        delay(1_000L)
        val startedAt = testScheduler.currentTime
        limiter.acquire()

        assertEquals(0L, testScheduler.currentTime - startedAt)
    }

    @Test
    fun `concurrent callers are paced by the limiter`() = runTest {
        val limiter = JmRateLimiter(permits = 2, windowMillis = 1_000L, clock = { testScheduler.currentTime })

        List(5) { async { limiter.acquire() } }.awaitAll()

        // 2 at t=0, 2 at t=1000, 1 at t=2000.
        assertEquals(2_000L, testScheduler.currentTime)
    }

    @Test
    fun `cancelled waiter does not consume a permit`() = runTest {
        val limiter = JmRateLimiter(permits = 1, windowMillis = 1_000L, clock = { testScheduler.currentTime })

        limiter.acquire()
        val waiter = launch { limiter.acquire() }
        runCurrent()
        assertTrue(waiter.isActive)

        waiter.cancel()
        runCurrent()
        assertTrue(waiter.isCancelled)

        advanceTimeBy(1_000L)
        val startedAt = testScheduler.currentTime
        limiter.acquire()
        assertEquals(startedAt, testScheduler.currentTime)
    }
}
