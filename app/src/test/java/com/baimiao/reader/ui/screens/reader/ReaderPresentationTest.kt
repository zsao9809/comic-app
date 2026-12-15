package com.baimiao.reader.ui.screens.reader

import androidx.compose.ui.graphics.Color
import com.baimiao.reader.core.model.Chapter
import com.baimiao.reader.core.model.ComicPage
import com.baimiao.reader.core.model.ReaderBackground
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class ReaderPresentationTest {
    private val chapterOne = Chapter(
        sourceId = "fake",
        id = "c1",
        mangaId = "m1",
        title = "第一话",
        number = "1",
        pageCount = 3,
    )
    private val chapterTwo = Chapter(
        sourceId = "fake",
        id = "c2",
        mangaId = "m1",
        title = "第二话",
        number = "2",
        pageCount = 3,
    )

    @Test
    fun `page error overlay keeps light ink on paper background`() {
        val paper = readerPalette(ReaderBackground.PAPER)

        assertNotEquals(paper.ink, ReaderErrorOverlayInk)
        assertEquals(Color(0xFFF3EFE5), ReaderErrorOverlayInk)
    }

    @Test
    fun `chapter transition message follows target direction`() {
        val chapters = listOf(chapterOne, chapterTwo)

        assertEquals(
            "正在翻开上一话",
            chapterTransitionMessage(
                ReaderUiState(
                    chapters = chapters,
                    currentChapter = chapterTwo,
                    chapterLoadTargetId = chapterOne.id,
                ),
            ),
        )
        assertEquals(
            "正在翻开下一话",
            chapterTransitionMessage(
                ReaderUiState(
                    chapters = chapters,
                    currentChapter = chapterOne,
                    chapterLoadTargetId = chapterTwo.id,
                ),
            ),
        )
        assertEquals(
            "正在重新载入本章",
            chapterTransitionMessage(
                ReaderUiState(
                    chapters = chapters,
                    currentChapter = chapterOne,
                    chapterLoadTargetId = chapterOne.id,
                ),
            ),
        )
    }

    @Test
    fun `page placeholder aspect ratio uses metadata and taller vertical default`() {
        assertEquals(
            PAGED_PLACEHOLDER_ASPECT_RATIO,
            pageInitialAspectRatio(ComicPage(0, "https://example.invalid/a.jpg"), fillScreen = true),
            0.0001f,
        )
        assertEquals(
            VERTICAL_PLACEHOLDER_ASPECT_RATIO,
            pageInitialAspectRatio(ComicPage(0, "https://example.invalid/a.jpg"), fillScreen = false),
            0.0001f,
        )
        assertEquals(
            800f / 2400f,
            pageInitialAspectRatio(
                ComicPage(0, "https://example.invalid/long.jpg", width = 800, height = 2400),
                fillScreen = false,
            ),
            0.0001f,
        )
    }

    @Test
    fun `catalog failure and local only states get proper end messages`() {
        assertEquals(
            "后续章节加载失败",
            chapterEndNotice(catalogFailed = true, isCatalogLoading = false, isLocalOnly = false).title,
        )
        assertEquals(
            "仅显示已下载章节",
            chapterEndNotice(catalogFailed = false, isCatalogLoading = false, isLocalOnly = true).title,
        )
        assertEquals(
            "已经追上最新一话",
            chapterEndNotice(catalogFailed = false, isCatalogLoading = false, isLocalOnly = false).title,
        )
        assertEquals(
            "正在加载章节列表",
            chapterEndNotice(catalogFailed = true, isCatalogLoading = true, isLocalOnly = true).title,
        )
    }
}
