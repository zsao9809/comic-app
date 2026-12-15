package com.baimiao.reader.data.source.mangadex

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
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import retrofit2.HttpException

class MangaDexSource internal constructor(
    private val api: MangaDexApi,
    private val mapper: MangaDexMapper = MangaDexMapper(),
    private val sourceLanguage: String = "zh",
) : ComicSource {
    override val id: String = "mangadex"
    override val name: String = "MangaDex"
    override val description: String =
        "MangaDex 公共 API · 仅中文与繁体中文章节 · 仅展示安全内容分级"
    override val websiteUrl: String = "https://mangadex.org"
    override val supportsLatest: Boolean = true
    override val supportsAuthorSearch: Boolean = false
    override val supportsTagSearch: Boolean = false

    @Volatile
    private var cachedTags: List<SourceTag>? = null

    private val tagsLock = Any()
    private val cacheEpoch = AtomicLong(0L)

    override suspend fun popular(limit: Int, offset: Int): MangaListPage = guarded {
        val response = api.mangaList(
            limit = limit.coerceIn(1, MAX_LIMIT),
            offset = offset.coerceAtLeast(0),
            orderFollowedCount = "desc",
        )
        response.toDomainPage(offset)
    }

    override suspend fun latest(limit: Int, offset: Int): MangaListPage = guarded {
        val response = api.mangaList(
            limit = limit.coerceIn(1, MAX_LIMIT),
            offset = offset.coerceAtLeast(0),
            orderLatestChapter = "desc",
        )
        response.toDomainPage(offset)
    }

    override suspend fun search(
        filters: SearchFilters,
        limit: Int,
        offset: Int,
    ): MangaListPage = guarded {
        val title = filters.query.trim().takeIf { it.isNotEmpty() }
        val order = effectiveSort(title, filters.sort)
        val response = api.mangaList(
            limit = limit.coerceIn(1, MAX_LIMIT),
            offset = offset.coerceAtLeast(0),
            title = title,
            includedTags = filters.tagIds.toList().sorted(),
            includedTagsMode = "AND",
            statuses = filters.statuses.map { it.wireValue },
            orderFollowedCount = "desc".takeIf { order == MangaSort.POPULAR },
            orderLatestChapter = "desc".takeIf { order == MangaSort.LATEST },
            orderRelevance = "desc".takeIf { order == MangaSort.RELEVANCE && title != null },
            orderTitle = "asc".takeIf { order == MangaSort.TITLE },
            orderYear = "desc".takeIf { order == MangaSort.YEAR },
        )
        response.toDomainPage(offset)
    }

    override suspend fun manga(mangaId: String): Manga = guarded {
        val response = api.manga(mangaId)
        mapper.toManga(response.data)
    }

    override suspend fun chapters(
        mangaId: String,
        offset: Int,
        limit: Int,
    ): ChapterListPage = guarded {
        val response = api.chapterFeed(
            mangaId = mangaId,
            limit = limit.coerceIn(1, MAX_CHAPTER_LIMIT),
            offset = offset.coerceAtLeast(0),
        )
        ChapterListPage(
            items = response.data
                .map { mapper.toChapter(it, mangaId) }
                .filter { it.isReadable },
            hasMore = response.offset + response.data.size < response.total,
            total = response.total,
        )
    }

    override suspend fun pages(chapterId: String, dataSaver: Boolean): List<ComicPage> = guarded {
        val response = api.atHome(chapterId)
        val filenames = if (dataSaver && response.chapter.dataSaver.isNotEmpty()) {
            response.chapter.dataSaver
        } else {
            response.chapter.data
        }
        if (response.baseUrl.isBlank() || response.chapter.hash.isBlank() || filenames.isEmpty()) {
            throw SourceException.NotFound()
        }
        val mode = if (dataSaver && response.chapter.dataSaver.isNotEmpty()) "data-saver" else "data"
        val base = response.baseUrl.trimEnd('/')
        filenames.mapIndexed { index, filename ->
            ComicPage(
                index = index,
                imageUrl = "$base/$mode/${response.chapter.hash}/$filename",
            )
        }
    }

    override suspend fun tags(): List<SourceTag> {
        val snapshot = synchronized(tagsLock) {
            cachedTags to cacheEpoch.get()
        }
        snapshot.first?.let { return it }
        val epoch = snapshot.second
        return guarded {
            val mapped = mapper.toTags(api.tags().data)
            synchronized(tagsLock) {
                if (cacheEpoch.get() == epoch) cachedTags = mapped
            }
            mapped
        }
    }

    override fun clearTransientCache() {
        synchronized(tagsLock) {
            cacheEpoch.incrementAndGet()
            cachedTags = null
        }
    }

    override fun speedTestEndpoints(): List<SourceEndpointProbe> = listOf(
        SourceEndpointProbe(
            id = "mangadex-manga-list-api",
            name = "作品列表 API",
            url = "https://api.mangadex.org/manga?limit=1",
            kind = SourceEndpointKind.API,
        ),
        SourceEndpointProbe(
            id = "mangadex-tags-api",
            name = "标签 API",
            url = "https://api.mangadex.org/manga/tag",
            kind = SourceEndpointKind.API,
        ),
        SourceEndpointProbe(
            id = "mangadex-uploads",
            name = "封面 CDN",
            url = "https://uploads.mangadex.org/",
            kind = SourceEndpointKind.IMAGE,
            note = "章节图片由 @Home 接口返回的动态节点提供，需实际阅读时验证",
        ),
        SourceEndpointProbe(
            id = "mangadex-website",
            name = "网站首页",
            url = "https://mangadex.org/",
            kind = SourceEndpointKind.API,
        ),
    )

    override fun sortFor(query: String, sort: MangaSort): MangaSort =
        if (sort == MangaSort.RELEVANCE && query.isBlank()) MangaSort.POPULAR else sort

    private fun effectiveSort(query: String?, requested: MangaSort): MangaSort =
        if (requested == MangaSort.RELEVANCE && query.isNullOrBlank()) MangaSort.POPULAR else requested

    private fun MangaListResponseDto.toDomainPage(requestedOffset: Int): MangaListPage {
        val items = data.map(mapper::toManga)
        val resolvedOffset = if (offset > 0) offset else requestedOffset
        return MangaListPage(
            items = items,
            hasMore = items.isNotEmpty() && resolvedOffset + items.size < total,
            total = total,
        )
    }

    private suspend fun <T> guarded(block: suspend () -> T): T {
        try {
            return block()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (timeout: SocketTimeoutException) {
            throw SourceException.Timeout(timeout)
        } catch (http: HttpException) {
            when (http.code()) {
                404 -> throw SourceException.NotFound()
                429 -> {
                    val retryAfter = http.response()?.headers()
                        ?.get("Retry-After")
                        ?.toLongOrNull()
                    throw SourceException.RateLimited(retryAfter)
                }
                else -> throw SourceException.Http(http.code())
            }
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

    private companion object {
        const val MAX_LIMIT = 100
        const val MAX_CHAPTER_LIMIT = 100
    }
}
