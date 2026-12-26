package com.baimiao.reader.data.source.copymanga

import com.baimiao.reader.core.model.SearchFilters
import com.baimiao.reader.core.model.SourceException
import com.baimiao.reader.core.model.SourceEndpointKind
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class CopyMangaSourceTest {
    private lateinit var server: MockWebServer
    private lateinit var source: CopyMangaSource

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        source = CopyMangaSource(
            client = testClient(),
            apiBaseUrl = server.url("/api/v3").toString().trimEnd('/'),
            webBaseUrl = server.url("").toString().trimEnd('/'),
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun testClient(): OkHttpClient = OkHttpClient.Builder()
        .callTimeout(5, TimeUnit.SECONDS)
        .build()

    @Test
    fun `search sends platform version and query`() = runBlocking {
        server.enqueue(jsonResponse(SEARCH_JSON))

        val page = source.search(SearchFilters(query = "海贼"), limit = 30, offset = 0)
        val request = server.takeRequest()

        assertEquals("/api/v3/search/comic", request.requestUrl!!.encodedPath)
        assertEquals("1", request.getHeader("platform"))
        assertEquals("2026.10.16", request.getHeader("version"))
        assertDesktopUserAgent(request.getHeader("User-Agent"))
        assertEquals("海贼", request.requestUrl!!.queryParameter("q"))
        assertEquals(listOf("haizeiwang"), page.items.map { it.id })
        assertEquals(false, page.hasMore)
    }

    @Test
    fun `chapters use detail groups and pages decrypt the web reader`() = runBlocking {
        server.enqueue(jsonResponse(DETAIL_JSON))
        server.enqueue(jsonResponse(CHAPTERS_JSON))

        val chapters = source.chapters(mangaId = "haizeiwang", offset = 0, limit = 10)
        assertEquals(listOf("haizeiwang/abc-123"), chapters.items.map { it.id })
        assertEquals("12", chapters.items.single().number)

        // API chapter2 is attempted first; this test forces fallback to the web reader.
        server.enqueue(MockResponse().setResponseCode(500))
        server.enqueue(htmlResponse(webReaderHtml("0123456789abcdef", "fedcba9876543210")))
        val pages = source.pages("haizeiwang/abc-123", dataSaver = false)

        assertEquals(
            listOf("https://img.example/1.webp", "https://img.example/2.webp"),
            pages.map { it.imageUrl },
        )
        assertTrue(pages.first().index == 0)

        val requests = (1..4).map { server.takeRequest() }
        requests.forEach { assertDesktopUserAgent(it.getHeader("User-Agent")) }
        val paths = requests.map { it.requestUrl!!.encodedPath }
        assertEquals(
            listOf(
                "/api/v3/comic2/haizeiwang",
                "/api/v3/comic/haizeiwang/group/default/chapters",
                "/api/v3/comic/haizeiwang/chapter2/abc-123",
                "/comic/haizeiwang/chapter/abc-123",
            ),
            paths,
        )
    }

    @Test
    fun `pages use api chapter2 before web reader`() = runBlocking {
        server.enqueue(jsonResponse(CHAPTER2_JSON))

        val pages = source.pages("haizeiwang/abc-123", dataSaver = false)

        assertEquals(
            listOf("https://img.example/1.webp", "https://img.example/2.webp"),
            pages.map { it.imageUrl },
        )
        assertEquals(listOf(0, 1), pages.map { it.index })
        assertEquals(1, server.requestCount)
        val request = server.takeRequest()
        assertEquals("/api/v3/comic/haizeiwang/chapter2/abc-123", request.requestUrl!!.encodedPath)
        assertEquals("1", request.requestUrl!!.queryParameter("platform"))
        assertEquals("1", request.getHeader("platform"))
        assertEquals("2026.10.16", request.getHeader("version"))
        assertDesktopUserAgent(request.getHeader("User-Agent"))
    }

    @Test
    fun `clearTransientCache drops cached detail`() = runBlocking {
        server.enqueue(jsonResponse(DETAIL_JSON))
        server.enqueue(jsonResponse(DETAIL_JSON))

        assertEquals("海贼王", source.manga("haizeiwang").title)
        assertEquals("海贼王", source.manga("haizeiwang").title)
        assertEquals(1, server.requestCount)

        source.clearTransientCache()
        assertEquals("海贼王", source.manga("haizeiwang").title)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `search fails over to second api endpoint and reset clears preference`() = runBlocking {
        val first = MockWebServer().apply { start() }
        val second = MockWebServer().apply { start() }
        try {
            val pooled = CopyMangaSource(
                client = testClient(),
                apiBaseUrls = listOf(
                    first.url("/api/v3").toString().trimEnd('/'),
                    second.url("/api/v3").toString().trimEnd('/'),
                ),
                webBaseUrls = listOf("https://web.test.invalid"),
            )
            first.enqueue(MockResponse().setResponseCode(500))
            second.enqueue(jsonResponse(SEARCH_JSON))

            val page = pooled.search(SearchFilters(query = "海贼"), limit = 30, offset = 0)
            assertEquals(listOf("haizeiwang"), page.items.map { it.id })
            assertEquals(1, first.requestCount)
            assertEquals(1, second.requestCount)
            assertEquals("/api/v3/search/comic", first.takeRequest().requestUrl!!.encodedPath)
            assertEquals("/api/v3/search/comic", second.takeRequest().requestUrl!!.encodedPath)

            // The working endpoint becomes sticky for subsequent requests.
            second.enqueue(jsonResponse(SEARCH_JSON))
            pooled.search(SearchFilters(query = "海贼"), limit = 30, offset = 0)
            assertEquals(1, first.requestCount)
            assertEquals(2, second.requestCount)
            assertEquals("/api/v3/search/comic", second.takeRequest().requestUrl!!.encodedPath)

            // Resetting network state clears the preference and returns to the primary host.
            pooled.resetNetworkState()
            first.enqueue(jsonResponse(SEARCH_JSON))
            second.enqueue(jsonResponse(SEARCH_JSON))
            pooled.search(SearchFilters(query = "海贼"), limit = 30, offset = 0)
            assertEquals(2, first.requestCount)
            assertEquals(2, second.requestCount)
            assertEquals("/api/v3/search/comic", first.takeRequest().requestUrl!!.encodedPath)
        } finally {
            first.shutdown()
            second.shutdown()
        }
    }

    @Test
    fun `pages fail over between api endpoints without touching web`() = runBlocking {
        val first = MockWebServer().apply { start() }
        val second = MockWebServer().apply { start() }
        val web = MockWebServer().apply { start() }
        try {
            val pooled = CopyMangaSource(
                client = testClient(),
                apiBaseUrls = listOf(
                    first.url("/api/v3").toString().trimEnd('/'),
                    second.url("/api/v3").toString().trimEnd('/'),
                ),
                webBaseUrls = listOf(web.url("").toString().trimEnd('/')),
            )
            first.enqueue(MockResponse().setResponseCode(500))
            second.enqueue(jsonResponse(CHAPTER2_JSON))

            val pages = pooled.pages("haizeiwang/abc-123", dataSaver = false)

            assertEquals(
                listOf("https://img.example/1.webp", "https://img.example/2.webp"),
                pages.map { it.imageUrl },
            )
            assertEquals(1, first.requestCount)
            assertEquals(1, second.requestCount)
            assertEquals(0, web.requestCount)
            assertEquals(
                "/api/v3/comic/haizeiwang/chapter2/abc-123",
                first.takeRequest().requestUrl!!.encodedPath,
            )
            assertEquals(
                "/api/v3/comic/haizeiwang/chapter2/abc-123",
                second.takeRequest().requestUrl!!.encodedPath,
            )
        } finally {
            first.shutdown()
            second.shutdown()
            web.shutdown()
        }
    }

    @Test
    fun `pages treat empty api payload as candidate failure`() = runBlocking {
        val first = MockWebServer().apply { start() }
        val second = MockWebServer().apply { start() }
        val web = MockWebServer().apply { start() }
        try {
            val pooled = CopyMangaSource(
                client = testClient(),
                apiBaseUrls = listOf(
                    first.url("/api/v3").toString().trimEnd('/'),
                    second.url("/api/v3").toString().trimEnd('/'),
                ),
                webBaseUrls = listOf(web.url("").toString().trimEnd('/')),
            )
            first.enqueue(jsonResponse(EMPTY_CHAPTER2_JSON))
            second.enqueue(jsonResponse(CHAPTER2_JSON))

            val pages = pooled.pages("haizeiwang/abc-123", dataSaver = false)

            assertEquals(
                listOf("https://img.example/1.webp", "https://img.example/2.webp"),
                pages.map { it.imageUrl },
            )
            assertEquals(1, first.requestCount)
            assertEquals(1, second.requestCount)
            assertEquals(0, web.requestCount)
        } finally {
            first.shutdown()
            second.shutdown()
            web.shutdown()
        }
    }

    @Test
    fun `pages report web error when api and web both fail`() = runBlocking {
        val api = MockWebServer().apply { start() }
        val web = MockWebServer().apply { start() }
        try {
            val pooled = CopyMangaSource(
                client = testClient(),
                apiBaseUrls = listOf(api.url("/api/v3").toString().trimEnd('/')),
                webBaseUrls = listOf(web.url("").toString().trimEnd('/')),
            )
            api.enqueue(MockResponse().setResponseCode(404))
            web.enqueue(MockResponse().setResponseCode(500))

            val error = runCatching {
                pooled.pages("haizeiwang/abc-123", dataSaver = false)
            }.exceptionOrNull()

            assertTrue("expected Http(500), was $error", error is SourceException.Http)
            assertEquals(500, (error as SourceException.Http).code)
        } finally {
            api.shutdown()
            web.shutdown()
        }
    }

    @Test
    fun `pages fall back to web reader when all api candidates fail`() = runBlocking {
        val first = MockWebServer().apply { start() }
        val second = MockWebServer().apply { start() }
        val web = MockWebServer().apply { start() }
        try {
            val pooled = CopyMangaSource(
                client = testClient(),
                apiBaseUrls = listOf(
                    first.url("/api/v3").toString().trimEnd('/'),
                    second.url("/api/v3").toString().trimEnd('/'),
                ),
                webBaseUrls = listOf(web.url("").toString().trimEnd('/')),
            )
            first.enqueue(MockResponse().setResponseCode(500))
            second.enqueue(MockResponse().setResponseCode(200).setBody(""))
            web.enqueue(htmlResponse(webReaderHtml("0123456789abcdef", "fedcba9876543210")))

            val pages = pooled.pages("haizeiwang/abc-123", dataSaver = false)

            assertEquals(
                listOf("https://img.example/1.webp", "https://img.example/2.webp"),
                pages.map { it.imageUrl },
            )
            assertEquals(1, first.requestCount)
            assertEquals(1, second.requestCount)
            assertEquals(1, web.requestCount)
            assertEquals(
                "/comic/haizeiwang/chapter/abc-123",
                web.takeRequest().requestUrl!!.encodedPath,
            )
        } finally {
            first.shutdown()
            second.shutdown()
            web.shutdown()
        }
    }

    @Test
    fun `speed endpoints include backup api and web candidates`() {
        val pooled = CopyMangaSource(
            client = OkHttpClient(),
            apiBaseUrls = listOf(
                "https://api-a.test/api/v3",
                "https://api-b.test/api/v3",
                "https://api-c.test/api/v3",
            ),
            webBaseUrls = listOf("https://web-a.test", "https://web-b.test"),
        )

        val endpoints = pooled.speedTestEndpoints()

        assertEquals(endpoints.size, endpoints.map { it.id }.toSet().size)
        assertEquals("https://web-a.test", pooled.websiteUrl)

        val apiEndpoints = endpoints.filter { it.id.startsWith("copymanga-comics-api") }
        assertEquals(
            listOf("copymanga-comics-api", "copymanga-comics-api-2", "copymanga-comics-api-3"),
            apiEndpoints.map { it.id },
        )
        assertEquals(
            listOf("作品列表 API", "作品列表 API（备用 1）", "作品列表 API（备用 2）"),
            apiEndpoints.map { it.name },
        )
        assertEquals(
            listOf(
                "https://api-a.test/api/v3/comics?ordering=-datetime_updated&limit=1&offset=0",
                "https://api-b.test/api/v3/comics?ordering=-datetime_updated&limit=1&offset=0",
                "https://api-c.test/api/v3/comics?ordering=-datetime_updated&limit=1&offset=0",
            ),
            apiEndpoints.map { it.url },
        )
        apiEndpoints.forEach {
            assertEquals(SourceEndpointKind.API, it.kind)
            assertEquals("application/json", it.headers["Accept"])
            assertEquals("1", it.headers["platform"])
            assertEquals("2026.10.16", it.headers["version"])
            assertTrue(it.headers.containsKey("Accept-Language"))
        }

        val webEndpoints = endpoints.filter { it.id.startsWith("copymanga-website") }
        assertEquals(
            listOf("copymanga-website", "copymanga-website-2"),
            webEndpoints.map { it.id },
        )
        assertEquals(
            listOf("网站首页", "网站首页（备用 1）"),
            webEndpoints.map { it.name },
        )
        assertEquals(
            listOf("https://web-a.test/", "https://web-b.test/"),
            webEndpoints.map { it.url },
        )
        webEndpoints.forEach {
            assertEquals(SourceEndpointKind.API, it.kind)
            assertTrue(it.headers.getValue("Accept").startsWith("text/html"))
        }

        val image = endpoints.single { it.kind == SourceEndpointKind.IMAGE }
        assertEquals("copymanga-cover-cdn", image.id)
        assertEquals("https://sh.mangafunb.fun/", image.url)
    }

    @Test
    fun `default speed endpoints cover all api and web candidates`() {
        val defaultSource = CopyMangaSource(client = OkHttpClient())

        val endpoints = defaultSource.speedTestEndpoints()

        assertEquals(endpoints.size, endpoints.map { it.id }.toSet().size)
        assertEquals(
            CopyMangaSource.DEFAULT_API_BASE_URLS.map {
                "$it/comics?ordering=-datetime_updated&limit=1&offset=0"
            },
            endpoints.filter { it.id.startsWith("copymanga-comics-api") }.map { it.url },
        )
        assertEquals(
            CopyMangaSource.DEFAULT_WEB_BASE_URLS.map { "$it/" },
            endpoints.filter { it.id.startsWith("copymanga-website") }.map { it.url },
        )
        assertEquals("https://www.copy4000.com", defaultSource.websiteUrl)
        assertEquals(10, endpoints.size)
    }

    @Test
    fun `cancelling in-flight request is prompt`() = runBlocking {
        val started = CompletableDeferred<Unit>()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                started.complete(Unit)
                return jsonResponse(SEARCH_JSON).setBodyDelay(2, TimeUnit.SECONDS)
            }
        }
        val job = async(Dispatchers.Default) {
            source.search(SearchFilters(query = "海贼"), limit = 30, offset = 0)
        }
        withTimeout(5_000L) { started.await() }
        delay(100L)

        val cancelStartedAt = System.nanoTime()
        job.cancelAndJoin()
        val elapsedMs = (System.nanoTime() - cancelStartedAt) / 1_000_000L

        assertTrue("cancellation should be prompt, took ${elapsedMs}ms", elapsedMs < 1_000L)
    }

    private fun assertDesktopUserAgent(userAgent: String?) {
        assertTrue(
            "expected desktop UA, was $userAgent",
            userAgent.orEmpty().startsWith("Mozilla/5.0 (Windows NT 10.0; Win64; x64)"),
        )
        assertTrue("app/mobile UA must not be sent", !userAgent.orEmpty().contains("Android"))
    }

    private fun jsonResponse(body: String): MockResponse = MockResponse()
        .setResponseCode(200)
        .setHeader("Content-Type", "application/json")
        .setBody(body)

    private fun htmlResponse(body: String): MockResponse = MockResponse()
        .setResponseCode(200)
        .setHeader("Content-Type", "text/html")
        .setBody(body)

    private fun webReaderHtml(key: String, iv: String): String {
        val plain = """[{"url":"https://img.example/1.webp"},{"url":"https://img.example/2.webp"}]"""
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(key.toByteArray(), "AES"),
            IvParameterSpec(iv.toByteArray()),
        )
        val encrypted = cipher.doFinal(plain.toByteArray())
        val contentKey = iv + encrypted.joinToString("") { "%02x".format(it.toInt() and 0xff) }
        return "<html><script>var cct = '$key'; var contentKey = '$contentKey';</script></html>"
    }

    private companion object {
        val SEARCH_JSON = """
            {
              "code": 200,
              "message": "ok",
              "results": {
                "list": [
                  {
                    "name": "海贼王",
                    "path_word": "haizeiwang",
                    "cover": "https://sh.mangafunb.fun/h/haizeiwang/cover/1.jpg.328x422.jpg",
                    "author": [{"name": "尾田荣一郎"}],
                    "theme": [{"name": "冒险"}],
                    "status": {"value": 0, "display": "连载中"}
                  }
                ],
                "total": 1,
                "offset": 0
              }
            }
        """.trimIndent()

        val DETAIL_JSON = """
            {
              "code": 200,
              "results": {
                "comic": {
                  "name": "海贼王",
                  "path_word": "haizeiwang",
                  "cover": "https://sh.mangafunb.fun/h/haizeiwang/cover/1.jpg.328x422.jpg",
                  "author": [{"name": "尾田荣一郎"}],
                  "theme": [{"name": "冒险"}],
                  "brief": "一段海上冒险",
                  "status": {"value": 0, "display": "连载中"}
                },
                "groups": {
                  "default": {"path_word": "default", "name": "默认"}
                }
              }
            }
        """.trimIndent()

        val CHAPTERS_JSON = """
            {
              "code": 200,
              "results": {
                "list": [
                  {
                    "uuid": "abc-123",
                    "name": "第12话 决战",
                    "comic_path_word": "haizeiwang",
                    "datetime_created": "2024-01-02"
                  }
                ],
                "total": 1,
                "limit": 500,
                "offset": 0
              }
            }
        """.trimIndent()

        val EMPTY_CHAPTER2_JSON = """
            {
              "code": 200,
              "results": {
                "chapter": {
                  "contents": []
                }
              }
            }
        """.trimIndent()

        val CHAPTER2_JSON = """
            {
              "code": 200,
              "results": {
                "chapter": {
                  "contents": [
                    {"url": "https://img.example/2.webp"},
                    {"url": "https://img.example/1.webp"}
                  ],
                  "words": [1, 0]
                }
              }
            }
        """.trimIndent()
    }
}
