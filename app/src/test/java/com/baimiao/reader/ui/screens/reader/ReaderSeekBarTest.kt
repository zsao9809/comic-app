package com.baimiao.reader.ui.screens.reader

import com.baimiao.reader.core.model.Chapter
import com.baimiao.reader.core.model.ComicPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderSeekBarTest {
    @Test
    fun `slider steps are discrete per page for multi page chapters and zero for two pages`() {
        assertEquals(0, readerSeekBarSteps(1))
        assertEquals(0, readerSeekBarSteps(2))
        assertEquals(1, readerSeekBarSteps(3))
        assertEquals(8, readerSeekBarSteps(10))
    }

    @Test
    fun `slider targets snap to page indexes and clamp to range`() {
        assertEquals(0, readerSeekBarSnapTarget(0.2f, 5))
        assertEquals(1, readerSeekBarSnapTarget(0.8f, 5))
        assertEquals(3, readerSeekBarSnapTarget(3.2f, 5))
        assertEquals(4, readerSeekBarSnapTarget(99f, 5))
        assertEquals(0, readerSeekBarSnapTarget(-1f, 5))
        assertEquals(0, readerSeekBarSnapTarget(0.7f, 1))
        assertEquals(1, readerSeekBarSnapTarget(0.51f, 2))
        assertEquals(0, readerSeekBarSnapTarget(0.49f, 2))
    }

    @Test
    fun `settled page index respects end marker and clamps current page`() {
        assertEquals(2, readerSeekBarSettledPageIndex(currentPage = 2, totalPages = 5, atEndPage = false))
        assertEquals(4, readerSeekBarSettledPageIndex(currentPage = 4, totalPages = 5, atEndPage = true))
        assertEquals(4, readerSeekBarSettledPageIndex(currentPage = 9, totalPages = 5, atEndPage = false))
        assertEquals(0, readerSeekBarSettledPageIndex(currentPage = -1, totalPages = 5, atEndPage = false))
        assertEquals(0, readerSeekBarSettledPageIndex(currentPage = 0, totalPages = 0, atEndPage = false))
    }

    @Test
    fun `visible label shows target page while dragging even at the end of the final chapter`() {
        assertNull(
            readerSeekBarPageLabel(
                showPageNumber = false,
                previewPageIndex = 1,
                currentPage = 2,
                totalPages = 3,
                atEndPage = true,
            ),
        )
        assertEquals(
            "第 1 页 / 共 3 页",
            readerSeekBarPageLabel(
                showPageNumber = true,
                previewPageIndex = null,
                currentPage = 0,
                totalPages = 3,
                atEndPage = false,
            ),
        )
        assertEquals(
            "本话完",
            readerSeekBarPageLabel(
                showPageNumber = true,
                previewPageIndex = null,
                currentPage = 2,
                totalPages = 3,
                atEndPage = true,
            ),
        )
        assertEquals(
            "第 2 页 / 共 3 页",
            readerSeekBarPageLabel(
                showPageNumber = true,
                previewPageIndex = 1,
                currentPage = 2,
                totalPages = 3,
                atEndPage = true,
            ),
        )
    }

    @Test
    fun `state description uses preview target and settled total at end`() {
        assertEquals(
            "第 2 页，共 3 页",
            readerSeekBarStateDescription(
                previewPageIndex = 1,
                currentPage = 2,
                totalPages = 3,
                atEndPage = true,
            ),
        )
        assertEquals(
            "第 3 页，共 3 页",
            readerSeekBarStateDescription(
                previewPageIndex = null,
                currentPage = 2,
                totalPages = 3,
                atEndPage = true,
            ),
        )
        assertEquals(
            "第 1 页，共 3 页",
            readerSeekBarStateDescription(
                previewPageIndex = null,
                currentPage = 0,
                totalPages = 3,
                atEndPage = false,
            ),
        )
    }

    @Test
    fun `drag preview ticks once per snapped page change and dedupes repeated pages`() {
        // First callback on the same page starts dragging without a tick.
        val start = readerSeekBarDrag(
            draft = ReaderSeekBarDraft(),
            value = 1f,
            currentPage = 1,
            totalPages = 5,
            atEndPage = false,
            activeSeekTarget = null,
        )
        assertTrue(start.startedDragging)
        assertFalse(start.pageChanged)
        assertEquals(1, start.targetPageIndex)
        assertEquals("第 2 页 / 共 5 页", readerSeekBarPageLabel(
            showPageNumber = true,
            previewPageIndex = start.targetPageIndex,
            currentPage = 1,
            totalPages = 5,
            atEndPage = false,
        ))

        // Crossing several pages inside one callback still yields a single tick signal.
        val jump = readerSeekBarDrag(
            draft = start.draft,
            value = 4f,
            currentPage = 1,
            totalPages = 5,
            atEndPage = false,
            activeSeekTarget = null,
        )
        assertFalse(jump.startedDragging)
        assertTrue(jump.pageChanged)
        assertEquals(4, jump.targetPageIndex)

        // Repeated callbacks for the same snapped page do not tick again.
        val hold = readerSeekBarDrag(
            draft = jump.draft,
            value = 3.7f,
            currentPage = 1,
            totalPages = 5,
            atEndPage = false,
            activeSeekTarget = null,
        )
        assertFalse(hold.startedDragging)
        assertFalse(hold.pageChanged)
        assertEquals(4, hold.targetPageIndex)

        val back = readerSeekBarDrag(
            draft = hold.draft,
            value = 2.4f,
            currentPage = 1,
            totalPages = 5,
            atEndPage = false,
            activeSeekTarget = null,
        )
        assertTrue(back.pageChanged)
        assertEquals(2, back.targetPageIndex)
    }

    @Test
    fun `rapid drag across pages emits one change signal per snapped page transition`() {
        var draft = ReaderSeekBarDraft()
        var starts = 0
        var ticks = 0
        val values = listOf(0.1f, 0.2f, 1.1f, 1.2f, 3.2f, 3.4f, 2.2f, 2.1f)

        for (value in values) {
            val update = readerSeekBarDrag(
                draft = draft,
                value = value,
                currentPage = 0,
                totalPages = 5,
                atEndPage = false,
                activeSeekTarget = null,
            )
            draft = update.draft
            if (update.startedDragging) starts++
            if (update.pageChanged) ticks++
        }

        assertEquals(1, starts)
        assertEquals(3, ticks)

        val finish = readerSeekBarFinish(
            draft = draft,
            currentPage = 0,
            totalPages = 5,
            atEndPage = false,
            activeSeekTarget = null,
        )
        assertTrue(finish.stoppedDragging)
        assertEquals(2, finish.targetPageIndex)
    }

    @Test
    fun `new scrub clears pending preview and uses it as haptic baseline`() {
        val pending = ReaderSeekBarDraft(pendingTarget = 3)
        assertEquals(
            3,
            readerSeekBarPreviewPageIndex(
                pending,
                currentPage = 1,
                totalPages = 5,
                atEndPage = false,
                activeSeekTarget = 3,
            ),
        )

        val samePage = readerSeekBarDrag(
            draft = pending,
            value = 3f,
            currentPage = 1,
            totalPages = 5,
            atEndPage = false,
            activeSeekTarget = 3,
        )
        assertTrue(samePage.startedDragging)
        assertFalse(samePage.pageChanged)
        assertNull(samePage.draft.pendingTarget)
        assertEquals(3, samePage.draft.dragTarget)

        val moveAway = readerSeekBarDrag(
            draft = pending,
            value = 4f,
            currentPage = 1,
            totalPages = 5,
            atEndPage = false,
            activeSeekTarget = 3,
        )
        assertTrue(moveAway.pageChanged)
        assertNull(moveAway.draft.pendingTarget)
    }

    @Test
    fun `finish commits snapped target and keeps pending preview until page catches up`() {
        val dragging = ReaderSeekBarDraft(dragTarget = 3)
        val result = readerSeekBarFinish(
            draft = dragging,
            currentPage = 0,
            totalPages = 5,
            atEndPage = false,
            activeSeekTarget = null,
        )
        assertTrue(result.stoppedDragging)
        assertEquals(3, result.targetPageIndex)
        assertEquals(3, result.draft.pendingTarget)
        assertFalse(result.draft.isDragging)

        // Still moving through intermediate pages: keep showing the pending target.
        assertEquals(
            3,
            readerSeekBarPreviewPageIndex(
                result.draft,
                currentPage = 1,
                totalPages = 5,
                atEndPage = false,
                activeSeekTarget = 3,
            ),
        )
        assertEquals(
            "第 4 页 / 共 5 页",
            readerSeekBarPageLabel(
                showPageNumber = true,
                previewPageIndex = readerSeekBarPreviewPageIndex(
                    result.draft,
                    currentPage = 1,
                    totalPages = 5,
                    atEndPage = false,
                    activeSeekTarget = 3,
                ),
                currentPage = 1,
                totalPages = 5,
                atEndPage = false,
            ),
        )
        assertEquals(
            3.0f,
            readerSeekBarValue(
                result.draft,
                currentPage = 1,
                totalPages = 5,
                atEndPage = false,
                activeSeekTarget = 3,
            ),
        )

        // Reaching the target clears the preview and resumes showing committed state.
        assertNull(
            readerSeekBarPreviewPageIndex(
                result.draft,
                currentPage = 3,
                totalPages = 5,
                atEndPage = false,
                activeSeekTarget = null,
            ),
        )
        assertEquals(
            ReaderSeekBarDraft(),
            normalizeReaderSeekBarDraft(
                result.draft,
                currentPage = 3,
                totalPages = 5,
                atEndPage = false,
                activeSeekTarget = null,
            ),
        )
    }

    @Test
    fun `finish without dragging commits settled page and gives no haptic signal`() {
        val result = readerSeekBarFinish(
            draft = ReaderSeekBarDraft(),
            currentPage = 2,
            totalPages = 5,
            atEndPage = false,
            activeSeekTarget = null,
        )
        assertFalse(result.stoppedDragging)
        assertEquals(2, result.targetPageIndex)
        assertNull(result.draft.pendingTarget)
        assertEquals(
            "第 3 页 / 共 5 页",
            readerSeekBarPageLabel(
                showPageNumber = true,
                previewPageIndex = null,
                currentPage = 2,
                totalPages = 5,
                atEndPage = false,
            ),
        )
    }

    @Test
    fun `pending preview is ignored when target is reached at final chapter end`() {
        val dragging = ReaderSeekBarDraft(dragTarget = 4)
        val result = readerSeekBarFinish(
            draft = dragging,
            currentPage = 4,
            totalPages = 5,
            atEndPage = true,
            activeSeekTarget = null,
        )
        assertEquals(4, result.targetPageIndex)
        assertNull(result.draft.pendingTarget)
        assertEquals(
            "本话完",
            readerSeekBarPageLabel(
                showPageNumber = true,
                previewPageIndex = readerSeekBarPreviewPageIndex(
                    result.draft,
                    currentPage = 4,
                    totalPages = 5,
                    atEndPage = true,
                    activeSeekTarget = null,
                ),
                currentPage = 4,
                totalPages = 5,
                atEndPage = true,
            ),
        )
    }

    @Test
    fun `pending preview overrides end marker while moving from end to an earlier page`() {
        val result = readerSeekBarFinish(
            draft = ReaderSeekBarDraft(dragTarget = 1),
            currentPage = 4,
            totalPages = 5,
            atEndPage = true,
            activeSeekTarget = null,
        )
        assertEquals(1, result.targetPageIndex)
        assertEquals(1, result.draft.pendingTarget)
        assertEquals(
            1,
            readerSeekBarPreviewPageIndex(
                result.draft,
                currentPage = 4,
                totalPages = 5,
                atEndPage = true,
                activeSeekTarget = 1,
            ),
        )
        assertEquals(
            "第 2 页 / 共 5 页",
            readerSeekBarPageLabel(
                showPageNumber = true,
                previewPageIndex = 1,
                currentPage = 4,
                totalPages = 5,
                atEndPage = true,
            ),
        )
    }

    @Test
    fun `pending preview is dropped when total pages invalidates the target range`() {
        val pending = ReaderSeekBarDraft(pendingTarget = 3)
        assertNull(
            readerSeekBarPreviewPageIndex(
                pending,
                currentPage = 0,
                totalPages = 3,
                atEndPage = false,
                activeSeekTarget = 3,
            ),
        )
        assertEquals(
            ReaderSeekBarDraft(),
            normalizeReaderSeekBarDraft(
                pending,
                currentPage = 0,
                totalPages = 3,
                atEndPage = false,
                activeSeekTarget = 3,
            ),
        )
    }

    @Test
    fun `pending preview is dropped when active seek target is missing or different`() {
        val pending = ReaderSeekBarDraft(pendingTarget = 3)

        assertEquals(
            3,
            readerSeekBarPreviewPageIndex(
                pending,
                currentPage = 0,
                totalPages = 5,
                atEndPage = false,
                activeSeekTarget = 3,
            ),
        )
        assertEquals(
            pending,
            normalizeReaderSeekBarDraft(
                pending,
                currentPage = 0,
                totalPages = 5,
                atEndPage = false,
                activeSeekTarget = 3,
            ),
        )

        assertNull(
            readerSeekBarPreviewPageIndex(
                pending,
                currentPage = 0,
                totalPages = 5,
                atEndPage = false,
                activeSeekTarget = null,
            ),
        )
        assertNull(
            readerSeekBarPreviewPageIndex(
                pending,
                currentPage = 0,
                totalPages = 5,
                atEndPage = false,
                activeSeekTarget = 4,
            ),
        )
        assertEquals(
            ReaderSeekBarDraft(),
            normalizeReaderSeekBarDraft(
                pending,
                currentPage = 0,
                totalPages = 5,
                atEndPage = false,
                activeSeekTarget = null,
            ),
        )
        assertEquals(
            ReaderSeekBarDraft(),
            normalizeReaderSeekBarDraft(
                pending,
                currentPage = 0,
                totalPages = 5,
                atEndPage = false,
                activeSeekTarget = 4,
            ),
        )
        assertEquals(
            0.0f,
            readerSeekBarValue(
                pending,
                currentPage = 0,
                totalPages = 5,
                atEndPage = false,
                activeSeekTarget = null,
            ),
        )

        // A stale pending target is not used as the haptic drag baseline.
        val drag = readerSeekBarDrag(
            draft = pending,
            value = 0f,
            currentPage = 0,
            totalPages = 5,
            atEndPage = false,
            activeSeekTarget = null,
        )
        assertFalse(drag.pageChanged)
    }

    @Test
    fun `only the latest seek generation can clear the active target`() {
        val generation = ReaderSeekGeneration()
        val first = generation.begin()
        assertTrue(generation.isCurrent(first))

        val second = generation.begin()
        assertFalse(generation.isCurrent(first))
        assertTrue(generation.isCurrent(second))
    }

    @Test
    fun `seek destination resolves by chapter and page identity across entry shifts`() {
        val chapterOne = Chapter(
            sourceId = "fake",
            id = "c1",
            mangaId = "m1",
            title = "第一话",
            number = "1",
            pageCount = 3,
        )
        val chapterTwo = Chapter(
            sourceId = "fake",
            id = "c2",
            mangaId = "m1",
            title = "第二话",
            number = "2",
            pageCount = 3,
        )
        val pages = listOf(
            ComicPage(0, "https://example.invalid/1.jpg"),
            ComicPage(1, "https://example.invalid/2.jpg"),
            ComicPage(2, "https://example.invalid/3.jpg"),
        )
        val destination = ReaderSeekDestination(chapterId = "c2", pageIndex = 1)

        val onlyCurrent = pages.mapIndexed { index, page ->
            ReaderEntry.Page(chapterTwo, page, index)
        }
        assertEquals(1, readerSeekDestinationIndex(onlyCurrent, destination))

        // Preloading the previous chapter prepends entries and shifts the raw index.
        val prepended = buildList {
            pages.forEachIndexed { index, page -> add(ReaderEntry.Page(chapterOne, page, index)) }
            add(ReaderEntry.Divider(chapterTwo))
            pages.forEachIndexed { index, page -> add(ReaderEntry.Page(chapterTwo, page, index)) }
        }
        val shiftedIndex = readerSeekDestinationIndex(prepended, destination)
        assertEquals(5, shiftedIndex)
        val resolved = prepended[shiftedIndex] as ReaderEntry.Page
        assertEquals("c2", resolved.chapter.id)
        assertEquals(1, resolved.pageIndex)

        // Trimming the target chapter invalidates the destination instead of redirecting it.
        val trimmed = prepended.filterNot { it.chapter.id == "c2" }
        assertEquals(-1, readerSeekDestinationIndex(trimmed, destination))
    }

    @Test
    fun `slider value uses settled page at end and preview target while dragging or pending`() {
        assertEquals(
            4.0f,
            readerSeekBarValue(
                ReaderSeekBarDraft(),
                2,
                5,
                atEndPage = true,
                activeSeekTarget = null,
            ),
        )
        assertEquals(
            2.0f,
            readerSeekBarValue(
                ReaderSeekBarDraft(dragTarget = 2),
                0,
                5,
                atEndPage = false,
                activeSeekTarget = null,
            ),
        )
        assertEquals(
            3.0f,
            readerSeekBarValue(
                ReaderSeekBarDraft(pendingTarget = 3),
                0,
                5,
                atEndPage = false,
                activeSeekTarget = 3,
            ),
        )
        assertEquals(
            0.0f,
            readerSeekBarValue(
                ReaderSeekBarDraft(pendingTarget = 3),
                0,
                5,
                atEndPage = false,
                activeSeekTarget = null,
            ),
        )
    }

    @Test
    fun `normal completion keeps target preview while committed page is still old`() {
        val result = readerSeekBarFinish(
            draft = ReaderSeekBarDraft(dragTarget = 2),
            currentPage = 0,
            totalPages = 5,
            atEndPage = false,
            activeSeekTarget = null,
        )
        val pending = result.draft
        assertEquals(2, result.targetPageIndex)
        assertEquals(2, pending.pendingTarget)

        // The animation returned normally: the job is gone, but activeSeekTarget stays set
        // while controls.currentPage still lags behind the committed target.
        val activeSeekTarget = result.targetPageIndex
        assertFalse(
            readerSeekBarShouldClearActiveSeekTarget(
                activeSeekTarget = activeSeekTarget,
                currentPage = 0,
                totalPages = 5,
                atEndPage = false,
            ),
        )
        val preview = readerSeekBarPreviewPageIndex(
            draft = pending,
            currentPage = 0,
            totalPages = 5,
            atEndPage = false,
            activeSeekTarget = activeSeekTarget,
        )
        assertEquals(2, preview)
        assertEquals(
            2.0f,
            readerSeekBarValue(
                draft = pending,
                currentPage = 0,
                totalPages = 5,
                atEndPage = false,
                activeSeekTarget = activeSeekTarget,
            ),
        )
        assertEquals(
            "第 3 页 / 共 5 页",
            readerSeekBarPageLabel(
                showPageNumber = true,
                previewPageIndex = preview,
                currentPage = 0,
                totalPages = 5,
                atEndPage = false,
            ),
        )
        assertEquals(
            pending,
            normalizeReaderSeekBarDraft(
                draft = pending,
                currentPage = 0,
                totalPages = 5,
                atEndPage = false,
                activeSeekTarget = activeSeekTarget,
            ),
        )

        // Once the committed page reaches the target, pending clears and the active target
        // can be cleared by the ReaderChrome LaunchedEffect.
        assertTrue(
            readerSeekBarShouldClearActiveSeekTarget(
                activeSeekTarget = activeSeekTarget,
                currentPage = 2,
                totalPages = 5,
                atEndPage = false,
            ),
        )
        assertNull(
            readerSeekBarPreviewPageIndex(
                draft = pending,
                currentPage = 2,
                totalPages = 5,
                atEndPage = false,
                activeSeekTarget = activeSeekTarget,
            ),
        )
        assertEquals(
            ReaderSeekBarDraft(),
            normalizeReaderSeekBarDraft(
                draft = pending,
                currentPage = 2,
                totalPages = 5,
                atEndPage = false,
                activeSeekTarget = activeSeekTarget,
            ),
        )
    }

    @Test
    fun `active seek target clears only when reached or out of range`() {
        assertFalse(
            readerSeekBarShouldClearActiveSeekTarget(
                activeSeekTarget = null,
                currentPage = 0,
                totalPages = 5,
                atEndPage = false,
            ),
        )
        assertFalse(
            readerSeekBarShouldClearActiveSeekTarget(
                activeSeekTarget = 2,
                currentPage = 0,
                totalPages = 5,
                atEndPage = false,
            ),
        )
        assertTrue(
            readerSeekBarShouldClearActiveSeekTarget(
                activeSeekTarget = 2,
                currentPage = 2,
                totalPages = 5,
                atEndPage = false,
            ),
        )
        assertTrue(
            readerSeekBarShouldClearActiveSeekTarget(
                activeSeekTarget = 5,
                currentPage = 0,
                totalPages = 5,
                atEndPage = false,
            ),
        )
        assertTrue(
            readerSeekBarShouldClearActiveSeekTarget(
                activeSeekTarget = -1,
                currentPage = 0,
                totalPages = 5,
                atEndPage = false,
            ),
        )
        assertFalse(
            readerSeekBarShouldClearActiveSeekTarget(
                activeSeekTarget = 1,
                currentPage = 4,
                totalPages = 5,
                atEndPage = true,
            ),
        )
        assertTrue(
            readerSeekBarShouldClearActiveSeekTarget(
                activeSeekTarget = 4,
                currentPage = 4,
                totalPages = 5,
                atEndPage = true,
            ),
        )
    }
}
