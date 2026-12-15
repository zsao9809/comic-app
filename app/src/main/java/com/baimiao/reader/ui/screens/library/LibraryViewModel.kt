package com.baimiao.reader.ui.screens.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.baimiao.reader.core.model.LibraryItem
import com.baimiao.reader.core.model.SourceException
import com.baimiao.reader.data.repository.CatalogRepository
import com.baimiao.reader.data.repository.LibraryRepository
import com.baimiao.reader.ui.screens.home.asSourceException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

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
    val error: SourceException? = null,
    val notice: String? = null,
)

class LibraryViewModel(
    private val libraryRepository: LibraryRepository,
    private val catalogRepository: CatalogRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(LibraryUiState())
    val state: StateFlow<LibraryUiState> = _state.asStateFlow()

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
        viewModelScope.launch {
            _state.update { it.copy(isRefreshing = true, error = null, notice = null) }
            var updatedTitles = 0
            var failedTitles = 0
            var firstFailure: SourceException? = null
            val snapshot = _state.value.allItems
            for (item in snapshot) {
                try {
                    val fresh = catalogRepository.manga(
                        mangaId = item.manga.id,
                        sourceId = item.manga.sourceId,
                    )
                    val changed = fresh.latestChapter != null &&
                        fresh.latestChapter != item.manga.latestChapter
                    if (changed) updatedTitles++
                    libraryRepository.updateMetadata(fresh)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    failedTitles++
                    if (firstFailure == null) firstFailure = error.asSourceException()
                }
            }
            _state.update {
                it.copy(
                    isRefreshing = false,
                    error = if (failedTitles == snapshot.size && snapshot.isNotEmpty()) {
                        firstFailure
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
        }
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
        _state.update { it.copy(notice = null, error = null) }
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
            LibrarySort.RECENT -> filtered.sortedByDescending { it.updatedAt }
            LibrarySort.ADDED -> filtered.sortedByDescending { it.addedAt }
            LibrarySort.TITLE -> filtered.sortedBy { it.manga.title }
        }
    }
}
