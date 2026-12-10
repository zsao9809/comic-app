package com.baimiao.reader.data.download

import android.content.Context
import android.net.Uri
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.baimiao.reader.BaimiaoApplication
import com.baimiao.reader.core.model.SourceException
import com.baimiao.reader.data.local.DownloadState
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
            val directory = container.downloadStore.chapterDirectory(
                sourceId = sourceId,
                mangaId = entity.mangaId,
                chapterId = chapterId,
            )
            if (directory.exists()) directory.deleteRecursively()
            if (!directory.mkdirs()) throw FatalDownloadException("Cannot create download directory")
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
                    temporary.writeBytes(bytes)
                    if (!temporary.renameTo(target)) {
                        target.writeBytes(bytes)
                        temporary.delete()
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
            withContext(NonCancellable) {
                runCatching {
                    dao.updateState(
                        sourceId = sourceId,
                        chapterId = chapterId,
                        state = DownloadState.PAUSED.name,
                        error = null,
                        updatedAt = container.time.nowMillis(),
                    )
                }
            }
            throw cancelled
        } catch (error: Exception) {
            val retryable = error.isRetryable()
            withContext(NonCancellable) {
                runCatching {
                    dao.updateState(
                        sourceId = sourceId,
                        chapterId = chapterId,
                        state = if (retryable && runAttemptCount < MAX_ATTEMPTS) {
                            DownloadState.QUEUED.name
                        } else {
                            DownloadState.FAILED.name
                        },
                        error = when {
                            retryable && runAttemptCount < MAX_ATTEMPTS -> "网络波动，稍后自动重试"
                            retryable -> "网络持续不稳定，请稍后重试"
                            else -> "这一章下载失败，请重试"
                        },
                        updatedAt = container.time.nowMillis(),
                    )
                }
            }
            return if (retryable && runAttemptCount < MAX_ATTEMPTS) {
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
                this[6] == 0x79.toByte() && this[7] == 0x70.toByte() -> "avif"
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

private class FatalDownloadException(message: String) : Exception(message)
private class RetryableDownloadException(message: String) : Exception(message)
