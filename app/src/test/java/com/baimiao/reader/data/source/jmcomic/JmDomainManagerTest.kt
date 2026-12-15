package com.baimiao.reader.data.source.jmcomic

import android.content.Context
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import java.io.IOException
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class JmDomainManagerTest {

    private val api = JmConstants.API_DOMAINS
    private val img = JmConstants.IMAGE_DOMAINS
    private var now = BASE_TIME
    private val json = Json { ignoreUnknownKeys = true }
    private val healthSerializer = MapSerializer(String.serializer(), HostHealth.serializer())

    private fun manager(
        prefs: SharedPreferences? = null,
        client: OkHttpClient = OkHttpClient(),
        clock: () -> Long = { now },
    ): JmDomainManager = JmDomainManager(client = client, prefs = prefs, clock = clock)

    private fun prefs(): SharedPreferences {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("jm_domain_manager_test", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        return prefs
    }

    private fun readHealth(prefs: SharedPreferences, key: String): Map<String, HostHealth> {
        val raw = prefs.getString(key, null) ?: return emptyMap()
        return json.decodeFromString(healthSerializer, raw)
    }

    private fun response(request: Request, code: Int, body: String): Response =
        Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message("OK")
            .body(body.toResponseBody())
            .build()

    private fun runFresh(manager: JmDomainManager) {
        runBlocking { withTimeout(5_000L) { manager.ensureFresh() } }
    }

    @Test
    fun `fresh manager uses built-in seeds in stored order`() {
        val manager = manager()
        assertEquals(api, manager.apiCandidates())
        assertEquals(img, manager.imageCandidates())
        assertEquals(api, manager.orderedApiHosts())
        assertEquals(img, manager.orderedImageHosts())
        assertEquals(api.first(), manager.nextApiDomain())
        assertEquals(img.first(), manager.nextImageHost())
    }

    @Test
    fun `registration normalizes hosts and prepends them`() {
        val manager = manager()
        manager.registerApiDomain("https://new.example.com/album/1")
        manager.registerApiDomain("https://new.example.com/album/2")
        manager.registerApiDomain(null)
        manager.registerApiDomain("   ")
        manager.registerApiDomain("not a host")
        manager.registerImageDomain("https://img.example.com/")

        assertEquals("new.example.com", manager.apiCandidates().first())
        assertEquals(1, manager.apiCandidates().count { it == "new.example.com" })
        assertEquals(api, manager.apiCandidates().drop(1))
        assertEquals("img.example.com", manager.imageCandidates().first())
        assertEquals(img, manager.imageCandidates().drop(1))
    }

    @Test
    fun `healthy host stays sticky when other hosts are unmeasured`() {
        val manager = manager()
        val preferred = api[2]
        manager.markApiSuccess(preferred, 120)
        assertEquals(preferred, manager.nextApiDomain())
        assertEquals(preferred, manager.nextApiDomain())

        manager.markApiFailure(api[0])
        assertEquals(preferred, manager.nextApiDomain())

        manager.markApiSuccess(preferred, 150)
        assertEquals(preferred, manager.nextApiDomain())

        val imgPreferred = img[5]
        manager.markImageSuccess(imgPreferred, 80)
        assertEquals(imgPreferred, manager.nextImageHost())
        assertEquals(imgPreferred, manager.nextImageHost())
    }

    @Test
    fun `healthy hosts are ordered by EWMA latency`() {
        val prefs = prefs()
        val manager = manager(prefs = prefs)
        val a = api[0]
        val b = api[1]

        manager.markApiSuccess(a, 200)
        manager.markApiSuccess(b, 100)
        assertEquals(listOf(b, a), manager.orderedApiHosts().take(2))

        // 0.3 * 10 + 0.7 * 200 = 143.0 -> still slower than b
        manager.markApiSuccess(a, 10)
        assertEquals(listOf(b, a), manager.orderedApiHosts().take(2))

        // 0.3 * 10 + 0.7 * 143 = 103.1 -> still slower than b
        manager.markApiSuccess(a, 10)
        assertEquals(listOf(b, a), manager.orderedApiHosts().take(2))

        // 0.3 * 10 + 0.7 * 103.1 = 75.17 -> now faster than b
        manager.markApiSuccess(a, 10)
        assertEquals(listOf(a, b), manager.orderedApiHosts().take(2))

        val health = readHealth(prefs, JmConstants.KEY_API_HEALTH)
        assertEquals(75.17, health.getValue(a).latencyEwmaMs, 1e-6)
        assertEquals(4, health.getValue(a).latencySamples)
        assertEquals(100.0, health.getValue(b).latencyEwmaMs, 0.0)
        assertEquals(1, health.getValue(b).latencySamples)
    }

    @Test
    fun `non-positive latency success marks host healthy without changing EWMA`() {
        val prefs = prefs()
        val manager = manager(prefs = prefs)
        val a = api[0]
        val b = api[1]
        manager.markApiSuccess(a, 200)
        manager.markApiSuccess(b, 100)

        manager.markApiSuccess(a, 0)
        manager.markApiSuccess(a, -5)
        assertEquals(b, manager.nextApiDomain())

        val untouched = readHealth(prefs, JmConstants.KEY_API_HEALTH).getValue(a)
        assertEquals(200.0, untouched.latencyEwmaMs, 0.0)
        assertEquals(1, untouched.latencySamples)
        assertEquals(0, untouched.failures)
        assertEquals(now, untouched.lastSuccessAt)

        // The next real sample blends with the preserved 200ms sample: 143 > 100.
        manager.markApiSuccess(a, 10)
        val blended = readHealth(prefs, JmConstants.KEY_API_HEALTH).getValue(a)
        assertEquals(143.0, blended.latencyEwmaMs, 1e-6)
        assertEquals(2, blended.latencySamples)
        assertEquals(b, manager.nextApiDomain())
    }

    @Test
    fun `newly registered host does not displace a healthy host`() {
        val manager = manager()
        val healthy = api[2]
        manager.markApiSuccess(healthy, 50)
        manager.registerApiDomain("https://new.example.com/album/1")

        assertEquals("new.example.com", manager.apiCandidates().first())
        assertEquals(healthy, manager.nextApiDomain())

        val ordered = manager.orderedApiHosts()
        assertEquals(healthy, ordered.first())
        // The new unknown host leads the trial tier because it is stored first.
        assertEquals("new.example.com", ordered[1])
        assertEquals("new.example.com", manager.nextApiDomain(exclude = setOf(healthy)))

        val imgHealthy = img[3]
        manager.markImageSuccess(imgHealthy, 40)
        manager.registerImageDomain("https://img.new.example.com/")
        assertEquals("img.new.example.com", manager.imageCandidates().first())
        assertEquals(imgHealthy, manager.nextImageHost())
    }

    @Test
    fun `unknown hosts keep stored order and expired failures stay behind never-attempted hosts`() {
        val manager = manager()
        manager.markApiFailure(api[3])
        now += JmConstants.FAILURE_COOLDOWN_BASE_MS

        assertEquals(
            listOf(api[0], api[1], api[2], api[4], api[3]),
            manager.orderedApiHosts(),
        )

        now = BASE_TIME
        val second = manager()
        second.markApiFailure(api[3])
        now += 1_000
        second.markApiFailure(api[4])
        now += 1_000
        second.markApiFailure(api[1])
        now += 1_000
        second.markApiFailure(api[1])
        now += 200_000

        // Unknowns in stored order, then trials by failures asc, lastFailureAt asc, stored index.
        assertEquals(
            listOf(api[0], api[2], api[3], api[4], api[1]),
            second.orderedApiHosts(),
        )
    }

    @Test
    fun `failure cooldown doubles up to the ten minute cap`() {
        val manager = manager()
        val host = api[0]
        val expectedCooldowns = listOf(60_000L, 120_000L, 240_000L, 480_000L, 600_000L, 600_000L)

        for (cooldown in expectedCooldowns) {
            manager.markApiFailure(host)
            assertTrue(manager.isCoolingApi(host))
            assertEquals(api[1], manager.nextApiDomain())

            now += cooldown - 1
            assertTrue("still cooling after ${cooldown - 1}ms", manager.isCoolingApi(host))
            now += 1
            assertFalse("cooldown of ${cooldown}ms should have expired", manager.isCoolingApi(host))
        }
    }

    @Test
    fun `cooldown expiry returns host as trial behind healthy hosts`() {
        val manager = manager()
        val failed = api[0]
        val healthy = api[2]
        manager.markApiSuccess(healthy, 100)
        manager.markApiFailure(failed)
        assertEquals(healthy, manager.nextApiDomain())

        now += JmConstants.FAILURE_COOLDOWN_BASE_MS - 1
        assertTrue(manager.isCoolingApi(failed))
        assertEquals(healthy, manager.nextApiDomain())

        now += 1
        assertFalse(manager.isCoolingApi(failed))
        assertEquals(healthy, manager.nextApiDomain())

        val ordered = manager.orderedApiHosts()
        assertEquals(listOf(healthy, api[1], api[3], api[4], failed), ordered)

        // Trial success clears failures and re-enters the healthy tier ordered by latency.
        manager.markApiSuccess(failed, 50)
        assertEquals(failed, manager.nextApiDomain())
        assertEquals(listOf(failed, healthy), manager.orderedApiHosts().take(2))
        assertFalse(manager.isCoolingApi(failed))
    }

    @Test
    fun `all cooling hosts fall back in cooldown end order and recover on success`() {
        val manager = manager()
        manager.markApiFailure(api[0])
        now += 1_000
        manager.markApiFailure(api[1])
        now += 1_000
        manager.markApiFailure(api[2])
        now += 1_000
        manager.markApiFailure(api[3])
        now += 1_000
        manager.markApiFailure(api[4])

        assertTrue(api.all { manager.isCoolingApi(it) })
        assertEquals(api, manager.orderedApiHosts())
        assertEquals(api[0], manager.nextApiDomain())

        // A host with a longer backoff ends up behind one that recovers earlier.
        now = BASE_TIME
        val second = manager()
        second.markApiFailure(api[0])
        now += 1_000
        second.markApiFailure(api[0])
        now += 1_000
        second.markApiFailure(api[3])
        assertEquals(
            listOf(api[1], api[2], api[4], api[3], api[0]),
            second.orderedApiHosts(),
        )

        second.markApiSuccess(api[0], 30)
        assertFalse(second.isCoolingApi(api[0]))
        assertEquals(api[0], second.nextApiDomain())
    }

    @Test
    fun `retry-after extends cooldown with caps and does not shorten backoff`() {
        val prefs = prefs()
        val manager = manager(prefs = prefs)
        val host = api[1]

        manager.markApiFailure(host, retryAfterMs = 180_000L)
        assertEquals(
            BASE_TIME + 180_000L,
            readHealth(prefs, JmConstants.KEY_API_HEALTH).getValue(host).cooldownUntil,
        )
        now += 60_000L
        assertTrue(manager.isCoolingApi(host))
        now += 120_000L - 1
        assertTrue(manager.isCoolingApi(host))
        now += 1
        assertFalse(manager.isCoolingApi(host))

        // Retry-After shorter than the exponential backoff must not shorten it.
        manager.markApiFailure(host, retryAfterMs = 10_000L)
        assertEquals(
            now + 120_000L,
            readHealth(prefs, JmConstants.KEY_API_HEALTH).getValue(host).cooldownUntil,
        )
        now += 119_999L
        assertTrue(manager.isCoolingApi(host))
        now += 1
        assertFalse(manager.isCoolingApi(host))

        // Retry-After is capped at RETRY_AFTER_MAX_MS.
        val imageHost = img[0]
        manager.markImageFailure(imageHost, retryAfterMs = 600_000L)
        assertEquals(
            now + JmConstants.RETRY_AFTER_MAX_MS,
            readHealth(prefs, JmConstants.KEY_IMAGE_HEALTH).getValue(imageHost).cooldownUntil,
        )
        assertEquals(img[1], manager.nextImageHost())

        // A non-positive Retry-After is ignored.
        val otherImageHost = img[1]
        manager.markImageFailure(otherImageHost, retryAfterMs = -5_000L)
        assertEquals(
            now + JmConstants.FAILURE_COOLDOWN_BASE_MS,
            readHealth(prefs, JmConstants.KEY_IMAGE_HEALTH).getValue(otherImageHost).cooldownUntil,
        )
    }

    @Test
    fun `failure preserves latency samples and EWMA across cooldown`() {
        val prefs = prefs()
        val manager = manager(prefs = prefs)
        val target = api[0]
        val baseline = api[1]
        manager.markApiSuccess(target, 100)
        manager.markApiSuccess(baseline, 200)
        assertEquals(target, manager.nextApiDomain())

        now += 5_000
        manager.markApiFailure(target)
        val afterFailure = readHealth(prefs, JmConstants.KEY_API_HEALTH).getValue(target)
        assertEquals(1, afterFailure.failures)
        assertEquals(now + JmConstants.FAILURE_COOLDOWN_BASE_MS, afterFailure.cooldownUntil)
        assertEquals(100.0, afterFailure.latencyEwmaMs, 0.0)
        assertEquals(1, afterFailure.latencySamples)
        assertEquals(BASE_TIME, afterFailure.lastSuccessAt)
        assertEquals(now, afterFailure.lastFailureAt)
        assertEquals(baseline, manager.nextApiDomain())

        now += JmConstants.FAILURE_COOLDOWN_BASE_MS
        assertFalse(manager.isCoolingApi(target))
        assertEquals(baseline, manager.nextApiDomain())

        // 0.3 * 400 + 0.7 * 100 = 190 < baseline's 200 -> target retakes the lead only if the
        // pre-failure latency sample was preserved.
        manager.markApiSuccess(target, 400)
        val afterRecovery = readHealth(prefs, JmConstants.KEY_API_HEALTH).getValue(target)
        assertEquals(0, afterRecovery.failures)
        assertEquals(0L, afterRecovery.cooldownUntil)
        assertEquals(190.0, afterRecovery.latencyEwmaMs, 1e-6)
        assertEquals(2, afterRecovery.latencySamples)
        assertEquals(now, afterRecovery.lastSuccessAt)
        assertEquals(target, manager.nextApiDomain())

        val imageHost = img[0]
        manager.markImageSuccess(imageHost, 80)
        now += 1_000
        manager.markImageFailure(imageHost)
        val imageHealth = readHealth(prefs, JmConstants.KEY_IMAGE_HEALTH).getValue(imageHost)
        assertEquals(1, imageHealth.failures)
        assertEquals(80.0, imageHealth.latencyEwmaMs, 0.0)
        assertEquals(1, imageHealth.latencySamples)
        assertEquals(now, imageHealth.lastFailureAt)
    }

    @Test
    fun `persisted health, domains and probe state survive a new manager`() {
        val prefs = prefs()
        val first = manager(prefs = prefs)
        val healthyApi = api[2]
        val failedApi = api[0]
        val healthyImg = img[1]
        val failedImg = img[4]

        first.markApiSuccess(healthyApi, 77)
        first.markApiFailure(failedApi)
        first.markImageSuccess(healthyImg, 120)
        first.markImageFailure(failedImg)
        first.markApiProbed(BASE_TIME)
        first.registerApiDomain("https://extra-api.example.com/")
        first.registerImageDomain("https://extra-img.example.com/")

        assertEquals("extra-api.example.com", first.apiCandidates().first())
        assertEquals("extra-img.example.com", first.imageCandidates().first())

        now += 5_000
        val second = manager(prefs = prefs)
        assertEquals(first.apiCandidates(), second.apiCandidates())
        assertEquals(first.imageCandidates(), second.imageCandidates())
        assertEquals(healthyApi, second.nextApiDomain())
        assertEquals(healthyImg, second.nextImageHost())
        assertTrue(second.isCoolingApi(failedApi))
        assertFalse(second.apiProbeDue(BASE_TIME + JmConstants.API_PROBE_INTERVAL_MS - 1))
        assertTrue(second.apiProbeDue(BASE_TIME + JmConstants.API_PROBE_INTERVAL_MS))

        val apiHealth = readHealth(prefs, JmConstants.KEY_API_HEALTH)
        assertEquals(77.0, apiHealth.getValue(healthyApi).latencyEwmaMs, 0.0)
        assertEquals(1, apiHealth.getValue(healthyApi).latencySamples)
        assertEquals(1, apiHealth.getValue(failedApi).failures)
        assertEquals(BASE_TIME + JmConstants.FAILURE_COOLDOWN_BASE_MS, apiHealth.getValue(failedApi).cooldownUntil)
        assertEquals(BASE_TIME, apiHealth.getValue(failedApi).lastFailureAt)

        val imageHealth = readHealth(prefs, JmConstants.KEY_IMAGE_HEALTH)
        assertEquals(120.0, imageHealth.getValue(healthyImg).latencyEwmaMs, 0.0)
        assertEquals(1, imageHealth.getValue(healthyImg).latencySamples)
        assertEquals(1, imageHealth.getValue(failedImg).failures)
    }

    @Test
    fun `loading prunes stale and non-candidate health entries and ignores corrupt json`() {
        val prefs = prefs()
        val freshAt = BASE_TIME - JmConstants.HEALTH_RETENTION_MS
        val staleAt = freshAt - 1
        val seeded = mapOf(
            api[1] to HostHealth(
                latencyEwmaMs = 50.0,
                latencySamples = 1,
                lastSuccessAt = freshAt,
            ),
            api[2] to HostHealth(
                latencyEwmaMs = 10.0,
                latencySamples = 1,
                lastSuccessAt = staleAt,
            ),
            "ghost.example.com" to HostHealth(
                latencyEwmaMs = 1.0,
                latencySamples = 1,
                lastSuccessAt = freshAt,
            ),
        )
        prefs.edit()
            .putString(JmConstants.KEY_API_HEALTH, json.encodeToString(healthSerializer, seeded))
            .putString(JmConstants.KEY_IMAGE_HEALTH, "{not valid json")
            .commit()

        val manager = manager(prefs = prefs)

        // Only the fresh candidate survives; the ghost and stale entries are cleaned from prefs.
        val loaded = readHealth(prefs, JmConstants.KEY_API_HEALTH)
        assertEquals(setOf(api[1]), loaded.keys)
        assertEquals(50.0, loaded.getValue(api[1]).latencyEwmaMs, 0.0)
        assertEquals(api[1], manager.nextApiDomain())

        // Corrupt image health is ignored, falling back to stored seed order.
        assertEquals(img, manager.orderedImageHosts())
        assertEquals(img.first(), manager.nextImageHost())
    }

    @Test
    fun `exclude never returns excluded hosts and returns null when all are excluded`() {
        val manager = manager()
        assertEquals(api.drop(1), manager.orderedApiHosts(setOf(api[0])))
        assertEquals(api[1], manager.nextApiDomain(setOf(api[0])))
        assertFalse(api[0] in manager.orderedApiHosts(setOf(api[0])))

        assertEquals(img.drop(2), manager.orderedImageHosts(setOf(img[0], img[1])))
        assertEquals(img[2], manager.nextImageHost(setOf(img[0], img[1])))

        val allApi = api.toSet()
        assertTrue(manager.orderedApiHosts(allApi).isEmpty())
        assertNull(manager.nextApiDomain(allApi))

        val allImages = img.toSet()
        assertTrue(manager.orderedImageHosts(allImages).isEmpty())
        assertNull(manager.nextImageHost(allImages))

        // Cooling hosts stay excluded and are only used as fallback when not excluded.
        manager.markApiFailure(api[0])
        manager.markApiFailure(api[1])
        val withoutSecond = manager.orderedApiHosts(setOf(api[1]))
        assertFalse(api[1] in withoutSecond)
        assertEquals(api[2], manager.nextApiDomain(setOf(api[1])))

        val nonCooling = api.drop(2).toSet()
        val fallbackOnly = setOf(api[1]) + nonCooling
        assertEquals(listOf(api[0]), manager.orderedApiHosts(fallbackOnly))
        assertEquals(api[0], manager.nextApiDomain(fallbackOnly))

        manager.markImageSuccess(img[2], 30)
        manager.markImageSuccess(img[5], 60)
        assertEquals(listOf(img[2], img[5]), manager.orderedImageHosts().take(2))
        assertEquals(img[5], manager.nextImageHost(setOf(img[2])))
        assertEquals(img[2], manager.nextImageHost(setOf(img[5])))
    }

    @Test
    fun `resetImageHealth resets only image domains and image health`() {
        val prefs = prefs()
        val manager = manager(prefs = prefs)
        val apiHealthy = api[1]
        val apiFailed = api[0]
        val imageHealthy = img[2]

        manager.registerApiDomain("https://api-extra.example.com/")
        manager.registerImageDomain("https://img-extra.example.com/")
        manager.markApiSuccess(apiHealthy, 90)
        manager.markApiFailure(apiFailed)
        manager.markImageSuccess(imageHealthy, 45)
        manager.markImageFailure(img[4])
        manager.markApiProbed(BASE_TIME)

        now += 2_000
        manager.resetImageHealth()

        assertEquals(img, manager.imageCandidates())
        assertEquals(img, manager.orderedImageHosts())
        assertEquals(img.first(), manager.nextImageHost())
        assertTrue(readHealth(prefs, JmConstants.KEY_IMAGE_HEALTH).isEmpty())
        assertEquals(img.joinToString("\n"), prefs.getString(JmConstants.KEY_IMAGE_DOMAINS, null))

        // API domains, health and probe timestamp are untouched.
        assertTrue("api-extra.example.com" in manager.apiCandidates())
        assertEquals(apiHealthy, manager.nextApiDomain())
        assertTrue(manager.isCoolingApi(apiFailed))
        assertFalse(manager.apiProbeDue(now))
        assertEquals(BASE_TIME, prefs.getLong(JmConstants.KEY_API_PROBED_AT, 0L))
        val apiHealth = readHealth(prefs, JmConstants.KEY_API_HEALTH)
        assertTrue(apiHealth.containsKey(apiHealthy))
        assertTrue(apiHealth.containsKey(apiFailed))

        // A cold start observes the same reset state.
        val reopened = manager(prefs = prefs)
        assertEquals(img, reopened.imageCandidates())
        assertEquals(img, reopened.orderedImageHosts())
        assertEquals(apiHealthy, reopened.nextApiDomain())
        assertTrue(reopened.isCoolingApi(apiFailed))
    }

    @Test
    fun `api probe is due every six hours and persists`() {
        val prefs = prefs()
        val manager = manager(prefs = prefs)
        assertTrue(manager.apiProbeDue())
        assertFalse(manager.apiProbeDue(BASE_TIME + JmConstants.API_PROBE_INTERVAL_MS - 1))
        assertTrue(manager.apiProbeDue(BASE_TIME + JmConstants.API_PROBE_INTERVAL_MS))

        manager.markApiProbed(BASE_TIME)
        assertFalse(manager.apiProbeDue())
        assertFalse(manager.apiProbeDue(BASE_TIME + JmConstants.API_PROBE_INTERVAL_MS - 1))
        assertTrue(manager.apiProbeDue(BASE_TIME + JmConstants.API_PROBE_INTERVAL_MS))
        assertEquals(BASE_TIME, prefs.getLong(JmConstants.KEY_API_PROBED_AT, 0L))

        val reopened = manager(prefs = prefs)
        assertFalse(reopened.apiProbeDue(BASE_TIME + 1_000))
        assertTrue(reopened.apiProbeDue(BASE_TIME + JmConstants.API_PROBE_INTERVAL_MS))

        val later = BASE_TIME + 12_345
        reopened.markApiProbed(later)
        assertEquals(later, prefs.getLong(JmConstants.KEY_API_PROBED_AT, 0L))
        assertFalse(reopened.apiProbeDue(later + JmConstants.API_PROBE_INTERVAL_MS - 1))
        assertTrue(reopened.apiProbeDue(later + JmConstants.API_PROBE_INTERVAL_MS))
    }

    @Test
    fun `ensureFresh prepends discovered hosts, keeps health and respects ttl`() {
        val prefs = prefs()
        val requests = AtomicInteger(0)
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            requests.incrementAndGet()
            response(chain.request(), 200, DOMAIN_LIST_PAYLOAD)
        }.build()
        val manager = manager(prefs = prefs, client = client)
        val healthy = api[2]
        manager.markApiSuccess(healthy, 60)
        manager.registerApiDomain("https://old-extra.example.com/")

        runFresh(manager)
        assertEquals(1, requests.get())
        val candidates = manager.apiCandidates()
        assertEquals(listOf("a.example.com", "b.example.com", "old-extra.example.com"), candidates.take(3))
        assertEquals(api, candidates.drop(3))
        assertEquals(healthy, manager.nextApiDomain())
        assertEquals(BASE_TIME, prefs.getLong(JmConstants.KEY_DISCOVERED_AT, 0L))
        assertEquals(candidates, prefs.getString(JmConstants.KEY_API_DOMAINS, null)?.split('\n'))

        runFresh(manager)
        assertEquals(1, requests.get())

        now += JmConstants.DISCOVERY_TTL_MS - 1
        runFresh(manager)
        assertEquals(1, requests.get())

        now += 1
        runFresh(manager)
        assertEquals(2, requests.get())
        assertEquals(BASE_TIME + JmConstants.DISCOVERY_TTL_MS, prefs.getLong(JmConstants.KEY_DISCOVERED_AT, 0L))
    }

    @Test
    fun `ensureFresh falls through failed servers and records discoveredAt even when all fail`() {
        val prefs = prefs()
        val requests = AtomicInteger(0)
        val failAll = AtomicBoolean(false)
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val attempt = requests.incrementAndGet()
            if (failAll.get()) throw IOException("offline")
            if (attempt == 1) {
                // Undecodable payload from the first server must not stop discovery.
                return@addInterceptor response(chain.request(), 200, "<html>blocked</html>")
            }
            response(chain.request(), 200, DOMAIN_LIST_PAYLOAD)
        }.build()
        val manager = manager(prefs = prefs, client = client)

        runFresh(manager)
        assertEquals(2, requests.get())
        assertEquals(listOf("a.example.com", "b.example.com", api[0]), manager.apiCandidates().take(3))
        assertEquals(BASE_TIME, prefs.getLong(JmConstants.KEY_DISCOVERED_AT, 0L))

        failAll.set(true)
        now += JmConstants.DISCOVERY_TTL_MS
        runFresh(manager)
        // All three domain-server URLs were attempted and failed.
        assertEquals(5, requests.get())
        assertEquals(now, prefs.getLong(JmConstants.KEY_DISCOVERED_AT, 0L))
        assertEquals(listOf("a.example.com", "b.example.com", api[0]), manager.apiCandidates().take(3))

        runFresh(manager)
        assertEquals(5, requests.get())
    }

    @Test
    fun `ensureFreshAsync runs at most one active job and does not suspend the caller`() {
        val prefs = prefs()
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val requests = AtomicInteger(0)
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val attempt = requests.incrementAndGet()
            if (attempt == 1) {
                started.countDown()
                release.await(5, TimeUnit.SECONDS)
            }
            response(chain.request(), 200, DOMAIN_LIST_PAYLOAD)
        }.build()
        val manager = manager(prefs = prefs, client = client)
        val dispatcher = ManualDispatcher()
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        try {
            manager.ensureFreshAsync(scope)
            // The coroutine is only queued: the caller returned without running/suspending on work.
            assertEquals(0, requests.get())

            dispatcher.runAll()
            assertTrue(started.await(5, TimeUnit.SECONDS))

            // A second call while the first refresh is active must not start another job.
            manager.ensureFreshAsync(scope)
            release.countDown()
            waitUntil {
                dispatcher.runAll()
                prefs.getLong(JmConstants.KEY_DISCOVERED_AT, 0L) != 0L
            }
            assertEquals(1, requests.get())
            assertEquals("a.example.com", manager.apiCandidates().first())

            // Within the TTL, async refresh is a no-op.
            manager.ensureFreshAsync(scope)
            dispatcher.runAll()
            Thread.sleep(50)
            assertEquals(1, requests.get())

            // After the TTL a new refresh is launched.
            now += JmConstants.DISCOVERY_TTL_MS
            manager.ensureFreshAsync(scope)
            waitUntil {
                dispatcher.runAll()
                requests.get() >= 2
            }
            assertEquals(2, requests.get())
        } finally {
            release.countDown()
            scope.cancel()
        }
    }

    private fun waitUntil(timeoutMs: Long = 5_000L, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!condition()) {
            check(System.currentTimeMillis() < deadline) { "condition not met within ${timeoutMs}ms" }
            Thread.sleep(5)
        }
    }

    private class ManualDispatcher : CoroutineDispatcher() {
        private val queue = ConcurrentLinkedQueue<Runnable>()

        override fun dispatch(context: CoroutineContext, block: Runnable) {
            queue.add(block)
        }

        fun runAll() {
            while (true) {
                val task = queue.poll() ?: return
                task.run()
            }
        }
    }

    private companion object {
        const val BASE_TIME = 1_700_000_000_000L

        /** Encrypted `{"Server":["a.example.com","b.example.com"]}` payload for the domain secret. */
        const val DOMAIN_LIST_PAYLOAD =
            "yhCVFmPBC060KXi2AcLHYeJqmNqory5pVWAl70vLK6vQW5RvYzsEugLFpEFRYUX+"
    }
}
