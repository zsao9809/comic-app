package com.baimiao.reader.data.source.ehentai

import com.baimiao.reader.core.model.MangaSort
import com.baimiao.reader.core.model.SearchFilters
import com.baimiao.reader.core.model.SourceEndpointKind
import com.baimiao.reader.core.model.SourceTag
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EhSourceEndpointsTest {

    private fun sourceWithBlockedNetwork(
        baseUrl: String = "https://eh.example.test",
    ): Pair<EhSource, EhSiteClient> {
        val client = OkHttpClient.Builder()
            .addInterceptor { throw AssertionError("speedTestEndpoints must not touch the network") }
            .build()
        val siteClient = EhSiteClient(
            client = client,
            baseUrl = baseUrl,
            generalGate = EhRequestGate(0L),
            searchGate = EhRequestGate(0L),
            retryDelay = {},
        )
        return EhSource(siteClient = siteClient) to siteClient
    }

    @Test
    fun `endpoints use the configured site base and stable constants without network`() {
        val (source, _) = sourceWithBlockedNetwork()

        val endpoints = source.speedTestEndpoints()

        assertEquals(
            listOf(
                "ehentai-home",
                "ehentai-popular",
                "ehentai-toplist",
                "ehentai-exhentai",
                "ehentai-thumb",
            ),
            endpoints.map { it.id },
        )
        assertEquals(endpoints.size, endpoints.map { it.id }.toSet().size)
        assertEquals(endpoints.size, endpoints.map { it.name }.toSet().size)
        assertTrue(endpoints.all { it.id.isNotBlank() && it.name.isNotBlank() && it.url.isNotBlank() })

        assertEquals(
            listOf(
                "https://eh.example.test/",
                "https://eh.example.test/popular",
                "https://eh.example.test/toplist.php?tl=15",
                "https://exhentai.org/",
                "https://ehgt.org/",
            ),
            endpoints.map { it.url },
        )
        assertEquals(
            listOf(
                SourceEndpointKind.API,
                SourceEndpointKind.API,
                SourceEndpointKind.API,
                SourceEndpointKind.BACKUP,
                SourceEndpointKind.IMAGE,
            ),
            endpoints.map { it.kind },
        )
        assertEquals(
            listOf("网站首页", "热门画廊", "昨日排行", "ExHentai 域名", "缩略图 CDN"),
            endpoints.map { it.name },
        )
        assertEquals(
            "需登录 Cookie；当前源匿名使用 e-hentai.org",
            endpoints.first { it.id == "ehentai-exhentai" }.note,
        )

        val expectedReferer = "https://eh.example.test/"
        endpoints.forEach { endpoint ->
            val headers = endpoint.headers
            assertEquals(EhConstants.USER_AGENT, headers.getValue("User-Agent"))
            assertEquals(EhConstants.ACCEPT_HTML, headers.getValue("Accept"))
            assertEquals(EhConstants.ACCEPT_LANGUAGE, headers.getValue("Accept-Language"))
            assertEquals(expectedReferer, headers.getValue("Referer"))
        }
        assertTrue(EhConstants.USER_AGENT.contains("Chrome"))
        assertFalse(EhConstants.USER_AGENT.contains("Mobile"))
    }

    @Test
    fun `endpoints are stable across calls and never trigger network or cache work`() {
        val (source, _) = sourceWithBlockedNetwork(baseUrl = "https://mirror.example.test/")

        val first = source.speedTestEndpoints()
        val second = source.speedTestEndpoints()

        assertEquals(first, second)
        assertEquals("https://mirror.example.test/", first[0].url)
        assertEquals("https://mirror.example.test/popular", first[1].url)
        assertEquals("https://mirror.example.test/toplist.php?tl=15", first[2].url)
        assertTrue(first.all { it.headers["Referer"] == "https://mirror.example.test/" })
    }

    @Test
    fun `source metadata and capabilities are explicit`() = runBlocking {
        val (source, _) = sourceWithBlockedNetwork()

        assertEquals("ehentai", source.id)
        assertEquals("E站", source.name)
        assertEquals(EhConstants.SOURCE_DESCRIPTION, source.description)
        assertEquals("https://eh.example.test", source.websiteUrl)
        assertTrue(source.supportsLatest)
        assertTrue(source.isAdultContent)
        assertFalse(source.supportsDownload)
        assertFalse(source.supportsDataSaver)
        assertEquals(emptySet<MangaSort>(), source.supportedSorts)
        assertFalse(source.supportsSortFilter)
        assertFalse(source.supportsStatusFilter)
        assertFalse(source.supportsStatusWithQuery)
        assertFalse(source.supportsTagFilter)
        assertFalse(source.supportsTagWithQuery)
        assertFalse(source.supportsMultiTagFilter)
        assertFalse(source.supportsMultiTag)
        assertFalse(source.supportsAuthorSearch)
        assertFalse(source.supportsTagSearch)
        assertFalse(source.isOfficial)
        assertFalse(source.supportsNetworkReset)
        assertEquals("线路", source.networkResetLabel)
        assertEquals(emptyList<SourceTag>(), source.tags())
        assertEquals(MangaSort.POPULAR, source.sortFor("query", MangaSort.POPULAR))
        assertEquals(MangaSort.LATEST, source.sortFor("", MangaSort.LATEST))
        assertNotNull(EhConstants.SITE_BASE_URL)
        assertEquals("https://e-hentai.org", EhConstants.SITE_BASE_URL)
        assertEquals("https://exhentai.org", EhConstants.EXHENTAI_BASE_URL)
        assertEquals("https://ehgt.org", EhConstants.THUMB_BASE_URL)
        assertTrue(SearchFilters(query = "x").query == "x")
    }
}
