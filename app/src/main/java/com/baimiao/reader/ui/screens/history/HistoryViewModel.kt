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
import kotlinx.coroutines.launch

data class HistoryUiState(
    val items: List<HistoryItem> = emptyList(),
    val isLoading: Boolean = true,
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
        viewModelScope.launch { readingRepository.clearHistory() }
    }

    fun removeItem(item: HistoryItem) {
        viewModelScope.launch {
            readingRepository.removeHistoryForManga(item.manga.sourceId, item.manga.id)
        }
    }

    fun nowMillis(): Long = time.nowMillis()
}
