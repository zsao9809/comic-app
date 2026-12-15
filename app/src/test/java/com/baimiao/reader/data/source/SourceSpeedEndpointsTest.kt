package com.baimiao.reader.data.source

import com.baimiao.reader.core.model.SourceEndpointKind
import com.baimiao.reader.data.source.copymanga.CopyMangaSource
import com.baimiao.reader.data.source.dongman.DongmanSource
import com.baimiao.reader.data.source.mangadex.MangaDexApiFactory
import com.baimiao.reader.data.source.mangadex.MangaDexSource
import com.baimiao.reader.data.source.manhuashe.ManhuasheSource
import com.baimiao.reader.data.source.zaimanhua.ZaimanhuaSource
import com.baimiao.reader.testutil.FakeComicSource
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceSpeedEndpointsTest {

    private fun assertUniqueIds(endpoints: List<com.baimiao.reader.core.model.SourceEndpointProbe>) {
        assertTrue(endpoints.isNotEmpty())
        assertEquals(endpoints.size, endpoints.map { it.id }.toSet().size)
        assertTrue(endpoints.all { it.id.isNotBlank() })
        assertTrue(endpoints.all { it.name.isNotBlank() })
        assertTrue(endpoints.all { it.url.isNotBlank() })
    }

    @Test
    fun `dongman endpoints use configured base url and official hosts`() {
        val source = DongmanSource(
            client = OkHttpClient(),
            baseUrl = "https://dongman.test.invalid",
        )

        val endpoints = source.speedTestEndpoints()

        assertUniqueIds(endpoints)
        val api = endpoints.filter { it.kind == SourceEndpointKind.API }
        assertEquals(
            listOf(
                "https://dongman.test.invalid/ranking",
                "https://dongman.test.invalid/dailySchedule",
                "https://www.dongmanmanhua.cn/",
            ),
            api.map { it.url },
        )
        assertEquals("zh-CN", api[0].headers["Accept-Language"])
        assertEquals("zh-CN", api[1].headers["Accept-Language"])
        assertEquals(
            listOf("https://cdn.dongmanmanhua.cn/", "https://cdn-sns.dongmanmanhua.cn/"),
            endpoints.filter { it.kind == SourceEndpointKind.IMAGE }.map { it.url },
        )
    }

    @Test
    fun `mangadex endpoints cover api cover cdn and website`() {
        val source = MangaDexSource(
            api = MangaDexApiFactory.create(OkHttpClient(), "http://127.0.0.1/"),
        )

        val endpoints = source.speedTestEndpoints()

        assertUniqueIds(endpoints)
        assertEquals(
            listOf(
                "https://api.mangadex.org/manga?limit=1",
                "https://api.mangadex.org/manga/tag",
                "https://mangadex.org/",
            ),
            endpoints.filter { it.kind == SourceEndpointKind.API }.map { it.url },
        )
        val image = endpoints.single { it.kind == SourceEndpointKind.IMAGE }
        assertEquals("https://uploads.mangadex.org/", image.url)
        assertTrue(image.note.orEmpty().contains("@Home"))
    }

    @Test
    fun `manhuashe endpoints use configured base url with referer headers`() {
        val source = ManhuasheSource(
            client = OkHttpClient(),
            baseUrl = "https://manhuashe.test.invalid",
        )

        val endpoints = source.speedTestEndpoints()

        assertUniqueIds(endpoints)
        val api = endpoints.filter { it.kind == SourceEndpointKind.API }
        assertEquals(
            listOf(
                "https://manhuashe.test.invalid/category/",
                "https://manhuashe.test.invalid/custom/new",
                "https://manhuashe.test.invalid/",
            ),
            api.map { it.url },
        )
        api.forEach {
            assertEquals("https://manhuashe.test.invalid/", it.headers["Referer"])
            assertTrue(it.headers.containsKey("Accept-Language"))
        }
        val images = endpoints.filter { it.kind == SourceEndpointKind.IMAGE }
        assertEquals(
            listOf("https://comic.5um.net/", "https://manhua.5um.net/"),
            images.map { it.url },
        )
        images.forEach {
            assertEquals("https://manhuashe.test.invalid/", it.headers["Referer"])
            assertEquals("图片 CDN", it.note)
        }
    }

    @Test
    fun `zaimanhua endpoints cover filter api website and image hosts`() {
        val source = ZaimanhuaSource(
            client = OkHttpClient(),
            baseUrl = "https://zaimanhua.test.invalid/app/v1",
        )

        val endpoints = source.speedTestEndpoints()

        assertUniqueIds(endpoints)
        val filter = endpoints.first()
        assertEquals(SourceEndpointKind.API, filter.kind)
        assertEquals(
            "https://zaimanhua.test.invalid/app/v1/comic/filter/list" +
                "?status=0&theme=0&zone=0&cate=0&sortType=1&page=1&size=20",
            filter.url,
        )
        assertEquals("application/json", filter.headers["Accept"])
        assertTrue(filter.headers.containsKey("Accept-Language"))
        assertEquals(
            listOf("https://www.zaimanhua.com/"),
            endpoints.drop(1).filter { it.kind == SourceEndpointKind.API }.map { it.url },
        )
        assertEquals(
            listOf("https://images.zaimanhua.com/", "https://i.zaimanhua.com/"),
            endpoints.filter { it.kind == SourceEndpointKind.IMAGE }.map { it.url },
        )
    }

    @Test
    fun `copymanga endpoints cover api website and dynamic cover cdn`() {
        val source = CopyMangaSource(
            client = OkHttpClient(),
            apiBaseUrl = "https://copy-api.test.invalid/api/v3",
            webBaseUrl = "https://copy-web.test.invalid",
        )

        val endpoints = source.speedTestEndpoints()

        assertUniqueIds(endpoints)
        val api = endpoints.filter { it.kind == SourceEndpointKind.API }
        val listApi = api.first()
        assertEquals(
            "https://copy-api.test.invalid/api/v3/comics" +
                "?ordering=-datetime_updated&limit=1&offset=0",
            listApi.url,
        )
        assertEquals("application/json", listApi.headers["Accept"])
        assertTrue(listApi.headers.containsKey("Accept-Language"))
        assertEquals("1", listApi.headers["platform"])
        assertEquals("2026.10.16", listApi.headers["version"])
        val website = api.single { it.url == "https://copy-web.test.invalid/" }
        assertTrue(website.headers.getValue("Accept").startsWith("text/html"))
        val image = endpoints.single { it.kind == SourceEndpointKind.IMAGE }
        assertEquals("https://sh.mangafunb.fun/", image.url)
        assertTrue(image.note.orEmpty().contains("动态"))
    }

    @Test
    fun `demo source falls back to empty endpoint list`() {
        assertTrue(FakeComicSource().speedTestEndpoints().isEmpty())
    }
}
