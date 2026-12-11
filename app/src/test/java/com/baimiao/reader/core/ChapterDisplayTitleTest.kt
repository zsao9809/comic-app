package com.baimiao.reader.core

import com.baimiao.reader.core.model.Chapter
import org.junit.Assert.assertEquals
import org.junit.Test

class ChapterDisplayTitleTest {
    private fun chapter(title: String, number: String? = null) = Chapter(
        sourceId = "test",
        id = "chapter",
        mangaId = "manga",
        title = title,
        number = number,
    )

    @Test
    fun `chapter number prefixes an unnumbered title`() {
        assertEquals("第 12 话 · 启程", chapter("启程", "12").displayTitle)
    }

    @Test
    fun `existing Chinese chapter number is not duplicated`() {
        assertEquals("第 12 话 启程", chapter("第 12 话 启程", "12").displayTitle)
        assertEquals("第3话 夜航", chapter("第3话 夜航", "3").displayTitle)
        assertEquals("第三话 夜航", chapter("第三话 夜航", "3").displayTitle)
    }

    @Test
    fun `English chapter labels still show the Chinese number`() {
        assertEquals("第 8 话 · Chapter 8", chapter("Chapter 8", "8").displayTitle)
    }

    @Test
    fun `missing number keeps the original title and blank title has a fallback`() {
        assertEquals("番外", chapter("番外").displayTitle)
        assertEquals("无标题章节", chapter("").displayTitle)
        assertEquals("第 3 话", chapter("", "3").displayTitle)
    }
}
