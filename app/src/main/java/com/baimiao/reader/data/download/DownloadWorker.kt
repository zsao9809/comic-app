package com.baimiao.reader.data.download

import android.content.Context
import android.net.Uri
import android.os.Build
import android.system.ErrnoException
import android.system.OsConstants
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.baimiao.reader.BaimiaoApplication
import com.baimiao.reader.core.model.SourceException
import com.baimiao.reader.data.local.DownloadState
import com.baimiao.reader.data.repository.DownloadRepository
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

class DownloadWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? BaimiaoApplication ?: return Result.failure()
        val container = app.container
        val sourceId = inputData.getString(KEY_SOURCE_ID) ?: return Result.failure()
        val chapterId = inputData.getString(KEY_CHAPTER_ID) ?: return Result.failure()
        val dao = container.database.downloadDao()
        val initial = dao.find(sourceId, chapterId) ?: return Result.success()
        if (initial.state == DownloadState.COMPLETED.name) return Result.success()

        container.downloadSemaphore.acquire()
        try {
            currentCoroutineContext().ensureActive()
            // The row may have been paused or deleted while this worker waited for a slot.
            val entity = dao.find(sourceId, chapterId) ?: return Result.success()
            if (entity.state == DownloadState.PAUSED.name ||
                entity.state == DownloadState.COMPLETED.name
            ) {
                return Result.success()
            }
            dao.updateState(
                sourceId = sourceId,
                chapterId = chapterId,
                state = DownloadState.DOWNLOADING.name,
                error = null,
                updatedAt = container.time.nowMillis(),
            )
            val settings = container.settingsRepository.current()
            val pages = container.catalogRepository.pages(
                chapterId = chapterId,
                sourceId = sourceId,
                dataSaver = settings.reader.dataSaver,
            )
            if (pages.isEmpty()) throw FatalDownloadException("No readable pages")
            dao.updatePageCount(
                sourceId = sourceId,
                chapterId = chapterId,
                pageCount = pages.size,
                updatedAt = container.time.nowMillis(),
            )
            DownloadStorage.checkFreeSpace(
                availableBytes = DownloadRepository.availableBytes(applicationContext),
                requiredBytes = DownloadStorage.requiredBytesForPages(pages.size),
            )?.let { throw it }
            val directory = container.downloadStore.chapterDirectory(
                sourceId = sourceId,
                mangaId = entity.mangaId,
                chapterId = chapterId,
            )
            try {
                if (directory.exists()) directory.deleteRecursively()
                if (!directory.mkdirs() && !directory.isDirectory) {
                    throw StorageDownloadException(
                        DownloadStorageFailureKind.WRITE_FAILED,
                        "无法创建下载目录，请清理存储空间后重试",
                    )
                }
            } catch (error: IOException) {
                throw DownloadStorage.writeFailureFor(error)
            }
            val pageFiles = mutableListOf<String>()
            var totalBytes = 0L
            pages.forEachIndexed { index, page ->
                currentCoroutineContext().ensureActive()
                if (dao.find(sourceId, chapterId)?.state == DownloadState.PAUSED.name) {
                    return Result.success()
                }
                val (bytes, extension) = withContext(Dispatchers.IO) {
                    fetchBytes(page.imageUrl, container.okHttpClient)
                }
                currentCoroutineContext().ensureActive()
                val fileName = container.downloadStore.pageFileName(index, extension)
                val target = File(directory, fileName)
                val temporary = File(directory, "$fileName.part")
                withContext(Dispatchers.IO) {
                    try {
                        temporary.writeBytes(bytes)
                        if (!temporary.renameTo(target)) {
                            target.writeBytes(bytes)
                            temporary.delete()
                        }
                    } catch (error: IOException) {
                        runCatching { temporary.delete() }
                        throw DownloadStorage.writeFailureFor(error)
                    }
                }
                currentCoroutineContext().ensureActive()
                totalBytes += bytes.size.toLong()
                pageFiles += fileName
                dao.updateProgress(
                    sourceId = sourceId,
                    chapterId = chapterId,
                    downloadedPages = index + 1,
                    bytes = totalBytes,
                    pageFiles = pageFiles.toList(),
                    state = DownloadState.DOWNLOADING.name,
                    error = null,
                    updatedAt = container.time.nowMillis(),
                )
                setProgress(
                    workDataOf(
                        PROGRESS_DOWNLOADED to index + 1,
                        PROGRESS_TOTAL to pages.size,
                    ),
                )
            }
            currentCoroutineContext().ensureActive()
            dao.updateProgress(
                sourceId = sourceId,
                chapterId = chapterId,
                downloadedPages = pages.size,
                bytes = totalBytes,
                pageFiles = pageFiles.toList(),
                state = DownloadState.COMPLETED.name,
                error = null,
                updatedAt = container.time.nowMillis(),
            )
            return Result.success()
        } catch (cancelled: CancellationException) {
            // pause()/delete() already persist the intended state before cancelling. A stop caused
            // by WorkManager constraints must leave the row active so the replacement worker can
            // resume it; writing PAUSED here strands the download permanently.
            throw cancelled
        } catch (error: Exception) {
            val storageFailure = error as? StorageDownloadException
                ?: DownloadStorage.storageFailureFor(error)
            val retryable = storageFailure == null && error.isRetryable()
            val willRetry = retryable && runAttemptCount < MAX_ATTEMPTS
            withContext(NonCancellable) {
                runCatching {
                    dao.updateState(
                        sourceId = sourceId,
                        chapterId = chapterId,
                        state = if (willRetry) {
                            DownloadState.QUEUED.name
                        } else {
                            DownloadState.FAILED.name
                        },
                        error = when {
                            storageFailure != null -> storageFailure.description
                            willRetry -> "网络波动，稍后自动重试"
                            retryable -> "网络持续不稳定，请稍后重试"
                            else -> "这一章下载失败，请重试"
                        },
                        updatedAt = container.time.nowMillis(),
                    )
                }
            }
            return if (willRetry) {
                Result.retry()
            } else {
                Result.failure()
            }
        } finally {
            container.downloadSemaphore.release()
        }
    }

    private suspend fun fetchBytes(url: String, client: OkHttpClient): Pair<ByteArray, String> =
        withContext(Dispatchers.IO) {
            if (!url.startsWith("http://") && !url.startsWith("https://")) {
                val uri = Uri.parse(url)
                val input = applicationContext.contentResolver.openInputStream(uri)
                    ?: throw FatalDownloadException("Cannot open local page")
                input.use { stream ->
                    val bytes = stream.readLimited(MAX_PAGE_BYTES)
                    bytes.toDetectedImage() ?: throw FatalDownloadException("Local page is not an image")
                }
            } else {
                val request = Request.Builder()
                    .url(url)
                    .get()
                    .build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        if (response.code == 408 || response.code == 429 || response.code >= 500) {
                            throw RetryableDownloadException("HTTP ${response.code}")
                        }
                        throw FatalDownloadException("HTTP ${response.code}")
                    }
                    val body = response.body ?: throw RetryableDownloadException("Empty response")
                    val bytes = body.byteStream().use { it.readLimited(MAX_PAGE_BYTES) }
                    bytes.toDetectedImage() ?: throw FatalDownloadException("Page data is not an image")
                }
            }
        }

    private fun InputStream.readLimited(maxBytes: Long): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var total = 0L
        while (true) {
            val read = read(buffer)
            if (read < 0) break
            total += read
            if (total > maxBytes) throw FatalDownloadException("Page is too large")
            output.write(buffer, 0, read)
        }
        return output.toByteArray()
    }

    private fun ByteArray.toDetectedImage(): Pair<ByteArray, String>? {
        if (size < 12) return null
        val extension = when {
            this[0] == 0xFF.toByte() && this[1] == 0xD8.toByte() &&
                this[2] == 0xFF.toByte() -> "jpg"
            this[0] == 0x89.toByte() && this[1] == 0x50.toByte() &&
                this[2] == 0x4E.toByte() && this[3] == 0x47.toByte() -> "png"
            this[0] == 0x47.toByte() && this[1] == 0x49.toByte() &&
                this[2] == 0x46.toByte() && this[3] == 0x38.toByte() -> "gif"
            this[0] == 0x52.toByte() && this[1] == 0x49.toByte() &&
                this[2] == 0x46.toByte() && this[3] == 0x46.toByte() &&
                this[8] == 0x57.toByte() && this[9] == 0x45.toByte() &&
                this[10] == 0x42.toByte() && this[11] == 0x50.toByte() -> "webp"
            this[4] == 0x66.toByte() && this[5] == 0x74.toByte() &&
                this[6] == 0x79.toByte() && this[7] == 0x70.toByte() &&
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> "avif"
            else -> return null
        }
        return this to extension
    }

    private fun Exception.isRetryable(): Boolean = when (this) {
        is FatalDownloadException -> false
        is RetryableDownloadException -> true
        is SourceException -> isRetryable
        is IOException -> true
        else -> false
    }

    companion object {
        const val KEY_SOURCE_ID = "sourceId"
        const val KEY_MANGA_ID = "mangaId"
        const val KEY_CHAPTER_ID = "chapterId"
        const val PROGRESS_DOWNLOADED = "downloaded"
        const val PROGRESS_TOTAL = "total"
        private const val MAX_PAGE_BYTES = 40L * 1024L * 1024L
        private const val MAX_ATTEMPTS = 3
    }
}

internal enum class DownloadStorageFailureKind {
    NO_SPACE,
    READ_ONLY,
    WRITE_FAILED,
}

internal class StorageDownloadException(
    val kind: DownloadStorageFailureKind,
    val description: String,
) : Exception(description)

/**
 * Shared storage classification and preflight rules for the repository (enqueue) and worker
 * (write) so disk-full failures are never mistaken for retryable network errors.
 */
internal object DownloadStorage {
    const val MIN_ENQUEUE_FREE_BYTES = 32L * 1024L * 1024L
    const val ESTIMATED_BYTES_PER_PAGE = 512L * 1024L
    const val MIN_WORKER_FREE_BYTES = 8L * 1024L * 1024L
    private const val MEGABYTE = 1024L * 1024L

    fun requiredBytesForPages(pageCount: Int): Long =
        maxOf(MIN_WORKER_FREE_BYTES, pageCount.coerceAtLeast(1) * ESTIMATED_BYTES_PER_PAGE)

    fun checkFreeSpace(availableBytes: Long, requiredBytes: Long): StorageDownloadException? {
        if (availableBytes >= requiredBytes) return null
        val missing = (requiredBytes - availableBytes).coerceAtLeast(1L)
        return StorageDownloadException(
            kind = DownloadStorageFailureKind.NO_SPACE,
            description = "存储空间不足，请清理约 ${formatMegabytes(missing)} 后重试",
        )
    }

    /**
     * Only matches explicit out-of-space / read-only signals. Plain IO failures stay retryable as
     * network errors; callers wrapping disk writes should use [writeFailureFor].
     */
    fun storageFailureFor(error: Throwable): StorageDownloadException? {
        var current: Throwable? = error
        var depth = 0
        while (current != null && depth < 8) {
            if (current is ErrnoException) {
                when (current.errno) {
                    OsConstants.ENOSPC -> return StorageDownloadException(
                        DownloadStorageFailureKind.NO_SPACE,
                        "存储空间不足，请清理空间后重试",
                    )
                    OsConstants.EROFS -> return StorageDownloadException(
                        DownloadStorageFailureKind.READ_ONLY,
                        "存储不可写，无法保存下载内容",
                    )
                }
            }
            val message = current.message.orEmpty().lowercase()
            when {
                message.contains("enospc") ||
                    message.contains("no space left") ||
                    message.contains("disk full") ||
                    message.contains("空间不足") -> return StorageDownloadException(
                    DownloadStorageFailureKind.NO_SPACE,
                    "存储空间不足，请清理空间后重试",
                )
                message.contains("erofs") ||
                    message.contains("read-only file system") -> return StorageDownloadException(
                    DownloadStorageFailureKind.READ_ONLY,
                    "存储不可写，无法保存下载内容",
                )
            }
            current = current.cause
            depth++
        }
        return null
    }

    fun writeFailureFor(error: Throwable): StorageDownloadException =
        storageFailureFor(error) ?: StorageDownloadException(
            DownloadStorageFailureKind.WRITE_FAILED,
            "写入下载文件失败，请检查存储空间后重试",
        )

    fun formatMegabytes(bytes: Long): String {
        val megabytes = ((bytes + MEGABYTE - 1) / MEGABYTE).coerceAtLeast(1L)
        return "$megabytes MB"
    }
}

private class FatalDownloadException(message: String) : Exception(message)
private class RetryableDownloadException(message: String) : Exception(message)
