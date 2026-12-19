package com.baimiao.reader.data.download

import android.content.Context
import android.net.Uri
import android.os.Build
import android.system.ErrnoException
import android.system.OsConstants
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.baimiao.reader.AppContainer
import com.baimiao.reader.BaimiaoApplication
import com.baimiao.reader.core.model.SourceException
import com.baimiao.reader.data.local.DownloadDao
import com.baimiao.reader.data.local.DownloadEntity
import com.baimiao.reader.data.local.DownloadState
import com.baimiao.reader.data.repository.DownloadRepository
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/**
 * Process-wide serialization for one chapter's download lifecycle.
 *
 * Two locks are used per chapter:
 * - [withAttempt] is held for the whole worker attempt. A newer worker for the same chapter waits
 *   until the previous attempt has fully unwound, so two workers never write the same files.
 * - The state lock (all other helpers) only guards short state transitions and the ownership token
 *   map. Pause/delete/enqueue/resume take the state lock without waiting for a running network
 *   download, invalidate the previous token, persist the new state, and then cancel WorkManager.
 *
 * Because every state mutation and every file write + progress update runs under the state lock
 * and checks the active token, a cancelled or replaced worker can never overwrite PAUSED,
 * COMPLETED, a deleted row, or a newer attempt's progress.
 */
internal object DownloadCoordinator {
    private val stateLocks = ConcurrentHashMap<String, Mutex>()
    private val attemptLocks = ConcurrentHashMap<String, Mutex>()
    private val activeTokens = HashMap<String, Long>()
    private val nextToken = AtomicLong(0L)

    fun key(sourceId: String, chapterId: String): String = "$sourceId\u0000$chapterId"

    private fun stateLock(key: String): Mutex = stateLocks.computeIfAbsent(key) { Mutex() }

    private fun attemptLock(key: String): Mutex = attemptLocks.computeIfAbsent(key) { Mutex() }

    suspend fun <T> withAttempt(key: String, block: suspend () -> T): T =
        attemptLock(key).withLock { block() }

    /** Runs [claim] and registers the attempt token atomically, or returns null if not claimable. */
    suspend fun <T> beginAttempt(key: String, claim: suspend () -> T?): Pair<Long, T>? =
        stateLock(key).withLock {
            if (activeTokens.containsKey(key)) return@withLock null
            val claimed = claim() ?: return@withLock null
            val token = nextToken.incrementAndGet()
            activeTokens[key] = token
            token to claimed
        }

    /** Runs [block] only while [token] still owns the chapter attempt. */
    suspend fun <T> withOwnership(key: String, token: Long, block: suspend () -> T): T? =
        stateLock(key).withLock {
            withContext(NonCancellable) {
                if (activeTokens[key] != token) return@withContext null
                block()
            }
        }

    /** Releases ownership; stale tokens never clear a newer attempt's token. */
    suspend fun finishAttempt(key: String, token: Long) {
        withContext(NonCancellable) {
            stateLock(key).withLock {
                if (activeTokens[key] == token) activeTokens.remove(key)
            }
        }
    }

    /**
     * Invalidates any active attempt, then runs a serialized repository control operation.
     *
     * Waiting for the state lock stays cancellable so a cancelled caller never invalidates a
     * live worker or mutates the row. Once the lock is acquired, token invalidation and [block]
     * run under [NonCancellable] so DAO/IO/scheduler updates finish atomically even when the
     * caller's scope is cancelled mid-operation.
     */
    suspend fun <T> control(key: String, block: suspend () -> T): T =
        stateLock(key).withLock {
            withContext(NonCancellable) {
                activeTokens.remove(key)
                block()
            }
        }
}

/**
 * Releases a worker attempt token and its concurrency permit.
 *
 * Called from a cancelled coroutine's `finally`: token cleanup waits non-cancellably for the
 * state lock (never throwing CancellationException), and the permit release lives in an outer
 * `finally` so it always runs even if token cleanup fails.
 */
internal suspend fun releaseDownloadAttempt(
    key: String,
    token: Long?,
    limiter: DownloadConcurrencyLimiter,
) {
    try {
        if (token != null) {
            withContext(NonCancellable) {
                DownloadCoordinator.finishAttempt(key, token)
            }
        }
    } finally {
        limiter.release()
    }
}

/**
 * Dynamic, persistent-free concurrency limiter whose permit ceiling follows the
 * `downloads.maxConcurrentChapters` preference at runtime.
 */
class DownloadConcurrencyLimiter(initialLimit: Int = DEFAULT_MAX_CONCURRENT_CHAPTERS) {
    private val lock = Any()
    private var limit = clamp(initialLimit)
    private var active = 0
    private var reserved = 0
    private val waiters = ArrayDeque<CompletableDeferred<Unit>>()

    val currentLimit: Int get() = synchronized(lock) { limit }

    val activeCount: Int get() = synchronized(lock) { active }

    fun updateLimit(newLimit: Int) {
        synchronized(lock) {
            limit = clamp(newLimit)
            dispatchLocked()
        }
    }

    suspend fun acquire() {
        while (true) {
            var signal: CompletableDeferred<Unit>? = null
            synchronized(lock) {
                if (active + reserved < limit) {
                    active++
                    return
                }
                signal = CompletableDeferred<Unit>().also { waiters.addLast(it) }
            }
            val pending = signal!!
            try {
                pending.await()
            } catch (cancelled: CancellationException) {
                synchronized(lock) {
                    if (!waiters.remove(pending)) {
                        // Already dispatched: give the reservation back to another waiter.
                        reserved = (reserved - 1).coerceAtLeast(0)
                    }
                    dispatchLocked()
                }
                throw cancelled
            }
            synchronized(lock) {
                if (!waiters.remove(pending)) {
                    reserved = (reserved - 1).coerceAtLeast(0)
                }
                if (active + reserved < limit) {
                    active++
                    return
                }
            }
        }
    }

    fun release() {
        synchronized(lock) {
            if (active > 0) active--
            dispatchLocked()
        }
    }

    private fun dispatchLocked() {
        while (active + reserved < limit && waiters.isNotEmpty()) {
            val waiter = waiters.removeFirst()
            reserved++
            if (!waiter.complete(Unit)) {
                reserved = (reserved - 1).coerceAtLeast(0)
            }
        }
    }

    private fun clamp(value: Int): Int = value.coerceIn(MIN_CONCURRENT_CHAPTERS, MAX_CONCURRENT_CHAPTERS)

    companion object {
        const val MIN_CONCURRENT_CHAPTERS = 1
        const val MAX_CONCURRENT_CHAPTERS = 4
        const val DEFAULT_MAX_CONCURRENT_CHAPTERS = 2
    }
}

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
        val key = DownloadCoordinator.key(sourceId, chapterId)

        // Apply the latest persisted concurrency preference before waiting for a slot. The
        // repository observer also pushes preference changes while workers are already waiting.
        val preAcquireSettings = container.settingsRepository.current()
        container.downloadLimiter.updateLimit(preAcquireSettings.downloads.maxConcurrentChapters)

        return DownloadCoordinator.withAttempt(key) {
            container.downloadLimiter.acquire()
            var token: Long? = null
            try {
                currentCoroutineContext().ensureActive()
                // Claim QUEUED -> DOWNLOADING, or adopt a stale DOWNLOADING row left by a dead
                // process. beginAttempt refuses a second claim while this process already owns
                // an active token for the chapter.
                val attempt = DownloadCoordinator.beginAttempt(key) {
                    claimAttempt(dao, sourceId, chapterId, container.time.nowMillis())
                } ?: return@withAttempt Result.success()
                val (attemptToken, entity) = attempt
                token = attemptToken
                try {
                    downloadPages(container, dao, key, attemptToken, entity, sourceId, chapterId)
                    Result.success()
                } catch (superseded: DownloadSupersededException) {
                    // A pause/delete/enqueue/resume won the race. Leave its state untouched.
                    Result.success()
                } catch (cancelled: CancellationException) {
                    // pause()/delete() already persisted the intended state before cancelling.
                    // A WorkManager constraint stop leaves the row as-is (or DOWNLOADING, which
                    // the next worker adopts), so later retries resume instead of stranding.
                    throw cancelled
                } catch (error: Exception) {
                    currentCoroutineContext().ensureActive()
                    handleFailure(container, dao, key, attemptToken, sourceId, chapterId, error)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } finally {
                releaseDownloadAttempt(key, token, container.downloadLimiter)
            }
        }
    }

    private suspend fun claimAttempt(
        dao: DownloadDao,
        sourceId: String,
        chapterId: String,
        now: Long,
    ): DownloadEntity? {
        val entity = dao.find(sourceId, chapterId) ?: return null
        val claimed = when (entity.state) {
            DownloadState.QUEUED.name -> dao.claimQueued(sourceId, chapterId, now) == 1
            DownloadState.DOWNLOADING.name -> dao.reclaimDownloading(sourceId, chapterId, now) == 1
            else -> false
        }
        if (!claimed) return null
        return entity.copy(
            state = DownloadState.DOWNLOADING.name,
            error = null,
            updatedAt = now,
        )
    }

    private suspend fun downloadPages(
        container: AppContainer,
        dao: DownloadDao,
        key: String,
        token: Long,
        claimed: DownloadEntity,
        sourceId: String,
        chapterId: String,
    ) {
        val pages = container.catalogRepository.pages(
            chapterId = chapterId,
            sourceId = sourceId,
            dataSaver = container.settingsRepository.current().reader.dataSaver,
        )
        if (pages.isEmpty()) throw FatalDownloadException("No readable pages")

        val store = container.downloadStore
        val directory = store.chapterDirectory(
            sourceId = sourceId,
            mangaId = claimed.mangaId,
            chapterId = chapterId,
        )

        currentCoroutineContext().ensureActive()
        val initial = DownloadCoordinator.withOwnership(key, token) {
            // Reuse verified files from earlier attempts instead of deleting the whole directory.
            val snapshot = withContext(Dispatchers.IO) {
                DownloadPageFiles.verifiedProgress(store, claimed, maxPages = pages.size)
            }
            val now = container.time.nowMillis()
            val pageCountUpdated = dao.updatePageCountIfDownloading(
                sourceId = sourceId,
                chapterId = chapterId,
                pageCount = pages.size,
                updatedAt = now,
            )
            if (pageCountUpdated == 0) throw DownloadSupersededException()
            val progressUpdated = dao.updateProgressIfDownloading(
                sourceId = sourceId,
                chapterId = chapterId,
                downloadedPages = snapshot.downloadedPages,
                bytes = snapshot.bytes,
                pageFiles = snapshot.pageFiles,
                state = DownloadState.DOWNLOADING.name,
                error = null,
                updatedAt = now,
            )
            if (progressUpdated == 0) throw DownloadSupersededException()
            DownloadStorage.checkFreeSpace(
                availableBytes = DownloadRepository.availableBytes(applicationContext),
                requiredBytes = DownloadStorage.requiredBytesForPages(pages.size),
            )?.let { throw it }
            withContext(Dispatchers.IO) { ensureDirectory(directory) }
            InitialProgress(snapshot.pageFiles.toMutableList(), snapshot.bytes)
        } ?: throw DownloadSupersededException()

        val pageFiles = initial.pageFiles
        var totalBytes = initial.bytes
        for (index in pageFiles.size until pages.size) {
            currentCoroutineContext().ensureActive()
            val (bytes, extension) = fetchBytes(pages[index].imageUrl, container.okHttpClient)
            currentCoroutineContext().ensureActive()
            val fileName = store.pageFileName(index, extension)
            DownloadCoordinator.withOwnership(key, token) {
                withContext(Dispatchers.IO) { writePageFile(directory, fileName, bytes) }
                val nextBytes = totalBytes + bytes.size.toLong()
                val nextFiles = pageFiles + fileName
                val rows = dao.updateProgressIfDownloading(
                    sourceId = sourceId,
                    chapterId = chapterId,
                    downloadedPages = index + 1,
                    bytes = nextBytes,
                    pageFiles = nextFiles,
                    state = DownloadState.DOWNLOADING.name,
                    error = null,
                    updatedAt = container.time.nowMillis(),
                )
                if (rows == 0) throw DownloadSupersededException()
                totalBytes = nextBytes
                pageFiles += fileName
            } ?: throw DownloadSupersededException()
            try {
                setProgress(
                    workDataOf(
                        PROGRESS_DOWNLOADED to index + 1,
                        PROGRESS_TOTAL to pages.size,
                    ),
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Progress reporting is best-effort; the persisted entity is authoritative.
            }
        }

        currentCoroutineContext().ensureActive()
        DownloadCoordinator.withOwnership(key, token) {
            val rows = dao.updateProgressIfDownloading(
                sourceId = sourceId,
                chapterId = chapterId,
                downloadedPages = pages.size,
                bytes = totalBytes,
                pageFiles = pageFiles.toList(),
                state = DownloadState.COMPLETED.name,
                error = null,
                updatedAt = container.time.nowMillis(),
            )
            if (rows == 0) throw DownloadSupersededException()
            // Keep only the files referenced by the completed chapter; cleanup is entry-bounded.
            withContext(Dispatchers.IO) { DownloadPageFiles.cleanup(directory, pageFiles.toSet()) }
        } ?: throw DownloadSupersededException()
    }

    private suspend fun handleFailure(
        container: AppContainer,
        dao: DownloadDao,
        key: String,
        token: Long,
        sourceId: String,
        chapterId: String,
        error: Exception,
    ): Result {
        val storageFailure = error as? StorageDownloadException
            ?: DownloadStorage.storageFailureFor(error)
        val retryable = storageFailure == null && error.isRetryable()
        val willRetry = retryable && runAttemptCount < MAX_ATTEMPTS
        val message = when {
            storageFailure != null -> storageFailure.description
            willRetry -> "网络波动，稍后自动重试"
            retryable -> "网络持续不稳定，请稍后重试"
            else -> "这一章下载失败，请重试"
        }
        val handled = DownloadCoordinator.withOwnership(key, token) {
            val current = dao.find(sourceId, chapterId) ?: return@withOwnership false
            if (current.state != DownloadState.DOWNLOADING.name) return@withOwnership false
            val store = container.downloadStore
            // Persist only the verified prefix that still exists on disk so a failed/paused row
            // never advertises pages whose files are gone.
            val snapshot = withContext(Dispatchers.IO) {
                DownloadPageFiles.verifiedProgress(
                    store = store,
                    entity = current,
                    adoptOrphans = false,
                )
            }
            val rows = dao.updateProgressIfDownloading(
                sourceId = sourceId,
                chapterId = chapterId,
                downloadedPages = snapshot.downloadedPages,
                bytes = snapshot.bytes,
                pageFiles = snapshot.pageFiles,
                state = if (willRetry) {
                    DownloadState.QUEUED.name
                } else {
                    DownloadState.FAILED.name
                },
                error = message,
                updatedAt = container.time.nowMillis(),
            )
            if (rows != 1) return@withOwnership false
            val directory = store.chapterDirectory(
                sourceId = current.sourceId,
                mangaId = current.mangaId,
                chapterId = current.chapterId,
            )
            withContext(Dispatchers.IO) { DownloadPageFiles.cleanup(directory, snapshot.pageFiles.toSet()) }
            true
        } ?: false
        return when {
            !handled -> Result.success()
            willRetry -> Result.retry()
            else -> Result.failure()
        }
    }

    private fun ensureDirectory(directory: File) {
        try {
            if (directory.exists() && !directory.isDirectory) {
                throw StorageDownloadException(
                    DownloadStorageFailureKind.WRITE_FAILED,
                    "无法创建下载目录，请清理存储空间后重试",
                )
            }
            if (!directory.exists() && !directory.mkdirs() && !directory.isDirectory) {
                throw StorageDownloadException(
                    DownloadStorageFailureKind.WRITE_FAILED,
                    "无法创建下载目录，请清理存储空间后重试",
                )
            }
        } catch (error: IOException) {
            throw DownloadStorage.writeFailureFor(error)
        }
    }

    private fun writePageFile(directory: File, fileName: String, bytes: ByteArray) {
        val target = File(directory, fileName)
        val temporary = File(directory, "$fileName.part")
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

    private suspend fun fetchBytes(url: String, client: OkHttpClient): Pair<ByteArray, String> {
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            return withContext(Dispatchers.IO) {
                val uri = Uri.parse(url)
                val input = applicationContext.contentResolver.openInputStream(uri)
                    ?: throw FatalDownloadException("Cannot open local page")
                input.use { stream ->
                    val bytes = stream.readLimited(MAX_PAGE_BYTES)
                    bytes.toDetectedImage() ?: throw FatalDownloadException("Local page is not an image")
                }
            }
        }
        val request = Request.Builder()
            .url(url)
            .get()
            .build()
        val call = client.newCall(request)
        return suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation { runCatching { call.cancel() } }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, error: IOException) {
                    if (continuation.isCancelled) return
                    continuation.resumeWithException(error)
                }

                override fun onResponse(call: Call, response: Response) {
                    if (continuation.isCancelled) {
                        runCatching { response.close() }
                        return
                    }
                    val result = runCatching {
                        response.use { raw ->
                            if (!raw.isSuccessful) {
                                if (raw.code == 408 || raw.code == 429 || raw.code >= 500) {
                                    throw RetryableDownloadException("HTTP ${raw.code}")
                                }
                                throw FatalDownloadException("HTTP ${raw.code}")
                            }
                            val body = raw.body ?: throw RetryableDownloadException("Empty response")
                            val bytes = body.byteStream().use { it.readLimited(MAX_PAGE_BYTES) }
                            bytes.toDetectedImage() ?: throw FatalDownloadException("Page data is not an image")
                        }
                    }
                    if (continuation.isCancelled) return
                    result.fold(
                        onSuccess = { continuation.resume(it) },
                        onFailure = { continuation.resumeWithException(it) },
                    )
                }
            })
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

    private fun ByteArray.toDetectedImage(): Pair<ByteArray, String>? =
        imageExtensionOrNull()?.let { extension -> this to extension }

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

private data class InitialProgress(
    val pageFiles: MutableList<String>,
    val bytes: Long,
)

private class DownloadSupersededException : Exception("Download superseded by a newer state")

/**
 * Verified, on-disk progress shared by the repository (enqueue/resume) and worker.
 *
 * Only a contiguous prefix of page files that exist, are within the chapter directory, are at most
 * one page in size and start with a supported image signature counts as downloaded progress. Any
 * missing/corrupt entry truncates the prefix, so the entity never advertises pages whose files are
 * absent. Matching files that exist on disk from an interrupted write/DB update can be adopted.
 */
internal data class DownloadProgressSnapshot(
    val pageFiles: List<String>,
    val bytes: Long,
) {
    val downloadedPages: Int get() = pageFiles.size

    companion object {
        val Empty = DownloadProgressSnapshot(emptyList(), 0L)
    }
}

internal object DownloadPageFiles {
    private val ALLOWED_EXTENSIONS = listOf("jpg", "jpeg", "png", "gif", "webp", "avif")
    private const val HEADER_BYTES = 12
    private const val MAX_PAGE_BYTES = 40L * 1024L * 1024L
    private const val MAX_CLEANUP_ENTRIES = 2048

    fun verifiedProgress(
        store: DownloadStore,
        entity: DownloadEntity,
        maxPages: Int = entity.pageCount,
        adoptOrphans: Boolean = true,
    ): DownloadProgressSnapshot {
        val limit = maxPages.coerceAtLeast(0)
        if (limit == 0) return DownloadProgressSnapshot.Empty
        val directory = runCatching {
            store.chapterDirectory(entity.sourceId, entity.mangaId, entity.chapterId)
        }.getOrNull() ?: return DownloadProgressSnapshot.Empty
        if (!directory.isDirectory) return DownloadProgressSnapshot.Empty

        val files = ArrayList<String>(minOf(limit, entity.pageFiles.size.coerceAtLeast(0)))
        var bytes = 0L
        val storedCount = minOf(entity.pageFiles.size, limit)
        for (index in 0 until storedCount) {
            val name = entity.pageFiles[index]
            val file = usablePageFile(store, entity, directory, name, expectedIndex = index) ?: break
            files += name
            bytes += file.length()
        }

        if (adoptOrphans) {
            while (files.size < limit) {
                val index = files.size
                var adoptedName: String? = null
                var adoptedFile: File? = null
                for (extension in ALLOWED_EXTENSIONS) {
                    val candidateName = store.pageFileName(index, extension)
                    val candidate = usablePageFile(
                        store,
                        entity,
                        directory,
                        candidateName,
                        expectedIndex = index,
                    ) ?: continue
                    adoptedName = candidateName
                    adoptedFile = candidate
                    break
                }
                if (adoptedName == null || adoptedFile == null) break
                files += adoptedName
                bytes += adoptedFile.length()
            }
        }

        return DownloadProgressSnapshot(files, bytes)
    }

    /** Deletes files not in [keepFileNames]; never inspects more than a bounded number of entries. */
    fun cleanup(directory: File, keepFileNames: Set<String>): Int {
        val entries = runCatching { directory.listFiles() }.getOrNull() ?: return 0
        var removed = 0
        var inspected = 0
        for (entry in entries) {
            if (inspected >= MAX_CLEANUP_ENTRIES) break
            inspected++
            if (!entry.isFile || entry.name in keepFileNames) continue
            if (runCatching { entry.delete() }.getOrDefault(false)) removed++
        }
        return removed
    }

    private fun usablePageFile(
        store: DownloadStore,
        entity: DownloadEntity,
        directory: File,
        name: String,
        expectedIndex: Int,
    ): File? {
        val prefix = "page_${(expectedIndex + 1).toString().padStart(4, '0')}."
        if (!name.startsWith(prefix)) return null
        val extension = name.substring(prefix.length).lowercase()
        if (extension !in ALLOWED_EXTENSIONS) return null
        if (store.pageFileName(expectedIndex, extension) != name) return null
        val file = runCatching {
            store.pageFile(entity.sourceId, entity.mangaId, entity.chapterId, name)
        }.getOrNull() ?: return null
        if (!file.isFile || file.length() <= 0L || file.length() > MAX_PAGE_BYTES) return null
        val canonicalDirectory = runCatching { directory.canonicalPath }.getOrNull() ?: return null
        val canonicalFile = runCatching { file.canonicalPath }.getOrNull() ?: return null
        if (!canonicalFile.startsWith(canonicalDirectory + File.separator)) return null
        return file.takeIf(::hasImageHeader)
    }

    private fun hasImageHeader(file: File): Boolean = runCatching {
        file.inputStream().use { input ->
            val header = ByteArray(HEADER_BYTES)
            var offset = 0
            while (offset < header.size) {
                val read = input.read(header, offset, header.size - offset)
                if (read < 0) break
                offset += read
            }
            offset >= HEADER_BYTES && header.imageExtensionOrNull() != null
        }
    }.getOrDefault(false)
}

private fun ByteArray.imageExtensionOrNull(): String? {
    if (size < 12) return null
    return when {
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
        else -> null
    }
}

private class FatalDownloadException(message: String) : Exception(message)
private class RetryableDownloadException(message: String) : Exception(message)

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
