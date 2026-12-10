package com.baimiao.reader.data.download

import android.content.Context
import android.net.Uri
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.baimiao.reader.BaimiaoApplication
import com.baimiao.reader.core.model.ContentRating
import com.baimiao.reader.core.model.Manga
import com.baimiao.reader.core.model.PublicationStatus
import com.baimiao.reader.data.local.DownloadState
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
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
        val entity = dao.find(sourceId, chapterId) ?: return Result.success()
        if (entity.state == DownloadState.COMPLETED.name) return Result.success()

        container.downloadSemaphore.acquire()
        try {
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
            if (pages.isEmpty()) {
                throw IOException("Chapter has no readable pages")
            }
            val directory = container.downloadStore.chapterDirectory(
                sourceId = sourceId,
                mangaId = entity.mangaId,
                chapterId = chapterId,
            )
            if (directory.exists()) directory.deleteRecursively()
            if (!directory.mkdirs()) throw IOException("Cannot create download directory")
            val pageFiles = mutableListOf<String>()
            var totalBytes = 0L
            pages.forEachIndexed { index, page ->
                currentCoroutineContext().ensureActive()
                val (bytes, extension) = withContext(Dispatchers.IO) {
                    fetchBytes(page.imageUrl, container.okHttpClient)
                }
                if (bytes.size > MAX_PAGE_BYTES) throw IOException("Page is too large")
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
                    androidx.work.workDataOf(
                        PROGRESS_DOWNLOADED to index + 1,
                        PROGRESS_TOTAL to pages.size,
                    ),
                )
            }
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
            runCatching {
                dao.updateState(
                    sourceId = sourceId,
                    chapterId = chapterId,
                    state = DownloadState.PAUSED.name,
                    error = null,
                    updatedAt = container.time.nowMillis(),
                )
            }
            throw cancelled
        } catch (error: Exception) {
            runCatching {
                dao.updateState(
                    sourceId = sourceId,
                    chapterId = chapterId,
                    state = DownloadState.FAILED.name,
                    error = "下载中断，请重试",
                    updatedAt = container.time.nowMillis(),
                )
            }
            return Result.failure()
        } finally {
            container.downloadSemaphore.release()
        }
    }

    private suspend fun fetchBytes(url: String, client: OkHttpClient): Pair<ByteArray, String> =
        withContext(Dispatchers.IO) {
            if (!url.startsWith("http://") && !url.startsWith("https://")) {
                val uri = Uri.parse(url)
                val stream = applicationContext.contentResolver.openInputStream(uri)
                    ?: throw IOException("Cannot open local page")
                stream.use { input ->
                    val bytes = input.readBytes()
                    bytes to extensionFromUri(uri.toString())
                }
            } else {
                val request = Request.Builder()
                    .url(url)
                    .get()
                    .build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IOException("HTTP ${response.code}")
                    }
                    val body = response.body ?: throw IOException("Empty response")
                    val type = response.header("Content-Type")
                    val extension = when {
                        type?.contains("png", true) == true -> "png"
                        type?.contains("webp", true) == true -> "webp"
                        type?.contains("gif", true) == true -> "gif"
                        type?.contains("avif", true) == true -> "avif"
                        else -> "jpg"
                    }
                    val bytes = body.byteStream().use { it.readBytes() }
                    bytes to extension
                }
            }
        }

    private fun extensionFromUri(uri: String): String = when (uri.substringBefore('?').substringAfterLast('.', "")) {
        "png" -> "png"
        "webp" -> "webp"
        "gif" -> "gif"
        else -> "jpg"
    }

    companion object {
        const val KEY_SOURCE_ID = "sourceId"
        const val KEY_MANGA_ID = "mangaId"
        const val KEY_CHAPTER_ID = "chapterId"
        const val PROGRESS_DOWNLOADED = "downloaded"
        const val PROGRESS_TOTAL = "total"
        private const val MAX_PAGE_BYTES = 40L * 1024L * 1024L
        val MAX_ATTEMPTS = 1
    }
}
