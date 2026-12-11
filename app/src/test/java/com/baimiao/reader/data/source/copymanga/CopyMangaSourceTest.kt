package com.baimiao.reader.data.source.copymanga

import com.baimiao.reader.core.model.SearchFilters
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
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
            client = OkHttpClient.Builder()
                .callTimeout(5, TimeUnit.SECONDS)
                .build(),
            apiBaseUrl = server.url("/api/v3").toString().trimEnd('/'),
            webBaseUrl = server.url("").toString().trimEnd('/'),
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `search sends platform version and query`() = runTest {
        server.enqueue(jsonResponse(SEARCH_JSON))

        val page = source.search(SearchFilters(query = "海贼"), limit = 30, offset = 0)
        val request = server.takeRequest()

        assertEquals("/api/v3/search/comic", request.requestUrl!!.encodedPath)
        assertEquals("1", request.getHeader("platform"))
        assertEquals("2026.10.16", request.getHeader("version"))
        assertEquals("海贼", request.requestUrl!!.queryParameter("q"))
        assertEquals(listOf("haizeiwang"), page.items.map { it.id })
        assertEquals(false, page.hasMore)
    }

    @Test
    fun `chapters use detail groups and pages decrypt the web reader`() = runTest {
        server.enqueue(jsonResponse(DETAIL_JSON))
        server.enqueue(jsonResponse(CHAPTERS_JSON))

        val chapters = source.chapters(mangaId = "haizeiwang", offset = 0, limit = 10)
        assertEquals(listOf("haizeiwang/abc-123"), chapters.items.map { it.id })
        assertEquals("12", chapters.items.single().number)

        server.enqueue(htmlResponse(webReaderHtml("0123456789abcdef", "fedcba9876543210")))
        val pages = source.pages("haizeiwang/abc-123", dataSaver = false)

        assertEquals(
            listOf("https://img.example/1.webp", "https://img.example/2.webp"),
            pages.map { it.imageUrl },
        )
        assertTrue(pages.first().index == 0)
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
    }
}
