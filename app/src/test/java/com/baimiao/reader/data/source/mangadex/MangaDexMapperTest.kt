package com.baimiao.reader.data.source.mangadex

import com.baimiao.reader.core.model.ContentRating
import com.baimiao.reader.core.model.PublicationStatus
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MangaDexMapperTest {
    private val mapper = MangaDexMapper()

    private fun fixture(name: String): String =
        checkNotNull(javaClass.classLoader?.getResource("fixtures/mangadex/$name"))
            .readText()

    @Test
    fun `prefers alt title Han characters over romanised title`() {
        val page = Json.decodeFromString<MangaListResponseDto>(fixture("manga_list_zh.json"))
        val manga = mapper.toManga(page.data.first())

        assertEquals("山月记", manga.title)
        assertEquals("Mountain Moon", manga.altTitle)
        assertEquals("Shen Yan", manga.author)
        assertEquals("Shen Yan", manga.artist)
        assertEquals(PublicationStatus.ONGOING, manga.status)
        assertEquals(ContentRating.SAFE, manga.contentRating)
        assertEquals(2026, manga.year)
        assertEquals("12", manga.latestChapter)
        assertNotNull(manga.updatedAt)
        assertEquals(
            "https://uploads.mangadex.org/covers/11111111-1111-4111-8111-111111111111/cover-redacted.jpg.512.jpg",
            manga.coverUrl,
        )
    }

    @Test
    fun `description strips markup and preserves paragraph breaks`() {
        val page = Json.decodeFromString<MangaListResponseDto>(fixture("manga_list_zh.json"))
        val description = mapper.toManga(page.data.first()).description.orEmpty()

        assertTrue(description.contains("A quiet story about mountains."))
        assertTrue(description.contains("\nSecond line."))
        assertTrue(!description.contains("<p>"))
        assertTrue(!description.contains("<strong>"))
    }

    @Test
    fun `maps known and unknown tags without dropping unknown labels`() {
        val page = Json.decodeFromString<MangaListResponseDto>(fixture("manga_list_zh.json"))
        val tags = mapper.toManga(page.data.first()).tags

        assertEquals(listOf("奇幻", "Unmapped Feeling"), tags)
    }

    @Test
    fun `missing title cover and description use safe defaults`() {
        val page = Json.decodeFromString<MangaListResponseDto>(fixture("manga_list_zh.json"))
        val manga = mapper.toManga(page.data.last())

        assertEquals("Paper City", manga.title)
        assertNull(manga.description)
        assertNull(manga.altTitle)
        assertTrue(manga.tags.isEmpty())
        assertEquals(PublicationStatus.COMPLETED, manga.status)
    }

    @Test
    fun `chapter title falls back to chapter number and captures group`() {
        val feed = Json.decodeFromString<ChapterListResponseDto>(fixture("chapter_feed_zh.json"))
        val first = mapper.toChapter(feed.data.first(), "manga-1")
        val noTitle = mapper.toChapter(feed.data.last(), "manga-1")
        val external = mapper.toChapter(feed.data[2], "manga-1")

        assertEquals("The first gate", first.title)
        assertEquals("57.1", first.number)
        assertEquals("10", first.volume)
        assertEquals(18, first.pageCount)
        assertEquals("Example Group", first.scanlationGroup)
        assertTrue(first.isReadable)
        assertEquals("第 57.2 话", noTitle.title)
        assertTrue(!external.isReadable)
    }

    @Test
    fun `tags are localized and adult filter tags are excluded`() {
        val tags = mapper.toTags(
            listOf(
                TagDto(
                    id = "genre-1",
                    attributes = TagAttributesDto(
                        name = mapOf("en" to "Romance"),
                        group = "genre",
                    ),
                ),
                TagDto(
                    id = "adult-1",
                    attributes = TagAttributesDto(
                        name = mapOf("en" to "Hentai"),
                        group = "content",
                    ),
                ),
            ),
        )

        assertEquals(1, tags.size)
        assertEquals("恋爱", tags.first().name)
        assertEquals("题材", tags.first().group)
    }
}
