package com.baimiao.reader.data.source.jmcomic

import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class JmcomicSourceTest {

    private lateinit var server: MockWebServer
    private lateinit var source: JmcomicSource
    private val albumRequests = AtomicInteger(0)
    private val dispatchedPaths = CopyOnWriteArrayList<String>()

    @Before
    fun setUp() {
        albumRequests.set(0)
        dispatchedPaths.clear()
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.requestUrl?.encodedPath ?: return MockResponse().setResponseCode(404)
                dispatchedPaths.add(path)
                return when (path) {
                    "/setting" -> jsonResponse("""{"code":200,"data":{}}""")
                    "/album" -> {
                        albumRequests.incrementAndGet()
                        jsonResponse(ALBUM_JSON)
                    }
                    "/categories/filter" -> jsonResponse(CATEGORY_JSON)
                    "/chapter" -> jsonResponse(CHAPTER_JSON)
                    "/chapter_view_template" -> MockResponse()
                        .setResponseCode(200)
                        .setHeader("Content-Type", "text/javascript")
                        .setBody("var scramble_id = 220980;")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()

        val domains = JmDomainManager(client = OkHttpClient())
        val api = JmApi(
            client = OkHttpClient(),
            domains = domains,
            backgroundScope = null,
            apiLimiter = JmRateLimiter(100),
            apiConcurrency = Semaphore(10),
            clock = { System.currentTimeMillis() },
            urlFor = { _, path -> server.url(path).toString() },
        )
        source = JmcomicSource(api = api, domains = domains)
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `concurrent manga and chapters share one album request`() = runBlocking {
        val (manga, chapters) = coroutineScope {
            val mangaDeferred = async { source.manga("1493891") }
            val chaptersDeferred = async {
                source.chapters(mangaId = "1493891", offset = 0, limit = 100)
            }
            mangaDeferred.await() to chaptersDeferred.await()
        }

        assertEquals("1493891", manga.id)
        assertEquals("作品名", manga.title)
        val cover = JmImageUrl.parse(manga.coverUrl ?: error("missing cover")) ?: error("bad cover url")
        assertEquals("/media/albums/1493891_3x4.jpg", cover.path)
        assertEquals(0, cover.stripCount)
        assertEquals(1_493_891L, cover.photoId)

        assertEquals(1, chapters.items.size)
        assertEquals("1493891", chapters.items.first().id)
        assertEquals("1", chapters.items.first().number)
        assertEquals(1, chapters.total)
        assertEquals(false, chapters.hasMore)

        assertEquals(1, albumRequests.get())
        assertEquals(1, dispatchedPaths.count { it == "/album" })
        assertEquals(1, dispatchedPaths.count { it == "/setting" })
    }

    @Test
    fun `pages loads chapter and scramble concurrently with host free image urls`() = runBlocking {
        val pages = source.pages(chapterId = "350234", dataSaver = false)

        assertEquals(1, pages.size)
        val page = pages.first()
        assertEquals(1, page.index)
        val image = JmImageUrl.parse(page.imageUrl) ?: error("bad page url: ${page.imageUrl}")
        assertEquals("/media/photos/350234/00001.webp", image.path)
        assertEquals(350_234L, image.photoId)
        assertEquals("00001.webp", image.fileName)
        assertEquals(2, image.stripCount)

        val paths = dispatchedPaths.toList()
        assertEquals(1, paths.count { it == "/setting" })
        assertEquals(1, paths.count { it == "/chapter" })
        assertEquals(1, paths.count { it == "/chapter_view_template" })
        assertEquals(0, paths.count { it == "/album" })
    }

    @Test
    fun `clearTransientCache clears list and album caches`() = runBlocking {
        source.popular(limit = 1, offset = 0)
        source.popular(limit = 1, offset = 0)
        assertEquals(1, dispatchedPaths.count { it == "/categories/filter" })

        source.manga("1493891")
        source.manga("1493891")
        assertEquals(1, albumRequests.get())

        source.clearTransientCache()

        source.popular(limit = 1, offset = 0)
        assertEquals(2, dispatchedPaths.count { it == "/categories/filter" })

        source.manga("1493891")
        assertEquals(2, albumRequests.get())
    }

    @Test
    fun `clearTransientCache prevents stale in-flight album from being cached`() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val albumCalls = AtomicInteger(0)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.requestUrl?.encodedPath ?: return MockResponse().setResponseCode(404)
                dispatchedPaths.add(path)
                return when (path) {
                    "/setting" -> jsonResponse("""{"code":200,"data":{}}""")
                    "/album" -> {
                        val call = albumCalls.incrementAndGet()
                        if (call == 1) {
                            started.complete(Unit)
                            jsonResponse(ALBUM_JSON).setBodyDelay(500, TimeUnit.MILLISECONDS)
                        } else {
                            jsonResponse(ALBUM_JSON)
                        }
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val first = async(Dispatchers.Default) { source.manga("1493891") }
        withTimeout(5_000L) { started.await() }
        source.clearTransientCache()
        assertEquals("1493891", first.await().id)

        source.manga("1493891")
        assertEquals(2, albumCalls.get())
    }

    private fun jsonResponse(body: String): MockResponse = MockResponse()
        .setResponseCode(200)
        .setHeader("Content-Type", "application/json")
        .setBody(body)

    private companion object {
        val ALBUM_JSON = """
            {"code":200,"data":{"id":"1493891","name":"作品名","series_id":"1493891",
            "total_photos":"2","series":[{"id":"1493891","sort":"1","name":""}]}}
        """.trimIndent()

        val CHAPTER_JSON = """
            {"code":200,"data":{"images":["00001.webp"],"series_id":"1493891"}}
        """.trimIndent()

        val CATEGORY_JSON = """
            {"code":200,"data":{"content":[],"total":0}}
        """.trimIndent()
    }
}
