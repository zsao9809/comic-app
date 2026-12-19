package com.baimiao.reader.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.test.core.app.ApplicationProvider
import androidx.work.NetworkType
import com.baimiao.reader.core.TimeProvider
import com.baimiao.reader.core.model.Chapter
import com.baimiao.reader.core.model.Manga
import com.baimiao.reader.data.download.DownloadCoordinator
import com.baimiao.reader.data.download.DownloadStore
import com.baimiao.reader.data.local.DownloadDao
import com.baimiao.reader.data.local.DownloadEntity
import com.baimiao.reader.data.local.DownloadState
import com.baimiao.reader.data.preferences.SettingsRepository
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DownloadRepositoryStateTest {
    private lateinit var store: DownloadStore
    private lateinit var dao: FakeDownloadDao
    private lateinit var scheduler: FakeDownloadScheduler

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        store = DownloadStore(context)
        store.clearAll()
        dao = FakeDownloadDao()
        scheduler = FakeDownloadScheduler()
    }

    @After
    fun tearDown() {
        store.clearAll()
    }

    private fun TestScope.createRepository(
        availableBytesProvider: () -> Long = { Long.MAX_VALUE },
    ): DownloadRepository = DownloadRepository(
        dao = dao,
        store = store,
        settingsRepository = SettingsRepository(FakePreferencesStore()),
        scheduler = scheduler,
        time = TimeProvider { NOW },
        availableBytesProvider = availableBytesProvider,
        backgroundScope = CoroutineScope(SupervisorJob() + UnconfinedTestDispatcher(testScheduler)),
    )

    private val manga = Manga(sourceId = "dongman", id = "manga-1", title = "山月记")
    private val chapter = Chapter(
        sourceId = "dongman",
        id = "chapter-1",
        mangaId = "manga-1",
        title = "第一话",
        number = "1",
        pageCount = 3,
    )

    @Test
    fun `enqueue keeps verified page files and drops stale progress when files disappear`() = runTest {
        val repository = createRepository()
        try {
            val directory = store.chapterDirectory("dongman", "manga-1", "chapter-1")
            directory.mkdirs()
            writeJpeg(File(directory, "page_0001.jpg"))
            dao.upsert(
                DownloadEntity(
                    sourceId = "dongman",
                    chapterId = "chapter-1",
                    mangaId = "manga-1",
                    mangaTitle = "山月记",
                    chapterTitle = "第一话",
                    chapterNumber = "1",
                    pageCount = 3,
                    downloadedPages = 2,
                    bytes = 9_999L,
                    pageFiles = listOf("page_0001.jpg", "page_0002.jpg", "page_0003.jpg"),
                    state = DownloadState.FAILED.name,
                    error = "old error",
                    createdAt = 10L,
                    updatedAt = 10L,
                ),
            )

            val item = repository.enqueue(manga, chapter)
            assertEquals(DownloadState.QUEUED.name, item.state.name)
            assertEquals(1, item.downloadedPages)
            val queued = dao.find("dongman", "chapter-1")!!
            assertEquals(1, queued.downloadedPages)
            assertEquals(listOf("page_0001.jpg"), queued.pageFiles)
            assertEquals(File(directory, "page_0001.jpg").length(), queued.bytes)
            assertNull(queued.error)
            assertEquals(10L, queued.createdAt)
            assertEquals(NOW, queued.updatedAt)

            val scheduled = scheduler.enqueues.last()
            assertEquals("baimiao-download-dongman-chapter-1", scheduled.name)
            assertTrue(scheduled.replace)
            assertEquals(DownloadState.QUEUED.name, scheduled.entity.state)
            assertTrue(scheduled.wifiOnly)

            // Once the only usable file is gone, re-enqueue must not advertise downloaded pages.
            assertTrue(File(directory, "page_0001.jpg").delete())
            val second = repository.enqueue(manga, chapter)
            assertEquals(0, second.downloadedPages)
            val requeued = dao.find("dongman", "chapter-1")!!
            assertEquals(0, requeued.downloadedPages)
            assertEquals(0L, requeued.bytes)
            assertTrue(requeued.pageFiles.isEmpty())
        } finally {
            repository.close()
        }
    }

    @Test
    fun `pause transitions active row and stale worker cannot write afterwards`() = runTest {
        val repository = createRepository()
        try {
            repository.enqueue(manga, chapter)
            val key = DownloadCoordinator.key("dongman", "chapter-1")
            val staleToken = DownloadCoordinator.withAttempt(key) {
                DownloadCoordinator.beginAttempt(key) {
                    if (dao.claimQueued("dongman", "chapter-1", NOW + 1) == 1) "attempt" else null
                }
            }!!.first
            assertEquals(DownloadState.DOWNLOADING.name, dao.find("dongman", "chapter-1")!!.state)

            val item = repository.findDownload("dongman", "chapter-1")!!
            repository.pause(item)
            assertEquals(DownloadState.PAUSED.name, dao.find("dongman", "chapter-1")!!.state)
            assertEquals(1, scheduler.cancels.count { it == "baimiao-download-dongman-chapter-1" })

            val stale = DownloadCoordinator.withOwnership(key, staleToken) {
                dao.updateProgressIfDownloading(
                    sourceId = "dongman",
                    chapterId = "chapter-1",
                    downloadedPages = 3,
                    bytes = 300L,
                    pageFiles = listOf("page_0001.jpg", "page_0002.jpg", "page_0003.jpg"),
                    state = DownloadState.COMPLETED.name,
                    error = null,
                    updatedAt = NOW + 2,
                )
            }
            assertNull(stale)
            assertEquals(0, dao.updateProgressIfDownloading(
                sourceId = "dongman",
                chapterId = "chapter-1",
                downloadedPages = 3,
                bytes = 300L,
                pageFiles = listOf("page_0001.jpg"),
                state = DownloadState.COMPLETED.name,
                error = null,
                updatedAt = NOW + 2,
            ))
            val paused = dao.find("dongman", "chapter-1")!!
            assertEquals(DownloadState.PAUSED.name, paused.state)
            assertEquals(0, paused.downloadedPages)

            assertTrue(repository.resume(item))
            val resumed = dao.find("dongman", "chapter-1")!!
            assertEquals(DownloadState.QUEUED.name, resumed.state)
            assertEquals(DownloadState.QUEUED.name, scheduler.enqueues.last().entity.state)
            assertTrue(scheduler.enqueues.last().replace)
        } finally {
            repository.close()
        }
    }

    @Test
    fun `pause and resume never overwrite completed chapter`() = runTest {
        val repository = createRepository()
        try {
            dao.upsert(
                DownloadEntity(
                    sourceId = "dongman",
                    chapterId = "chapter-1",
                    mangaId = "manga-1",
                    mangaTitle = "山月记",
                    chapterTitle = "第一话",
                    pageCount = 3,
                    downloadedPages = 3,
                    bytes = 300L,
                    pageFiles = listOf("page_0001.jpg", "page_0002.jpg", "page_0003.jpg"),
                    state = DownloadState.COMPLETED.name,
                    createdAt = 1L,
                    updatedAt = 1L,
                ),
            )
            val item = repository.findDownload("dongman", "chapter-1")!!

            repository.pause(item)
            assertEquals(DownloadState.COMPLETED.name, dao.find("dongman", "chapter-1")!!.state)
            assertFalse(repository.resume(item))
            assertEquals(DownloadState.COMPLETED.name, dao.find("dongman", "chapter-1")!!.state)
            val completed = repository.enqueue(manga, chapter)
            assertEquals(3, completed.downloadedPages)
            assertEquals(DownloadState.COMPLETED.name, completed.state.name)
            assertTrue(scheduler.enqueues.isEmpty())
        } finally {
            repository.close()
        }
    }

    @Test
    fun `resume with insufficient storage marks failed and preserves verified progress`() = runTest {
        val repository = createRepository(availableBytesProvider = { 0L })
        try {
            val directory = store.chapterDirectory("dongman", "manga-1", "chapter-1")
            directory.mkdirs()
            writeJpeg(File(directory, "page_0001.jpg"))
            dao.upsert(
                DownloadEntity(
                    sourceId = "dongman",
                    chapterId = "chapter-1",
                    mangaId = "manga-1",
                    mangaTitle = "山月记",
                    chapterTitle = "第一话",
                    pageCount = 3,
                    downloadedPages = 2,
                    bytes = 9_999L,
                    pageFiles = listOf("page_0001.jpg", "page_0002.jpg"),
                    state = DownloadState.PAUSED.name,
                    createdAt = 1L,
                    updatedAt = 1L,
                ),
            )
            val item = repository.findDownload("dongman", "chapter-1")!!

            assertFalse(repository.resume(item))
            val failed = dao.find("dongman", "chapter-1")!!
            assertEquals(DownloadState.FAILED.name, failed.state)
            assertTrue(failed.error!!.contains("存储空间不足"))
            assertEquals(1, failed.downloadedPages)
            assertEquals(listOf("page_0001.jpg"), failed.pageFiles)
            assertEquals(File(directory, "page_0001.jpg").length(), failed.bytes)
            assertTrue(scheduler.cancels.contains("baimiao-download-dongman-chapter-1"))
            assertTrue(scheduler.enqueues.isEmpty())
        } finally {
            repository.close()
        }
    }

    @Test
    fun `demo source download skips network constraint while remote sources keep it`() {
        assertEquals(NetworkType.NOT_REQUIRED, downloadNetworkType("demo", wifiOnly = true))
        assertEquals(NetworkType.NOT_REQUIRED, downloadNetworkType("demo", wifiOnly = false))
        assertEquals(NetworkType.UNMETERED, downloadNetworkType("dongman", wifiOnly = true))
        assertEquals(NetworkType.CONNECTED, downloadNetworkType("dongman", wifiOnly = false))
    }

    private fun writeJpeg(file: File) {
        file.writeBytes(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()) + ByteArray(28) { 1 })
    }

    private class FakePreferencesStore(
        initial: Preferences = emptyPreferences(),
    ) : DataStore<Preferences> {
        private val state = MutableStateFlow(initial)
        override val data: Flow<Preferences> = state

        override suspend fun updateData(
            transform: suspend (t: Preferences) -> Preferences,
        ): Preferences {
            val updated = transform(state.value)
            state.value = updated
            return updated
        }
    }

    private data class ScheduledEnqueue(
        val name: String,
        val replace: Boolean,
        val entity: DownloadEntity,
        val wifiOnly: Boolean,
    )

    private class FakeDownloadScheduler : DownloadWorkScheduler {
        val enqueues = mutableListOf<ScheduledEnqueue>()
        val cancels = mutableListOf<String>()

        override fun enqueue(
            name: String,
            replace: Boolean,
            entity: DownloadEntity,
            wifiOnly: Boolean,
        ) {
            enqueues += ScheduledEnqueue(name, replace, entity, wifiOnly)
        }

        override fun cancel(name: String) {
            cancels += name
        }
    }

    private class FakeDownloadDao : DownloadDao {
        private val rows = MutableStateFlow<List<DownloadEntity>>(emptyList())

        override fun observeAll(): Flow<List<DownloadEntity>> = rows

        override fun observeForManga(sourceId: String, mangaId: String): Flow<List<DownloadEntity>> =
            rows.map { list ->
                list.filter { it.sourceId == sourceId && it.mangaId == mangaId }
                    .sortedByDescending { it.updatedAt }
            }

        override suspend fun find(sourceId: String, chapterId: String): DownloadEntity? =
            rows.value.firstOrNull { it.sourceId == sourceId && it.chapterId == chapterId }

        override fun observeOne(sourceId: String, chapterId: String): Flow<DownloadEntity?> =
            rows.map { list ->
                list.firstOrNull { it.sourceId == sourceId && it.chapterId == chapterId }
            }

        override suspend fun queued(): List<DownloadEntity> = rows.value
            .filter { it.state == DownloadState.QUEUED.name || it.state == DownloadState.DOWNLOADING.name }
            .sortedBy { it.createdAt }

        override suspend fun upsert(entity: DownloadEntity) {
            rows.value = rows.value.filterNot {
                it.sourceId == entity.sourceId && it.chapterId == entity.chapterId
            } + entity
        }

        override suspend fun updatePageCount(
            sourceId: String,
            chapterId: String,
            pageCount: Int,
            updatedAt: Long,
        ) {
            updateRow(sourceId, chapterId) {
                it.copy(pageCount = pageCount, updatedAt = updatedAt)
            }
        }

        override suspend fun updateState(
            sourceId: String,
            chapterId: String,
            state: String,
            error: String?,
            updatedAt: Long,
        ) {
            updateRow(sourceId, chapterId) {
                it.copy(state = state, error = error, updatedAt = updatedAt)
            }
        }

        override suspend fun claimQueued(sourceId: String, chapterId: String, updatedAt: Long): Int =
            updateRowIf(sourceId, chapterId, setOf(DownloadState.QUEUED.name)) {
                it.copy(state = DownloadState.DOWNLOADING.name, error = null, updatedAt = updatedAt)
            }

        override suspend fun reclaimDownloading(
            sourceId: String,
            chapterId: String,
            updatedAt: Long,
        ): Int = updateRowIf(sourceId, chapterId, setOf(DownloadState.DOWNLOADING.name)) {
            it.copy(state = DownloadState.DOWNLOADING.name, error = null, updatedAt = updatedAt)
        }

        override suspend fun updateStateIfActive(
            sourceId: String,
            chapterId: String,
            state: String,
            error: String?,
            updatedAt: Long,
        ): Int = updateRowIf(
            sourceId,
            chapterId,
            setOf(DownloadState.QUEUED.name, DownloadState.DOWNLOADING.name),
        ) {
            it.copy(state = state, error = error, updatedAt = updatedAt)
        }

        override suspend fun updatePageCountIfDownloading(
            sourceId: String,
            chapterId: String,
            pageCount: Int,
            updatedAt: Long,
        ): Int = updateRowIf(sourceId, chapterId, setOf(DownloadState.DOWNLOADING.name)) {
            it.copy(pageCount = pageCount, updatedAt = updatedAt)
        }

        override suspend fun updateProgressIfDownloading(
            sourceId: String,
            chapterId: String,
            downloadedPages: Int,
            bytes: Long,
            pageFiles: List<String>,
            state: String,
            error: String?,
            updatedAt: Long,
        ): Int = updateRowIf(sourceId, chapterId, setOf(DownloadState.DOWNLOADING.name)) {
            it.copy(
                downloadedPages = downloadedPages,
                bytes = bytes,
                pageFiles = pageFiles,
                state = state,
                error = error,
                updatedAt = updatedAt,
            )
        }

        override suspend fun updateProgressIfState(
            sourceId: String,
            chapterId: String,
            expectedState: String,
            downloadedPages: Int,
            bytes: Long,
            pageFiles: List<String>,
            state: String,
            error: String?,
            updatedAt: Long,
        ): Int = updateRowIf(sourceId, chapterId, setOf(expectedState)) {
            it.copy(
                downloadedPages = downloadedPages,
                bytes = bytes,
                pageFiles = pageFiles,
                state = state,
                error = error,
                updatedAt = updatedAt,
            )
        }

        override suspend fun updateProgress(
            sourceId: String,
            chapterId: String,
            downloadedPages: Int,
            bytes: Long,
            pageFiles: List<String>,
            state: String,
            error: String?,
            updatedAt: Long,
        ) {
            updateRow(sourceId, chapterId) {
                it.copy(
                    downloadedPages = downloadedPages,
                    bytes = bytes,
                    pageFiles = pageFiles,
                    state = state,
                    error = error,
                    updatedAt = updatedAt,
                )
            }
        }

        override suspend fun delete(sourceId: String, chapterId: String) {
            rows.value = rows.value.filterNot {
                it.sourceId == sourceId && it.chapterId == chapterId
            }
        }

        override fun observeCompletedCount(): Flow<Int> =
            rows.map { list -> list.count { it.state == DownloadState.COMPLETED.name } }

        private fun updateRow(
            sourceId: String,
            chapterId: String,
            transform: (DownloadEntity) -> DownloadEntity,
        ) {
            updateRowIf(sourceId, chapterId, null, transform)
        }

        private fun updateRowIf(
            sourceId: String,
            chapterId: String,
            expectedStates: Set<String>?,
            transform: (DownloadEntity) -> DownloadEntity,
        ): Int {
            val current = rows.value
            val index = current.indexOfFirst {
                it.sourceId == sourceId && it.chapterId == chapterId
            }
            if (index < 0) return 0
            val existing = current[index]
            if (expectedStates != null && existing.state !in expectedStates) return 0
            val updated = current.toMutableList()
            updated[index] = transform(existing)
            rows.value = updated
            return 1
        }
    }

    private companion object {
        const val NOW = 1_766_000_000_000L
    }
}
