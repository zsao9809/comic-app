package com.baimiao.reader.data.local

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DownloadDaoTransitionsTest {
    private lateinit var database: BaimiaoDatabase

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, BaimiaoDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun entity(
        chapterId: String = "chapter-1",
        state: DownloadState = DownloadState.QUEUED,
        pageCount: Int = 3,
    ) = DownloadEntity(
        sourceId = "source",
        chapterId = chapterId,
        mangaId = "manga",
        mangaTitle = "Manga",
        chapterTitle = "Chapter",
        pageCount = pageCount,
        state = state.name,
        error = null,
        createdAt = 1L,
        updatedAt = 1L,
    )

    @Test
    fun `claimQueued only transitions queued rows`() = runTest {
        val dao = database.downloadDao()
        dao.upsert(entity(chapterId = "queued", state = DownloadState.QUEUED))
        dao.upsert(entity(chapterId = "paused", state = DownloadState.PAUSED))

        assertEquals(1, dao.claimQueued("source", "queued", updatedAt = 20L))
        val claimed = dao.find("source", "queued")!!
        assertEquals(DownloadState.DOWNLOADING.name, claimed.state)
        assertNull(claimed.error)
        assertEquals(20L, claimed.updatedAt)

        assertEquals(0, dao.claimQueued("source", "queued", updatedAt = 30L))
        assertEquals(0, dao.claimQueued("source", "paused", updatedAt = 30L))
        assertEquals(DownloadState.PAUSED.name, dao.find("source", "paused")!!.state)
        assertEquals(0, dao.claimQueued("source", "missing", updatedAt = 30L))
    }

    @Test
    fun `reclaimDownloading only adopts orphaned downloading row`() = runTest {
        val dao = database.downloadDao()
        dao.upsert(entity(chapterId = "orphan", state = DownloadState.DOWNLOADING))
        dao.upsert(entity(chapterId = "paused", state = DownloadState.PAUSED))

        assertEquals(1, dao.reclaimDownloading("source", "orphan", updatedAt = 25L))
        val reclaimed = dao.find("source", "orphan")!!
        assertEquals(DownloadState.DOWNLOADING.name, reclaimed.state)
        assertNull(reclaimed.error)
        assertEquals(25L, reclaimed.updatedAt)

        assertEquals(0, dao.reclaimDownloading("source", "paused", updatedAt = 25L))
        assertEquals(DownloadState.PAUSED.name, dao.find("source", "paused")!!.state)
    }

    @Test
    fun `active state transition cannot overwrite paused or completed rows`() = runTest {
        val dao = database.downloadDao()
        dao.upsert(entity(chapterId = "queued", state = DownloadState.QUEUED))
        dao.upsert(entity(chapterId = "downloading", state = DownloadState.DOWNLOADING))
        dao.upsert(entity(chapterId = "done", state = DownloadState.COMPLETED))

        assertEquals(
            1,
            dao.updateStateIfActive(
                sourceId = "source",
                chapterId = "queued",
                state = DownloadState.PAUSED.name,
                error = null,
                updatedAt = 5L,
            ),
        )
        assertEquals(
            1,
            dao.updateStateIfActive(
                sourceId = "source",
                chapterId = "downloading",
                state = DownloadState.PAUSED.name,
                error = null,
                updatedAt = 5L,
            ),
        )
        // A second pause/worker claim cannot move the paused row back to another state.
        assertEquals(
            0,
            dao.updateStateIfActive(
                sourceId = "source",
                chapterId = "queued",
                state = DownloadState.DOWNLOADING.name,
                error = null,
                updatedAt = 6L,
            ),
        )
        assertEquals(DownloadState.PAUSED.name, dao.find("source", "queued")!!.state)
        assertEquals(DownloadState.PAUSED.name, dao.find("source", "downloading")!!.state)

        assertEquals(
            0,
            dao.updateStateIfActive(
                sourceId = "source",
                chapterId = "done",
                state = DownloadState.PAUSED.name,
                error = null,
                updatedAt = 7L,
            ),
        )
        assertEquals(DownloadState.COMPLETED.name, dao.find("source", "done")!!.state)
    }

    @Test
    fun `progress and page count updates require downloading state`() = runTest {
        val dao = database.downloadDao()
        dao.upsert(entity(chapterId = "paused", state = DownloadState.PAUSED, pageCount = 3))

        assertEquals(0, dao.updatePageCountIfDownloading("source", "paused", 9, 10L))
        assertEquals(
            0,
            dao.updateProgressIfDownloading(
                sourceId = "source",
                chapterId = "paused",
                downloadedPages = 2,
                bytes = 128L,
                pageFiles = listOf("page_0001.jpg", "page_0002.jpg"),
                state = DownloadState.COMPLETED.name,
                error = null,
                updatedAt = 10L,
            ),
        )
        assertEquals(
            0,
            dao.updateProgressIfState(
                sourceId = "source",
                chapterId = "paused",
                expectedState = DownloadState.DOWNLOADING.name,
                downloadedPages = 2,
                bytes = 128L,
                pageFiles = listOf("page_0001.jpg"),
                state = DownloadState.COMPLETED.name,
                error = null,
                updatedAt = 10L,
            ),
        )
        val paused = dao.find("source", "paused")!!
        assertEquals(DownloadState.PAUSED.name, paused.state)
        assertEquals(3, paused.pageCount)
        assertEquals(0, paused.downloadedPages)
        assertTrue(paused.pageFiles.isEmpty())

        dao.upsert(entity(chapterId = "active", state = DownloadState.DOWNLOADING, pageCount = 3))
        assertEquals(1, dao.updatePageCountIfDownloading("source", "active", 5, 11L))
        assertEquals(
            1,
            dao.updateProgressIfDownloading(
                sourceId = "source",
                chapterId = "active",
                downloadedPages = 2,
                bytes = 256L,
                pageFiles = listOf("page_0001.jpg", "page_0002.png"),
                state = DownloadState.COMPLETED.name,
                error = null,
                updatedAt = 12L,
            ),
        )
        val completed = dao.find("source", "active")!!
        assertEquals(DownloadState.COMPLETED.name, completed.state)
        assertEquals(5, completed.pageCount)
        assertEquals(2, completed.downloadedPages)
        assertEquals(256L, completed.bytes)
        assertEquals(listOf("page_0001.jpg", "page_0002.png"), completed.pageFiles)
        assertEquals(1, dao.observeCompletedCount().first())

        // Resume-style compare-and-set works from a paused row only when the expected state matches.
        assertEquals(
            1,
            dao.updateProgressIfState(
                sourceId = "source",
                chapterId = "paused",
                expectedState = DownloadState.PAUSED.name,
                downloadedPages = 1,
                bytes = 64L,
                pageFiles = listOf("page_0001.jpg"),
                state = DownloadState.QUEUED.name,
                error = null,
                updatedAt = 13L,
            ),
        )
        assertEquals(DownloadState.QUEUED.name, dao.find("source", "paused")!!.state)
        assertEquals(
            0,
            dao.updateProgressIfState(
                sourceId = "source",
                chapterId = "paused",
                expectedState = DownloadState.PAUSED.name,
                downloadedPages = 0,
                bytes = 0L,
                pageFiles = emptyList(),
                state = DownloadState.FAILED.name,
                error = "stale",
                updatedAt = 14L,
            ),
        )
    }
}
