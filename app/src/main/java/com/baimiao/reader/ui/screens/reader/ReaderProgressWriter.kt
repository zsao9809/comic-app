package com.baimiao.reader.ui.screens.reader

import android.util.Log
import com.baimiao.reader.BuildConfig
import com.baimiao.reader.core.model.Chapter
import com.baimiao.reader.core.model.Manga
import com.baimiao.reader.data.repository.ReadingRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Immutable reading position captured on the UI thread and handed to [ReaderProgressWriter].
 */
data class ReaderProgressSnapshot(
    val manga: Manga,
    val chapter: Chapter,
    val pageIndex: Int,
    val pageCount: Int,
)

/**
 * Application-lifetime progress persistence queue.
 *
 * Saves are chained in submission order and run on [scope], which must outlive a single reader
 * ViewModel (for example an application-scoped SupervisorJob). A later snapshot waits for the
 * previous one before persisting, so a fast page change cannot let an older write finish last.
 * [isStillCurrent] is evaluated after the previous write completes, letting callers skip a
 * snapshot whose page has already been superseded. Failures are swallowed per snapshot so the
 * queue keeps draining and never crashes the app.
 */
class ReaderProgressWriter(
    private val scope: CoroutineScope,
    private val readingRepository: ReadingRepository,
) {
    private val lock = Any()
    private var tail: Job? = null

    internal fun submit(
        snapshot: ReaderProgressSnapshot,
        isStillCurrent: () -> Boolean = { true },
    ) {
        val job = synchronized(lock) {
            val previous = tail
            val created = scope.launch(start = CoroutineStart.LAZY) {
                previous?.join()
                try {
                    if (!isStillCurrent()) return@launch
                    readingRepository.saveProgress(
                        manga = snapshot.manga,
                        chapter = snapshot.chapter,
                        pageIndex = snapshot.pageIndex,
                        pageCount = snapshot.pageCount,
                    )
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    if (BuildConfig.DEBUG) Log.w(TAG, "Could not persist reader progress", error)
                }
            }
            tail = created
            created.invokeOnCompletion {
                synchronized(lock) {
                    if (tail === created) tail = null
                }
            }
            created
        }
        job.start()
    }

    private companion object {
        const val TAG = "ReaderProgressWriter"
    }
}
