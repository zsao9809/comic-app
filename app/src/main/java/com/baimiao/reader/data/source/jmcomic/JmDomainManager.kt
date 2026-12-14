package com.baimiao.reader.data.source.jmcomic

import android.content.SharedPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Keeps API and image domains healthy.
 *
 * Three layers:
 * 1. built-in seed hosts from [JmConstants];
 * 2. the official "domain server" text files (refreshed roughly once a day, persisted);
 * 3. hosts discovered from `/setting` (`base_url` / `img_host`) at request time.
 *
 * Ranking is "fewest recent failures, then lowest measured latency, then stored order". Failures
 * older than [JmConstants.FAILURE_WINDOW_MS] are ignored so a recovered host comes back; latency
 * samples older than [JmConstants.LATENCY_TTL_MS] are treated as unknown so slow-but-working hosts
 * are re-measured instead of being stuck at the front forever. Unmeasured hosts count as zero
 * latency, which gives every new host one exploration attempt.
 */
internal class JmDomainManager(
    private val client: OkHttpClient,
    private val prefs: SharedPreferences? = null,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val healthLock = Any()
    private val health = HashMap<String, HostHealth>()
    private val discoveryMutex = Mutex()

    @Volatile
    private var apiDomains: List<String> = storedDomains(JmConstants.KEY_API_DOMAINS) ?: JmConstants.API_DOMAINS

    @Volatile
    private var imageDomains: List<String> =
        storedDomains(JmConstants.KEY_IMAGE_DOMAINS) ?: JmConstants.IMAGE_DOMAINS

    @Volatile
    private var discoveredAt: Long = prefs?.getLong(JmConstants.KEY_DISCOVERED_AT, 0L) ?: 0L

    fun apiCandidates(): List<String> = apiDomains

    fun imageCandidates(): List<String> = imageDomains

    fun nextApiDomain(): String = pick(apiDomains, JmConstants.API_DOMAINS)

    fun nextImageDomain(): String = pick(imageDomains, JmConstants.IMAGE_DOMAINS)

    fun markFailure(domain: String) {
        synchronized(healthLock) {
            val entry = health.getOrPut(domain) { HostHealth() }
            val now = clock()
            entry.failureAt.removeAll { now - it > JmConstants.FAILURE_WINDOW_MS }
            entry.failureAt.add(now)
            // A failure invalidates the latency sample: after recovery it should be re-measured.
            entry.latencyAt = 0L
        }
    }

    fun markSuccess(domain: String) {
        synchronized(healthLock) { health[domain]?.failureAt?.clear() }
    }

    /** Records a successful request duration for latency-aware host ranking. */
    fun recordLatency(domain: String, millis: Long) {
        if (millis <= 0L) return
        synchronized(healthLock) {
            val entry = health.getOrPut(domain) { HostHealth() }
            val now = clock()
            val sample = millis.toDouble()
            entry.latencyEwmaMs = if (entry.latencyAt == 0L || now - entry.latencyAt > JmConstants.LATENCY_TTL_MS) {
                sample
            } else {
                val alpha = JmConstants.LATENCY_EWMA_ALPHA
                alpha * sample + (1 - alpha) * entry.latencyEwmaMs
            }
            entry.latencyAt = now
        }
    }

    /** Drops discovered image hosts and all image health counters, restoring the built-in seeds. */
    fun resetImageHealth() {
        synchronized(healthLock) {
            health.keys.removeAll(imageDomains.toSet())
            imageDomains = JmConstants.IMAGE_DOMAINS
        }
        persist(JmConstants.KEY_IMAGE_DOMAINS, imageDomains)
    }

    fun registerApiDomain(raw: String?) {
        val host = hostOf(raw) ?: return
        synchronized(healthLock) {
            if (apiDomains.contains(host)) return
            apiDomains = (listOf(host) + apiDomains).distinct()
        }
        persist(JmConstants.KEY_API_DOMAINS, apiDomains)
    }

    fun registerImageDomain(raw: String?) {
        val host = hostOf(raw) ?: return
        synchronized(healthLock) {
            if (imageDomains.contains(host)) return
            imageDomains = (listOf(host) + imageDomains).distinct()
        }
        persist(JmConstants.KEY_IMAGE_DOMAINS, imageDomains)
    }

    /** Refreshes the official host list at most once per [JmConstants.DISCOVERY_TTL_MS]. */
    suspend fun ensureFresh() {
        if (clock() - discoveredAt < JmConstants.DISCOVERY_TTL_MS) return
        discoveryMutex.withLock {
            if (clock() - discoveredAt < JmConstants.DISCOVERY_TTL_MS) return
            val discovered = discover()
            discoveredAt = clock()
            prefs?.edit()?.putLong(JmConstants.KEY_DISCOVERED_AT, discoveredAt)?.let { editor ->
                editor.apply()
            }
            if (discovered.isNotEmpty()) {
                synchronized(healthLock) { apiDomains = (discovered + apiDomains).distinct() }
                persist(JmConstants.KEY_API_DOMAINS, apiDomains)
            }
        }
    }

    private suspend fun discover(): List<String> = withContext(Dispatchers.IO) {
        for (url in JmConstants.DOMAIN_SERVER_URLS) {
            val body = runCatching {
                val request = Request.Builder()
                    .url(url)
                    .header("user-agent", JmConstants.USER_AGENT)
                    .build()
                client.newCall(request).execute().use { response ->
                    if (response.isSuccessful) response.body?.string() else null
                }
            }.getOrNull() ?: continue

            val encoded = body.trim().filter { it.code in 33..126 }
            if (encoded.isEmpty()) continue
            val plain = runCatching { JmCrypto.decryptDomainList(encoded) }.getOrNull() ?: continue
            val root = runCatching { json.parseToJsonElement(plain) }.getOrNull() as? JsonObject ?: continue
            val servers = root["Server"] as? JsonArray ?: continue
            val hosts = servers.mapNotNull { element ->
                (element as? JsonPrimitive)?.content?.trim()?.takeIf { it.isNotBlank() }
            }
            if (hosts.isNotEmpty()) return@withContext hosts.mapNotNull { hostOf(it) }
        }
        emptyList()
    }

    private fun pick(candidates: List<String>, fallback: List<String>): String {
        val ordered = orderedByHealth(candidates, fallback)
        return ordered.firstOrNull() ?: fallback.first()
    }

    /** Image hosts ordered by ascending failure count, then latency, then stored order. */
    fun imageCandidatesByHealth(): List<String> = orderedByHealth(imageDomains, JmConstants.IMAGE_DOMAINS)

    /**
     * Hosts to try for one image: the URL's own host first, then the healthiest hosts,
     * de-duplicated and capped at [JmConstants.MAX_IMAGE_ATTEMPTS].
     */
    fun imageHostsFor(url: String): List<String> {
        val original = hostOf(url)
        return (listOfNotNull(original) + imageCandidatesByHealth())
            .distinct()
            .take(JmConstants.MAX_IMAGE_ATTEMPTS)
    }

    private fun orderedByHealth(candidates: List<String>, fallback: List<String>): List<String> =
        synchronized(healthLock) {
            val pool = candidates.ifEmpty { fallback }
            val now = clock()
            pool.withIndex()
                .map { (index, host) ->
                    val entry = health[host]
                    val failures = entry?.failureAt?.count { now - it <= JmConstants.FAILURE_WINDOW_MS } ?: 0
                    val latency = if (entry == null ||
                        entry.latencyAt == 0L ||
                        now - entry.latencyAt > JmConstants.LATENCY_TTL_MS
                    ) {
                        0.0
                    } else {
                        entry.latencyEwmaMs
                    }
                    HostScore(host = host, failures = failures, latencyMs = latency, index = index)
                }
                .sortedWith(compareBy({ it.failures }, { it.latencyMs }, { it.index }))
                .map { it.host }
        }

    private fun persist(key: String, domains: List<String>) {
        val editor = prefs?.edit() ?: return
        editor.putString(key, domains.joinToString("\n"))
        editor.apply()
    }

    private fun storedDomains(key: String): List<String>? {
        val raw = prefs?.getString(key, null) ?: return null
        return raw.split('\n')
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .takeIf { it.isNotEmpty() }
    }

    private fun hostOf(raw: String?): String? {
        val value = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val withoutScheme = value.substringAfter("://", value)
        val host = withoutScheme.substringBefore('/').substringBefore('?').substringBefore('#')
        return host.takeIf { it.isNotBlank() && it.contains('.') }
    }

    private data class HostHealth(
        val failureAt: MutableList<Long> = mutableListOf(),
        var latencyEwmaMs: Double = 0.0,
        var latencyAt: Long = 0L,
    )

    private data class HostScore(
        val host: String,
        val failures: Int,
        val latencyMs: Double,
        val index: Int,
    )
}
