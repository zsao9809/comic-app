package com.baimiao.reader.data.source.zaimanhua

import com.baimiao.reader.core.model.SearchFilters
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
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
    fun `search uses the public json endpoint`() = runTest {
        server.enqueue(jsonResponse(SEARCH_JSON))

        val page = source.search(
            filters = SearchFilters(query = "星海"),
            limit = 20,
            offset = 0,
        )
        val request = server.takeRequest()

        assertEquals("/app/v1/search/index", request.requestUrl!!.encodedPath)
        assertEquals("星海", request.requestUrl!!.queryParameter("keyword"))
        assertEquals(listOf("42"), page.items.map { it.id })
        assertEquals(false, page.hasMore)
    }

    @Test
    fun `chapters and pages use normalized ids`() = runTest {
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
    fun `concurrent detail requests share a single fetch`() = runTest {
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
    fun `clearTransientCache drops cached detail`() = runTest {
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

    private fun jsonResponse(body: String): MockResponse = MockResponse()
        .setResponseCode(200)
        .setHeader("Content-Type", "application/json")
        .setBody(body)

    private companion object {
        val SEARCH_JSON = """
            {
              "errno": 0,
              "data": {
                "list": [
                  {
                    "id": 42,
                    "title": "星海",
                    "authors": "作者甲",
                    "types": "奇幻,冒险",
                    "status": "连载中",
                    "cover": "https://images.zaimanhua.com/42.png",
                    "last_updatetime": 1700000000,
                    "last_update_chapter_name": "第2话"
                  }
                ]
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
