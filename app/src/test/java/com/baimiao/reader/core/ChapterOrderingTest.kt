package com.baimiao.reader.core

import com.baimiao.reader.core.model.Chapter
import com.baimiao.reader.core.model.ChapterOrdering
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChapterOrderingTest {
    private fun chapter(
        id: String,
        number: String?,
        volume: String? = null,
        language: String = "zh",
        pages: Int = 10,
        title: String = if (number != null) "Chapter $number" else "Oneshot",
        publishedAt: Long = 0L,
    ) = Chapter(
        sourceId = "test",
        id = id,
        mangaId = "manga",
        title = title,
        number = number,
        volume = volume,
        language = language,
        pageCount = pages,
        publishedAt = publishedAt,
    )

    @Test
    fun `numeric chapter order handles decimals and avoids string sorting`() {
        val chapters = listOf(
            chapter("ten", "10"),
            chapter("two", "2"),
            chapter("57-2", "57.2"),
            chapter("57-1", "57.1"),
        )

        val ascending = ChapterOrdering.sortedAscending(chapters).map { it.id }

        assertEquals(listOf("two", "ten", "57-1", "57-2"), ascending)
    }

    @Test
    fun `extension chapters stay last in both directions`() {
        val chapters = listOf(
            chapter("null", null),
            chapter("1", "1"),
            chapter("2", "2"),
        )

        assertEquals(
            listOf("1", "2", "null"),
            ChapterOrdering.sortedAscending(chapters).map { it.id },
        )
        assertEquals(
            listOf("2", "1", "null"),
            ChapterOrdering.sorted(chapters, descending = true).map { it.id },
        )
    }

    @Test
    fun `duplicate chapter prefers simplified Chinese then more pages then newer`() {
        val chapters = listOf(
            chapter("hk", "3", language = "zh-hk", pages = 20, publishedAt = 30),
            chapter("zh-old", "3", language = "zh", pages = 10, publishedAt = 10),
            chapter("zh-new", "3", language = "zh", pages = 10, publishedAt = 20),
            chapter("zh-long", "3", language = "zh", pages = 18, publishedAt = 5),
        )

        val deduped = ChapterOrdering.dedupe(chapters)

        assertEquals(1, deduped.size)
        assertEquals("zh-long", deduped.single().id)
    }

    @Test
    fun `volume is a tie breaker and missing volume sorts last in a tie`() {
        val chapters = listOf(
            chapter("vol-2", "5", volume = "2"),
            chapter("vol-1", "5", volume = "1"),
            chapter("none", "5", volume = null),
        )

        assertEquals(
            listOf("vol-1", "vol-2", "none"),
            ChapterOrdering.sortedAscending(chapters).map { it.id },
        )
    }

    @Test
    fun `dedupe keeps distinct unnamed extras`() {
        val chapters = listOf(
            chapter("a", null, title = "Bonus"),
            chapter("b", null, title = "Interview"),
        )

        val deduped = ChapterOrdering.dedupe(chapters)

        assertEquals(setOf("a", "b"), deduped.map { it.id }.toSet())
        assertTrue(deduped.all { it.number == null })
    }

    @Test
    fun `unnumbered extras sort by publication date`() {
        val chapters = listOf(
            chapter("new", null, publishedAt = 20),
            chapter("old", null, publishedAt = 10),
        )

        assertEquals(
            listOf("old", "new"),
            ChapterOrdering.sortedAscending(chapters).map { it.id },
        )
        assertEquals(
            listOf("new", "old"),
            ChapterOrdering.sorted(chapters, descending = true).map { it.id },
        )
    }
}
