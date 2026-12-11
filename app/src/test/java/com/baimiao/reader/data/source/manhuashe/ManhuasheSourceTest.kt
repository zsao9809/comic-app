package com.baimiao.reader.data.source.manhuashe

import com.baimiao.reader.core.model.SearchFilters
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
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
    fun `search uses the path search endpoint and maps cards`() = runTest {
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
    fun `chapters and pages use comic and chapter ids`() = runTest {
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
    }
}
