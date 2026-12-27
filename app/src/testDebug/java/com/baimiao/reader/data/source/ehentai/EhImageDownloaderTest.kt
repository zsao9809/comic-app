package com.baimiao.reader.data.source.ehentai

import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Semaphore
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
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

class EhImageDownloaderTest {
    private lateinit var server: MockWebServer
    private lateinit var client: OkHttpClient
    private lateinit var runtime: EhRuntimeState

    private var now = 1_000L

    private val pngBytes = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
        0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
    )

    private val jpegBytes = byteArrayOf(
        0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(),
        0x00, 0x10, 'J'.code.toByte(), 'F'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(),
        0x00, 0x01, 0x01, 0x00, 0x00, 0x01,
    )

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        client = OkHttpClient.Builder()
            .callTimeout(5, TimeUnit.SECONDS)
            .build()
        runtime = EhRuntimeState(clock = { now })
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun siteBase(): String = server.url("/").toString().trimEnd('/')

    private fun downloader(
        clock: () -> Long = { now },
        concurrency: Semaphore = Semaphore(EhConstants.IMAGE_CONCURRENT_REQUESTS),
        totalTimeoutMs: Long = EhConstants.IMAGE_TOTAL_TIMEOUT_MS,
    ): EhImageDownloader {
        val siteClient = EhSiteClient(
            client = client,
            baseUrl = siteBase(),
            generalGate = EhRequestGate(minIntervalMs = 0L),
            searchGate = EhRequestGate(minIntervalMs = 0L),
            maxAttempts = 1,
            retryDelay = {},
        )
        return EhImageDownloader(
            siteClient = siteClient,
            imageClient = client,
            runtime = runtime,
            clock = clock,
            concurrency = concurrency,
            totalTimeoutMs = totalTimeoutMs,
        )
    }

    private fun pageRequest(
        gid: String = "123",
        token: String = "token",
        pToken: String = "ptoken",
        pageNumber: Int = 1,
    ): EhImageRequest = EhImageUrl.parse(EhImageUrl.buildPage(gid, token, pageNumber, pToken))
        ?: error("EhImageUrl.buildPage did not round-trip")

    private fun coverRequest(coverUrl: String): EhImageRequest = EhImageRequest(
        kind = EhImageKind.COVER,
        gid = "123",
        galleryToken = "token",
        coverUrl = coverUrl,
    )

    private fun viewerHtml(imageUrl: String, reloadKey: String? = null): String {
        val onerror = reloadKey?.let { """ onerror="return nl('$it')"""" }.orEmpty()
        return "<!DOCTYPE html><html><body><div id=\"i3\">" +
            "<img id=\"img\" src=\"$imageUrl\"$onerror></div></body></html>"
    }

    private fun htmlResponse(html: String): MockResponse = MockResponse()
        .setResponseCode(200)
        .setHeader("Content-Type", "text/html; charset=utf-8")
        .setBody(html)

    private fun imageResponse(
        bytes: ByteArray = pngBytes,
        contentType: String = "image/png",
    ): MockResponse = MockResponse()
        .setResponseCode(200)
        .setHeader("Content-Type", contentType)
        .setBody(Buffer().write(bytes))

    private fun MockWebServer.nextRequest(timeoutSeconds: Long = 1L): RecordedRequest {
        val request = takeRequest(timeoutSeconds, TimeUnit.SECONDS)
        assertNotNull("expected a recorded request", request)
        return request!!
    }

    @Test
    fun `page download resolves viewer once and sends browser headers to direct image`() = runBlocking {
        val imageUrl = server.url("/cdn/page.webp").toString()
        server.enqueue(htmlResponse(viewerHtml(imageUrl, reloadKey = "abc-123")))
        server.enqueue(imageResponse(pngBytes))
        server.enqueue(imageResponse(pngBytes))

        val target = pageRequest()
        assertArrayEquals(pngBytes, downloader().download(target))

        val viewerRequest = server.nextRequest()
        assertEquals("GET", viewerRequest.method)
        assertEquals("/s/ptoken/123-1", viewerRequest.requestUrl!!.encodedPath)
        assertEquals(EhConstants.USER_AGENT, viewerRequest.getHeader("User-Agent"))

        val imageRequest = server.nextRequest()
        assertEquals("GET", imageRequest.method)
        assertEquals("/cdn/page.webp", imageRequest.requestUrl!!.encodedPath)
        assertEquals(EhConstants.USER_AGENT, imageRequest.getHeader("User-Agent"))
        assertEquals(EhConstants.ACCEPT_IMAGE, imageRequest.getHeader("Accept"))
        assertEquals(EhConstants.ACCEPT_LANGUAGE, imageRequest.getHeader("Accept-Language"))
        assertEquals(siteBase() + target.viewerPath, imageRequest.getHeader("Referer"))
        assertNull(imageRequest.getHeader("Cookie"))

        // A second download reuses the cached resolution: the viewer page is not fetched again.
        assertArrayEquals(pngBytes, downloader().download(target))
        val secondImageRequest = server.nextRequest()
        assertEquals("/cdn/page.webp", secondImageRequest.requestUrl!!.encodedPath)
        assertEquals(siteBase() + target.viewerPath, secondImageRequest.getHeader("Referer"))
        assertNull(server.takeRequest(200, TimeUnit.MILLISECONDS))
    }

    @Test
    fun `expired direct image 403 reloads viewer with reload key and updates cache`() = runBlocking {
        val imageUrl1 = server.url("/cdn/page1.webp").toString()
        val imageUrl2 = server.url("/cdn/page2.webp").toString()
        server.enqueue(htmlResponse(viewerHtml(imageUrl1, reloadKey = "abc-123")))
        server.enqueue(MockResponse().setResponseCode(403).setBody("expired"))
        server.enqueue(htmlResponse(viewerHtml(imageUrl2, reloadKey = "def-456")))
        server.enqueue(imageResponse(jpegBytes, "image/jpeg"))

        val target = pageRequest()
        assertArrayEquals(jpegBytes, downloader().download(target))

        val firstViewer = server.nextRequest()
        assertEquals("/s/ptoken/123-1", firstViewer.requestUrl!!.encodedPath)
        assertNull(firstViewer.requestUrl!!.query)

        val firstImage = server.nextRequest()
        assertEquals("/cdn/page1.webp", firstImage.requestUrl!!.encodedPath)

        val reloadViewer = server.nextRequest()
        assertEquals("/s/ptoken/123-1", reloadViewer.requestUrl!!.encodedPath)
        assertEquals("nl=abc-123", reloadViewer.requestUrl!!.query)

        val secondImage = server.nextRequest()
        assertEquals("/cdn/page2.webp", secondImage.requestUrl!!.encodedPath)
        assertEquals(siteBase() + target.viewerPath, secondImage.getHeader("Referer"))

        assertEquals(imageUrl2, runtime.getResolved(target.viewerPath)?.imageUrl)
        assertEquals("def-456", runtime.getResolved(target.viewerPath)?.reloadKey)
        assertNull(server.takeRequest(200, TimeUnit.MILLISECONDS))
    }

    @Test
    fun `expired direct image 403 without reload key refetches plain viewer`() = runBlocking {
        val imageUrl1 = server.url("/cdn/page1.webp").toString()
        val imageUrl2 = server.url("/cdn/page2.webp").toString()
        server.enqueue(htmlResponse(viewerHtml(imageUrl1)))
        server.enqueue(MockResponse().setResponseCode(403).setBody("expired"))
        server.enqueue(htmlResponse(viewerHtml(imageUrl2)))
        server.enqueue(imageResponse(pngBytes))

        val target = pageRequest()
        assertArrayEquals(pngBytes, downloader().download(target))

        assertEquals("/s/ptoken/123-1", server.nextRequest().requestUrl!!.encodedPath)
        assertEquals("/cdn/page1.webp", server.nextRequest().requestUrl!!.encodedPath)
        val refetchedViewer = server.nextRequest()
        assertEquals("/s/ptoken/123-1", refetchedViewer.requestUrl!!.encodedPath)
        assertNull(refetchedViewer.requestUrl!!.query)
        assertEquals("/cdn/page2.webp", server.nextRequest().requestUrl!!.encodedPath)
        assertEquals(imageUrl2, runtime.getResolved(target.viewerPath)?.imageUrl)
        assertNull(server.takeRequest(200, TimeUnit.MILLISECONDS))
    }

    @Test
    fun `second 403 stops after one reload and clears cached resolution`() = runBlocking {
        val imageUrl1 = server.url("/cdn/page1.webp").toString()
        val imageUrl2 = server.url("/cdn/page2.webp").toString()
        server.enqueue(htmlResponse(viewerHtml(imageUrl1, reloadKey = "abc-123")))
        server.enqueue(MockResponse().setResponseCode(403))
        server.enqueue(htmlResponse(viewerHtml(imageUrl2, reloadKey = "abc-123")))
        server.enqueue(MockResponse().setResponseCode(403))

        val target = pageRequest()
        assertNull(downloader().download(target))

        assertEquals("/s/ptoken/123-1", server.nextRequest().requestUrl!!.encodedPath)
        assertEquals("/cdn/page1.webp", server.nextRequest().requestUrl!!.encodedPath)
        val reloadViewer = server.nextRequest()
        assertEquals("/s/ptoken/123-1", reloadViewer.requestUrl!!.encodedPath)
        assertEquals("nl=abc-123", reloadViewer.requestUrl!!.query)
        assertEquals("/cdn/page2.webp", server.nextRequest().requestUrl!!.encodedPath)
        assertNull(server.takeRequest(200, TimeUnit.MILLISECONDS))
        assertNull(runtime.getResolved(target.viewerPath))
    }

    @Test
    fun `509 quota response returns null without retrying or refetching viewer`() = runBlocking {
        val imageUrl = server.url("/cdn/page.webp").toString()
        server.enqueue(htmlResponse(viewerHtml(imageUrl, reloadKey = "abc-123")))
        server.enqueue(MockResponse().setResponseCode(509).setBody("quota exceeded"))

        val target = pageRequest()
        assertNull(downloader().download(target))

        assertEquals("/s/ptoken/123-1", server.nextRequest().requestUrl!!.encodedPath)
        assertEquals("/cdn/page.webp", server.nextRequest().requestUrl!!.encodedPath)
        assertNull(server.takeRequest(200, TimeUnit.MILLISECONDS))
    }

    @Test
    fun `html served with 200 as direct image is retried once and never returned`() = runBlocking {
        val imageUrl = server.url("/cdn/page.webp").toString()
        val html = "<html><body>temporary error</body></html>"
        server.enqueue(htmlResponse(viewerHtml(imageUrl)))
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "text/html")
                .setBody(html),
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "text/html")
                .setBody(html),
        )

        val target = pageRequest()
        assertNull(downloader().download(target))

        assertEquals("/s/ptoken/123-1", server.nextRequest().requestUrl!!.encodedPath)
        assertEquals("/cdn/page.webp", server.nextRequest().requestUrl!!.encodedPath)
        assertEquals("/cdn/page.webp", server.nextRequest().requestUrl!!.encodedPath)
        assertNull(server.takeRequest(200, TimeUnit.MILLISECONDS))
    }

    @Test
    fun `server error is retried once on the same url and then succeeds`() = runBlocking {
        val imageUrl = server.url("/cdn/page.webp").toString()
        server.enqueue(htmlResponse(viewerHtml(imageUrl)))
        server.enqueue(MockResponse().setResponseCode(500).setBody("boom"))
        server.enqueue(imageResponse(pngBytes))

        assertArrayEquals(pngBytes, downloader().download(pageRequest()))

        assertEquals("/s/ptoken/123-1", server.nextRequest().requestUrl!!.encodedPath)
        assertEquals("/cdn/page.webp", server.nextRequest().requestUrl!!.encodedPath)
        assertEquals("/cdn/page.webp", server.nextRequest().requestUrl!!.encodedPath)
        assertNull(server.takeRequest(200, TimeUnit.MILLISECONDS))
    }

    @Test
    fun `repeated server errors return null after one retry`() = runBlocking {
        val imageUrl = server.url("/cdn/page.webp").toString()
        server.enqueue(htmlResponse(viewerHtml(imageUrl)))
        server.enqueue(MockResponse().setResponseCode(500).setBody("boom"))
        server.enqueue(MockResponse().setResponseCode(503).setBody("still down"))

        assertNull(downloader().download(pageRequest()))

        assertEquals("/s/ptoken/123-1", server.nextRequest().requestUrl!!.encodedPath)
        assertEquals("/cdn/page.webp", server.nextRequest().requestUrl!!.encodedPath)
        assertEquals("/cdn/page.webp", server.nextRequest().requestUrl!!.encodedPath)
        assertNull(server.takeRequest(200, TimeUnit.MILLISECONDS))
    }

    @Test
    fun `viewer quota page with 509 gif returns null without touching direct image`() = runBlocking {
        val pumpHtml = "<html><body><div class=\"d\"><p>You are opening pages too fast.</p>" +
            "<img src=\"${server.url("/509.gif")}\"></div></body></html>"
        server.enqueue(htmlResponse(pumpHtml))

        val target = pageRequest()
        assertNull(downloader().download(target))

        assertEquals("/s/ptoken/123-1", server.nextRequest().requestUrl!!.encodedPath)
        assertNull(server.takeRequest(200, TimeUnit.MILLISECONDS))
        assertNull(runtime.getResolved(target.viewerPath))
    }

    @Test
    fun `viewer error returns null without fetching a direct image`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(404).setBody("not found"))

        val target = pageRequest()
        assertNull(downloader().download(target))

        assertEquals("/s/ptoken/123-1", server.nextRequest().requestUrl!!.encodedPath)
        assertNull(server.takeRequest(200, TimeUnit.MILLISECONDS))
        assertNull(runtime.getResolved(target.viewerPath))
    }

    @Test
    fun `expired resolved image re-fetches viewer after ttl`() = runBlocking {
        val imageUrl1 = server.url("/cdn/page1.webp").toString()
        val imageUrl2 = server.url("/cdn/page2.webp").toString()
        server.enqueue(htmlResponse(viewerHtml(imageUrl1)))
        server.enqueue(imageResponse(pngBytes))
        server.enqueue(htmlResponse(viewerHtml(imageUrl2)))
        server.enqueue(imageResponse(pngBytes))

        val target = pageRequest()
        assertArrayEquals(pngBytes, downloader().download(target))
        assertEquals("/s/ptoken/123-1", server.nextRequest().requestUrl!!.encodedPath)
        assertEquals("/cdn/page1.webp", server.nextRequest().requestUrl!!.encodedPath)

        now += EhConstants.RESOLVED_URL_TTL_MS + 1L

        assertArrayEquals(pngBytes, downloader().download(target))
        assertEquals("/s/ptoken/123-1", server.nextRequest().requestUrl!!.encodedPath)
        assertEquals("/cdn/page2.webp", server.nextRequest().requestUrl!!.encodedPath)
        assertEquals(imageUrl2, runtime.getResolved(target.viewerPath)?.imageUrl)
        assertNull(server.takeRequest(200, TimeUnit.MILLISECONDS))
    }

    @Test
    fun `cover download uses site root referer and rejects non-image responses`() = runBlocking {
        val coverUrl = server.url("/thumb.jpg").toString()
        val target = coverRequest(coverUrl)
        server.enqueue(imageResponse(jpegBytes, "image/jpeg"))

        assertArrayEquals(jpegBytes, downloader().download(target))

        val recordedCover = server.nextRequest()
        assertEquals("/thumb.jpg", recordedCover.requestUrl!!.encodedPath)
        assertEquals(EhConstants.USER_AGENT, recordedCover.getHeader("User-Agent"))
        assertEquals(EhConstants.ACCEPT_IMAGE, recordedCover.getHeader("Accept"))
        assertEquals(EhConstants.ACCEPT_LANGUAGE, recordedCover.getHeader("Accept-Language"))
        assertEquals(siteBase() + "/", recordedCover.getHeader("Referer"))
        assertNull(recordedCover.getHeader("Cookie"))

        // HTML served with 200 is rejected as a cover.
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "text/html")
                .setBody("<html><body>blocked</body></html>"),
        )
        assertNull(downloader().download(target))
        assertEquals("/thumb.jpg", server.nextRequest().requestUrl!!.encodedPath)

        // Quota/404 responses are rejected without retry.
        server.enqueue(MockResponse().setResponseCode(509))
        assertNull(downloader().download(target))
        assertEquals("/thumb.jpg", server.nextRequest().requestUrl!!.encodedPath)
        assertNull(server.takeRequest(200, TimeUnit.MILLISECONDS))

        // Non-http URLs are rejected before making a request.
        assertNull(downloader().download(coverRequest("file:///etc/passwd")))
        assertNull(downloader().download(coverRequest("not a url")))
        assertNull(server.takeRequest(200, TimeUnit.MILLISECONDS))
    }

    @Test
    fun `cancellation cancels in-flight cover request and releases concurrency permit`() = runBlocking {
        val single = downloader(concurrency = Semaphore(1))
        val target = coverRequest(server.url("/slow.jpg").toString())
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))

        var result: ByteArray? = null
        val job = launch(Dispatchers.Default) {
            result = single.download(target)
        }
        assertNotNull(server.takeRequest(2, TimeUnit.SECONDS))
        job.cancelAndJoin()

        assertTrue(job.isCancelled)
        assertNull(result)

        server.enqueue(imageResponse(jpegBytes, "image/jpeg"))
        assertArrayEquals(jpegBytes, single.download(target))
        assertEquals("/slow.jpg", server.nextRequest().requestUrl!!.encodedPath)
    }

    @Test
    fun `total timeout returns null instead of throwing`() = runBlocking {
        val target = coverRequest(server.url("/slow.jpg").toString())
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))

        assertNull(downloader(totalTimeoutMs = 250L).download(target))
    }
}
