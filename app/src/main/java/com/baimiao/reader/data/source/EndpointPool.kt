package com.baimiao.reader.data.source

import com.baimiao.reader.core.model.SourceException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout

/**
 * Tiny preference backend used by [SourceEndpointPool] to remember the last healthy endpoint.
 *
 * Implementations are expected to be cheap, synchronous and non-throwing; the pool still guards
 * calls defensively so a broken store can never break source requests.
 */
internal interface EndpointPreferenceStore {
    fun get(key: String): String?
    fun put(key: String, value: String)
    fun remove(key: String)
}

internal object NoOpEndpointPreferenceStore : EndpointPreferenceStore {
    override fun get(key: String): String? = null

    override fun put(key: String, value: String) = Unit

    override fun remove(key: String) = Unit
}

internal class SharedPreferencesEndpointStore(
    private val prefs: android.content.SharedPreferences,
) : EndpointPreferenceStore {
    override fun get(key: String): String? =
        runCatching { prefs.getString(key, null) }.getOrNull()

    override fun put(key: String, value: String) {
        runCatching { prefs.edit().putString(key, value).apply() }
    }

    override fun remove(key: String) {
        runCatching { prefs.edit().remove(key).apply() }
    }
}

/**
 * Multi-endpoint failover pool for debug sources.
 *
 * Tries the last healthy [preferred] endpoint first, falls back through the configured
 * [candidates] in order, and only uses endpoints that recently failed (still cooling down) after
 * every healthy candidate has failed. A successful endpoint becomes preferred and is persisted in
 * [store]. [SourceException.NotFound] means the host answered correctly and content is genuinely
 * absent, so it never cools the host down; it only moves on to the next mirror.
 *
 * Each candidate attempt is bounded by [attemptTimeoutMs] and the whole call by [totalTimeoutMs].
 * Caller cancellation (including an enclosing `withTimeout`) is always propagated untouched.
 * [reset] increments a generation so completions from requests that started before the reset never
 * write back a stale preferred endpoint or cooldown.
 */
internal class SourceEndpointPool(
    private val sourceId: String,
    candidates: List<String>,
    private val store: EndpointPreferenceStore = NoOpEndpointPreferenceStore,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000L },
    private val attemptTimeoutMs: Long = 8_000L,
    private val totalTimeoutMs: Long = 20_000L,
    private val baseCooldownMs: Long = 60_000L,
    private val maxCooldownMs: Long = 10 * 60_000L,
) {
    private val endpoints: List<String> = candidates.distinct()
    private val preferenceKey: String = "endpoint_pool_$sourceId"
    private val lock = Any()
    private val failures = mutableMapOf<String, FailureRecord>()
    private var preferredUrl: String? = null
    private var generation: Long = 0L

    init {
        require(endpoints.isNotEmpty()) { "SourceEndpointPool requires at least one candidate" }
        val persisted = runCatching { store.get(preferenceKey) }.getOrNull()
        preferredUrl = persisted?.takeIf { it in endpoints }
    }

    fun candidates(): List<String> = endpoints

    fun preferred(): String? = synchronized(lock) { preferredUrl }

    fun reset() {
        synchronized(lock) {
            generation++
            failures.clear()
            preferredUrl = null
            runCatching { store.remove(preferenceKey) }
        }
    }

    suspend fun <T> execute(block: suspend (baseUrl: String) -> T): T {
        val (ordered, attemptGeneration) = synchronized(lock) {
            orderedCandidatesLocked() to generation
        }
        val startedAtNanos = System.nanoTime()
        var lastError: Throwable? = null
        var notFound: SourceException.NotFound? = null

        for (baseUrl in ordered) {
            val elapsedMs = (System.nanoTime() - startedAtNanos) / 1_000_000L
            val remainingMs = totalTimeoutMs - elapsedMs
            if (remainingMs <= 0L) break

            val attemptBudgetMs = minOf(attemptTimeoutMs, remainingMs)
            if (attemptBudgetMs <= 0L) break

            try {
                val result = withTimeout(attemptBudgetMs) {
                    block(baseUrl)
                }
                markSuccess(baseUrl, attemptGeneration)
                return result
            } catch (timeout: TimeoutCancellationException) {
                // A timeout from the attempt budget is a host failure; an outer cancellation
                // (caller cancel or enclosing withTimeout) must propagate untouched.
                currentCoroutineContext().ensureActive()
                lastError = SourceException.Timeout(timeout)
                markFailure(baseUrl, attemptGeneration)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (missing: SourceException.NotFound) {
                // The host answered: content is missing here, not the host's fault. Keep the
                // missing result only if no candidate hit a real failure, and never cool the host.
                notFound = missing
            } catch (error: Exception) {
                lastError = error
                markFailure(baseUrl, attemptGeneration)
            }
        }

        throw lastError ?: notFound ?: SourceException.Timeout()
    }

    private fun orderedCandidatesLocked(): List<String> {
        val now = clock()
        val preferred = preferredUrl?.takeIf { it in endpoints }
        val active = ArrayList<String>(endpoints.size)
        val cooling = ArrayList<Pair<String, Long>>()

        if (preferred != null) {
            val cooldownUntil = failures[preferred]?.cooldownUntilMs
            if (cooldownUntil == null || cooldownUntil <= now) {
                active += preferred
            } else {
                cooling += preferred to cooldownUntil
            }
        }
        for (url in endpoints) {
            if (url == preferred) continue
            val cooldownUntil = failures[url]?.cooldownUntilMs
            if (cooldownUntil == null || cooldownUntil <= now) {
                active += url
            } else {
                cooling += url to cooldownUntil
            }
        }
        cooling.sortBy { it.second }
        return active + cooling.map { it.first }
    }

    private fun markSuccess(url: String, attemptGeneration: Long) {
        synchronized(lock) {
            if (attemptGeneration != generation) return
            failures.remove(url)
            if (preferredUrl != url) {
                preferredUrl = url
                runCatching { store.put(preferenceKey, url) }
            }
        }
    }

    private fun markFailure(url: String, attemptGeneration: Long) {
        synchronized(lock) {
            if (attemptGeneration != generation) return
            val previousFailures = failures[url]?.failureCount ?: 0
            val failureCount = previousFailures + 1
            failures[url] = FailureRecord(
                failureCount = failureCount,
                cooldownUntilMs = clock() + cooldownFor(failureCount),
            )
        }
    }

    private fun cooldownFor(failureCount: Int): Long {
        val cap = maxCooldownMs.coerceAtLeast(0L)
        var cooldown = baseCooldownMs.coerceIn(0L, cap)
        var doublings = (failureCount - 1).coerceAtLeast(0)
        while (doublings > 0 && cooldown < cap) {
            cooldown = if (cooldown > cap / 2) cap else cooldown * 2
            doublings--
        }
        return cooldown
    }

    private data class FailureRecord(
        val failureCount: Int,
        val cooldownUntilMs: Long,
    )
}
