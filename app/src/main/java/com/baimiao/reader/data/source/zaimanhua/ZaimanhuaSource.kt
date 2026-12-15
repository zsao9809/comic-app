package com.baimiao.reader.data.source.zaimanhua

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
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerializationException
import okhttp3.OkHttpClient
import okhttp3.Request

class ZaimanhuaSource internal constructor(
    private val client: OkHttpClient,
    private val baseUrl: String = DEFAULT_BASE_URL,
    private val parser: ZaimanhuaParser = ZaimanhuaParser(),
) : ComicSource {
    override val id: String = SOURCE_ID
    override val name: String = "再漫画"
    override val description: String = "中文漫画聚合 · 非官方公开 API · 仅个人使用"
    override val websiteUrl: String = "https://www.zaimanhua.com"
    override val supportsLatest: Boolean = true

    private val detailCache = object : LinkedHashMap<String, ZaimanhuaMangaPage>(4, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ZaimanhuaMangaPage>?): Boolean =
            size > 4
    }
    private val detailMutex = Mutex()
    private val cacheEpoch = AtomicLong(0L)

    override suspend fun popular(limit: Int, offset: Int): MangaListPage = guarded {
        listPage(limit, offset, sortType = 2)
    }

    override suspend fun latest(limit: Int, offset: Int): MangaListPage = guarded {
        listPage(limit, offset, sortType = 1)
    }

    override suspend fun search(
        filters: SearchFilters,
        limit: Int,
        offset: Int,
    ): MangaListPage = guarded {
        val query = filters.query.trim()
        val page = offset.coerceAtLeast(0) / PAGE_SIZE + 1
        val url = if (query.isNotEmpty()) {
            val encoded = URLEncoder.encode(query, "UTF-8").replace("+", "%20")
            "$baseUrl/search/index?keyword=$encoded&page=$page&sort=0&size=$PAGE_SIZE"
        } else {
            filterUrl(page, sortType = 1)
        }
        val items = parser.parseList(fetchText(url))
        MangaListPage(
            items = items.take(limit.coerceAtLeast(1)),
            hasMore = items.size >= limit.coerceAtLeast(1),
            total = null,
        )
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
        val separator = chapterId.indexOf(':')
        if (separator <= 0 || separator == chapterId.lastIndex) throw SourceException.NotFound()
        val mangaId = chapterId.substring(0, separator)
        val chapter = chapterId.substring(separator + 1)
        val pages = parser.parsePages(fetchText("$baseUrl/comic/chapter/$mangaId/$chapter"))
        if (pages.isEmpty()) throw SourceException.NotFound()
        pages
    }

    override suspend fun tags(): List<SourceTag> = emptyList()

    override fun sortFor(query: String, sort: MangaSort): MangaSort = sort

    private suspend fun listPage(limit: Int, offset: Int, sortType: Int): MangaListPage {
        val page = offset.coerceAtLeast(0) / PAGE_SIZE + 1
        val items = parser.parseList(fetchText(filterUrl(page, sortType)))
        return MangaListPage(
            items = items.take(limit.coerceAtLeast(1)),
            hasMore = items.size >= limit.coerceAtLeast(1),
            total = null,
        )
    }

    private fun filterUrl(page: Int, sortType: Int): String =
        "$baseUrl/comic/filter/list?status=0&theme=0&zone=0&cate=0&sortType=$sortType&page=$page&size=$PAGE_SIZE"

    override fun clearTransientCache() {
        synchronized(detailCache) {
            cacheEpoch.incrementAndGet()
            detailCache.clear()
        }
    }

    override fun speedTestEndpoints(): List<SourceEndpointProbe> = listOf(
        SourceEndpointProbe(
            id = "zaimanhua-filter-api",
            name = "分类列表 API",
            url = "$baseUrl/comic/filter/list?status=0&theme=0&zone=0&cate=0&sortType=1&page=1&size=20",
            kind = SourceEndpointKind.API,
            headers = mapOf(
                "Accept" to "application/json",
                "Accept-Language" to "zh-CN,zh;q=0.9",
            ),
        ),
        SourceEndpointProbe(
            id = "zaimanhua-website",
            name = "网站首页",
            url = "https://www.zaimanhua.com/",
            kind = SourceEndpointKind.API,
        ),
        SourceEndpointProbe(
            id = "zaimanhua-images",
            name = "图片 CDN · images.zaimanhua.com",
            url = "https://images.zaimanhua.com/",
            kind = SourceEndpointKind.IMAGE,
        ),
        SourceEndpointProbe(
            id = "zaimanhua-i",
            name = "图片 CDN · i.zaimanhua.com",
            url = "https://i.zaimanhua.com/",
            kind = SourceEndpointKind.IMAGE,
        ),
    )

    private suspend fun detail(mangaId: String): ZaimanhuaMangaPage {
        synchronized(detailCache) { detailCache[mangaId] }?.let { return it }
        return detailMutex.withLock {
            val snapshot = synchronized(detailCache) {
                detailCache[mangaId] to cacheEpoch.get()
            }
            snapshot.first?.let { return@withLock it }
            val epoch = snapshot.second
            val parsed = fetchDetail(mangaId)
            synchronized(detailCache) {
                if (cacheEpoch.get() == epoch) detailCache[mangaId] = parsed
            }
            parsed
        }
    }

    private suspend fun fetchDetail(mangaId: String): ZaimanhuaMangaPage {
        var last: Exception? = null
        repeat(2) { attempt ->
            try {
                return parser.parseDetail(
                    fetchText("$baseUrl/comic/detail/$mangaId?channel=android"),
                    mangaId,
                )
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (notFound: SourceException.NotFound) {
                throw notFound
            } catch (error: Exception) {
                last = error
                if (attempt == 0) delay(250)
            }
        }
        throw last ?: SourceException.Parse()
    }

    private suspend fun fetchText(url: String): String {
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("Accept-Language", "zh-CN,zh;q=0.9")
            .build()
        return client.awaitSourceText(request)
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
        } catch (parse: SerializationException) {
            throw SourceException.Parse(parse)
        } catch (source: SourceException) {
            throw source
        } catch (unexpected: Exception) {
            throw SourceException.Unknown(unexpected)
        }
    }

    companion object {
        const val SOURCE_ID = "zaimanhua"
        const val DEFAULT_BASE_URL = "https://v4api.zaimanhua.com/app/v1"
        private const val PAGE_SIZE = 20
    }
}
