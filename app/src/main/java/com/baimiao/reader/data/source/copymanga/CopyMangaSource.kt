package com.baimiao.reader.data.source.copymanga

import com.baimiao.reader.core.model.ChapterListPage
import com.baimiao.reader.core.model.ComicPage
import com.baimiao.reader.core.model.Manga
import com.baimiao.reader.core.model.MangaListPage
import com.baimiao.reader.core.model.MangaSort
import com.baimiao.reader.core.model.SearchFilters
import com.baimiao.reader.core.model.SourceException
import com.baimiao.reader.core.model.SourceTag
import com.baimiao.reader.data.source.ComicSource
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.URLEncoder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import okhttp3.OkHttpClient
import okhttp3.Request

class CopyMangaSource internal constructor(
    private val client: OkHttpClient,
    private val apiBaseUrl: String = DEFAULT_API_BASE_URL,
    private val webBaseUrl: String = DEFAULT_WEB_BASE_URL,
    private val parser: CopyMangaParser = CopyMangaParser(),
) : ComicSource {
    override val id: String = SOURCE_ID
    override val name: String = "拷贝漫画"
    override val description: String = "中文漫画聚合 · 非官方公开页面 · 仅个人使用"
    override val websiteUrl: String = webBaseUrl
    override val supportsLatest: Boolean = true

    private val detailCache = object : LinkedHashMap<String, CopyMangaDetailPage>(4, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CopyMangaDetailPage>?): Boolean =
            size > 4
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
            val body = fetchText(
                "$apiBaseUrl/search/comic?platform=1&q=$encoded&q_type=&limit=$safeLimit&offset=$safeOffset",
                api = true,
            )
            val (items, total) = parser.parseListItems(body)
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

        val webPages = runCatching { webPages(mangaId, uuid) }.getOrNull()
        if (!webPages.isNullOrEmpty()) return@guarded webPages

        val body = fetchText("$apiBaseUrl/comic/$mangaId/chapter2/$uuid?platform=1", api = true)
        val pages = parser.parsePages(body)
        if (pages.isEmpty()) throw SourceException.NotFound()
        pages
    }

    override suspend fun tags(): List<SourceTag> = emptyList()

    override fun sortFor(query: String, sort: MangaSort): MangaSort = sort

    private suspend fun listPage(limit: Int, offset: Int, ordering: String): MangaListPage {
        val safeOffset = offset.coerceAtLeast(0)
        val safeLimit = limit.coerceIn(1, MAX_LIMIT)
        val body = fetchText(
            "$apiBaseUrl/comics?ordering=$ordering&limit=$safeLimit&offset=$safeOffset",
            api = true,
        )
        val (items, total) = parser.parseListItems(body)
        return MangaListPage(
            items = items.take(safeLimit),
            hasMore = safeOffset + items.size < total,
            total = total,
        )
    }

    private suspend fun detail(mangaId: String): CopyMangaDetailPage {
        synchronized(detailCache) { detailCache[mangaId] }?.let { return it }
        val parsed = parser.parseDetail(
            fetchText("$apiBaseUrl/comic2/$mangaId?platform=1", api = true),
        )
        synchronized(detailCache) { detailCache[mangaId] = parsed }
        return parsed
    }

    private suspend fun fetchChapters(
        mangaId: String,
        group: CopyMangaGroup,
    ): Pair<List<com.baimiao.reader.core.model.Chapter>, Int> {
        val chapters = mutableListOf<com.baimiao.reader.core.model.Chapter>()
        var total = 0
        while (true) {
            val body = fetchText(
                "$apiBaseUrl/comic/$mangaId/group/${group.pathWord}/chapters" +
                    "?limit=$CHAPTER_PAGE_SIZE&offset=${chapters.size}&platform=1",
                api = true,
            )
            val (page, pageTotal) = parser.parseChapters(body, mangaId, group)
            total = pageTotal
            chapters += page
            if (page.isEmpty() || chapters.size >= total) break
        }
        return chapters to total
    }

    private suspend fun webPages(mangaId: String, uuid: String): List<ComicPage> {
        val html = fetchText(
            "$webBaseUrl/comic/$mangaId/chapter/$uuid",
            api = false,
            desktop = true,
        )
        val key = CCT_REGEX.find(html)?.groupValues?.get(1) ?: return emptyList()
        val contentKey = CONTENT_KEY_REGEX.find(html)?.groupValues?.get(1).orEmpty()
        if (contentKey.isEmpty()) return emptyList()
        return parser.parseWebPages(key, contentKey)
    }

    private suspend fun fetchText(url: String, api: Boolean, desktop: Boolean = false): String =
        withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url(url)
                .header("Accept", if (api) "application/json" else "text/html,application/xhtml+xml")
                .header("Accept-Language", "zh-CN,zh;q=0.9")
                .apply {
                    if (api) {
                        header("platform", "1")
                        header("version", WEB_VERSION)
                    }
                    if (desktop) {
                        header(
                            "User-Agent",
                            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                                "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36",
                        )
                    }
                }
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    when (response.code) {
                        404 -> throw SourceException.NotFound()
                        429 -> throw SourceException.RateLimited(
                            response.header("Retry-After")?.toLongOrNull(),
                        )
                        else -> throw SourceException.Http(response.code)
                    }
                }
                response.body?.string()?.takeIf { it.isNotBlank() }
                    ?: throw SourceException.Parse()
            }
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
        const val SOURCE_ID = "copymanga"
        const val DEFAULT_API_BASE_URL = "https://api.copy4000.com/api/v3"
        const val DEFAULT_WEB_BASE_URL = "https://www.copy4000.com"
        private const val WEB_VERSION = "2026.10.16"
        private const val MAX_LIMIT = 100
        private const val CHAPTER_PAGE_SIZE = 500
        private val CCT_REGEX = Regex("""var cct = '([^']*)'""")
        private val CONTENT_KEY_REGEX = Regex("""var contentKey = '([^']*)'""")
    }
}
