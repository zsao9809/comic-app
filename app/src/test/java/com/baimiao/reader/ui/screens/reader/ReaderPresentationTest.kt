package com.baimiao.reader.ui.screens.reader

import androidx.compose.ui.graphics.Color
import com.baimiao.reader.core.model.Chapter
import com.baimiao.reader.core.model.ComicPage
import com.baimiao.reader.core.model.ReaderBackground
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    @Test
    fun `paged tap zones follow reading direction`() {
        assertEquals(
            ReaderPagedTapAction.BACKWARD,
            readerPagedTapAction(tapX = 100f, pageWidth = 1000f, nextOnLeft = false),
        )
        assertEquals(
            ReaderPagedTapAction.TOGGLE_CHROME,
            readerPagedTapAction(tapX = 500f, pageWidth = 1000f, nextOnLeft = false),
        )
        assertEquals(
            ReaderPagedTapAction.FORWARD,
            readerPagedTapAction(tapX = 900f, pageWidth = 1000f, nextOnLeft = false),
        )
        assertEquals(
            ReaderPagedTapAction.FORWARD,
            readerPagedTapAction(tapX = 100f, pageWidth = 1000f, nextOnLeft = true),
        )
        assertEquals(
            ReaderPagedTapAction.TOGGLE_CHROME,
            readerPagedTapAction(tapX = 500f, pageWidth = 1000f, nextOnLeft = true),
        )
        assertEquals(
            ReaderPagedTapAction.BACKWARD,
            readerPagedTapAction(tapX = 900f, pageWidth = 1000f, nextOnLeft = true),
        )
    }

    @Test
    fun `window sync gate waits for new window and unblocks once synced`() {
        assertFalse(
            readerWindowIsSynced(
                syncedWindowVersion = READER_WINDOW_VERSION_UNSYNCED,
                windowVersion = 1,
            ),
        )
        assertTrue(readerWindowIsSynced(syncedWindowVersion = 1, windowVersion = 1))

        // A chapter switch bumps windowVersion; the old sync no longer allows reporting.
        assertFalse(readerWindowIsSynced(syncedWindowVersion = 1, windowVersion = 2))
        assertFalse(
            readerWindowIsSynced(
                syncedWindowVersion = READER_WINDOW_VERSION_UNSYNCED,
                windowVersion = 2,
            ),
        )
        assertTrue(readerWindowIsSynced(syncedWindowVersion = 2, windowVersion = 2))

        assertEquals(2, readerWindowSyncTargetIndex(currentItemIndex = 9, totalItems = 3) ?: -1)
        assertEquals(0, readerWindowSyncTargetIndex(currentItemIndex = -1, totalItems = 3) ?: -1)
        assertNull(readerWindowSyncTargetIndex(currentItemIndex = 0, totalItems = 0))
    }

    @Test
    fun `seek animation reports interruption without throwing while outer coroutine active`() =
        runBlocking {
            var animations = 0
            val completed = runReaderSeekAnimation { animations++ }
            assertEquals(ReaderSeekAnimationOutcome.COMPLETED, completed)
            assertEquals(1, animations)

            val interrupted = runReaderSeekAnimation {
                throw CancellationException("scroll mutator interrupted")
            }
            assertEquals(ReaderSeekAnimationOutcome.INTERRUPTED, interrupted)
        }

    @Test
    fun `seek animation rethrows cancellation when outer coroutine is cancelled`() =
        runBlocking {
            var outcome: ReaderSeekAnimationOutcome? = null
            val job = launch {
                outcome = runReaderSeekAnimation {
                    awaitCancellation()
                }
            }
            yield()
            job.cancelAndJoin()
            assertNull(outcome)
        }

    @Test
    fun `interrupted scroll sync retries after waiting idle while outer coroutine active`() =
        runBlocking {
            var attempts = 0
            var idleWaits = 0
            retryReaderScrollSync(
                awaitIdle = { idleWaits++ },
                scroll = {
                    attempts++
                    if (attempts < 3) {
                        throw CancellationException("user scroll owns the mutator")
                    }
                },
            )
            assertEquals(3, attempts)
            assertEquals(2, idleWaits)
        }

    @Test
    fun `scroll sync rethrows cancellation without retry when outer coroutine cancelled`() =
        runBlocking {
            var attempts = 0
            var idleWaits = 0
            val job = launch {
                retryReaderScrollSync(
                    awaitIdle = { idleWaits++ },
                    scroll = {
                        attempts++
                        awaitCancellation()
                    },
                )
            }
            yield()
            job.cancelAndJoin()
            assertEquals(1, attempts)
            assertEquals(0, idleWaits)
        }
}
