package com.baimiao.reader.data.source.dongman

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
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request

class DongmanSource internal constructor(
    private val client: OkHttpClient,
    private val baseUrl: String = DEFAULT_BASE_URL,
    private val parser: DongmanParser = DongmanParser(),
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val cacheTtlMillis: Long = DEFAULT_CACHE_TTL_MILLIS,
) : ComicSource {
    override val id: String = SOURCE_ID
    override val name: String = "咚漫"
    override val description: String = "咚漫官方免费章节 · 简体中文条漫"
    override val websiteUrl: String = "https://www.dongmanmanhua.cn"
    override val supportsLatest: Boolean = true
    override val supportedSorts: Set<MangaSort> = emptySet()
    override val supportsTagFilter: Boolean = false
    override val supportsMultiTagFilter: Boolean = false

    private data class CacheEntry<T>(val value: T, val fetchedAt: Long)

    @Volatile
    private var rankingCache: CacheEntry<List<Manga>>? = null

    @Volatile
    private var latestCache: CacheEntry<List<Manga>>? = null

    private val listCache = object : LinkedHashMap<String, CacheEntry<DongmanMangaPage>>(4, 0.75f, true) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<String, CacheEntry<DongmanMangaPage>>?,
        ): Boolean = size > 4
    }

    private val cacheEpoch = AtomicLong(0L)

    override suspend fun popular(limit: Int, offset: Int): MangaListPage = guarded {
        page(ranking(), offset, limit)
    }

    override suspend fun latest(limit: Int, offset: Int): MangaListPage = guarded {
        page(latest(), offset, limit)
    }

    override suspend fun search(
        filters: SearchFilters,
        limit: Int,
        offset: Int,
    ): MangaListPage = guarded {
        val query = filters.query.trim()
        if (query.isEmpty()) {
            val all = ranking().let { items ->
                if (filters.statuses.isEmpty()) items else items.filter { it.status in filters.statuses }
            }
            return@guarded page(all, offset, limit)
        }

        val safeLimit = limit.coerceAtLeast(1)
        val collected = mutableListOf<Manga>()
        var total = 0
        var start = offset.coerceAtLeast(0) + 1
        while (collected.size < safeLimit) {
            val body = fetchForm(
                url = "$baseUrl/searchResult",
                fields = listOf(
                    "keyword" to query,
                    "searchType" to "WEBTOON",
                    "start" to start.toString(),
                ),
            )
            val page = parser.parseSearch(body)
            total = page.total
            if (page.items.isEmpty()) break
            collected += page.items
            start += page.items.size
            if (start > total) break
        }
        MangaListPage(
            items = collected.take(safeLimit),
            hasMore = offset.coerceAtLeast(0) + collected.size < total,
            total = total,
        )
    }

    override suspend fun manga(mangaId: String): Manga = guarded {
        listPage(mangaId).manga
    }

    override suspend fun chapters(
        mangaId: String,
        offset: Int,
        limit: Int,
    ): ChapterListPage = guarded {
        val all = listPage(mangaId).chapters
        val safeOffset = offset.coerceAtLeast(0)
        val items = all.drop(safeOffset).take(limit.coerceAtLeast(1))
        ChapterListPage(
            items = items,
            hasMore = safeOffset + items.size < all.size,
            total = all.size,
        )
    }

    override suspend fun pages(chapterId: String, dataSaver: Boolean): List<ComicPage> = guarded {
        val separator = chapterId.indexOf(':')
        if (separator <= 0 || separator == chapterId.lastIndex) throw SourceException.NotFound()
        val titleNo = chapterId.substring(0, separator)
        val episodeNo = chapterId.substring(separator + 1)
        val html = fetchText("$baseUrl/viewer?titleNo=$titleNo&episodeNo=$episodeNo")
        parser.parseViewerPages(html).ifEmpty { throw SourceException.NotFound() }
    }

    override suspend fun tags(): List<SourceTag> = emptyList()

    override fun sortFor(query: String, sort: MangaSort): MangaSort =
        if (sort == MangaSort.RELEVANCE && query.isBlank()) MangaSort.POPULAR else sort

    private suspend fun ranking(): List<Manga> {
        val snapshot = synchronized(listCache) {
            fresh(rankingCache) to cacheEpoch.get()
        }
        snapshot.first?.let { return it }
        val epoch = snapshot.second
        val parsed = parser.parseCards(fetchText("$baseUrl/ranking"))
        if (parsed.isEmpty()) throw SourceException.Parse()
        cacheIfCurrent(epoch) { rankingCache = CacheEntry(parsed, clock()) }
        return parsed
    }

    private suspend fun latest(): List<Manga> {
        val snapshot = synchronized(listCache) {
            fresh(latestCache) to cacheEpoch.get()
        }
        snapshot.first?.let { return it }
        val epoch = snapshot.second
        val parsed = parser.parseCards(fetchText("$baseUrl/dailySchedule"))
        if (parsed.isEmpty()) throw SourceException.Parse()
        cacheIfCurrent(epoch) { latestCache = CacheEntry(parsed, clock()) }
        return parsed
    }

    private suspend fun listPage(mangaId: String): DongmanMangaPage {
        val snapshot = synchronized(listCache) {
            fresh(listCache[mangaId]) to cacheEpoch.get()
        }
        snapshot.first?.let { return it }
        val epoch = snapshot.second
        val html = fetchText("$baseUrl/episodeList?titleNo=$mangaId")
        val parsed = parser.parseMangaPage(html, mangaId)
        cacheIfCurrent(epoch) { listCache[mangaId] = CacheEntry(parsed, clock()) }
        return parsed
    }

    private fun cacheIfCurrent(epoch: Long, write: () -> Unit) {
        synchronized(listCache) {
            if (cacheEpoch.get() == epoch) write()
        }
    }

    /** Drops all cached rankings and manga pages so the next request sees fresh data. */
    override fun clearTransientCache() {
        synchronized(listCache) {
            cacheEpoch.incrementAndGet()
            rankingCache = null
            latestCache = null
            listCache.clear()
        }
    }

    override fun speedTestEndpoints(): List<SourceEndpointProbe> = listOf(
        SourceEndpointProbe(
            id = "dongman-ranking-api",
            name = "榜单 API",
            url = "$baseUrl/ranking",
            kind = SourceEndpointKind.API,
            headers = mapOf("Accept-Language" to "zh-CN"),
        ),
        SourceEndpointProbe(
            id = "dongman-daily-api",
            name = "日更 API",
            url = "$baseUrl/dailySchedule",
            kind = SourceEndpointKind.API,
            headers = mapOf("Accept-Language" to "zh-CN"),
        ),
        SourceEndpointProbe(
            id = "dongman-website",
            name = "网站首页",
            url = "https://www.dongmanmanhua.cn/",
            kind = SourceEndpointKind.API,
        ),
        SourceEndpointProbe(
            id = "dongman-cdn",
            name = "图片 CDN · cdn.dongmanmanhua.cn",
            url = "https://cdn.dongmanmanhua.cn/",
            kind = SourceEndpointKind.IMAGE,
        ),
        SourceEndpointProbe(
            id = "dongman-cdn-sns",
            name = "图片 CDN · cdn-sns.dongmanmanhua.cn",
            url = "https://cdn-sns.dongmanmanhua.cn/",
            kind = SourceEndpointKind.IMAGE,
        ),
    )

    /** Drops the cached detail/chapter page for one title. */
    fun clearMangaCache(mangaId: String) {
        synchronized(listCache) {
            cacheEpoch.incrementAndGet()
            listCache.remove(mangaId)
        }
    }

    private fun <T> fresh(entry: CacheEntry<T>?): T? {
        if (entry == null) return null
        val age = clock() - entry.fetchedAt
        return if (age in 0 until cacheTtlMillis) entry.value else null
    }

    private fun page(all: List<Manga>, offset: Int, limit: Int): MangaListPage {
        val safeOffset = offset.coerceAtLeast(0)
        val safeLimit = limit.coerceAtLeast(1)
        val items = all.drop(safeOffset).take(safeLimit)
        return MangaListPage(
            items = items,
            hasMore = safeOffset + items.size < all.size,
            total = all.size,
        )
    }

    private suspend fun fetchText(url: String): String = fetch(url, null)

    private suspend fun fetchForm(url: String, fields: List<Pair<String, String>>): String {
        val body = FormBody.Builder().apply {
            fields.forEach { (name, value) -> add(name, value) }
        }.build()
        return fetch(url, body)
    }

    private suspend fun fetch(url: String, form: FormBody?): String {
        val request = Request.Builder()
            .url(url)
            .header("Accept-Language", "zh-CN,zh;q=0.9")
            .apply {
                if (form != null) post(form)
            }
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
        const val SOURCE_ID = "dongman"
        const val DEFAULT_BASE_URL = "https://m.dongmanmanhua.cn"
        const val DEFAULT_CACHE_TTL_MILLIS = 60_000L
    }
}
