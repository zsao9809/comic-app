package com.baimiao.reader.data.source.mangadex

import com.baimiao.reader.core.model.MangaSort
import com.baimiao.reader.core.model.PublicationStatus
import com.baimiao.reader.core.model.SearchFilters
import com.baimiao.reader.core.model.SourceException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class MangaDexSourceTest {
    private lateinit var server: MockWebServer
    private lateinit var source: MangaDexSource

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val client = OkHttpClient.Builder()
            .callTimeout(5, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                chain.proceed(
                    chain.request().newBuilder()
                        .header("User-Agent", "Baimiao-Test/1.0")
                        .build(),
                )
            }
            .build()
        source = MangaDexSource(
            api = MangaDexApiFactory.create(client, server.url("/").toString()),
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun fixture(name: String): String =
        checkNotNull(javaClass.classLoader?.getResource("fixtures/mangadex/$name")).readText()

    @Test
    fun `popular sends Chinese safe and popular query and maps page`() = runTest {
        server.enqueue(jsonResponse(fixture("manga_list_zh.json")))

        val page = source.popular(limit = 2, offset = 0)
        val request = server.takeRequest()
        val url = request.requestUrl!!

        assertEquals("/manga", url.encodedPath)
        assertEquals("2", url.queryParameter("limit"))
        assertEquals("0", url.queryParameter("offset"))
        assertEquals("desc", url.queryParameter("order[followedCount]"))
        assertEquals(listOf("safe"), url.queryParameterValues("contentRating[]"))
        assertEquals(listOf("zh", "zh-hk"), url.queryParameterValues("availableTranslatedLanguage[]"))
        assertEquals("Baimiao-Test/1.0", request.getHeader("User-Agent"))
        assertEquals(2, page.items.size)
        assertEquals(42, page.total)
        assertTrue(page.hasMore)
        assertEquals("山月记", page.items.first().title)
    }

    @Test
    fun `search applies title tags statuses and requested sort`() = runTest {
        server.enqueue(jsonResponse(fixture("manga_list_zh.json")))

        source.search(
            filters = SearchFilters(
                query = " 山月 ",
                tagIds = setOf("tag-fantasy"),
                statuses = setOf(PublicationStatus.ONGOING),
                sort = MangaSort.RELEVANCE,
            ),
            limit = 20,
            offset = 0,
        )
        val url = server.takeRequest().requestUrl!!

        assertEquals("山月", url.queryParameter("title"))
        assertEquals("tag-fantasy", url.queryParameter("includedTags[]"))
        assertEquals("AND", url.queryParameter("includedTagsMode"))
        assertEquals("ongoing", url.queryParameter("status[]"))
        assertEquals("desc", url.queryParameter("order[relevance]"))
    }

    @Test
    fun `chapters filter external and empty page chapters`() = runTest {
        server.enqueue(jsonResponse(fixture("chapter_feed_zh.json")))

        val page = source.chapters("manga-1", offset = 0, limit = 20)
        val url = server.takeRequest().requestUrl!!

        assertEquals(3, page.items.size)
        assertEquals(4, page.total)
        assertEquals("0", url.queryParameter("includeExternalUrl"))
        assertEquals("0", url.queryParameter("includeEmptyPages"))
        assertEquals("0", url.queryParameter("includeUnavailable"))
        assertEquals(
            listOf("zh", "zh-hk"),
            url.queryParameterValues("translatedLanguage[]"),
        )
        assertTrue(page.items.none { it.externalUrl != null })
    }

    @Test
    fun `at home builds data saver urls and preserves base path`() = runTest {
        server.enqueue(jsonResponse(fixture("at_home.json")))

        val pages = source.pages("chapter-1", dataSaver = true)
        val url = server.takeRequest().requestUrl!!

        assertEquals("/at-home/server/chapter-1", url.encodedPath)
        assertEquals(2, pages.size)
        assertEquals(
            "https://cdn.example.invalid/temporary-token/data-saver/redactedhash/1-redacted-saver.jpg",
            pages.first().imageUrl,
        )
        assertEquals(0, pages.first().index)
    }

    @Test
    fun `empty data saver list falls back to original images`() = runTest {
        server.enqueue(
            jsonResponse(
                """{"result":"ok","baseUrl":"https://cdn.example.invalid/token/","chapter":{"hash":"h","data":["a.jpg"],"dataSaver":[]}}""",
            ),
        )

        val pages = source.pages("chapter-1", dataSaver = true)

        assertEquals(
            "https://cdn.example.invalid/token/data/h/a.jpg",
            pages.single().imageUrl,
        )
    }

    @Test
    fun `empty at home chapter maps to not found`() = runTest {
        server.enqueue(
            jsonResponse(
                """{"result":"ok","baseUrl":"https://cdn.example.invalid","chapter":{"hash":"","data":[],"dataSaver":[]}}""",
            ),
        )

        val error = runCatching { source.pages("chapter-1", false) }.exceptionOrNull()

        assertTrue(error is SourceException.NotFound)
    }

    @Test
    fun `rate limit response surfaces retry after seconds`() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(429)
                .setHeader("Retry-After", "12")
                .setHeader("Content-Type", "application/json")
                .setBody("""{"result":"error"}"""),
        )

        val error = runCatching { source.popular(20, 0) }.exceptionOrNull()

        assertTrue(error is SourceException.RateLimited)
        assertEquals(12L, (error as SourceException.RateLimited).retryAfterSeconds)
    }

    @Test
    fun `404 maps to not found`() = runTest {
        server.enqueue(MockResponse().setResponseCode(404).setBody("{}"))

        val error = runCatching { source.manga("missing") }.exceptionOrNull()

        assertTrue(error is SourceException.NotFound)
    }

    @Test
    fun `server error maps to http source error`() = runTest {
        server.enqueue(MockResponse().setResponseCode(503).setBody("{}"))

        val error = runCatching { source.popular(20, 0) }.exceptionOrNull()

        assertTrue(error is SourceException.Http)
        assertEquals(503, (error as SourceException.Http).code)
        assertTrue(error.isRetryable)
    }

    @Test
    fun `malformed body maps to parse error`() = runTest {
        server.enqueue(jsonResponse("""{"result":"ok","data":"not-an-array"}"""))

        val error = runCatching { source.popular(20, 0) }.exceptionOrNull()

        assertNotNull(error)
        assertTrue(error is SourceException.Parse || error is SourceException.Unknown)
    }

    @Test
    fun `tags are cached after first successful request`() = runTest {
        server.enqueue(
            jsonResponse(
                """{"result":"ok","response":"collection","data":[{"id":"tag-1","type":"tag","attributes":{"name":{"en":"Action"},"description":{},"group":"genre"}}]}""",
            ),
        )

        val first = source.tags()
        val second = source.tags()

        assertEquals(1, server.requestCount)
        assertEquals("动作", first.single().name)
        assertEquals(first, second)
    }

    @Test
    fun `clearTransientCache allows tags to be fetched again`() = runTest {
        val body =
            """{"result":"ok","response":"collection","data":[{"id":"tag-1","type":"tag","attributes":{"name":{"en":"Action"},"description":{},"group":"genre"}}]}"""
        server.enqueue(jsonResponse(body))
        server.enqueue(jsonResponse(body))

        source.tags()
        source.tags()
        assertEquals(1, server.requestCount)

        source.clearTransientCache()
        source.tags()
        assertEquals(2, server.requestCount)
    }

    private fun jsonResponse(body: String): MockResponse = MockResponse()
        .setResponseCode(200)
        .setHeader("Content-Type", "application/json")
        .setBody(body)
}
