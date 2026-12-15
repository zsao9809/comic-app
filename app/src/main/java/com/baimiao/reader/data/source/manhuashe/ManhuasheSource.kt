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
    private val baseUrl: String = DEFAULT_BASE_URL,
    private val parser: ManhuasheParser = ManhuasheParser(),
) : ComicSource {
    override val id: String = SOURCE_ID
    override val name: String = "漫画社"
    override val description: String = "中文全本漫画聚合 · 非官方公开页面 · 仅个人使用"
    override val websiteUrl: String = baseUrl
    override val supportsLatest: Boolean = true

    private val pageCache = object : LinkedHashMap<String, String>(6, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean = size > 6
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
            categoryUrl(page, tagId = null)
        }
        MangaListPage(items = items, hasMore = hasMore, total = null)
    }

    override suspend fun latest(limit: Int, offset: Int): MangaListPage = guarded {
        val all = parser.parseCards(fetchText("$baseUrl/custom/new"))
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
                searchUrl(query, page)
            }
            return@guarded MangaListPage(items = items, hasMore = hasMore, total = null)
        }
        if (tagId != null) {
            val (items, hasMore) = collect(offset, limit, CATEGORY_PAGE_SIZE) { page ->
                categoryUrl(page, tagId = tagId)
            }
            return@guarded MangaListPage(items = items, hasMore = hasMore, total = null)
        }
        val (items, hasMore) = collect(offset, limit, CATEGORY_PAGE_SIZE) { page ->
            categoryUrl(page, tagId = null)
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
        val pages = parser.parsePages(fetchText("$baseUrl/chapter_$chapterId.html"))
        if (pages.isEmpty()) throw SourceException.NotFound()
        pages
    }

    override suspend fun tags(): List<SourceTag> = guarded {
        val snapshot = synchronized(cacheLock) {
            tagsCache to cacheEpoch.get()
        }
        snapshot.first?.let { return@guarded it }
        val epoch = snapshot.second
        val tags = parser.parseTags(fetchText(categoryUrl(page = 1, tagId = null)))
        synchronized(cacheLock) {
            if (cacheEpoch.get() == epoch) tagsCache = tags
        }
        tags
    }

    override fun sortFor(query: String, sort: MangaSort): MangaSort = sort

    override fun clearTransientCache() {
        synchronized(cacheLock) {
            cacheEpoch.incrementAndGet()
            pageCache.clear()
            detailCache.clear()
            tagsCache = null
        }
    }

    override fun speedTestEndpoints(): List<SourceEndpointProbe> {
        val headers = mapOf(
            "Referer" to "$baseUrl/",
            "Accept-Language" to "zh-CN,zh;q=0.9",
        )
        return listOf(
            SourceEndpointProbe(
                id = "manhuashe-category-api",
                name = "分类列表 API",
                url = "$baseUrl/category/",
                kind = SourceEndpointKind.API,
                headers = headers,
            ),
            SourceEndpointProbe(
                id = "manhuashe-new-api",
                name = "新作 API",
                url = "$baseUrl/custom/new",
                kind = SourceEndpointKind.API,
                headers = headers,
            ),
            SourceEndpointProbe(
                id = "manhuashe-website",
                name = "网站首页",
                url = "$baseUrl/",
                kind = SourceEndpointKind.API,
                headers = headers,
            ),
            SourceEndpointProbe(
                id = "manhuashe-cdn-comic",
                name = "图片 CDN · comic.5um.net",
                url = "https://comic.5um.net/",
                kind = SourceEndpointKind.IMAGE,
                headers = mapOf("Referer" to "$baseUrl/"),
                note = "图片 CDN",
            ),
            SourceEndpointProbe(
                id = "manhuashe-cdn-manhua",
                name = "图片 CDN · manhua.5um.net",
                url = "https://manhua.5um.net/",
                kind = SourceEndpointKind.IMAGE,
                headers = mapOf("Referer" to "$baseUrl/"),
                note = "图片 CDN",
            ),
        )
    }

    private suspend fun detail(mangaId: String): ManhuasheMangaPage {
        val snapshot = synchronized(cacheLock) {
            detailCache[mangaId] to cacheEpoch.get()
        }
        snapshot.first?.let { return it }
        val epoch = snapshot.second
        val parsed = parser.parseMangaPage(fetchText("$baseUrl/comic_$mangaId.html"), mangaId)
        synchronized(cacheLock) {
            if (cacheEpoch.get() == epoch) detailCache[mangaId] = parsed
        }
        return parsed
    }

    private suspend fun collect(
        offset: Int,
        limit: Int,
        pageSize: Int,
        buildUrl: (Int) -> String,
    ): Pair<List<Manga>, Boolean> {
        val safeOffset = offset.coerceAtLeast(0)
        val safeLimit = limit.coerceAtLeast(1)
        var page = safeOffset / pageSize + 1
        var skip = safeOffset % pageSize
        val items = mutableListOf<Manga>()
        var lastPageFull = false
        while (items.size < safeLimit) {
            val cards = parser.parseCards(fetchText(buildUrl(page)))
            if (cards.isEmpty()) break
            lastPageFull = cards.size >= pageSize
            items += cards.drop(skip).take(safeLimit - items.size)
            skip = 0
            page++
            if (!lastPageFull) break
        }
        return items to (items.size == safeLimit && lastPageFull)
    }

    private fun categoryUrl(page: Int, tagId: String?): String {
        val base = if (tagId == null) {
            "$baseUrl/category/"
        } else {
            "$baseUrl/category/tags/$tagId/"
        }
        return if (page <= 1) base else "${base.trimEnd('/')}/page/$page"
    }

    private fun searchUrl(query: String, page: Int): String {
        val encodedQuery = URLEncoder.encode(query, "UTF-8").replace("+", "%20")
        val base = "$baseUrl/search/$encodedQuery"
        return if (page <= 1) base else "$base/page/$page"
    }

    private suspend fun fetchText(url: String): String {
        val snapshot = synchronized(cacheLock) {
            pageCache[url] to cacheEpoch.get()
        }
        snapshot.first?.let { return it }
        val epoch = snapshot.second
        val request = Request.Builder()
            .url(url)
            .header("Referer", "$baseUrl/")
            .header("Accept-Language", "zh-CN,zh;q=0.9")
            .build()
        val html = client.awaitSourceText(request)
        synchronized(cacheLock) {
            if (cacheEpoch.get() == epoch) pageCache[url] = html
        }
        return html
    }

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
        private const val CATEGORY_PAGE_SIZE = 34
        private const val SEARCH_PAGE_SIZE = 30
        private val CHAPTER_ID = Regex("""^\d+_\d+$""")
    }
}
