package com.baimiao.reader.ui.screens.explore

import com.baimiao.reader.data.source.dongman.DongmanSource
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class DongmanCacheExpiryTest {
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun createSource(now: () -> Long) = DongmanSource(
        client = OkHttpClient.Builder().callTimeout(5, TimeUnit.SECONDS).build(),
        baseUrl = server.url("/").toString().trimEnd('/'),
        clock = now,
        cacheTtlMillis = 100L,
    )

    @Test
    fun `ranking cache expires after ttl and can be cleared manually`() = runTest {
        var now = 1_000L
        val source = createSource { now }
        server.enqueue(htmlResponse(RANKING_HTML))
        server.enqueue(htmlResponse(RANKING_HTML))
        server.enqueue(htmlResponse(RANKING_HTML))

        source.popular(limit = 1, offset = 0)
        assertEquals(1, server.requestCount)

        now += 50L
        source.popular(limit = 1, offset = 0)
        assertEquals(1, server.requestCount)

        now += 100L
        source.popular(limit = 1, offset = 0)
        assertEquals(2, server.requestCount)

        source.clearTransientCache()
        source.popular(limit = 1, offset = 0)
        assertEquals(3, server.requestCount)
    }

    @Test
    fun `manga page cache can be invalidated for one title`() = runTest {
        val source = createSource { 1_000L }
        server.enqueue(htmlResponse(LIST_HTML))
        server.enqueue(htmlResponse(LIST_HTML))

        source.chapters(mangaId = "42", offset = 0, limit = 1)
        source.chapters(mangaId = "42", offset = 0, limit = 1)
        assertEquals(1, server.requestCount)

        source.clearMangaCache("42")
        source.chapters(mangaId = "42", offset = 0, limit = 1)
        assertEquals(2, server.requestCount)
    }

    private fun htmlResponse(body: String): MockResponse = MockResponse()
        .setResponseCode(200)
        .setHeader("Content-Type", "text/html; charset=utf-8")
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
            </ul>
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
              </body>
            </html>
        """.trimIndent()
    }
}
