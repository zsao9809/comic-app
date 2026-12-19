package com.baimiao.reader.data.download

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadCoordinatorTest {
    @Test
    fun `stale worker token cannot overwrite paused or newer attempt`() = runTest {
        val key = DownloadCoordinator.key("source", "chapter")
        var state = "QUEUED"
        val first = DownloadCoordinator.withAttempt(key) {
            DownloadCoordinator.beginAttempt(key) {
                state = "DOWNLOADING"
                "first"
            }
        }!!
        assertEquals("first", first.second)

        DownloadCoordinator.control(key) { state = "PAUSED" }
        var staleWrote = false
        val staleResult = DownloadCoordinator.withOwnership(key, first.first) {
            staleWrote = true
            state = "BROKEN"
        }
        assertNull(staleResult)
        assertFalse(staleWrote)
        assertEquals("PAUSED", state)

        DownloadCoordinator.control(key) { state = "QUEUED" }
        val second = DownloadCoordinator.withAttempt(key) {
            DownloadCoordinator.beginAttempt(key) {
                state = "DOWNLOADING"
                "second"
            }
        }!!
        assertNotEquals(first.first, second.first)
        assertNull(DownloadCoordinator.withOwnership(key, first.first) { state = "BROKEN" })
        assertEquals("DOWNLOADING", state)

        // A stale worker finishing late must not clear the newer attempt's token.
        DownloadCoordinator.finishAttempt(key, first.first)
        assertEquals(
            "owned",
            DownloadCoordinator.withOwnership(key, second.first) { "owned" },
        )
        DownloadCoordinator.finishAttempt(key, second.first)
        assertNull(DownloadCoordinator.withOwnership(key, second.first) { "owned" })
    }

    @Test
    fun `second worker cannot register while an attempt token is active`() = runTest {
        val key = DownloadCoordinator.key("source", "chapter")
        val first = DownloadCoordinator.withAttempt(key) {
            DownloadCoordinator.beginAttempt(key) { "first" }
        }!!
        val second = DownloadCoordinator.withAttempt(key) {
            DownloadCoordinator.beginAttempt(key) { "second" }
        }
        assertNull(second)

        DownloadCoordinator.finishAttempt(key, first.first)
        val third = DownloadCoordinator.withAttempt(key) {
            DownloadCoordinator.beginAttempt(key) { "third" }
        }
        assertEquals("third", third?.second)
        DownloadCoordinator.finishAttempt(key, third!!.first)
    }

    @Test
    fun `failed claim does not leave ownership token`() = runTest {
        val key = DownloadCoordinator.key("source", "chapter")
        val failed = DownloadCoordinator.withAttempt(key) {
            DownloadCoordinator.beginAttempt<String>(key) { null }
        }
        assertNull(failed)
        val claimed = DownloadCoordinator.withAttempt(key) {
            DownloadCoordinator.beginAttempt(key) { "claimed" }
        }
        assertEquals("claimed", claimed?.second)
        DownloadCoordinator.finishAttempt(key, claimed!!.first)
    }

    @Test
    fun `control runs token invalidation and block non-cancellably once lock acquired`() = runTest {
        val key = DownloadCoordinator.key("source", "control")
        val token = DownloadCoordinator.withAttempt(key) {
            DownloadCoordinator.beginAttempt(key) { "attempt" }
        }!!.first
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var state = "DOWNLOADING"
        val job = launch {
            DownloadCoordinator.control(key) {
                entered.complete(Unit)
                release.await()
                state = "PAUSED"
            }
        }
        runCurrent()
        assertTrue(entered.isCompleted)

        job.cancel()
        runCurrent()
        // Cancellation must not abort a repository control once the state lock was acquired.
        assertEquals("DOWNLOADING", state)

        release.complete(Unit)
        runCurrent()
        job.join()
        assertEquals("PAUSED", state)
        assertNull(DownloadCoordinator.withOwnership(key, token) { "still-owner" })
    }

    @Test
    fun `control cancelled while waiting for lock neither runs block nor invalidates token`() = runTest {
        val key = DownloadCoordinator.key("source", "cancel-wait")
        val token = DownloadCoordinator.withAttempt(key) {
            DownloadCoordinator.beginAttempt(key) { "attempt" }
        }!!.first
        val lockHeld = CompletableDeferred<Unit>()
        val releaseLock = CompletableDeferred<Unit>()
        val holder = launch {
            DownloadCoordinator.withOwnership(key, token) {
                lockHeld.complete(Unit)
                releaseLock.await()
            }
        }
        runCurrent()
        assertTrue(lockHeld.isCompleted)

        var blockRan = false
        val waiter = launch {
            DownloadCoordinator.control(key) { blockRan = true }
        }
        runCurrent()
        waiter.cancel()
        runCurrent()
        releaseLock.complete(Unit)
        runCurrent()
        holder.join()
        waiter.join()

        assertFalse(blockRan)
        assertEquals("owned", DownloadCoordinator.withOwnership(key, token) { "owned" })
        DownloadCoordinator.finishAttempt(key, token)
    }

    @Test
    fun `cancelled attempt cleanup finishes token cleanup and releases limiter under lock contention`() = runTest {
        val key = DownloadCoordinator.key("source", "cleanup")
        val limiter = DownloadConcurrencyLimiter(initialLimit = 1)
        limiter.acquire()
        val token = DownloadCoordinator.withAttempt(key) {
            DownloadCoordinator.beginAttempt(key) { "attempt" }
        }!!.first

        val lockHeld = CompletableDeferred<Unit>()
        val releaseLock = CompletableDeferred<Unit>()
        val holder = launch {
            DownloadCoordinator.withOwnership(key, token) {
                lockHeld.complete(Unit)
                releaseLock.await()
            }
        }
        runCurrent()
        assertTrue(lockHeld.isCompleted)

        val worker = launch {
            try {
                awaitCancellation()
            } finally {
                releaseDownloadAttempt(key, token, limiter)
            }
        }
        runCurrent()
        worker.cancel()
        runCurrent()
        // Cleanup is waiting non-cancellably for the state lock, so the permit is still held.
        assertEquals(1, limiter.activeCount)

        releaseLock.complete(Unit)
        runCurrent()
        holder.join()
        worker.join()

        // Cancellation could not skip token cleanup; limiter permit was released in finally.
        assertNull(DownloadCoordinator.withOwnership(key, token) { "still-owner" })
        assertEquals(0, limiter.activeCount)
        limiter.acquire()
        assertEquals(1, limiter.activeCount)
        limiter.release()
        assertEquals(0, limiter.activeCount)
    }
}

class DownloadConcurrencyLimiterTest {
    @Test
    fun `limiter wakes waiters when limit increases and clamps limit`() = runTest {
        val limiter = DownloadConcurrencyLimiter(initialLimit = 1)
        limiter.acquire()
        assertEquals(1, limiter.activeCount)

        var secondAcquired = false
        val second = launch {
            limiter.acquire()
            secondAcquired = true
        }
        runCurrent()
        assertFalse(secondAcquired)

        limiter.updateLimit(2)
        runCurrent()
        assertTrue(secondAcquired)
        assertEquals(2, limiter.activeCount)
        assertEquals(2, limiter.currentLimit)

        limiter.release()
        assertEquals(1, limiter.activeCount)
        limiter.release()
        assertEquals(0, limiter.activeCount)

        limiter.updateLimit(99)
        assertEquals(DownloadConcurrencyLimiter.MAX_CONCURRENT_CHAPTERS, limiter.currentLimit)
        limiter.updateLimit(0)
        assertEquals(DownloadConcurrencyLimiter.MIN_CONCURRENT_CHAPTERS, limiter.currentLimit)
        second.cancel()
    }

    @Test
    fun `cancelling a waiting acquire does not leak a permit`() = runTest {
        val limiter = DownloadConcurrencyLimiter(initialLimit = 1)
        limiter.acquire()
        val waiter = launch { limiter.acquire() }
        runCurrent()
        waiter.cancelAndJoin()
        assertEquals(1, limiter.activeCount)

        limiter.release()
        val next = async {
            limiter.acquire()
            "acquired"
        }
        runCurrent()
        assertEquals("acquired", next.await())
        assertEquals(1, limiter.activeCount)
        limiter.release()
        assertEquals(0, limiter.activeCount)
    }

    @Test
    fun `lowering the limit never releases active permits early`() = runTest {
        val limiter = DownloadConcurrencyLimiter(initialLimit = 3)
        limiter.acquire()
        limiter.acquire()
        assertEquals(2, limiter.activeCount)

        limiter.updateLimit(1)
        assertEquals(1, limiter.currentLimit)
        assertEquals(2, limiter.activeCount)
        limiter.release()
        assertEquals(1, limiter.activeCount)
        limiter.release()
        assertEquals(0, limiter.activeCount)
    }
}
