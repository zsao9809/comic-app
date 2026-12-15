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
import com.baimiao.reader.core.model.DownloadStatus
import com.baimiao.reader.core.model.Manga
import com.baimiao.reader.data.download.DownloadStorage
import com.baimiao.reader.data.download.DownloadStore
import com.baimiao.reader.data.download.DownloadWorker
import com.baimiao.reader.data.local.DownloadDao
import com.baimiao.reader.data.local.DownloadEntity
import com.baimiao.reader.data.local.DownloadState
import com.baimiao.reader.data.preferences.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

class DownloadRepository(
    context: Context,
    private val dao: DownloadDao,
    private val store: DownloadStore,
    private val settingsRepository: SettingsRepository,
    private val workManager: WorkManager,
    private val time: TimeProvider = TimeProvider.System,
    private val availableBytesProvider: () -> Long = { availableBytes(context) },
    private val backgroundScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) : DownloadReader {
    private val observerJob: Job

    init {
        // Re-apply the current Wi-Fi-only policy to already queued chapters whenever the setting
        // changes so the summary and the actual WorkManager constraints stay in sync.
        observerJob = settingsRepository.settings
            .map { it.downloads.wifiOnly }
            .distinctUntilChanged()
            .catch { }
            .onEach { wifiOnly ->
                try {
                    rescheduleQueued(wifiOnly)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // A transient scheduling/DB failure should not crash the observer or app.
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
        val existing = dao.find(manga.sourceId, chapter.id)
        if (existing?.state == DownloadState.COMPLETED.name) return existing.toItem()
        val now = time.nowMillis()
        val queued = DownloadEntity(
            sourceId = manga.sourceId,
            chapterId = chapter.id,
            mangaId = manga.id,
            mangaTitle = manga.title,
            chapterTitle = chapter.displayTitle,
            chapterNumber = chapter.number,
            coverUrl = manga.coverUrl,
            pageCount = chapter.pageCount.coerceAtLeast(1),
            downloadedPages = existing?.downloadedPages ?: 0,
            bytes = 0,
            pageFiles = emptyList(),
            state = DownloadState.QUEUED.name,
            error = null,
            createdAt = existing?.createdAt ?: now,
            updatedAt = now,
        )
        val storageError = DownloadStorage.checkFreeSpace(
            availableBytes = availableBytesProvider(),
            requiredBytes = DownloadStorage.MIN_ENQUEUE_FREE_BYTES,
        )
        val entity = if (storageError != null) {
            queued.copy(
                state = DownloadState.FAILED.name,
                error = storageError.description,
            )
        } else {
            queued
        }
        dao.upsert(entity)
        if (storageError != null) {
            workManager.cancelUniqueWork(workName(entity.sourceId, entity.chapterId))
        } else {
            schedule(entity, replace = true)
        }
        return entity.toItem()
    }

    suspend fun pause(item: DownloadItem) {
        dao.updateState(
            sourceId = item.sourceId,
            chapterId = item.chapterId,
            state = DownloadState.PAUSED.name,
            error = null,
            updatedAt = time.nowMillis(),
        )
        workManager.cancelUniqueWork(workName(item.sourceId, item.chapterId))
    }

    suspend fun resume(item: DownloadItem): Boolean {
        val entity = dao.find(item.sourceId, item.chapterId) ?: return false
        if (entity.state == DownloadState.COMPLETED.name) return false
        val storageError = DownloadStorage.checkFreeSpace(
            availableBytes = availableBytesProvider(),
            requiredBytes = DownloadStorage.MIN_ENQUEUE_FREE_BYTES,
        )
        if (storageError != null) {
            workManager.cancelUniqueWork(workName(item.sourceId, item.chapterId))
            dao.updateState(
                sourceId = item.sourceId,
                chapterId = item.chapterId,
                state = DownloadState.FAILED.name,
                error = storageError.description,
                updatedAt = time.nowMillis(),
            )
            return false
        }
        dao.updateState(
            sourceId = item.sourceId,
            chapterId = item.chapterId,
            state = DownloadState.QUEUED.name,
            error = null,
            updatedAt = time.nowMillis(),
        )
        schedule(entity, replace = true)
        return true
    }

    suspend fun delete(item: DownloadItem) = withContext(Dispatchers.IO) {
        workManager.cancelUniqueWork(workName(item.sourceId, item.chapterId))
        store.clearChapter(item.sourceId, item.mangaId, item.chapterId)
        dao.delete(item.sourceId, item.chapterId)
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
            .forEach { entity -> schedule(entity, replace = true, wifiOnly = wifiOnly) }
    }

    private suspend fun schedule(entity: DownloadEntity, replace: Boolean) {
        schedule(entity, replace, settingsRepository.current().downloads.wifiOnly)
    }

    private fun schedule(entity: DownloadEntity, replace: Boolean, wifiOnly: Boolean) {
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
                    .setRequiredNetworkType(
                        if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED,
                    )
                    .build(),
            )
            .setBackoffCriteria(
                BackoffPolicy.EXPONENTIAL,
                30,
                TimeUnit.SECONDS,
            )
            .build()
        workManager.enqueueUniqueWork(
            workName(entity.sourceId, entity.chapterId),
            if (replace) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
            request,
        )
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
