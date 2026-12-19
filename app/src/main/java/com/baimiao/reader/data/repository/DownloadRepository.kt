package com.baimiao.reader.data.repository

import android.content.Context
import android.os.StatFs
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.baimiao.reader.core.TimeProvider
import com.baimiao.reader.core.model.Chapter
import com.baimiao.reader.core.model.ComicPage
import com.baimiao.reader.core.model.DownloadGroup
import com.baimiao.reader.core.model.DownloadItem
import com.baimiao.reader.core.model.Manga
import com.baimiao.reader.data.download.DownloadConcurrencyLimiter
import com.baimiao.reader.data.download.DownloadCoordinator
import com.baimiao.reader.data.download.DownloadPageFiles
import com.baimiao.reader.data.download.DownloadProgressSnapshot
import com.baimiao.reader.data.download.DownloadStorage
import com.baimiao.reader.data.download.DownloadStore
import com.baimiao.reader.data.download.DownloadWorker
import com.baimiao.reader.data.local.DownloadDao
import com.baimiao.reader.data.local.DownloadEntity
import com.baimiao.reader.data.local.DownloadState
import com.baimiao.reader.data.preferences.SettingsRepository
import com.baimiao.reader.demo.DemoSource
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.withContext

class DownloadRepository private constructor(
    private val dao: DownloadDao,
    private val store: DownloadStore,
    private val settingsRepository: SettingsRepository,
    private val scheduler: DownloadWorkScheduler,
    private val time: TimeProvider,
    private val availableBytesProvider: () -> Long,
    private val backgroundScope: CoroutineScope,
    private val concurrencyLimiter: DownloadConcurrencyLimiter,
) : DownloadReader {
    constructor(
        context: Context,
        dao: DownloadDao,
        store: DownloadStore,
        settingsRepository: SettingsRepository,
        workManager: WorkManager,
        time: TimeProvider = TimeProvider.System,
        availableBytesProvider: () -> Long = { availableBytes(context) },
        backgroundScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
        concurrencyLimiter: DownloadConcurrencyLimiter = DownloadConcurrencyLimiter(),
    ) : this(
        dao = dao,
        store = store,
        settingsRepository = settingsRepository,
        scheduler = WorkManagerDownloadScheduler(workManager),
        time = time,
        availableBytesProvider = availableBytesProvider,
        backgroundScope = backgroundScope,
        concurrencyLimiter = concurrencyLimiter,
    )

    internal constructor(
        dao: DownloadDao,
        store: DownloadStore,
        settingsRepository: SettingsRepository,
        scheduler: DownloadWorkScheduler,
        time: TimeProvider = TimeProvider.System,
        availableBytesProvider: () -> Long = { Long.MAX_VALUE },
        backgroundScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
        concurrencyLimiter: DownloadConcurrencyLimiter = DownloadConcurrencyLimiter(),
    ) : this(
        dao = dao,
        store = store,
        settingsRepository = settingsRepository,
        scheduler = scheduler,
        time = time,
        availableBytesProvider = availableBytesProvider,
        backgroundScope = backgroundScope,
        concurrencyLimiter = concurrencyLimiter,
    )

    private val observerJob: Job

    init {
        // Re-apply download policy whenever preferences change: Wi-Fi-only constraints for queued
        // work (only when that flag changes) and the live chapter concurrency ceiling for
        // active/waiting workers.
        var lastWifiOnly: Boolean? = null
        observerJob = settingsRepository.settings
            .map { it.downloads }
            .distinctUntilChanged()
            .catch { }
            .onEach { downloads ->
                concurrencyLimiter.updateLimit(downloads.maxConcurrentChapters)
                if (lastWifiOnly != downloads.wifiOnly) {
                    lastWifiOnly = downloads.wifiOnly
                    try {
                        rescheduleQueued(downloads.wifiOnly)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        // A transient scheduling/DB failure should not crash the observer or app.
                    }
                }
            }
            .launchIn(backgroundScope)
    }

    /** Stops the settings observer; safe to call when the owner is torn down (for example tests). */
    fun close() {
        observerJob.cancel()
    }

    fun observeAll(): Flow<List<DownloadItem>> =
        dao.observeAll().map { rows -> rows.map { it.toItem() } }

    fun observeGroups(): Flow<List<DownloadGroup>> =
        dao.observeAll().map { rows ->
            rows.map { it.toItem() }
                .groupBy { it.sourceId to it.mangaId }
                .map { (_, items) ->
                    DownloadGroup(
                        sourceId = items.first().sourceId,
                        mangaId = items.first().mangaId,
                        mangaTitle = items.first().mangaTitle,
                        coverUrl = items.first().coverUrl,
                        chapters = items.sortedByDescending { it.createdAt },
                    )
                }
                .sortedByDescending { group -> group.chapters.maxOf { it.updatedAt } }
        }

    fun observeForChapter(sourceId: String, chapterId: String): Flow<DownloadItem?> =
        dao.observeOne(sourceId, chapterId).map { it?.toItem() }

    fun observeForManga(sourceId: String, mangaId: String): Flow<List<DownloadItem>> =
        dao.observeForManga(sourceId, mangaId).map { rows -> rows.map(DownloadEntity::toItem) }

    fun observeCompletedCount(): Flow<Int> = dao.observeCompletedCount()

    fun observeCompletedBytes(): Flow<Long> =
        dao.observeAll().map { rows ->
            rows.filter { it.state == DownloadState.COMPLETED.name }.sumOf { it.bytes }
        }

    fun diskUsage(): Long = store.cachedBytes()

    suspend fun enqueue(manga: Manga, chapter: Chapter): DownloadItem {
        val key = DownloadCoordinator.key(manga.sourceId, chapter.id)
        val wifiOnly = settingsRepository.current().downloads.wifiOnly
        val storageError = DownloadStorage.checkFreeSpace(
            availableBytes = availableBytesProvider(),
            requiredBytes = DownloadStorage.MIN_ENQUEUE_FREE_BYTES,
        )
        return DownloadCoordinator.control(key) {
            val existing = dao.find(manga.sourceId, chapter.id)
            if (existing?.state == DownloadState.COMPLETED.name) {
                return@control existing.toItem()
            }
            val now = time.nowMillis()
            val progress = if (existing != null) {
                withContext(Dispatchers.IO) {
                    DownloadPageFiles.verifiedProgress(
                        store = store,
                        entity = existing,
                        maxPages = chapter.pageCount.coerceAtLeast(1),
                    )
                }
            } else {
                DownloadProgressSnapshot.Empty
            }
            val queued = DownloadEntity(
                sourceId = manga.sourceId,
                chapterId = chapter.id,
                mangaId = manga.id,
                mangaTitle = manga.title,
                chapterTitle = chapter.displayTitle,
                chapterNumber = chapter.number,
                coverUrl = manga.coverUrl,
                pageCount = chapter.pageCount.coerceAtLeast(1),
                // Preserve only progress whose files still exist; never advertise cleared pages.
                downloadedPages = progress.downloadedPages,
                bytes = progress.bytes,
                pageFiles = progress.pageFiles,
                state = if (storageError != null) {
                    DownloadState.FAILED.name
                } else {
                    DownloadState.QUEUED.name
                },
                error = storageError?.description,
                createdAt = existing?.createdAt ?: now,
                updatedAt = now,
            )
            dao.upsert(queued)
            val name = workName(queued.sourceId, queued.chapterId)
            if (storageError != null) {
                scheduler.cancel(name)
            } else {
                scheduler.enqueue(name, replace = true, entity = queued, wifiOnly = wifiOnly)
            }
            queued.toItem()
        }
    }

    suspend fun pause(item: DownloadItem) {
        val key = DownloadCoordinator.key(item.sourceId, item.chapterId)
        DownloadCoordinator.control(key) {
            // Only active rows become PAUSED; a completed or already-paused/failed row is left
            // untouched. Invalidating the active token above makes any in-flight worker stale.
            dao.updateStateIfActive(
                sourceId = item.sourceId,
                chapterId = item.chapterId,
                state = DownloadState.PAUSED.name,
                error = null,
                updatedAt = time.nowMillis(),
            )
            scheduler.cancel(workName(item.sourceId, item.chapterId))
        }
    }

    suspend fun resume(item: DownloadItem): Boolean {
        val key = DownloadCoordinator.key(item.sourceId, item.chapterId)
        val wifiOnly = settingsRepository.current().downloads.wifiOnly
        val storageError = DownloadStorage.checkFreeSpace(
            availableBytes = availableBytesProvider(),
            requiredBytes = DownloadStorage.MIN_ENQUEUE_FREE_BYTES,
        )
        return DownloadCoordinator.control(key) {
            val entity = dao.find(item.sourceId, item.chapterId) ?: return@control false
            if (entity.state == DownloadState.COMPLETED.name) return@control false
            val now = time.nowMillis()
            val progress = withContext(Dispatchers.IO) {
                DownloadPageFiles.verifiedProgress(store, entity)
            }
            val targetState = if (storageError != null) {
                DownloadState.FAILED.name
            } else {
                DownloadState.QUEUED.name
            }
            val rows = dao.updateProgressIfState(
                sourceId = item.sourceId,
                chapterId = item.chapterId,
                expectedState = entity.state,
                downloadedPages = progress.downloadedPages,
                bytes = progress.bytes,
                pageFiles = progress.pageFiles,
                state = targetState,
                error = storageError?.description,
                updatedAt = now,
            )
            if (rows == 0) return@control false
            val name = workName(entity.sourceId, entity.chapterId)
            if (storageError != null) {
                scheduler.cancel(name)
                false
            } else {
                scheduler.enqueue(
                    name = name,
                    replace = true,
                    entity = entity.copy(
                        downloadedPages = progress.downloadedPages,
                        bytes = progress.bytes,
                        pageFiles = progress.pageFiles,
                        state = targetState,
                        error = null,
                        updatedAt = now,
                    ),
                    wifiOnly = wifiOnly,
                )
                true
            }
        }
    }

    suspend fun delete(item: DownloadItem) {
        val key = DownloadCoordinator.key(item.sourceId, item.chapterId)
        DownloadCoordinator.control(key) {
            scheduler.cancel(workName(item.sourceId, item.chapterId))
            withContext(Dispatchers.IO) {
                store.clearChapter(item.sourceId, item.mangaId, item.chapterId)
            }
            dao.delete(item.sourceId, item.chapterId)
        }
    }

    suspend fun deleteGroup(group: DownloadGroup) {
        group.chapters.forEach { delete(it) }
    }

    suspend fun retry(item: DownloadItem): Boolean = resume(item)

    override suspend fun localPages(sourceId: String, chapterId: String): List<ComicPage> {
        val entity = dao.find(sourceId, chapterId) ?: return emptyList()
        if (entity.state != DownloadState.COMPLETED.name) return emptyList()
        if (entity.pageFiles.size != entity.pageCount) return emptyList()
        val files = store.localPageFiles(entity)
        if (files.size != entity.pageCount) return emptyList()
        return files.mapIndexed { index, file ->
            ComicPage(index = index, imageUrl = android.net.Uri.fromFile(file).toString())
        }
    }

    override suspend fun findDownload(sourceId: String, chapterId: String): DownloadItem? =
        dao.find(sourceId, chapterId)?.toItem()

    override suspend fun downloadsForManga(sourceId: String, mangaId: String): List<DownloadItem> =
        dao.observeForManga(sourceId, mangaId).first().map { it.toItem() }

    suspend fun hasLocalChapter(sourceId: String, chapterId: String): Boolean =
        dao.find(sourceId, chapterId)?.state == DownloadState.COMPLETED.name

    /**
     * Re-applies the current Wi-Fi-only preference to queued tasks. Exposed for callers that want
     * to force a sync (the repository also observes settings changes itself).
     */
    suspend fun reapplyNetworkConstraints() {
        rescheduleQueued(settingsRepository.current().downloads.wifiOnly)
    }

    private suspend fun rescheduleQueued(wifiOnly: Boolean) {
        dao.queued()
            .filter { it.state == DownloadState.QUEUED.name }
            .forEach { entity ->
                scheduler.enqueue(
                    name = workName(entity.sourceId, entity.chapterId),
                    replace = true,
                    entity = entity,
                    wifiOnly = wifiOnly,
                )
            }
    }

    private fun workName(sourceId: String, chapterId: String): String =
        "baimiao-download-$sourceId-$chapterId"

    companion object {
        fun availableBytes(context: Context): Long = runCatching {
            StatFs(context.filesDir.absolutePath).availableBytes
        }.getOrDefault(Long.MAX_VALUE)

        fun formatBytes(bytes: Long): String {
            if (bytes < 1024) return "$bytes B"
            val kb = bytes / 1024.0
            if (kb < 1024) return String.format(java.util.Locale.CHINA, "%.0f KB", kb)
            val mb = kb / 1024.0
            if (mb < 1024) return String.format(java.util.Locale.CHINA, "%.1f MB", mb)
            return String.format(java.util.Locale.CHINA, "%.2f GB", mb / 1024.0)
        }
    }
}

/** Small seam over WorkManager so repository state transitions can be unit-tested. */
internal interface DownloadWorkScheduler {
    fun enqueue(name: String, replace: Boolean, entity: DownloadEntity, wifiOnly: Boolean)

    fun cancel(name: String)
}

private class WorkManagerDownloadScheduler(
    private val workManager: WorkManager,
) : DownloadWorkScheduler {
    override fun enqueue(
        name: String,
        replace: Boolean,
        entity: DownloadEntity,
        wifiOnly: Boolean,
    ) {
        val request = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setInputData(
                Data.Builder()
                    .putString(DownloadWorker.KEY_SOURCE_ID, entity.sourceId)
                    .putString(DownloadWorker.KEY_MANGA_ID, entity.mangaId)
                    .putString(DownloadWorker.KEY_CHAPTER_ID, entity.chapterId)
                    .build(),
            )
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(downloadNetworkType(entity.sourceId, wifiOnly))
                    .build(),
            )
            .setBackoffCriteria(
                BackoffPolicy.EXPONENTIAL,
                30,
                TimeUnit.SECONDS,
            )
            .build()
        workManager.enqueueUniqueWork(
            name,
            if (replace) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
            request,
        )
    }

    override fun cancel(name: String) {
        workManager.cancelUniqueWork(name)
    }
}

/**
 * Local demo pages are packaged resources and need no network, so their queued work must run even
 * offline; remote sources keep the Wi-Fi-only / connected policy.
 */
internal fun downloadNetworkType(sourceId: String, wifiOnly: Boolean): NetworkType = when {
    sourceId == DemoSource.SOURCE_ID -> NetworkType.NOT_REQUIRED
    wifiOnly -> NetworkType.UNMETERED
    else -> NetworkType.CONNECTED
}
