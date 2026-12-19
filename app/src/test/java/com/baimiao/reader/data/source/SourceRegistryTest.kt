package com.baimiao.reader.data.source

import com.baimiao.reader.core.model.ChapterListPage
import com.baimiao.reader.core.model.ComicPage
import com.baimiao.reader.core.model.Manga
import com.baimiao.reader.core.model.MangaListPage
import com.baimiao.reader.core.model.MangaSort
import com.baimiao.reader.core.model.SearchFilters
import com.baimiao.reader.core.model.SourceException
import com.baimiao.reader.core.model.SourceTag
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceRegistryTest {
    private class StubSource(
        override val id: String,
        override val name: String,
        override val isOfficial: Boolean = true,
    ) : ComicSource {
        override val description: String = ""
        override val websiteUrl: String = ""
        override val supportsLatest: Boolean = true

        override suspend fun popular(limit: Int, offset: Int): MangaListPage =
            MangaListPage(emptyList(), false)

        override suspend fun latest(limit: Int, offset: Int): MangaListPage =
            MangaListPage(emptyList(), false)

        override suspend fun search(
            filters: SearchFilters,
            limit: Int,
            offset: Int,
        ): MangaListPage = MangaListPage(emptyList(), false)

        override suspend fun manga(mangaId: String): Manga =
            throw SourceException.NotFound()

        override suspend fun chapters(
            mangaId: String,
            offset: Int,
            limit: Int,
        ): ChapterListPage = ChapterListPage(emptyList(), false)

        override suspend fun pages(chapterId: String, dataSaver: Boolean): List<ComicPage> =
            emptyList()

        override suspend fun tags(): List<SourceTag> = emptyList()

        override fun sortFor(query: String, sort: MangaSort): MangaSort = sort
    }

    @Test
    fun `unknown source id fails instead of silently resolving default`() {
        val registry = SourceRegistry(
            listOf(
                StubSource(id = "dongman", name = "咚漫"),
                StubSource(id = "mangadex", name = "MangaDex"),
            ),
        )

        assertEquals("dongman", registry.default.id)
        assertTrue(registry.contains("dongman"))
        assertFalse(registry.contains("missing"))

        val error = runCatching { registry.get("missing") }.exceptionOrNull()
        assertTrue(error is SourceException.NotFound)
    }

    @Test
    fun `known source id resolves strictly`() {
        val registry = SourceRegistry(
            listOf(
                StubSource(id = "dongman", name = "咚漫"),
                StubSource(id = "mangadex", name = "MangaDex"),
            ),
        )

        assertEquals("MangaDex", registry.get("mangadex").name)
    }
}
