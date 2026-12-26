package com.baimiao.reader.data.source.copymanga

import com.baimiao.reader.core.model.ChapterListPage
import com.baimiao.reader.core.model.ComicPage
import com.baimiao.reader.core.model.Manga
import com.baimiao.reader.core.model.MangaListPage
import com.baimiao.reader.core.model.MangaSort
import com.baimiao.reader.core.model.SearchFilters
import com.baimiao.reader.core.model.SourceEndpointKind
import com.baimiao.reader.core.model.SourceEndpointProbe
import com.baimiao.reader.core.model.SourceException
import com.baimiao.reader.core.model.SourceTag
import com.baimiao.reader.data.source.ComicSource
import com.baimiao.reader.data.source.EndpointPreferenceStore
import com.baimiao.reader.data.source.NoOpEndpointPreferenceStore
import com.baimiao.reader.data.source.SourceEndpointPool
import com.baimiao.reader.data.source.awaitSourceText
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.URLEncoder
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import okhttp3.OkHttpClient
import okhttp3.Request

class CopyMangaSource internal constructor(
    private val client: OkHttpClient,
    apiBaseUrl: String = DEFAULT_API_BASE_URL,
    webBaseUrl: String = DEFAULT_WEB_BASE_URL,
    private val parser: CopyMangaParser = CopyMangaParser(),
    apiBaseUrls: List<String>? = null,
    webBaseUrls: List<String>? = null,
    endpointStore: EndpointPreferenceStore = NoOpEndpointPreferenceStore,
) : ComicSource {
    private val candidateApiBaseUrls: List<String> =
        apiBaseUrls?.filter { it.isNotBlank() }?.distinct()?.takeIf { it.isNotEmpty() }
            ?: if (apiBaseUrl == DEFAULT_API_BASE_URL) DEFAULT_API_BASE_URLS else listOf(apiBaseUrl)

    private val candidateWebBaseUrls: List<String> =
        webBaseUrls?.filter { it.isNotBlank() }?.distinct()?.takeIf { it.isNotEmpty() }
            ?: if (webBaseUrl == DEFAULT_WEB_BASE_URL) DEFAULT_WEB_BASE_URLS else listOf(webBaseUrl)

    private val apiEndpoints = SourceEndpointPool(
        sourceId = "$SOURCE_ID-api",
        candidates = candidateApiBaseUrls,
        store = endpointStore,
    )

    private val webEndpoints = SourceEndpointPool(
        sourceId = "$SOURCE_ID-web",
        candidates = candidateWebBaseUrls,
        store = endpointStore,
        attemptTimeoutMs = 4_000L,
        totalTimeoutMs = 8_000L,
    )

    override val id: String = SOURCE_ID
    override val name: String = "拷贝漫画"
    override val description: String = "中文漫画聚合 · 非官方公开页面 · 仅个人使用"
    override val websiteUrl: String = candidateWebBaseUrls.first()
    override val supportsLatest: Boolean = true
    override val supportsNetworkReset: Boolean = true

    private val detailCache = object : LinkedHashMap<String, CopyMangaDetailPage>(4, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CopyMangaDetailPage>?): Boolean =
            size > 4
    }

    private val cacheEpoch = AtomicLong(0L)

    override suspend fun resetNetworkState() {
        apiEndpoints.reset()
        webEndpoints.reset()
    }

    override suspend fun popular(limit: Int, offset: Int): MangaListPage = guarded {
        listPage(limit, offset, ordering = "-popular")
    }

    override suspend fun latest(limit: Int, offset: Int): MangaListPage = guarded {
        listPage(limit, offset, ordering = "-datetime_updated")
    }

    override suspend fun search(
        filters: SearchFilters,
        limit: Int,
        offset: Int,
    ): MangaListPage = guarded {
        val query = filters.query.trim()
        if (query.isEmpty()) {
            listPage(limit, offset, ordering = "-datetime_updated")
        } else {
            val encoded = URLEncoder.encode(query, "UTF-8").replace("+", "%20")
            val safeOffset = offset.coerceAtLeast(0)
            val safeLimit = limit.coerceIn(1, MAX_LIMIT)
            val (items, total) = fetchApi(
                "/search/comic?platform=1&q=$encoded&q_type=&limit=$safeLimit&offset=$safeOffset",
            ) { parser.parseListItems(it) }
            MangaListPage(
                items = items.take(safeLimit),
                hasMore = safeOffset + items.size < total,
                total = total,
            )
        }
    }

    override suspend fun manga(mangaId: String): Manga = guarded { detail(mangaId).manga }

    override suspend fun chapters(
        mangaId: String,
        offset: Int,
        limit: Int,
    ): ChapterListPage = guarded {
        val detail = detail(mangaId)
        val all = detail.groups.flatMap { group ->
            fetchChapters(mangaId, group).first
        }.distinctBy { it.id }
        val safeOffset = offset.coerceAtLeast(0)
        val items = all.drop(safeOffset).take(limit.coerceAtLeast(1))
        ChapterListPage(
            items = items,
            hasMore = safeOffset + items.size < all.size,
            total = all.size,
        )
    }

    override suspend fun pages(chapterId: String, dataSaver: Boolean): List<ComicPage> = guarded {
        val separator = chapterId.indexOf('/')
        if (separator <= 0 || separator == chapterId.lastIndex) throw SourceException.NotFound()
        val mangaId = chapterId.substring(0, separator)
        val uuid = chapterId.substring(separator + 1)

        var lastError: Exception? = null
        try {
            val apiPages = apiEndpoints.execute { base ->
                val pages = parser.parsePages(
                    client.awaitSourceText(
                        apiRequest("$base/comic/$mangaId/chapter2/$uuid?platform=1"),
                    ),
                )
                if (pages.isEmpty()) throw SourceException.Parse()
                pages
            }
            return@guarded apiPages
        } catch (c: CancellationException) {
            throw c
        } catch (e: Exception) {
            lastError = e
        }
        try {
            val webPages = webEndpoints.execute { base ->
                val html = client.awaitSourceText(
                    webRequest("$base/comic/$mangaId/chapter/$uuid"),
                )
                val key = CCT_REGEX.find(html)?.groupValues?.get(1) ?: throw SourceException.Parse()
                val contentKey = CONTENT_KEY_REGEX.find(html)?.groupValues?.get(1).orEmpty()
                if (contentKey.isEmpty()) throw SourceException.Parse()
                val pages = parser.parseWebPages(key, contentKey)
                if (pages.isEmpty()) throw SourceException.Parse()
                pages
            }
            return@guarded webPages
        } catch (c: CancellationException) {
            throw c
        } catch (e: Exception) {
            val apiError = lastError
            if (apiError is SourceException.NotFound || e !is SourceException.NotFound) {
                lastError = e
            }
        }
        throw lastError ?: SourceException.NotFound()
    }

    override suspend fun tags(): List<SourceTag> = emptyList()

    override fun sortFor(query: String, sort: MangaSort): MangaSort = sort

    private suspend fun listPage(limit: Int, offset: Int, ordering: String): MangaListPage {
        val safeOffset = offset.coerceAtLeast(0)
        val safeLimit = limit.coerceIn(1, MAX_LIMIT)
        val (items, total) = fetchApi(
            "/comics?ordering=$ordering&limit=$safeLimit&offset=$safeOffset",
        ) { parser.parseListItems(it) }
        return MangaListPage(
            items = items.take(safeLimit),
            hasMore = safeOffset + items.size < total,
            total = total,
        )
    }

    private suspend fun detail(mangaId: String): CopyMangaDetailPage {
        val snapshot = synchronized(detailCache) {
            detailCache[mangaId] to cacheEpoch.get()
        }
        snapshot.first?.let { return it }
        val epoch = snapshot.second
        val parsed = fetchApi("/comic2/$mangaId?platform=1") { parser.parseDetail(it) }
        synchronized(detailCache) {
            if (cacheEpoch.get() == epoch) detailCache[mangaId] = parsed
        }
        return parsed
    }

    override fun clearTransientCache() {
        synchronized(detailCache) {
            cacheEpoch.incrementAndGet()
            detailCache.clear()
        }
    }

    override fun speedTestEndpoints(): List<SourceEndpointProbe> {
        val apiProbes = apiEndpoints.candidates().mapIndexed { index, base ->
            SourceEndpointProbe(
                id = if (index == 0) "copymanga-comics-api" else "copymanga-comics-api-${index + 1}",
                name = if (index == 0) "作品列表 API" else "作品列表 API（备用 $index）",
                url = "$base/comics?ordering=-datetime_updated&limit=1&offset=0",
                kind = SourceEndpointKind.API,
                headers = mapOf(
                    "Accept" to "application/json",
                    "Accept-Language" to "zh-CN,zh;q=0.9",
                    "platform" to "1",
                    "version" to WEB_VERSION,
                ),
            )
        }
        val webProbes = webEndpoints.candidates().mapIndexed { index, base ->
            SourceEndpointProbe(
                id = if (index == 0) "copymanga-website" else "copymanga-website-${index + 1}",
                name = if (index == 0) "网站首页" else "网站首页（备用 $index）",
                url = "$base/",
                kind = SourceEndpointKind.API,
                headers = mapOf("Accept" to "text/html,application/xhtml+xml"),
            )
        }
        return apiProbes + webProbes + SourceEndpointProbe(
            id = "copymanga-cover-cdn",
            name = "图片 CDN",
            url = "https://sh.mangafunb.fun/",
            kind = SourceEndpointKind.IMAGE,
            note = "封面域名可能动态调整，以接口返回为准",
        )
    }

    private suspend fun <T> fetchApi(path: String, parse: (String) -> T): T =
        apiEndpoints.execute { base ->
            parse(client.awaitSourceText(apiRequest(base + path)))
        }

    private suspend fun fetchChapters(
        mangaId: String,
        group: CopyMangaGroup,
    ): Pair<List<com.baimiao.reader.core.model.Chapter>, Int> {
        val chapters = mutableListOf<com.baimiao.reader.core.model.Chapter>()
        var total = 0
        while (true) {
            val (page, pageTotal) = fetchApi(
                "/comic/$mangaId/group/${group.pathWord}/chapters" +
                    "?limit=$CHAPTER_PAGE_SIZE&offset=${chapters.size}&platform=1",
            ) { parser.parseChapters(it, mangaId, group) }
            total = pageTotal
            chapters += page
            if (page.isEmpty() || chapters.size >= total) break
        }
        return chapters to total
    }

    private fun apiRequest(url: String): Request = Request.Builder()
        .url(url)
        .header("Accept", "application/json")
        .header("Accept-Language", "zh-CN,zh;q=0.9")
        // The chapter2 API returns only the first 5 pages for mobile/Android UAs; a desktop UA
        // receives the full chapter (e.g. 29 vs 5 pages for the same chapter).
        .header("User-Agent", DESKTOP_USER_AGENT)
        .header("platform", "1")
        .header("version", WEB_VERSION)
        .build()

    private fun webRequest(url: String): Request = Request.Builder()
        .url(url)
        .header("Accept", "text/html,application/xhtml+xml")
        .header("Accept-Language", "zh-CN,zh;q=0.9")
        .header("User-Agent", DESKTOP_USER_AGENT)
        .build()

    private suspend fun <T> guarded(block: suspend () -> T): T {
        try {
            return block()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (timeout: SocketTimeoutException) {
            throw SourceException.Timeout(timeout)
        } catch (io: IOException) {
            throw SourceException.Network(io)
        } catch (parse: SerializationException) {
            throw SourceException.Parse(parse)
        } catch (source: SourceException) {
            throw source
        } catch (unexpected: Exception) {
            throw SourceException.Unknown(unexpected)
        }
    }

    companion object {
        const val SOURCE_ID = "copymanga"
        const val DEFAULT_API_BASE_URL = "https://api.copy202601.com/api/v3"
        const val DEFAULT_WEB_BASE_URL = "https://www.copy4000.com"
        val DEFAULT_API_BASE_URLS = listOf(
            "https://api.copy202601.com/api/v3",
            "https://api.copy202602.com/api/v3",
            "https://api.copy4000.com/api/v3",
            "https://api.manga2026.xyz/api/v3",
            "https://api.mangacopy.com/api/v3",
        )
        val DEFAULT_WEB_BASE_URLS = listOf(
            "https://www.copy4000.com",
            "https://www.mangacopy.com",
            "https://www.copy202601.com",
            "https://www.copy202602.com",
        )
        private const val WEB_VERSION = "2026.10.16"
        private const val DESKTOP_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        private const val MAX_LIMIT = 100
        private const val CHAPTER_PAGE_SIZE = 500
        private val CCT_REGEX = Regex("""var cct = '([^']*)'""")
        private val CONTENT_KEY_REGEX = Regex("""var contentKey = '([^']*)'""")
    }
}
