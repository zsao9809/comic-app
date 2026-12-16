package com.baimiao.reader.ui.screens.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.baimiao.reader.core.model.asSourceException
import com.baimiao.reader.core.model.LibraryItem
import com.baimiao.reader.core.model.SourceException
import com.baimiao.reader.data.repository.CatalogRepository
import com.baimiao.reader.data.repository.LibraryRepository
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

internal const val UPDATE_CHECK_CONCURRENCY = 3
private const val MIN_REFRESH_VISIBLE_MS = 350L

enum class LibraryFilter(val label: String) {
    ALL("全部"),
    READING("在读"),
    UNREAD("未开始"),
}

enum class LibrarySort(val label: String) {
    RECENT("最近阅读"),
    ADDED("最近加入"),
    TITLE("标题"),
}

data class LibraryUiState(
    val allItems: List<LibraryItem> = emptyList(),
    val items: List<LibraryItem> = emptyList(),
    val filter: LibraryFilter = LibraryFilter.ALL,
    val sort: LibrarySort = LibrarySort.RECENT,
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val refreshCompleted: Int = 0,
    val refreshTotal: Int = 0,
    val error: SourceException? = null,
    val notice: String? = null,
)

class LibraryViewModel(
    private val libraryRepository: LibraryRepository,
    private val catalogRepository: CatalogRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(LibraryUiState())
    val state: StateFlow<LibraryUiState> = _state.asStateFlow()

    private var refreshJob: Job? = null
    private var refreshGeneration = 0
    private var refreshStartedAtNanos = 0L
    private var cancelRequested = false
    private var gridFirstVisibleItemIndex = 0
    private var gridFirstVisibleItemScrollOffset = 0

    /** In-memory grid scroll snapshot restored by a fresh Library composition. */
    val initialGridFirstVisibleItemIndex: Int get() = gridFirstVisibleItemIndex
    val initialGridFirstVisibleItemScrollOffset: Int get() = gridFirstVisibleItemScrollOffset

    fun onGridScrollChanged(index: Int, offset: Int) {
        gridFirstVisibleItemIndex = index.coerceAtLeast(0)
        gridFirstVisibleItemScrollOffset = offset.coerceAtLeast(0)
    }

    init {
        libraryRepository.observeLibrary()
            .onEach { items ->
                _state.update { current ->
                    current.copy(
                        allItems = items,
                        items = applyView(items, current.filter, current.sort),
                        isLoading = false,
                    )
                }
            }
            .launchIn(viewModelScope)
    }

    fun setFilter(filter: LibraryFilter) {
        _state.update {
            it.copy(filter = filter, items = applyView(it.allItems, filter, it.sort))
        }
    }

    fun setSort(sort: LibrarySort) {
        _state.update {
            it.copy(sort = sort, items = applyView(it.allItems, it.filter, sort))
        }
    }

    fun checkForUpdates() {
        if (_state.value.isRefreshing) return
        val snapshot = _state.value.allItems
        val generation = ++refreshGeneration
        cancelRequested = false
        catalogRepository.availableSources.forEach { it.clearTransientCache() }
        refreshStartedAtNanos = System.nanoTime()
        _state.update {
            it.copy(
                isRefreshing = true,
                refreshCompleted = 0,
                refreshTotal = snapshot.size,
                error = null,
                notice = null,
            )
        }
        refreshJob = viewModelScope.launch {
            try {
                val completed = AtomicInteger(0)
                val updated = AtomicInteger(0)
                val failed = AtomicInteger(0)
                val firstFailure = AtomicReference<SourceException?>(null)
                coroutineScope {
                    val semaphore = Semaphore(UPDATE_CHECK_CONCURRENCY)
                    snapshot.forEach { item ->
                        launch {
                            semaphore.withPermit {
                                try {
                                    val fresh = catalogRepository.manga(
                                        mangaId = item.manga.id,
                                        sourceId = item.manga.sourceId,
                                    )
                                    val changed = fresh.latestChapter != null &&
                                        fresh.latestChapter != item.manga.latestChapter
                                    if (changed) updated.incrementAndGet()
                                    libraryRepository.updateMetadata(fresh)
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (error: Exception) {
                                    failed.incrementAndGet()
                                    firstFailure.compareAndSet(null, error.asSourceException())
                                } finally {
                                    val done = completed.incrementAndGet()
                                    if (generation == refreshGeneration) {
                                        _state.update { it.copy(refreshCompleted = done) }
                                    }
                                }
                            }
                        }
                    }
                }
                if (generation != refreshGeneration) return@launch
                val updatedTitles = updated.get()
                val failedTitles = failed.get()
                _state.update {
                    it.copy(
                        refreshCompleted = snapshot.size,
                        error = if (failedTitles == snapshot.size && snapshot.isNotEmpty()) {
                            firstFailure.get()
                        } else {
                            null
                        },
                        notice = when {
                            updatedTitles > 0 && failedTitles > 0 -> "发现 $updatedTitles 本有新章节，$failedTitles 本检查失败"
                            updatedTitles > 0 -> "发现 $updatedTitles 本有新章节"
                            failedTitles > 0 -> "已检查 ${snapshot.size - failedTitles} 本，$failedTitles 本暂时无法检查"
                            else -> "书架已是最新"
                        },
                    )
                }
            } catch (cancelled: CancellationException) {
                if (generation == refreshGeneration) {
                    _state.update {
                        it.copy(
                            isRefreshing = false,
                            notice = if (cancelRequested) "已取消检查更新" else it.notice,
                        )
                    }
                }
                throw cancelled
            } catch (error: Exception) {
                if (generation == refreshGeneration) {
                    _state.update {
                        it.copy(
                            error = error.asSourceException(),
                            notice = "检查更新失败，请稍后重试",
                        )
                    }
                }
            } finally {
                if (generation == refreshGeneration && _state.value.isRefreshing) {
                    val elapsedMs = (System.nanoTime() - refreshStartedAtNanos) / 1_000_000L
                    val remainingMs = MIN_REFRESH_VISIBLE_MS - elapsedMs
                    if (remainingMs > 0) {
                        withContext(NonCancellable + Dispatchers.Default) {
                            delay(remainingMs)
                        }
                    }
                }
                if (generation == refreshGeneration) {
                    _state.update {
                        if (it.isRefreshing) it.copy(isRefreshing = false) else it
                    }
                }
            }
        }
    }

    fun cancelCheckForUpdates() {
        if (!_state.value.isRefreshing) return
        cancelRequested = true
        refreshJob?.cancel()
        // Invalidate callbacks from the cancelled job before allowing another run to start.
        refreshGeneration++
        _state.update { it.copy(isRefreshing = false, notice = "已取消检查更新") }
    }

    fun remove(item: LibraryItem) = removeItems(listOf(item))

    fun removeItems(items: List<LibraryItem>) {
        if (items.isEmpty()) return
        viewModelScope.launch {
            items.forEach { item ->
                libraryRepository.remove(item.manga.sourceId, item.manga.id)
            }
            val message = if (items.size == 1) {
                "已从书架移除《${items.single().manga.title}》，阅读记录保留"
            } else {
                "已从书架移除 ${items.size} 本作品，阅读记录保留"
            }
            _state.update { it.copy(notice = message, error = null) }
        }
    }

    fun dismissNotice() {
        _state.update { it.copy(notice = null) }
    }

    private fun applyView(
        items: List<LibraryItem>,
        filter: LibraryFilter,
        sort: LibrarySort,
    ): List<LibraryItem> {
        val filtered = when (filter) {
            LibraryFilter.ALL -> items
            LibraryFilter.READING -> items.filter { it.lastReadChapterId != null }
            LibraryFilter.UNREAD -> items.filter { it.lastReadChapterId == null }
        }
        return when (sort) {
            LibrarySort.RECENT -> filtered.sortedWith(
                compareBy<LibraryItem> { it.lastReadChapterId == null }
                    .thenByDescending { item ->
                        if (item.lastReadChapterId == null) item.addedAt else item.updatedAt
                    }
                    .thenByDescending { it.addedAt },
            )
            LibrarySort.ADDED -> filtered.sortedByDescending { it.addedAt }
            LibrarySort.TITLE -> filtered.sortedBy { it.manga.title }
        }
    }
}
