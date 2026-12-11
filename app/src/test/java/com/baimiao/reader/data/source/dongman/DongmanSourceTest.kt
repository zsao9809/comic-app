package com.baimiao.reader.data.source.dongman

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

class DongmanSourceTest {
    private lateinit var server: MockWebServer
    private lateinit var source: DongmanSource

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val client = OkHttpClient.Builder()
            .callTimeout(5, TimeUnit.SECONDS)
            .build()
        source = DongmanSource(
            client = client,
            baseUrl = server.url("/").toString().trimEnd('/'),
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `popular reads ranking once and caches it`() = runTest {
        server.enqueue(htmlResponse(RANKING_HTML))

        val first = source.popular(limit = 1, offset = 0)
        val second = source.popular(limit = 1, offset = 1)

        assertEquals("/ranking", server.takeRequest().requestUrl!!.encodedPath)
        assertEquals(1, server.requestCount)
        assertEquals(listOf("42", "43"), first.items.map { it.id })
        assertTrue(first.hasMore)
        assertEquals(listOf("43"), second.items.map { it.id })
    }

    @Test
    fun `search posts keyword and maps paging`() = runTest {
        server.enqueue(jsonResponse(SEARCH_JSON))

        val page = source.search(
            filters = SearchFilters(query = "星海"),
            limit = 20,
            offset = 0,
        )
        val request = server.takeRequest()
        val body = request.body.readUtf8()

        assertEquals("POST", request.method)
        assertEquals("/searchResult", request.requestUrl!!.encodedPath)
        assertTrue(body.contains("keyword=%E6%98%9F%E6%B5%B7"))
        assertTrue(body.contains("searchType=WEBTOON"))
        assertTrue(body.contains("start=1"))
        assertEquals(2, page.total)
        assertEquals(listOf("42", "43"), page.items.map { it.id })
    }

    @Test
    fun `chapters use cached list page and pages build viewer request`() = runTest {
        server.enqueue(htmlResponse(LIST_HTML))

        val page = source.chapters(mangaId = "42", offset = 0, limit = 1)
        val listRequest = server.takeRequest()

        assertEquals("/episodeList", listRequest.requestUrl!!.encodedPath)
        assertEquals("42", listRequest.requestUrl!!.queryParameter("titleNo"))
        assertEquals(listOf("42:1"), page.items.map { it.id })
        assertTrue(page.hasMore)
        assertEquals(2, page.total)

        server.enqueue(htmlResponse(VIEWER_HTML))
        val pages = source.pages("42:2", dataSaver = false)
        val viewerRequest = server.takeRequest()

        assertEquals("/viewer", viewerRequest.requestUrl!!.encodedPath)
        assertEquals("42", viewerRequest.requestUrl!!.queryParameter("titleNo"))
        assertEquals("2", viewerRequest.requestUrl!!.queryParameter("episodeNo"))
        assertEquals(listOf("https://cdn.dongmanmanhua.cn/1.jpg"), pages.map { it.imageUrl })
    }

    private fun htmlResponse(body: String): MockResponse = MockResponse()
        .setResponseCode(200)
        .setHeader("Content-Type", "text/html; charset=utf-8")
        .setBody(body)

    private fun jsonResponse(body: String): MockResponse = MockResponse()
        .setResponseCode(200)
        .setHeader("Content-Type", "application/json")
        .setBody(body)

    private companion object {
        val RANKING_HTML = """
            <ul>
              <li data-title-no="42">
                <a href="//m.dongmanmanhua.cn/FANTASY/xinghai/list?title_no=42">
                  <img src="https://cdn.dongmanmanhua.cn/a.jpg">
                  <p class="subj"><span class="ellipsis">星海</span></p>
                </a>
              </li>
              <li data-title-no="43">
                <a href="//m.dongmanmanhua.cn/LOVE/yehang/list?title_no=43">
                  <img src="https://cdn.dongmanmanhua.cn/b.jpg">
                  <p class="subj"><span class="ellipsis">夜行</span></p>
                </a>
              </li>
            </ul>
        """.trimIndent()

        val SEARCH_JSON = """
            {
              "total": 2,
              "titleList": [
                {
                  "titleNo": 42,
                  "title": "星海",
                  "totalServiceEpisodeCount": 2
                },
                {
                  "titleNo": 43,
                  "title": "夜行",
                  "totalServiceEpisodeCount": 0
                }
              ]
            }
        """.trimIndent()

        val LIST_HTML = """
            <html>
              <head>
                <meta property="og:image" content="http://cdn-sns.dongmanmanhua.cn/cover.jpg">
              </head>
              <body>
                <h1 class="subj">星海</h1>
                <a class="workEpisodeListItem" data-episodeNo="1">
                  <p class="sub_title"><span class="ellipsis">第一话</span></p>
                </a>
                <a class="workEpisodeListItem" data-episodeNo="2">
                  <p class="sub_title"><span class="ellipsis">第二话</span></p>
                </a>
              </body>
            </html>
        """.trimIndent()

        val VIEWER_HTML = """
            <script>
              var imageList = [
                { url : "https://cdn.dongmanmanhua.cn/1.jpg", spec: "JPG" }
              ];
            </script>
        """.trimIndent()
    }
}
