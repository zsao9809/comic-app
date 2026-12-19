package com.baimiao.reader.data.source.jmcomic

import com.baimiao.reader.core.model.SourceException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class JmApiTest {

    private lateinit var server1: MockWebServer
    private lateinit var server2: MockWebServer

    @Before
    fun setUp() {
        server1 = MockWebServer()
        server2 = MockWebServer()
    }

    @After
    fun tearDown() {
        runCatching { server1.shutdown() }
        runCatching { server2.shutdown() }
    }

    @Test
    fun `warmup setting failure does not block requests or cool the host`() = runBlocking {
        server1.dispatcher = pathDispatcher(
            setting = { MockResponse().setResponseCode(500).setBody("no setting") },
            other = { albumOk() },
        )
        server2.dispatcher = pathDispatcher(other = { albumOk() })
        startServers()
        val domains = JmDomainManager(client = OkHttpClient(), prefs = null)
        val api = newApi(domains) { host ->
            if (host == JmConstants.API_DOMAINS[0]) server1 else server2
        }

        val album = api.album("123")

        assertNotNull(album)
        assertEquals("123", album?.jmText("id"))
        assertFalse(domains.isCoolingApi(JmConstants.API_DOMAINS[0]))
        assertEquals(JmConstants.API_DOMAINS[0], domains.orderedApiHosts().first())
        // No failover happened: the album request went to the same first host as `/setting`.
        assertEquals(2, server1.requestCount)
        assertEquals(0, server2.requestCount)
        val settingRequest = server1.takeRequest()
        val albumRequest = server1.takeRequest()
        assertEquals("/setting", settingRequest.requestUrl?.encodedPath)
        assertEquals("/album", albumRequest.requestUrl?.encodedPath)
        assertEquals("123", albumRequest.requestUrl?.queryParameter("id"))
        assertNotNull(albumRequest.getHeader("token"))
        assertNotNull(albumRequest.getHeader("tokenparam"))

        // Warm-up runs once per API instance; later requests skip `/setting`.
        assertNotNull(api.album("456"))
        assertEquals(3, server1.requestCount)
        assertEquals(0, server2.requestCount)
        assertEquals("/album", server1.takeRequest().requestUrl?.encodedPath)
    }

    @Test
    fun `warmup registers base_url and img_host from setting`() = runBlocking {
        val settingBody = """{"code":200,"data":{"base_url":"https://api.example.com","img_host":"https://img.example.com"}}"""
        server1.dispatcher = pathDispatcher(
            setting = { jsonResponse(settingBody) },
            other = { albumOk() },
        )
        server2.dispatcher = pathDispatcher(other = { albumOk() })
        startServers()
        val domains = JmDomainManager(client = OkHttpClient(), prefs = null)
        val api = newApi(domains) { host ->
            if (host == JmConstants.API_DOMAINS[0]) server1 else server2
        }

        val album = api.album("123")

        assertNotNull(album)
        assertTrue(domains.apiCandidates().contains("api.example.com"))
        assertTrue(domains.imageCandidates().contains("img.example.com"))
        // The freshly registered API host is picked for the following request.
        assertEquals(1, server1.requestCount)
        assertEquals(1, server2.requestCount)
    }

    @Test
    fun `successful request records host health and latency`() = runBlocking {
        val now = AtomicLong(1_000_000L)
        server1.dispatcher = pathDispatcher(
            other = {
                now.addAndGet(40L)
                albumOk()
            },
        )
        startServers()
        val domains = JmDomainManager(client = OkHttpClient(), prefs = null, clock = { now.get() })
        val api = newApi(domains, serverFor = { server1 }, clock = { now.get() })

        assertNotNull(api.album("123"))

        // A freshly registered host is prepended as an unknown (Tier 1) candidate; the healthy
        // Tier 0 host must still rank ahead of it, which only holds if success was recorded.
        domains.registerApiDomain("fresh.example.com")
        assertEquals(JmConstants.API_DOMAINS[0], domains.orderedApiHosts().first())
        assertEquals(JmConstants.API_DOMAINS[0], domains.nextApiDomain())
    }

    @Test
    fun `transport failure fails over to the next host`() = runBlocking {
        val attemptedPaths = CopyOnWriteArrayList<String>()
        server1.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.requestUrl?.encodedPath.orEmpty()
                attemptedPaths.add(path)
                return if (path == "/setting") {
                    settingOk()
                } else {
                    MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST)
                }
            }
        }
        server2.dispatcher = pathDispatcher(other = { albumOk() })
        startServers()
        val domains = JmDomainManager(client = OkHttpClient(), prefs = null)
        val api = newApi(domains) { host ->
            if (host == JmConstants.API_DOMAINS[0]) server1 else server2
        }

        val album = api.album("123")

        assertNotNull(album)
        assertEquals("123", album?.jmText("id"))
        assertEquals(listOf("/setting", "/album"), attemptedPaths.toList())
        assertTrue(domains.isCoolingApi(JmConstants.API_DOMAINS[0]))
        assertEquals(JmConstants.API_DOMAINS[1], domains.orderedApiHosts().first())
        assertEquals(
            JmConstants.API_DOMAINS[1],
            domains.nextApiDomain(exclude = setOf(JmConstants.API_DOMAINS[0])),
        )
        assertEquals(1, server2.requestCount)
        assertEquals("/album", server2.takeRequest().requestUrl?.encodedPath)
    }

    @Test
    fun `retryable http statuses fail over to the next host`() = runBlocking {
        for (code in listOf(403, 408, 429, 500, 503)) {
            assertFailoverForStatus(code)
        }
    }

    @Test
    fun `429 retry after extends the host cooldown`() = runBlocking {
        var now = 1_700_000_000_000L
        server1.dispatcher = pathDispatcher(
            other = {
                MockResponse()
                    .setResponseCode(429)
                    .setHeader("Retry-After", "120")
                    .setBody("slow down")
            },
        )
        server2.dispatcher = pathDispatcher(other = { albumOk() })
        startServers()
        val domains = JmDomainManager(client = OkHttpClient(), prefs = null, clock = { now })
        val api = newApi(
            domains,
            serverFor = { host -> if (host == JmConstants.API_DOMAINS[0]) server1 else server2 },
            clock = { now },
        )

        assertNotNull(api.album("123"))

        // Base cooldown is 60s; Retry-After: 120 keeps the host cooling past that.
        now += 61_000L
        assertTrue(domains.isCoolingApi(JmConstants.API_DOMAINS[0]))
        now += 60_000L
        assertFalse(domains.isCoolingApi(JmConstants.API_DOMAINS[0]))
    }

    @Test
    fun `404 surfaces not found without failover or cooling`() = runBlocking {
        server1.dispatcher = pathDispatcher(
            other = { MockResponse().setResponseCode(404).setBody("missing") },
        )
        server2.dispatcher = pathDispatcher(other = { albumOk() })
        startServers()
        val domains = JmDomainManager(client = OkHttpClient(), prefs = null)
        val api = newApi(domains) { host ->
            if (host == JmConstants.API_DOMAINS[0]) server1 else server2
        }

        val error = runCatching { api.album("missing") }.exceptionOrNull()

        assertTrue(error is SourceException.NotFound)
        assertFalse(domains.isCoolingApi(JmConstants.API_DOMAINS[0]))
        assertEquals(JmConstants.API_DOMAINS[0], domains.nextApiDomain())
        assertEquals(2, server1.requestCount)
        assertEquals(0, server2.requestCount)
    }

    @Test
    fun `business error envelope surfaces immediately without failover or cooling`() = runBlocking {
        server1.dispatcher = pathDispatcher(
            other = { jsonResponse("""{"code":500,"errorMsg":"x"}""") },
        )
        server2.dispatcher = pathDispatcher(other = { albumOk() })
        startServers()
        val domains = JmDomainManager(client = OkHttpClient(), prefs = null)
        val api = newApi(domains) { host ->
            if (host == JmConstants.API_DOMAINS[0]) server1 else server2
        }

        val error = runCatching { api.album("123") }.exceptionOrNull()

        assertTrue(error is SourceException.Http)
        val http = error as SourceException.Http
        assertEquals(500, http.code)
        assertEquals("x", http.body)
        assertFalse(domains.isCoolingApi(JmConstants.API_DOMAINS[0]))
        assertEquals(JmConstants.API_DOMAINS[0], domains.nextApiDomain())
        assertEquals(2, server1.requestCount)
        assertEquals(0, server2.requestCount)
    }

    @Test
    fun `nullable parser result is not treated as an overall timeout`() = runBlocking {
        server1.dispatcher = pathDispatcher(
            other = {
                MockResponse()
                    .setResponseCode(200)
                    .setHeader("Content-Type", "text/javascript")
                    .setBody("var other = 1;")
            },
        )
        startServers()
        val domains = JmDomainManager(client = OkHttpClient(), prefs = null)
        val api = newApi(domains, serverFor = { server1 })

        val scramble = api.scrambleId("350234")

        assertNull(scramble)
        assertEquals(2, server1.requestCount)
        assertFalse(domains.isCoolingApi(JmConstants.API_DOMAINS[0]))
    }

    @Test
    fun `unparseable 2xx bodies fail over to the next host`() = runBlocking {
        for (body in listOf("<html><body>blocked</body></html>", "{not json", "")) {
            val first = MockWebServer()
            val second = MockWebServer()
            first.dispatcher = pathDispatcher(
                other = {
                    MockResponse()
                        .setResponseCode(200)
                        .setHeader("Content-Type", "text/html")
                        .setBody(body)
                },
            )
            second.dispatcher = pathDispatcher(other = { albumOk() })
            first.start()
            second.start()
            try {
                val domains = JmDomainManager(client = OkHttpClient(), prefs = null)
                val api = newApi(domains) { host ->
                    if (host == JmConstants.API_DOMAINS[0]) first else second
                }

                val album = api.album("123")

                assertNotNull(album)
                assertEquals("123", album?.jmText("id"))
                assertTrue(domains.isCoolingApi(JmConstants.API_DOMAINS[0]))
                assertEquals(JmConstants.API_DOMAINS[1], domains.orderedApiHosts().first())
                assertEquals(2, first.requestCount)
                assertEquals(1, second.requestCount)
            } finally {
                runCatching { first.shutdown() }
                runCatching { second.shutdown() }
            }
        }
    }

    @Test
    fun `overall timeout maps to SourceException Timeout without cooling the host`() = runBlocking {
        server1.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                albumOk().setBodyDelay(2, TimeUnit.SECONDS)
        }
        startServers()
        val domains = JmDomainManager(client = OkHttpClient(), prefs = null)
        val api = newApi(domains, serverFor = { server1 })

        val startedAt = System.nanoTime()
        val error = runCatching {
            api.execute(
                path = "/album?id=123",
                secret = JmConstants.TOKEN_SECRET,
                totalTimeoutMs = 300L,
                maxAttempts = 1,
            ) { raw -> raw.text }
        }.exceptionOrNull()
        val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000L

        assertTrue("expected Timeout but was $error", error is SourceException.Timeout)
        assertTrue("timeout should be enforced promptly, took ${elapsedMs}ms", elapsedMs < 1_500L)
        assertFalse(domains.isCoolingApi(JmConstants.API_DOMAINS[0]))
        assertEquals(JmConstants.API_DOMAINS[0], domains.nextApiDomain())
    }

    @Test
    fun `cancelling an in-flight request cancels the call without cooling the host`() = runBlocking {
        val albumStarted = CompletableDeferred<Unit>()
        server1.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return if (request.requestUrl?.encodedPath == "/setting") {
                    settingOk()
                } else {
                    albumStarted.complete(Unit)
                    albumOk().setBodyDelay(2, TimeUnit.SECONDS)
                }
            }
        }
        startServers()
        val domains = JmDomainManager(client = OkHttpClient(), prefs = null)
        val api = newApi(domains, serverFor = { server1 })

        val job = async(Dispatchers.Default) { api.album("123") }
        withTimeout(5_000L) { albumStarted.await() }
        delay(100L)

        val cancelStartedAt = System.nanoTime()
        job.cancelAndJoin()
        val cancelElapsedMs = (System.nanoTime() - cancelStartedAt) / 1_000_000L

        assertTrue(job.isCancelled)
        assertTrue("cancellation should be prompt, took ${cancelElapsedMs}ms", cancelElapsedMs < 1_000L)
        assertFalse(domains.isCoolingApi(JmConstants.API_DOMAINS[0]))
        assertEquals(JmConstants.API_DOMAINS[0], domains.nextApiDomain())
    }

    @Test
    fun `probe records host health and latency without registering returned domains`() = runBlocking {
        val slow = MockWebServer()
        val fast = MockWebServer()
        val failing = MockWebServer()
        val probeBody = """{"code":200,"data":{"base_url":"https://new-api.example.com","img_host":"https://new-img.example.com"}}"""
        slow.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                jsonResponse(probeBody).setBodyDelay(400, TimeUnit.MILLISECONDS)
        }
        fast.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = jsonResponse(probeBody)
        }
        failing.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                MockResponse().setResponseCode(503).setBody("down")
        }
        slow.start()
        fast.start()
        failing.start()
        try {
            val domains = JmDomainManager(client = OkHttpClient(), prefs = null)
            val slowHost = JmConstants.API_DOMAINS[0]
            val fastHost = JmConstants.API_DOMAINS[1]
            val failingHosts = JmConstants.API_DOMAINS.drop(2)
            val api = newApi(domains, serverFor = { host ->
                when (host) {
                    slowHost -> slow
                    fastHost -> fast
                    else -> failing
                }
            })

            api.probeApiHosts()

            assertEquals(fastHost, domains.orderedApiHosts().first())
            assertEquals(listOf(fastHost, slowHost), domains.orderedApiHosts().take(2))
            assertFalse(domains.isCoolingApi(slowHost))
            assertTrue(failingHosts.all { domains.isCoolingApi(it) })
            assertFalse(domains.apiProbeDue())
            assertEquals(JmConstants.API_DOMAINS, domains.apiCandidates())
            assertEquals(JmConstants.IMAGE_DOMAINS, domains.imageCandidates())
            assertEquals(1, slow.requestCount)
            assertEquals(1, fast.requestCount)
            assertEquals(failingHosts.size, failing.requestCount)
        } finally {
            runCatching { slow.shutdown() }
            runCatching { fast.shutdown() }
            runCatching { failing.shutdown() }
        }
    }

    private suspend fun assertFailoverForStatus(code: Int) {
        val first = MockWebServer()
        val second = MockWebServer()
        first.dispatcher = pathDispatcher(
            other = { MockResponse().setResponseCode(code).setBody("error-$code") },
        )
        second.dispatcher = pathDispatcher(other = { albumOk() })
        first.start()
        second.start()
        try {
            val domains = JmDomainManager(client = OkHttpClient(), prefs = null)
            val api = newApi(domains) { host ->
                if (host == JmConstants.API_DOMAINS[0]) first else second
            }

            val album = api.album("123")

            assertNotNull("expected failover for HTTP $code", album)
            assertEquals("123", album?.jmText("id"))
            assertTrue("expected HTTP $code to cool the first host", domains.isCoolingApi(JmConstants.API_DOMAINS[0]))
            assertEquals(JmConstants.API_DOMAINS[1], domains.orderedApiHosts().first())
            assertEquals(2, first.requestCount)
            assertEquals(1, second.requestCount)
            val firstSetting = first.takeRequest()
            val firstAlbum = first.takeRequest()
            assertEquals("/setting", firstSetting.requestUrl?.encodedPath)
            assertEquals("/album", firstAlbum.requestUrl?.encodedPath)
            assertEquals("123", firstAlbum.requestUrl?.queryParameter("id"))
            assertEquals("/album", second.takeRequest().requestUrl?.encodedPath)
        } finally {
            runCatching { first.shutdown() }
            runCatching { second.shutdown() }
        }
    }

    private fun startServers() {
        server1.start()
        server2.start()
    }

    private fun newApi(
        domains: JmDomainManager,
        clock: () -> Long = { System.currentTimeMillis() },
        serverFor: (String) -> MockWebServer,
    ): JmApi = JmApi(
        client = OkHttpClient.Builder()
            .retryOnConnectionFailure(false)
            .callTimeout(5, TimeUnit.SECONDS)
            .build(),
        domains = domains,
        backgroundScope = null,
        apiLimiter = JmRateLimiter(100),
        apiConcurrency = Semaphore(10),
        clock = clock,
        urlFor = { host, path -> serverFor(host).url(path).toString() },
    )

    private fun pathDispatcher(
        setting: () -> MockResponse = { settingOk() },
        other: (RecordedRequest) -> MockResponse,
    ): Dispatcher = object : Dispatcher() {
        override fun dispatch(request: RecordedRequest): MockResponse {
            val path = request.requestUrl?.encodedPath
            return if (path == "/setting") setting() else other(request)
        }
    }

    private fun settingOk(): MockResponse = jsonResponse("""{"code":200,"data":{}}""")

    private fun albumOk(): MockResponse =
        jsonResponse("""{"code":200,"data":{"id":"123","name":"demo"}}""")

    private fun jsonResponse(body: String): MockResponse = MockResponse()
        .setResponseCode(200)
        .setHeader("Content-Type", "application/json")
        .setBody(body)
}
