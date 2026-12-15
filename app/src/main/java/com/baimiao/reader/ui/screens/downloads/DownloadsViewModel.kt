package com.baimiao.reader.ui.screens.downloads

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.baimiao.reader.core.model.DownloadGroup
import com.baimiao.reader.core.model.DownloadItem
import com.baimiao.reader.data.preferences.SettingsRepository
import com.baimiao.reader.data.repository.DownloadRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DownloadsUiState(
    val groups: List<DownloadGroup> = emptyList(),
    val totalBytes: Long = 0L,
    val isLoading: Boolean = true,
    val message: String? = null,
    val wifiOnly: Boolean = true,
)

class DownloadsViewModel(
    private val repository: DownloadRepository,
    settingsRepository: SettingsRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(DownloadsUiState())
    val state: StateFlow<DownloadsUiState> = _state.asStateFlow()

    init {
        repository.observeGroups()
            .onEach { groups ->
                _state.update {
                    it.copy(
                        groups = groups,
                        totalBytes = groups.sumOf { group -> group.bytes },
                        isLoading = false,
                    )
                }
            }
            .launchIn(viewModelScope)
        settingsRepository.settings
            .onEach { settings -> _state.update { it.copy(wifiOnly = settings.downloads.wifiOnly) } }
            .launchIn(viewModelScope)
    }

    fun pause(item: DownloadItem) {
        viewModelScope.launch {
            repository.pause(item)
            _state.update { it.copy(message = "已暂停「${item.chapterTitle}」") }
        }
    }

    fun resume(item: DownloadItem) {
        viewModelScope.launch {
            val scheduled = repository.resume(item)
            _state.update {
                it.copy(
                    message = if (scheduled) {
                        "已加入下载队列"
                    } else {
                        "未能加入下载队列，请检查存储空间"
                    },
                )
            }
        }
    }

    fun retry(item: DownloadItem) {
        viewModelScope.launch {
            val scheduled = repository.retry(item)
            _state.update {
                it.copy(
                    message = if (scheduled) {
                        "正在重新尝试"
                    } else {
                        "未能重新开始下载，请检查存储空间"
                    },
                )
            }
        }
    }

    fun delete(item: DownloadItem) {
        viewModelScope.launch {
            repository.delete(item)
            _state.update { it.copy(message = "已删除下载") }
        }
    }

    fun deleteGroup(group: DownloadGroup) {
        viewModelScope.launch {
            repository.deleteGroup(group)
            _state.update { it.copy(message = "已删除《${group.mangaTitle}》的下载") }
        }
    }

    fun clearMessage() {
        _state.update { it.copy(message = null) }
    }
}
