package com.baimiao.reader.testutil

import com.baimiao.reader.core.model.Chapter
import com.baimiao.reader.core.model.ChapterListPage
import com.baimiao.reader.core.model.ComicPage
import com.baimiao.reader.core.model.ContentRating
import com.baimiao.reader.core.model.Manga
import com.baimiao.reader.core.model.MangaListPage
import com.baimiao.reader.core.model.MangaSort
import com.baimiao.reader.core.model.PublicationStatus
import com.baimiao.reader.core.model.SearchFilters
import com.baimiao.reader.core.model.SourceException
import com.baimiao.reader.core.model.SourceTag
import com.baimiao.reader.data.source.ComicSource

class FakeComicSource : ComicSource {
    override val id: String = "fake"
    override val name: String = "Fake source"
    override val description: String = "Deterministic source for tests"
    override val websiteUrl: String = "https://example.invalid"
    override val supportsLatest: Boolean = true

    @Volatile
    var failure: SourceException? = null

    @Volatile
    var failPagesOnce: SourceException? = null
    var popularCalls = 0
    var latestCalls = 0
    var searchCalls = 0
    var lastSearchFilters: SearchFilters? = null

    val mangaList: List<Manga> = listOf(
        Manga(
            sourceId = id,
            id = "m1",
            title = "山月记",
            author = "沈砚",
            status = PublicationStatus.ONGOING,
            contentRating = ContentRating.SAFE,
            latestChapter = "12",
            tags = listOf("奇幻"),
        ),
        Manga(
            sourceId = id,
            id = "m2",
            title = "夜航",
            author = "迟野",
            status = PublicationStatus.COMPLETED,
            contentRating = ContentRating.SAFE,
            latestChapter = "8",
            tags = listOf("悬疑"),
        ),
    )

    val chapterList: List<Chapter> = (1..4).map { number ->
        Chapter(
            sourceId = id,
            id = "m1-c$number",
            mangaId = "m1",
            title = "第 $number 话",
            number = number.toString(),
            pageCount = 3,
        )
    }

    override suspend fun popular(limit: Int, offset: Int): MangaListPage {
        throwIfNeeded()
        popularCalls++
        return MangaListPage(mangaList.drop(offset).take(limit), hasMore = false, total = mangaList.size)
    }

    override suspend fun latest(limit: Int, offset: Int): MangaListPage {
        throwIfNeeded()
        latestCalls++
        return MangaListPage(mangaList.reversed().drop(offset).take(limit), hasMore = false, total = mangaList.size)
    }

    override suspend fun search(
        filters: SearchFilters,
        limit: Int,
        offset: Int,
    ): MangaListPage {
        throwIfNeeded()
        searchCalls++
        lastSearchFilters = filters
        val result = mangaList.filter { item ->
            filters.query.isBlank() || item.title.contains(filters.query)
        }
        return MangaListPage(result.drop(offset).take(limit), hasMore = false, total = result.size)
    }

    override suspend fun manga(mangaId: String): Manga {
        throwIfNeeded()
        return mangaList.first { it.id == mangaId }
    }

    override suspend fun chapters(mangaId: String, offset: Int, limit: Int): ChapterListPage {
        throwIfNeeded()
        val result = chapterList.drop(offset).take(limit)
        return ChapterListPage(result, hasMore = false, total = chapterList.size)
    }

    override suspend fun pages(chapterId: String, dataSaver: Boolean): List<ComicPage> {
        failPagesOnce?.let { error ->
            failPagesOnce = null
            throw error
        }
        throwIfNeeded()
        return listOf(
            ComicPage(0, "https://example.invalid/1.jpg"),
            ComicPage(1, "https://example.invalid/2.jpg"),
            ComicPage(2, "https://example.invalid/3.jpg"),
        )
    }

    override suspend fun tags(): List<SourceTag> {
        throwIfNeeded()
        return listOf(
            SourceTag("fantasy", "奇幻", "题材"),
            SourceTag("mystery", "悬疑", "题材"),
        )
    }

    override fun sortFor(query: String, sort: MangaSort): MangaSort = sort

    private fun throwIfNeeded() {
        failure?.let { throw it }
    }
}
