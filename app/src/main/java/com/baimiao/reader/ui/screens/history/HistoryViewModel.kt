package com.baimiao.reader.ui.screens.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.baimiao.reader.core.TimeProvider
import com.baimiao.reader.core.model.HistoryItem
import com.baimiao.reader.data.repository.ReadingRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

data class HistoryUiState(
    val items: List<HistoryItem> = emptyList(),
    val isLoading: Boolean = true,
    val notice: String? = null,
)

class HistoryViewModel(
    private val readingRepository: ReadingRepository,
    private val time: TimeProvider = TimeProvider.System,
) : ViewModel() {
    private val _state = MutableStateFlow(HistoryUiState())
    val state: StateFlow<HistoryUiState> = _state.asStateFlow()

    init {
        readingRepository.observeHistory(limit = 60)
            .onEach { items -> _state.update { it.copy(items = items, isLoading = false) } }
            .launchIn(viewModelScope)
    }

    fun clearHistory() {
        viewModelScope.launch {
            val notice = try {
                readingRepository.clearHistory()
                "已清除所有阅读记录与进度"
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                "清除阅读记录失败，请稍后重试"
            }
            _state.update { it.copy(notice = notice) }
        }
    }

    fun removeItem(item: HistoryItem) {
        viewModelScope.launch {
            val notice = try {
                readingRepository.removeHistoryForManga(item.manga.sourceId, item.manga.id)
                "已隐藏《${item.manga.title}》的历史记录，阅读进度已保留"
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                "隐藏历史记录失败，请稍后重试"
            }
            _state.update { it.copy(notice = notice) }
        }
    }

    fun clearHistoryAndProgress(item: HistoryItem) {
        viewModelScope.launch {
            val notice = try {
                readingRepository.clearHistoryAndProgressForManga(item.manga.sourceId, item.manga.id)
                "已清除《${item.manga.title}》的阅读记录与进度"
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                "清除历史与进度失败，请稍后重试"
            }
            _state.update { it.copy(notice = notice) }
        }
    }

    fun dismissNotice() {
        _state.update { it.copy(notice = null) }
    }

    fun nowMillis(): Long = time.nowMillis()
}
