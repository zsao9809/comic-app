package com.baimiao.reader.data.source.jmcomic

import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Semaphore
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class JmImageDownloaderTest {
    private lateinit var primary: MockWebServer
    private lateinit var secondary: MockWebServer
    private lateinit var client: OkHttpClient
    private lateinit var domains: JmDomainManager

    private val firstHost = JmConstants.IMAGE_DOMAINS[0]
    private val secondHost = JmConstants.IMAGE_DOMAINS[1]
    private val target = JmImageRequest(
        path = "/media/photos/350234/00001.webp",
        photoId = 350234,
        stripCount = 2,
        fileName = "00001.webp",
    )

    private val jpegBytes = byteArrayOf(
        0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(),
        0x00, 0x10, 'J'.code.toByte(), 'F'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(),
        0x00, 0x01, 0x01, 0x00, 0x00, 0x01,
    )

    private val pngBytes = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
        0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
    )

    @Before
    fun setUp() {
        primary = MockWebServer()
        primary.start()
        secondary = MockWebServer()
        secondary.start()
        client = OkHttpClient()
        domains = JmDomainManager(client = OkHttpClient())
    }

    @After
    fun tearDown() {
        primary.shutdown()
        secondary.shutdown()
    }

    private fun downloader(
        clock: () -> Long = { System.currentTimeMillis() },
        concurrency: Semaphore = Semaphore(8),
        domainManager: JmDomainManager = domains,
    ): JmImageDownloader {
        val primaryBase = primary.url("/").toString().trimEnd('/')
        val secondaryBase = secondary.url("/").toString().trimEnd('/')
        return JmImageDownloader(
            client = client,
            domains = domainManager,
            limiter = JmRateLimiter(100),
            concurrency = concurrency,
            clock = clock,
            urlFor = { host, path ->
                if (host == firstHost) "$primaryBase$path" else "$secondaryBase$path"
            },
        )
    }

    private fun imageResponse(bytes: ByteArray, contentType: String = "image/jpeg"): MockResponse =
        MockResponse()
            .setResponseCode(200)
            .setHeader("Content-Type", contentType)
            .setBody(Buffer().write(bytes))

    @Test
    fun `successful download returns image bytes and sends JM headers`() = runBlocking {
        primary.enqueue(imageResponse(jpegBytes))

        val bytes = downloader().download(target)

        assertArrayEquals(jpegBytes, bytes)
        val request = primary.takeRequest()
        assertEquals("GET", request.method)
        assertEquals(target.path, request.requestUrl!!.encodedPath)
        assertEquals(JmConstants.USER_AGENT, request.getHeader("user-agent"))
        assertEquals(JmConstants.X_REQUESTED_WITH, request.getHeader("x-requested-with"))
        assertEquals(JmConstants.DEFAULT_REFERER, request.getHeader("referer"))
        assertEquals("image/avif,image/webp,image/apng,image/*,*/*;q=0.8", request.getHeader("accept"))
        assertEquals(0, secondary.requestCount)
    }

    @Test
    fun `successful download records elapsed latency and updates host ranking`() = runBlocking {
        domains.markImageSuccess(firstHost, latencyMs = 100L)
        domains.markImageSuccess(secondHost, latencyMs = 1_000L)
        assertEquals(listOf(firstHost, secondHost), domains.orderedImageHosts().take(2))

        primary.enqueue(imageResponse(jpegBytes))
        var now = 0L
        val clock = {
            now += 5_000L
            now
        }

        val bytes = downloader(clock = clock).download(target)

        assertArrayEquals(jpegBytes, bytes)
        assertEquals(1, primary.requestCount)
        assertEquals(0, secondary.requestCount)
        // New EWMA for firstHost: 0.3 * 5000 + 0.7 * 100 = 1570ms > 1000ms for secondHost.
        assertEquals(secondHost, domains.orderedImageHosts().first())
    }

    @Test
    fun `not found stops without failover or health penalty`() = runBlocking {
        primary.enqueue(MockResponse().setResponseCode(404).setBody("missing"))

        val bytes = downloader().download(target)

        assertNull(bytes)
        assertEquals(1, primary.requestCount)
        assertEquals(0, secondary.requestCount)
        assertEquals(JmConstants.IMAGE_DOMAINS, domains.orderedImageHosts())
    }

    @Test
    fun `server error fails over and cools the bad host for later downloads`() = runBlocking {
        primary.enqueue(MockResponse().setResponseCode(500).setBody("boom"))
        secondary.enqueue(imageResponse(pngBytes, "image/png"))

        val bytes = downloader().download(target)

        assertArrayEquals(pngBytes, bytes)
        assertEquals(1, primary.requestCount)
        assertEquals(1, secondary.requestCount)
        val ordered = domains.orderedImageHosts()
        assertEquals(secondHost, ordered.first())
        assertEquals(firstHost, ordered.last())

        // The failed host is cooling, so the next download goes straight to the healthy host.
        secondary.enqueue(imageResponse(jpegBytes, "image/jpeg"))
        val next = downloader().download(target)

        assertArrayEquals(jpegBytes, next)
        assertEquals(1, primary.requestCount)
        assertEquals(2, secondary.requestCount)
    }

    @Test
    fun `forbidden response fails over and cools the host`() = runBlocking {
        primary.enqueue(MockResponse().setResponseCode(403).setBody("blocked"))
        secondary.enqueue(imageResponse(jpegBytes))

        val bytes = downloader().download(target)

        assertArrayEquals(jpegBytes, bytes)
        assertEquals(1, primary.requestCount)
        assertEquals(1, secondary.requestCount)
        assertEquals(secondHost, domains.orderedImageHosts().first())
        assertEquals(firstHost, domains.orderedImageHosts().last())
    }

    @Test
    fun `rate limit fails over to a healthy host and cools the throttled one`() = runBlocking {
        primary.enqueue(
            MockResponse()
                .setResponseCode(429)
                .setHeader("Retry-After", "120")
                .setBody("slow down"),
        )
        secondary.enqueue(imageResponse(jpegBytes))

        val bytes = downloader().download(target)

        assertArrayEquals(jpegBytes, bytes)
        assertEquals(1, primary.requestCount)
        assertEquals(1, secondary.requestCount)
        // The exact Retry-After cooldown semantics are covered by JmDomainManagerTest; here we only
        // verify the throttled host is demoted behind the healthy one.
        val ordered = domains.orderedImageHosts()
        assertEquals(secondHost, ordered.first())
        assertTrue(ordered.indexOf(firstHost) > 0)
    }

    @Test
    fun `html served with 200 fails over and cools the host`() = runBlocking {
        primary.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "text/html")
                .setBody("<html><body>portal login page</body></html>"),
        )
        secondary.enqueue(imageResponse(jpegBytes))

        val bytes = downloader().download(target)

        assertArrayEquals(jpegBytes, bytes)
        assertEquals(1, primary.requestCount)
        assertEquals(1, secondary.requestCount)
        assertEquals(secondHost, domains.orderedImageHosts().first())
        assertEquals(firstHost, domains.orderedImageHosts().last())
    }

    @Test
    fun `empty 200 body fails over and cools the host`() = runBlocking {
        primary.enqueue(MockResponse().setResponseCode(200).setBody(""))
        secondary.enqueue(imageResponse(jpegBytes))

        val bytes = downloader().download(target)

        assertArrayEquals(jpegBytes, bytes)
        assertEquals(1, primary.requestCount)
        assertEquals(1, secondary.requestCount)
        assertEquals(secondHost, domains.orderedImageHosts().first())
        assertEquals(firstHost, domains.orderedImageHosts().last())
    }

    @Test
    fun `other client error stops without failover or health penalty`() = runBlocking {
        primary.enqueue(MockResponse().setResponseCode(400).setBody("bad request"))

        val bytes = downloader().download(target)

        assertNull(bytes)
        assertEquals(1, primary.requestCount)
        assertEquals(0, secondary.requestCount)
        assertEquals(JmConstants.IMAGE_DOMAINS, domains.orderedImageHosts())
    }

    @Test
    fun `all attempts failing returns null after max attempts`() = runBlocking {
        repeat(JmConstants.IMAGE_MAX_ATTEMPTS) {
            primary.enqueue(MockResponse().setResponseCode(500))
            secondary.enqueue(MockResponse().setResponseCode(503))
        }

        val bytes = downloader().download(target)

        assertNull(bytes)
        assertEquals(1, primary.requestCount)
        assertEquals(JmConstants.IMAGE_MAX_ATTEMPTS - 1, secondary.requestCount)
        val ordered = domains.orderedImageHosts()
        assertEquals(JmConstants.IMAGE_DOMAINS[JmConstants.IMAGE_MAX_ATTEMPTS], ordered.first())
        assertEquals(
            JmConstants.IMAGE_DOMAINS.take(JmConstants.IMAGE_MAX_ATTEMPTS).toSet(),
            ordered.takeLast(JmConstants.IMAGE_MAX_ATTEMPTS).toSet(),
        )
    }

    @Test
    fun `cancellation cancels in-flight request without penalizing host`() = runBlocking {
        val single = downloader(concurrency = Semaphore(1))
        primary.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        var result: ByteArray? = null
        val job = launch(Dispatchers.Default) {
            result = single.download(target)
        }

        val request = primary.takeRequest(2, TimeUnit.SECONDS)
        assertNotNull(request)
        job.cancelAndJoin()

        assertTrue(job.isCancelled)
        assertNull(result)
        assertEquals(JmConstants.IMAGE_DOMAINS, domains.orderedImageHosts())

        // The cancelled attempt must release its concurrency permit for the next download.
        primary.enqueue(imageResponse(jpegBytes))
        val next = single.download(target)
        assertArrayEquals(jpegBytes, next)
        assertEquals(2, primary.requestCount)
        assertEquals(0, secondary.requestCount)
    }
}
