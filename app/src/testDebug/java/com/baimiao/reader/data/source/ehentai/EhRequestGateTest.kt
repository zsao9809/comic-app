package com.baimiao.reader.data.source.ehentai

import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EhRequestGateTest {

    @Test
    fun `acquire waits for the remaining interval using injected clock and sleep`() = runBlocking {
        val now = AtomicLong(0L)
        val sleeps = mutableListOf<Long>()
        val gate = EhRequestGate(
            minIntervalMs = 800L,
            clock = { now.get() },
            sleep = { ms ->
                sleeps += ms
                now.addAndGet(ms)
            },
        )

        gate.acquire()
        assertEquals(emptyList<Long>(), sleeps)
        assertEquals(0L, now.get())

        gate.acquire()
        assertEquals(listOf(800L), sleeps)
        assertEquals(800L, now.get())

        // Time already advanced past the interval: no additional sleep.
        now.set(2_000L)
        gate.acquire()
        assertEquals(listOf(800L), sleeps)
        assertEquals(2_000L, now.get())

        gate.acquire()
        assertEquals(listOf(800L, 800L), sleeps)
        assertEquals(2_800L, now.get())
    }

    @Test
    fun `acquire subtracts elapsed time from the interval`() = runBlocking {
        val now = AtomicLong(1_000L)
        val sleeps = mutableListOf<Long>()
        val gate = EhRequestGate(
            minIntervalMs = 3_000L,
            clock = { now.get() },
            sleep = { ms ->
                sleeps += ms
                now.addAndGet(ms)
            },
        )

        gate.acquire()
        now.addAndGet(1_200L)
        gate.acquire()

        assertEquals(listOf(1_800L), sleeps)
        assertEquals(4_000L, now.get())
    }

    @Test
    fun `zero interval never sleeps`() = runBlocking {
        val sleeps = CopyOnWriteArrayList<Long>()
        var clockCalls = 0
        val gate = EhRequestGate(
            minIntervalMs = 0L,
            clock = {
                clockCalls++
                12_345L
            },
            sleep = { sleeps += it },
        )

        repeat(5) { gate.acquire() }

        assertTrue("interval 0 must not sleep", sleeps.isEmpty())
        assertEquals(0, clockCalls)
    }

    @Test
    fun `negative interval never sleeps`() = runBlocking {
        val sleeps = CopyOnWriteArrayList<Long>()
        val gate = EhRequestGate(
            minIntervalMs = -50L,
            clock = { 100L },
            sleep = { sleeps += it },
        )

        repeat(3) { gate.acquire() }

        assertTrue(sleeps.isEmpty())
    }

    @Test
    fun `concurrent callers are serialized and spaced`() = runBlocking {
        val now = AtomicLong(0L)
        val sleeps = CopyOnWriteArrayList<Long>()
        val gate = EhRequestGate(
            minIntervalMs = 500L,
            clock = { now.get() },
            sleep = { ms ->
                sleeps += ms
                // Yield to give other waiters a chance to contend for the mutex.
                kotlinx.coroutines.yield()
                now.addAndGet(ms)
            },
        )

        val callers = 6
        coroutineScope {
            List(callers) {
                async(Dispatchers.Default) {
                    gate.acquire()
                    now.get()
                }
            }.awaitAll()
        }

        assertEquals(callers - 1, sleeps.size)
        assertTrue("every wait must be the full interval, got $sleeps", sleeps.all { it == 500L })
        assertEquals((callers - 1) * 500L, now.get())
    }

    @Test
    fun `reset forgets the last grant`() = runBlocking {
        val now = AtomicLong(0L)
        val sleeps = mutableListOf<Long>()
        val gate = EhRequestGate(
            minIntervalMs = 800L,
            clock = { now.get() },
            sleep = { ms ->
                sleeps += ms
                now.addAndGet(ms)
            },
        )

        gate.acquire()
        gate.reset()
        gate.acquire()
        assertEquals(emptyList<Long>(), sleeps)

        gate.acquire()
        assertEquals(listOf(800L), sleeps)
    }

    @Test
    fun `cancelling a waiting caller releases the gate promptly`() = runBlocking {
        val gate = EhRequestGate(minIntervalMs = 60_000L)
        gate.acquire()

        val entered = CopyOnWriteArrayList<Boolean>()
        val waiter = launch(Dispatchers.Default) {
            entered += true
            gate.acquire()
        }
        withTimeout(5_000L) {
            while (entered.isEmpty()) delay(5L)
        }
        delay(100L)

        val cancelStartedNs = System.nanoTime()
        waiter.cancelAndJoin()
        val elapsedMs = (System.nanoTime() - cancelStartedNs) / 1_000_000L
        assertTrue("waiter cancellation should be prompt, took ${elapsedMs}ms", elapsedMs < 1_000L)
        assertFalse(waiter.isActive)

        // The cancelled waiter must not have consumed the slot; reset lets the next caller pass.
        gate.reset()
        withTimeout(1_000L) { gate.acquire() }
    }
}
