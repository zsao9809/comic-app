package com.baimiao.reader.data.repository

import com.baimiao.reader.core.model.ChapterListPage
import com.baimiao.reader.core.model.ComicPage
import com.baimiao.reader.core.model.Manga
import com.baimiao.reader.core.model.MangaListPage
import com.baimiao.reader.core.model.MangaSort
import com.baimiao.reader.core.model.SearchFilters
import com.baimiao.reader.core.model.SourceTag
import com.baimiao.reader.data.source.SourceRegistry

class CatalogRepository(
    private val sources: SourceRegistry,
) {
    val availableSources get() = sources.all

    fun sourceName(sourceId: String): String = sources.get(sourceId).name

    suspend fun popular(sourceId: String = SourceRegistry.DEFAULT_SOURCE_ID, offset: Int, limit: Int = PAGE_SIZE): MangaListPage =
        sources.get(sourceId).popular(limit, offset)

    suspend fun latest(sourceId: String = SourceRegistry.DEFAULT_SOURCE_ID, offset: Int, limit: Int = PAGE_SIZE): MangaListPage =
        sources.get(sourceId).latest(limit, offset)

    suspend fun search(
        filters: SearchFilters,
        offset: Int,
        limit: Int = PAGE_SIZE,
        sourceId: String = SourceRegistry.DEFAULT_SOURCE_ID,
    ): MangaListPage = sources.get(sourceId).search(filters, limit, offset)

    suspend fun manga(mangaId: String, sourceId: String = SourceRegistry.DEFAULT_SOURCE_ID): Manga =
        sources.get(sourceId).manga(mangaId)

    suspend fun chapters(
        mangaId: String,
        sourceId: String = SourceRegistry.DEFAULT_SOURCE_ID,
        offset: Int,
        limit: Int = CHAPTER_PAGE_SIZE,
    ): ChapterListPage = sources.get(sourceId).chapters(mangaId, offset, limit)

    suspend fun pages(
        chapterId: String,
        sourceId: String = SourceRegistry.DEFAULT_SOURCE_ID,
        dataSaver: Boolean,
    ): List<ComicPage> = sources.get(sourceId).pages(chapterId, dataSaver)

    suspend fun tags(sourceId: String = SourceRegistry.DEFAULT_SOURCE_ID): List<SourceTag> =
        sources.get(sourceId).tags()

    fun normalizedSort(query: String, sort: MangaSort): MangaSort =
        sources.default.sortFor(query, sort)

    companion object {
        const val PAGE_SIZE = 20
        const val CHAPTER_PAGE_SIZE = 100
    }
}
