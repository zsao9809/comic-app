package com.baimiao.reader.data.source

import com.baimiao.reader.core.model.ChapterListPage
import com.baimiao.reader.core.model.ComicPage
import com.baimiao.reader.core.model.Manga
import com.baimiao.reader.core.model.MangaListPage
import com.baimiao.reader.core.model.MangaSort
import com.baimiao.reader.core.model.SearchFilters
import com.baimiao.reader.core.model.SourceTag

/**
 * The boundary between the app and a legal content provider.
 *
 * Implementations translate provider payloads into the small domain vocabulary above. UI and
 * persistence never see provider-specific types, which keeps a future provider swap honest and
 * testable. Source calls are main-safe (they suspend) and cancellation-propagating.
 */
interface ComicSource {
    val id: String
    val name: String
    val description: String
    val websiteUrl: String
    val supportsLatest: Boolean

    suspend fun popular(limit: Int, offset: Int): MangaListPage

    suspend fun latest(limit: Int, offset: Int): MangaListPage

    suspend fun search(
        filters: SearchFilters,
        limit: Int,
        offset: Int,
    ): MangaListPage

    suspend fun manga(mangaId: String): Manga

    suspend fun chapters(
        mangaId: String,
        offset: Int,
        limit: Int,
    ): ChapterListPage

    suspend fun pages(chapterId: String, dataSaver: Boolean): List<ComicPage>

    suspend fun tags(): List<SourceTag>

    fun sortFor(query: String, sort: MangaSort): MangaSort = sort
}
