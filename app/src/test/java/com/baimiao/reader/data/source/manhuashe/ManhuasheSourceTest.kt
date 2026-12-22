package com.baimiao.reader.data.source.manhuashe

import com.baimiao.reader.core.model.SearchFilters
import com.baimiao.reader.core.model.SourceEndpointKind
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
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

class ManhuasheSourceTest {
    private lateinit var server: MockWebServer
    private lateinit var source: ManhuasheSource

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        source = ManhuasheSource(
            client = OkHttpClient.Builder()
                .callTimeout(5, TimeUnit.SECONDS)
                .build(),
            baseUrl = server.url("/").toString().trimEnd('/'),
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `search uses the path search endpoint and maps cards`() = runBlocking {
        server.enqueue(htmlResponse(CARDS_HTML))

        val page = source.search(
            filters = SearchFilters(query = "半夜"),
            limit = 20,
            offset = 0,
        )
        val request = server.takeRequest()

        assertEquals("/search/%E5%8D%8A%E5%A4%9C", request.requestUrl!!.encodedPath)
        assertEquals(listOf("42"), page.items.map { it.id })
        assertEquals(false, page.hasMore)
    }

    @Test
    fun `chapters and pages use comic and chapter ids`() = runBlocking {
        server.enqueue(htmlResponse(DETAIL_HTML))

        val chapters = source.chapters(mangaId = "42", offset = 0, limit = 1)
        val detailRequest = server.takeRequest()

        assertEquals("/comic_42.html", detailRequest.requestUrl!!.encodedPath)
        assertEquals(listOf("42_100"), chapters.items.map { it.id })
        assertTrue(chapters.hasMore)
        assertEquals(2, chapters.total)

        server.enqueue(htmlResponse(PAGES_HTML))
        val pages = source.pages("42_100", dataSaver = false)
        val readerRequest = server.takeRequest()

        assertEquals("/chapter_42_100.html", readerRequest.requestUrl!!.encodedPath)
        assertEquals(
            listOf("https://manhua.5um.net/a/1.webp", "https://manhua.5um.net/a/2.webp"),
            pages.map { it.imageUrl },
        )
    }

    @Test
    fun `clearTransientCache clears detail page and tag caches`() = runBlocking {
        server.enqueue(htmlResponse(DETAIL_HTML))
        server.enqueue(htmlResponse(DETAIL_HTML))
        server.enqueue(htmlResponse(TAGS_HTML))
        server.enqueue(htmlResponse(TAGS_HTML))

        source.manga("42")
        source.manga("42")
        assertEquals(1, server.requestCount)

        source.clearTransientCache()
        source.manga("42")
        assertEquals(2, server.requestCount)

        val firstTags = source.tags()
        assertEquals(firstTags, source.tags())
        assertEquals(3, server.requestCount)

        source.clearTransientCache()
        assertEquals(firstTags, source.tags())
        assertEquals(4, server.requestCount)
    }

    @Test
    fun `clearTransientCache prevents stale in-flight detail from being cached`() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val requests = AtomicInteger(0)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                if (requests.incrementAndGet() == 1) {
                    started.complete(Unit)
                    htmlResponse(DETAIL_HTML).setBodyDelay(500, TimeUnit.MILLISECONDS)
                } else {
                    htmlResponse(DETAIL_HTML)
                }
        }

        val first = async(Dispatchers.Default) { source.manga("42") }
        withTimeout(5_000L) { started.await() }
        source.clearTransientCache()
        assertEquals("星海", first.await().title)

        source.manga("42")
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `clearTransientCache prevents stale in-flight tags from being cached`() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val requests = AtomicInteger(0)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                if (requests.incrementAndGet() == 1) {
                    started.complete(Unit)
                    htmlResponse(TAGS_HTML).setBodyDelay(500, TimeUnit.MILLISECONDS)
                } else {
                    htmlResponse(TAGS_HTML)
                }
        }

        val first = async(Dispatchers.Default) { source.tags() }
        withTimeout(5_000L) { started.await() }
        source.clearTransientCache()
        assertEquals(2, first.await().size)

        source.tags()
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `cancelling in-flight request is prompt`() = runBlocking {
        val started = CompletableDeferred<Unit>()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                started.complete(Unit)
                return htmlResponse(CARDS_HTML).setBodyDelay(2, TimeUnit.SECONDS)
            }
        }
        val job = async(Dispatchers.Default) {
            source.search(SearchFilters(query = "半夜"), limit = 20, offset = 0)
        }
        withTimeout(5_000L) { started.await() }
        delay(100L)

        val cancelStartedAt = System.nanoTime()
        job.cancelAndJoin()
        val elapsedMs = (System.nanoTime() - cancelStartedAt) / 1_000_000L

        assertTrue("cancellation should be prompt, took ${elapsedMs}ms", elapsedMs < 1_000L)
    }

    @Test
    fun `popular fails over to backup endpoint and reset retries primary`() = runBlocking {
        val primary = MockWebServer()
        val backup = MockWebServer()
        primary.start()
        backup.start()
        try {
            primary.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse =
                    MockResponse().setResponseCode(500)
            }
            backup.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse =
                    htmlResponse(CARDS_HTML)
            }
            val primaryBase = primary.url("/").toString().trimEnd('/')
            val backupBase = backup.url("/").toString().trimEnd('/')
            val resilient = ManhuasheSource(
                client = OkHttpClient.Builder()
                    .callTimeout(5, TimeUnit.SECONDS)
                    .build(),
                baseUrls = listOf(primaryBase, backupBase),
            )

            val popular = resilient.popular(limit = 20, offset = 0)

            assertEquals(listOf("42"), popular.items.map { it.id })
            assertEquals(1, primary.requestCount)
            assertEquals(1, backup.requestCount)
            assertEquals("/category/", primary.takeRequest().requestUrl!!.encodedPath)
            assertEquals("/category/", backup.takeRequest().requestUrl!!.encodedPath)

            resilient.latest(limit = 20, offset = 0)

            assertEquals(1, primary.requestCount)
            assertEquals(2, backup.requestCount)
            assertEquals("/custom/new", backup.takeRequest().requestUrl!!.encodedPath)

            resilient.resetNetworkState()
            resilient.clearTransientCache()
            resilient.latest(limit = 20, offset = 0)

            assertEquals(2, primary.requestCount)
            assertEquals(3, backup.requestCount)
            val retried = primary.takeRequest()
            assertEquals("/custom/new", retried.requestUrl!!.encodedPath)
            assertEquals("$primaryBase/", retried.getHeader("Referer"))
        } finally {
            primary.shutdown()
            backup.shutdown()
        }
    }

    @Test
    fun `non-content html fails over and resolves relative assets against backup`() = runBlocking {
        val primary = MockWebServer()
        val backup = MockWebServer()
        primary.start()
        backup.start()
        try {
            primary.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse =
                    htmlResponse("<html><body>maintenance</body></html>")
            }
            backup.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse =
                    when (request.requestUrl?.encodedPath) {
                        "/comic_42.html" -> htmlResponse(
                            """
                            <div class="comic-cover-large"><img src="/cover/42.webp"></div>
                            <div class="comic-main-info">
                              <h1>星海</h1>
                              <div class="chapter-list">
                                <div class="chapter-item"><a href="/chapter_42_100.html" title="1 启程">1 启程</a></div>
                              </div>
                            </div>
                            """.trimIndent(),
                        )
                        "/chapter_42_100.html" -> htmlResponse(PAGES_HTML)
                        else -> htmlResponse(CARDS_HTML)
                    }
            }
            val primaryBase = primary.url("/").toString().trimEnd('/')
            val backupBase = backup.url("/").toString().trimEnd('/')
            val resilient = ManhuasheSource(
                client = OkHttpClient.Builder().callTimeout(5, TimeUnit.SECONDS).build(),
                baseUrls = listOf(primaryBase, backupBase),
            )

            val manga = resilient.manga("42")
            assertEquals("星海", manga.title)
            assertEquals("$backupBase/cover/42.webp", manga.coverUrl)

            resilient.resetNetworkState()
            val pages = resilient.pages("42_100", dataSaver = false)
            assertEquals(
                listOf("https://manhua.5um.net/a/1.webp", "https://manhua.5um.net/a/2.webp"),
                pages.map { it.imageUrl },
            )

            resilient.resetNetworkState()
            val latest = resilient.latest(limit = 20, offset = 0)
            assertEquals(listOf("42"), latest.items.map { it.id })

            assertEquals(3, primary.requestCount)
            assertEquals(3, backup.requestCount)
            assertEquals(
                listOf("/comic_42.html", "/chapter_42_100.html", "/custom/new"),
                (1..3).map { primary.takeRequest().requestUrl!!.encodedPath },
            )
            assertEquals(
                listOf("/comic_42.html", "/chapter_42_100.html", "/custom/new"),
                (1..3).map { backup.takeRequest().requestUrl!!.encodedPath },
            )
        } finally {
            primary.shutdown()
            backup.shutdown()
        }
    }

    @Test
    fun `speedTestEndpoints includes backup candidate probes with unique ids and headers`() {
        val resilient = ManhuasheSource(
            client = OkHttpClient(),
            baseUrls = listOf("https://a.invalid", "https://b.invalid"),
        )

        val probes = resilient.speedTestEndpoints()
        val api = probes.filter { it.kind == SourceEndpointKind.API }
        val images = probes.filter { it.kind == SourceEndpointKind.IMAGE }

        assertEquals("https://a.invalid", resilient.websiteUrl)
        assertEquals(8, probes.size)
        assertEquals(probes.size, probes.map { it.id }.toSet().size)
        assertEquals(
            listOf(
                "https://a.invalid/category/",
                "https://a.invalid/custom/new",
                "https://a.invalid/",
                "https://b.invalid/category/",
                "https://b.invalid/custom/new",
                "https://b.invalid/",
            ),
            api.map { it.url },
        )
        assertEquals(
            listOf(
                "manhuashe-category-api",
                "manhuashe-new-api",
                "manhuashe-website",
                "manhuashe-category-api-2",
                "manhuashe-new-api-2",
                "manhuashe-website-2",
            ),
            api.map { it.id },
        )
        assertEquals(
            listOf(
                "分类列表 API",
                "新作 API",
                "网站首页",
                "分类列表 API（备用 1）",
                "新作 API（备用 1）",
                "网站首页（备用 1）",
            ),
            api.map { it.name },
        )
        api.take(3).forEach {
            assertEquals("https://a.invalid/", it.headers["Referer"])
            assertEquals("zh-CN,zh;q=0.9", it.headers["Accept-Language"])
        }
        api.drop(3).forEach {
            assertEquals("https://b.invalid/", it.headers["Referer"])
            assertEquals("zh-CN,zh;q=0.9", it.headers["Accept-Language"])
        }
        assertEquals(
            listOf("https://comic.5um.net/", "https://manhua.5um.net/"),
            images.map { it.url },
        )
        images.forEach {
            assertEquals("https://a.invalid/", it.headers["Referer"])
        }
    }

    private fun htmlResponse(body: String): MockResponse = MockResponse()
        .setResponseCode(200)
        .setHeader("Content-Type", "text/html; charset=utf-8")
        .setBody(body)

    private companion object {
        val CARDS_HTML = """
            <div class="comic-item">
              <a href="/comic_42.html" class="comic-cover"><img src="/cover.jpg"></a>
              <h3><a href="/comic_42.html" title="星海">星海</a></h3>
            </div>
        """.trimIndent()

        val DETAIL_HTML = """
            <div class="comic-main-info">
              <h1>星海</h1>
              <div class="comic-tags"><span class="tag">奇幻</span><span class="tag">连载中</span></div>
              <div class="chapter-list">
                <div class="chapter-item"><a href="/chapter_42_100.html" title="1 启程">1 启程</a></div>
                <div class="chapter-item"><a href="/chapter_42_101.html" title="第2话 夜航">第2话 夜航</a></div>
              </div>
            </div>
        """.trimIndent()

        val PAGES_HTML = """
            <div class="comic-content">
              <img src="https://manhua.5um.net/a/1.webp" class="comic-image">
              <img data-src="https://manhua.5um.net/a/2.webp" class="comic-image">
            </div>
        """.trimIndent()

        val TAGS_HTML = """
            <div>
              <a href="/category/tags/1">奇幻</a>
              <a href="/category/tags/2">冒险</a>
            </div>
        """.trimIndent()
    }
}
