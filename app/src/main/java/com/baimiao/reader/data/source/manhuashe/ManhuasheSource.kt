package com.baimiao.reader.data.source.manhuashe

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
import okhttp3.OkHttpClient
import okhttp3.Request

class ManhuasheSource internal constructor(
    private val client: OkHttpClient,
    baseUrl: String = DEFAULT_BASE_URL,
    private val parser: ManhuasheParser = ManhuasheParser(),
    baseUrls: List<String>? = null,
    endpointStore: EndpointPreferenceStore = NoOpEndpointPreferenceStore,
) : ComicSource {
    private val candidateBaseUrls: List<String> =
        baseUrls?.filter { it.isNotBlank() }?.distinct()?.takeIf { it.isNotEmpty() }
            ?: if (baseUrl == DEFAULT_BASE_URL) DEFAULT_BASE_URLS else listOf(baseUrl)

    private val endpoints = SourceEndpointPool(SOURCE_ID, candidateBaseUrls, endpointStore)

    override val id: String = SOURCE_ID
    override val name: String = "漫画社"
    override val description: String = "中文全本漫画聚合 · 非官方公开页面 · 仅个人使用"
    override val websiteUrl: String = candidateBaseUrls.first()
    override val supportsLatest: Boolean = true
    override val supportsNetworkReset: Boolean = true

    private val pageCache = object : LinkedHashMap<String, CachedPage>(6, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CachedPage>?): Boolean =
            size > 6
    }

    private val detailCache = object : LinkedHashMap<String, ManhuasheMangaPage>(4, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ManhuasheMangaPage>?): Boolean =
            size > 4
    }

    @Volatile
    private var tagsCache: List<SourceTag>? = null

    private val cacheLock = Any()
    private val cacheEpoch = AtomicLong(0L)

    override suspend fun popular(limit: Int, offset: Int): MangaListPage = guarded {
        val (items, hasMore) = collect(offset, limit, CATEGORY_PAGE_SIZE) { page ->
            categoryPath(page, tagId = null)
        }
        MangaListPage(items = items, hasMore = hasMore, total = null)
    }

    override suspend fun latest(limit: Int, offset: Int): MangaListPage = guarded {
        val all = fetchParsed("/custom/new") { html, base -> parseCards(html, base) }
        val safeOffset = offset.coerceAtLeast(0)
        val safeLimit = limit.coerceAtLeast(1)
        val items = all.drop(safeOffset).take(safeLimit)
        MangaListPage(items = items, hasMore = safeOffset + items.size < all.size, total = all.size)
    }

    override suspend fun search(
        filters: SearchFilters,
        limit: Int,
        offset: Int,
    ): MangaListPage = guarded {
        val query = filters.query.trim()
        val tagId = filters.tagIds.firstOrNull()
        if (query.isNotEmpty()) {
            val (items, hasMore) = collect(offset, limit, SEARCH_PAGE_SIZE) { page ->
                searchPath(query, page)
            }
            return@guarded MangaListPage(items = items, hasMore = hasMore, total = null)
        }
        if (tagId != null) {
            val (items, hasMore) = collect(offset, limit, CATEGORY_PAGE_SIZE) { page ->
                categoryPath(page, tagId = tagId)
            }
            return@guarded MangaListPage(items = items, hasMore = hasMore, total = null)
        }
        val (items, hasMore) = collect(offset, limit, CATEGORY_PAGE_SIZE) { page ->
            categoryPath(page, tagId = null)
        }
        MangaListPage(items = items, hasMore = hasMore, total = null)
    }

    override suspend fun manga(mangaId: String): Manga = guarded {
        detail(mangaId).manga
    }

    override suspend fun chapters(
        mangaId: String,
        offset: Int,
        limit: Int,
    ): ChapterListPage = guarded {
        val all = detail(mangaId).chapters
        val safeOffset = offset.coerceAtLeast(0)
        val items = all.drop(safeOffset).take(limit.coerceAtLeast(1))
        ChapterListPage(items = items, hasMore = safeOffset + items.size < all.size, total = all.size)
    }

    override suspend fun pages(chapterId: String, dataSaver: Boolean): List<ComicPage> = guarded {
        if (!CHAPTER_ID.matches(chapterId)) throw SourceException.NotFound()
        fetchParsed("/chapter_$chapterId.html") { html, base ->
            val pages = parser.parsePages(html, base)
            if (pages.isNotEmpty()) return@fetchParsed pages
            if ("comic-content" !in html && "comic-image" !in html) {
                throw SourceException.Parse()
            }
            throw SourceException.NotFound()
        }
    }

    override suspend fun tags(): List<SourceTag> = guarded {
        val snapshot = synchronized(cacheLock) {
            tagsCache to cacheEpoch.get()
        }
        snapshot.first?.let { return@guarded it }
        val epoch = snapshot.second
        val tags = fetchParsed(categoryPath(page = 1, tagId = null)) { html, _ ->
            val parsed = parser.parseTags(html)
            if (parsed.isEmpty() && "category/tags/" !in html) throw SourceException.Parse()
            parsed
        }
        synchronized(cacheLock) {
            if (cacheEpoch.get() == epoch) tagsCache = tags
        }
        tags
    }

    override fun sortFor(query: String, sort: MangaSort): MangaSort = sort

    override suspend fun resetNetworkState() {
        endpoints.reset()
    }

    override fun clearTransientCache() {
        synchronized(cacheLock) {
            cacheEpoch.incrementAndGet()
            pageCache.clear()
            detailCache.clear()
            tagsCache = null
        }
    }

    override fun speedTestEndpoints(): List<SourceEndpointProbe> {
        val candidates = endpoints.candidates()
        val probes = mutableListOf<SourceEndpointProbe>()
        candidates.forEachIndexed { index, base ->
            val idSuffix = if (index == 0) "" else "-${index + 1}"
            val nameSuffix = if (index == 0) "" else "（备用 $index）"
            val headers = mapOf(
                "Referer" to "$base/",
                "Accept-Language" to "zh-CN,zh;q=0.9",
            )
            probes += SourceEndpointProbe(
                id = "manhuashe-category-api$idSuffix",
                name = "分类列表 API$nameSuffix",
                url = "$base/category/",
                kind = SourceEndpointKind.API,
                headers = headers,
            )
            probes += SourceEndpointProbe(
                id = "manhuashe-new-api$idSuffix",
                name = "新作 API$nameSuffix",
                url = "$base/custom/new",
                kind = SourceEndpointKind.API,
                headers = headers,
            )
            probes += SourceEndpointProbe(
                id = "manhuashe-website$idSuffix",
                name = "网站首页$nameSuffix",
                url = "$base/",
                kind = SourceEndpointKind.API,
                headers = headers,
            )
        }
        val imageReferer = "${endpoints.preferred() ?: candidateBaseUrls.first()}/"
        probes += SourceEndpointProbe(
            id = "manhuashe-cdn-comic",
            name = "图片 CDN · comic.5um.net",
            url = "https://comic.5um.net/",
            kind = SourceEndpointKind.IMAGE,
            headers = mapOf("Referer" to imageReferer),
            note = "图片 CDN",
        )
        probes += SourceEndpointProbe(
            id = "manhuashe-cdn-manhua",
            name = "图片 CDN · manhua.5um.net",
            url = "https://manhua.5um.net/",
            kind = SourceEndpointKind.IMAGE,
            headers = mapOf("Referer" to imageReferer),
            note = "图片 CDN",
        )
        return probes
    }

    private suspend fun detail(mangaId: String): ManhuasheMangaPage {
        val snapshot = synchronized(cacheLock) {
            detailCache[mangaId] to cacheEpoch.get()
        }
        snapshot.first?.let { return it }
        val epoch = snapshot.second
        val parsed = fetchParsed("/comic_$mangaId.html") { html, base ->
            val page = parser.parseMangaPage(html, mangaId, base)
            if (page.manga.title == "未命名作品" && page.chapters.isEmpty()) {
                throw SourceException.Parse()
            }
            page
        }
        synchronized(cacheLock) {
            if (cacheEpoch.get() == epoch) detailCache[mangaId] = parsed
        }
        return parsed
    }

    private suspend fun collect(
        offset: Int,
        limit: Int,
        pageSize: Int,
        buildPath: (Int) -> String,
    ): Pair<List<Manga>, Boolean> {
        val safeOffset = offset.coerceAtLeast(0)
        val safeLimit = limit.coerceAtLeast(1)
        var page = safeOffset / pageSize + 1
        var skip = safeOffset % pageSize
        val items = mutableListOf<Manga>()
        var lastPageFull = false
        while (items.size < safeLimit) {
            val cards = fetchParsed(buildPath(page)) { html, base -> parseCards(html, base) }
            if (cards.isEmpty()) break
            lastPageFull = cards.size >= pageSize
            items += cards.drop(skip).take(safeLimit - items.size)
            skip = 0
            page++
            if (!lastPageFull) break
        }
        return items to (items.size == safeLimit && lastPageFull)
    }

    private fun categoryPath(page: Int, tagId: String?): String {
        val base = if (tagId == null) {
            "/category/"
        } else {
            "/category/tags/$tagId/"
        }
        return if (page <= 1) base else "${base.trimEnd('/')}/page/$page"
    }

    private fun searchPath(query: String, page: Int): String {
        val encodedQuery = URLEncoder.encode(query, "UTF-8").replace("+", "%20")
        val base = "/search/$encodedQuery"
        return if (page <= 1) base else "$base/page/$page"
    }

    private suspend fun <T> fetchParsed(
        path: String,
        parse: (html: String, baseUrl: String) -> T,
    ): T {
        val snapshot = synchronized(cacheLock) {
            pageCache[path] to cacheEpoch.get()
        }
        snapshot.first?.let { cached -> return parse(cached.html, cached.baseUrl) }
        val epoch = snapshot.second
        val fetched = endpoints.execute { base ->
            val request = Request.Builder()
                .url(base + path)
                .header("Referer", "$base/")
                .header("Accept-Language", "zh-CN,zh;q=0.9")
                .build()
            val html = client.awaitSourceText(request)
            FetchedPage(base, html, parse(html, base))
        }
        synchronized(cacheLock) {
            if (cacheEpoch.get() == epoch) {
                pageCache[path] = CachedPage(fetched.baseUrl, fetched.html)
            }
        }
        return fetched.value
    }

    private fun parseCards(html: String, baseUrl: String): List<Manga> {
        val cards = parser.parseCards(html, baseUrl)
        if (cards.isEmpty() && "comic-list" !in html && "comic-item" !in html) {
            throw SourceException.Parse()
        }
        return cards
    }

    private data class CachedPage(val baseUrl: String, val html: String)

    private data class FetchedPage<T>(val baseUrl: String, val html: String, val value: T)

    private suspend fun <T> guarded(block: suspend () -> T): T {
        try {
            return block()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (timeout: SocketTimeoutException) {
            throw SourceException.Timeout(timeout)
        } catch (io: IOException) {
            throw SourceException.Network(io)
        } catch (source: SourceException) {
            throw source
        } catch (unexpected: Exception) {
            throw SourceException.Unknown(unexpected)
        }
    }

    companion object {
        const val SOURCE_ID = "manhuashe"
        const val DEFAULT_BASE_URL = "https://www.311s.com"
        val DEFAULT_BASE_URLS = listOf("https://www.311s.com", "https://311s.com")
        private const val CATEGORY_PAGE_SIZE = 34
        private const val SEARCH_PAGE_SIZE = 30
        private val CHAPTER_ID = Regex("""^\d+_\d+$""")
    }
}
