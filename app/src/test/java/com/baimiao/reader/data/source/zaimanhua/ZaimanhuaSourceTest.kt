package com.baimiao.reader.data.source.zaimanhua

import com.baimiao.reader.core.model.SearchFilters
import com.baimiao.reader.core.model.SourceEndpointKind
import com.baimiao.reader.data.source.EndpointPreferenceStore
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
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

class ZaimanhuaSourceTest {
    private lateinit var server: MockWebServer
    private lateinit var source: ZaimanhuaSource

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        source = ZaimanhuaSource(
            client = OkHttpClient.Builder()
                .callTimeout(5, TimeUnit.SECONDS)
                .build(),
            baseUrl = server.url("/app/v1").toString().trimEnd('/'),
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `search uses the current catalog api instead of the legacy search index`() = runBlocking {
        server.enqueue(jsonResponse(SEARCH_JSON))

        val page = source.search(
            filters = SearchFilters(query = "星海"),
            limit = 20,
            offset = 0,
        )
        val request = server.takeRequest()

        assertEquals("/api/v1/comic2/search", request.requestUrl!!.encodedPath)
        assertEquals("星海", request.requestUrl!!.queryParameter("keyword"))
        assertEquals("1", request.requestUrl!!.queryParameter("page"))
        assertEquals("20", request.requestUrl!!.queryParameter("size"))
        assertEquals(listOf("42"), page.items.map { it.id })
        assertEquals(false, page.hasMore)
    }

    @Test
    fun `chapters and pages use normalized ids`() = runBlocking {
        server.enqueue(jsonResponse(DETAIL_JSON))

        val chapters = source.chapters(mangaId = "42", offset = 0, limit = 1)
        val detailRequest = server.takeRequest()

        assertEquals("/app/v1/comic/detail/42", detailRequest.requestUrl!!.encodedPath)
        assertEquals(listOf("42:101"), chapters.items.map { it.id })
        assertTrue(chapters.hasMore)
        assertEquals(2, chapters.total)

        server.enqueue(jsonResponse(PAGES_JSON))
        val pages = source.pages("42:101", dataSaver = false)
        val readerRequest = server.takeRequest()

        assertEquals("/app/v1/comic/chapter/42/101", readerRequest.requestUrl!!.encodedPath)
        assertEquals(
            listOf("https://images.zaimanhua.com/hd/1.jpg", "https://images.zaimanhua.com/hd/2.jpg"),
            pages.map { it.imageUrl },
        )
    }

    @Test
    fun `concurrent detail requests share a single fetch`() = runBlocking {
        server.enqueue(jsonResponse(DETAIL_JSON))

        coroutineScope {
            listOf(
                async { source.manga("42") },
                async { source.chapters(mangaId = "42", offset = 0, limit = 10) },
            ).awaitAll()
        }

        assertEquals(1, server.requestCount)
    }

    @Test
    fun `clearTransientCache drops cached detail`() = runBlocking {
        server.enqueue(jsonResponse(DETAIL_JSON))
        server.enqueue(jsonResponse(DETAIL_JSON))

        source.manga("42")
        source.manga("42")
        assertEquals(1, server.requestCount)

        source.clearTransientCache()
        source.manga("42")
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `clearTransientCache prevents stale in-flight detail from being cached`() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val requests = AtomicInteger(0)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                if (requests.incrementAndGet() == 1) {
                    started.complete(Unit)
                    jsonResponse(DETAIL_JSON).setBodyDelay(500, TimeUnit.MILLISECONDS)
                } else {
                    jsonResponse(DETAIL_JSON)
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
    fun `cancelling in-flight request is prompt`() = runBlocking {
        val started = CompletableDeferred<Unit>()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                started.complete(Unit)
                return jsonResponse(SEARCH_JSON).setBodyDelay(2, TimeUnit.SECONDS)
            }
        }
        val job = async(Dispatchers.Default) {
            source.search(SearchFilters(query = "星海"), limit = 20, offset = 0)
        }
        withTimeout(5_000L) { started.await() }
        delay(100L)

        val cancelStartedAt = System.nanoTime()
        job.cancelAndJoin()
        val elapsedMs = (System.nanoTime() - cancelStartedAt) / 1_000_000L

        assertTrue("cancellation should be prompt, took ${elapsedMs}ms", elapsedMs < 1_000L)
    }

    @Test
    fun `search past the last page maps null comic list to an empty page`() = runBlocking {
        server.enqueue(
            jsonResponse(
                """{"errno":0,"errmsg":"","data":{"comicList":null,"totalNum":19}}""",
            ),
        )

        val page = source.search(SearchFilters(query = "恋爱"), limit = 20, offset = 20)
        val request = server.takeRequest()

        assertEquals("/api/v1/comic2/search", request.requestUrl!!.encodedPath)
        assertEquals("2", request.requestUrl!!.queryParameter("page"))
        assertEquals(emptyList<String>(), page.items.map { it.id })
        assertEquals(false, page.hasMore)
    }

    @Test
    fun `search fails over on invalid json and reset clears sticky preference`() = runBlocking {
        val primary = MockWebServer()
        val backup = MockWebServer()
        primary.start()
        backup.start()
        try {
            val primaryPaths = CopyOnWriteArrayList<String>()
            val backupPaths = CopyOnWriteArrayList<String>()
            val primaryHealthy = AtomicBoolean(false)
            primary.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    primaryPaths += request.requestUrl!!.encodedPath
                    return if (primaryHealthy.get()) {
                        jsonResponse(SEARCH_JSON)
                    } else {
                        MockResponse()
                            .setResponseCode(200)
                            .setHeader("Content-Type", "text/html")
                            .setBody("<html>not json</html>")
                    }
                }
            }
            backup.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    backupPaths += request.requestUrl!!.encodedPath
                    return jsonResponse(SEARCH_JSON)
                }
            }
            val source = ZaimanhuaSource(
                client = OkHttpClient.Builder().callTimeout(5, TimeUnit.SECONDS).build(),
                baseUrls = listOf(
                    primary.url("/app/v1").toString().trimEnd('/'),
                    backup.url("/app/v1").toString().trimEnd('/'),
                ),
            )
            assertTrue(source.supportsNetworkReset)

            val first = source.search(SearchFilters(query = "星海"), limit = 20, offset = 0)
            assertEquals(listOf("42"), first.items.map { it.id })
            assertEquals(listOf("/api/v1/comic2/search"), primaryPaths)
            assertEquals(listOf("/api/v1/comic2/search"), backupPaths)

            primaryHealthy.set(true)
            val second = source.search(SearchFilters(query = "星海"), limit = 20, offset = 0)
            assertEquals(listOf("42"), second.items.map { it.id })
            assertEquals(listOf("/api/v1/comic2/search"), primaryPaths)
            assertEquals(listOf("/api/v1/comic2/search", "/api/v1/comic2/search"), backupPaths)

            source.resetNetworkState()
            val third = source.search(SearchFilters(query = "星海"), limit = 20, offset = 0)
            assertEquals(listOf("42"), third.items.map { it.id })
            assertEquals(listOf("/api/v1/comic2/search", "/api/v1/comic2/search"), primaryPaths)
            assertEquals(listOf("/api/v1/comic2/search", "/api/v1/comic2/search"), backupPaths)
        } finally {
            primary.shutdown()
            backup.shutdown()
        }
    }

    @Test
    fun `detail fails over on server error and stays on backup`() = runBlocking {
        val primary = MockWebServer()
        val backup = MockWebServer()
        primary.start()
        backup.start()
        try {
            val primaryPaths = CopyOnWriteArrayList<String>()
            val backupPaths = CopyOnWriteArrayList<String>()
            primary.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    primaryPaths += request.requestUrl!!.encodedPath
                    return MockResponse().setResponseCode(500)
                }
            }
            backup.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    backupPaths += request.requestUrl!!.encodedPath
                    return jsonResponse(DETAIL_JSON)
                }
            }
            val source = ZaimanhuaSource(
                client = OkHttpClient.Builder().callTimeout(5, TimeUnit.SECONDS).build(),
                baseUrls = listOf(
                    primary.url("/app/v1").toString().trimEnd('/'),
                    backup.url("/app/v1").toString().trimEnd('/'),
                ),
            )

            val chapters = source.chapters(mangaId = "42", offset = 0, limit = 10)
            assertEquals(listOf("42:101", "42:100"), chapters.items.map { it.id })
            assertEquals(2, chapters.total)
            assertEquals(listOf("/app/v1/comic/detail/42"), primaryPaths)
            assertEquals(listOf("/app/v1/comic/detail/42"), backupPaths)

            val manga = source.manga("43")
            assertEquals("43", manga.id)
            assertEquals(listOf("/app/v1/comic/detail/42"), primaryPaths)
            assertEquals(
                listOf("/app/v1/comic/detail/42", "/app/v1/comic/detail/43"),
                backupPaths,
            )
        } finally {
            primary.shutdown()
            backup.shutdown()
        }
    }

    @Test
    fun `detail retries once after transient failure`() = runBlocking {
        val requests = AtomicInteger(0)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                if (requests.incrementAndGet() == 1) {
                    MockResponse().setResponseCode(500)
                } else {
                    jsonResponse(DETAIL_JSON)
                }
        }

        val chapters = source.chapters(mangaId = "42", offset = 0, limit = 10)

        assertEquals(listOf("42:101", "42:100"), chapters.items.map { it.id })
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `preferred backup persists through store and reset clears it`() = runBlocking {
        val primary = MockWebServer()
        val backup = MockWebServer()
        primary.start()
        backup.start()
        try {
            val primaryPaths = CopyOnWriteArrayList<String>()
            val backupPaths = CopyOnWriteArrayList<String>()
            val primaryFails = AtomicBoolean(true)
            primary.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    primaryPaths += request.requestUrl!!.encodedPath
                    return if (primaryFails.get()) {
                        MockResponse().setResponseCode(500)
                    } else {
                        jsonResponse(DETAIL_JSON)
                    }
                }
            }
            backup.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    backupPaths += request.requestUrl!!.encodedPath
                    return jsonResponse(DETAIL_JSON)
                }
            }
            val store = RecordingEndpointStore()
            val baseUrls = listOf(
                primary.url("/app/v1").toString().trimEnd('/'),
                backup.url("/app/v1").toString().trimEnd('/'),
            )
            val client = OkHttpClient.Builder().callTimeout(5, TimeUnit.SECONDS).build()

            val first = ZaimanhuaSource(client = client, baseUrls = baseUrls, endpointStore = store)
            assertEquals("星海", first.manga("42").title)
            assertEquals(listOf("/app/v1/comic/detail/42"), primaryPaths)
            assertEquals(listOf("/app/v1/comic/detail/42"), backupPaths)
            assertTrue(store.values.isNotEmpty())

            primaryFails.set(false)
            val second = ZaimanhuaSource(client = client, baseUrls = baseUrls, endpointStore = store)
            assertEquals("星海", second.manga("43").title)
            assertEquals(listOf("/app/v1/comic/detail/42"), primaryPaths)
            assertEquals(
                listOf("/app/v1/comic/detail/42", "/app/v1/comic/detail/43"),
                backupPaths,
            )

            second.resetNetworkState()
            assertTrue(store.values.isEmpty())
            val third = ZaimanhuaSource(client = client, baseUrls = baseUrls, endpointStore = store)
            assertEquals("星海", third.manga("44").title)
            assertEquals(
                listOf("/app/v1/comic/detail/42", "/app/v1/comic/detail/44"),
                primaryPaths,
            )
            assertEquals(
                listOf("/app/v1/comic/detail/42", "/app/v1/comic/detail/43"),
                backupPaths,
            )
        } finally {
            primary.shutdown()
            backup.shutdown()
        }
    }

    @Test
    fun `speed test endpoints include one filter probe per configured candidate`() {
        val primaryBase = "https://v4api.test.invalid/app/v1"
        val backupBase = "https://v3api.test.invalid/app/v1"
        val source = ZaimanhuaSource(
            client = OkHttpClient(),
            baseUrls = listOf(primaryBase, "", backupBase, primaryBase),
        )

        val endpoints = source.speedTestEndpoints()

        assertEquals(endpoints.size, endpoints.map { it.id }.toSet().size)
        assertEquals(
            listOf(
                "zaimanhua-filter-api",
                "zaimanhua-filter-api-2",
                "zaimanhua-website",
            ),
            endpoints.filter { it.kind == SourceEndpointKind.API }.map { it.id },
        )
        val query = "status=0&theme=0&zone=0&cate=0&sortType=1&page=1&size=20"
        val filterProbes = endpoints.filter { it.id.startsWith("zaimanhua-filter-api") }
        assertEquals(
            listOf(
                "$primaryBase/comic/filter/list?$query",
                "$backupBase/comic/filter/list?$query",
            ),
            filterProbes.map { it.url },
        )
        assertEquals(
            listOf("分类列表 API", "分类列表 API（备用 1）"),
            filterProbes.map { it.name },
        )
        filterProbes.forEach {
            assertEquals("application/json", it.headers["Accept"])
            assertEquals("zh-CN,zh;q=0.9", it.headers["Accept-Language"])
        }
        assertEquals(
            listOf("https://www.zaimanhua.com/"),
            endpoints.filter { it.kind == SourceEndpointKind.API }
                .filterNot { it.id.startsWith("zaimanhua-filter-api") }
                .map { it.url },
        )
        assertEquals(
            listOf("https://images.zaimanhua.com/", "https://i.zaimanhua.com/"),
            endpoints.filter { it.kind == SourceEndpointKind.IMAGE }.map { it.url },
        )
    }

    @Test
    fun `default endpoints use verified primary and backup api bases`() {
        val source = ZaimanhuaSource(client = OkHttpClient())

        assertEquals(
            listOf(
                "https://v4api.zaimanhua.com/app/v1",
                "https://v3api.zaimanhua.com/app/v1",
            ),
            ZaimanhuaSource.DEFAULT_BASE_URLS,
        )
        val api = source.speedTestEndpoints().filter { it.kind == SourceEndpointKind.API }
        val query = "status=0&theme=0&zone=0&cate=0&sortType=1&page=1&size=20"
        assertEquals(
            listOf(
                "https://v4api.zaimanhua.com/app/v1/comic/filter/list?$query",
                "https://v3api.zaimanhua.com/app/v1/comic/filter/list?$query",
                "https://www.zaimanhua.com/",
            ),
            api.map { it.url },
        )
    }

    private fun jsonResponse(body: String): MockResponse = MockResponse()
        .setResponseCode(200)
        .setHeader("Content-Type", "application/json")
        .setBody(body)

    private class RecordingEndpointStore : EndpointPreferenceStore {
        val values = mutableMapOf<String, String>()

        override fun get(key: String): String? = values[key]

        override fun put(key: String, value: String) {
            values[key] = value
        }

        override fun remove(key: String) {
            values.remove(key)
        }
    }

    private companion object {
        val SEARCH_JSON = """
            {
              "errno": 0,
              "errmsg": "",
              "data": {
                "comicList": [
                  {
                    "id": 42,
                    "name": "星海",
                    "authors": "作者甲",
                    "types": "奇幻,冒险",
                    "status": "连载中",
                    "cover": "https://images.zaimanhua.com/42.png",
                    "last_update_chapter_name": "第2话",
                    "last_update_chapter_id": 101,
                    "comic_py": "xinghai"
                  }
                ],
                "totalNum": 1
              }
            }
        """.trimIndent()

        val DETAIL_JSON = """
            {
              "errno": 0,
              "data": {
                "data": {
                  "id": 42,
                  "title": "星海",
                  "cover": "https://images.zaimanhua.com/42.png",
                  "description": "一段故事",
                  "types": [{"tag_name": "奇幻"}],
                  "status": [{"tag_name": "连载中"}],
                  "authors": [{"tag_name": "作者甲"}],
                  "last_update_chapter_name": "第2话",
                  "last_updatetime": 1700000000,
                  "chapters": [
                    {
                      "title": "连载",
                      "data": [
                        {"chapter_id": 101, "chapter_name": "第2话 夜航"},
                        {"chapter_id": 100, "chapter_name": "第1话 启程"}
                      ]
                    }
                  ]
                }
              }
            }
        """.trimIndent()

        val PAGES_JSON = """
            {
              "errno": 0,
              "data": {
                "data": {
                  "page_url": ["https://images.zaimanhua.com/sd/1.jpg"],
                  "page_url_hd": ["https://images.zaimanhua.com/hd/1.jpg", "https://images.zaimanhua.com/hd/2.jpg"]
                }
              }
            }
        """.trimIndent()
    }
}
