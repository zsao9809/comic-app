package com.baimiao.reader.ui.screens.downloads

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.baimiao.reader.core.model.DownloadGroup
import com.baimiao.reader.core.model.DownloadItem
import com.baimiao.reader.data.preferences.SettingsRepository
import com.baimiao.reader.data.repository.DownloadRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DownloadsUiState(
    val groups: List<DownloadGroup> = emptyList(),
    val totalBytes: Long = 0L,
    val isLoading: Boolean = true,
    val error: String? = null,
    val message: String? = null,
    val wifiOnly: Boolean = true,
)

class DownloadsViewModel(
    private val repository: DownloadRepository,
    settingsRepository: SettingsRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(DownloadsUiState())
    val state: StateFlow<DownloadsUiState> = _state.asStateFlow()

    private var observeJob: Job? = null

    init {
        startObservingDownloads()
        settingsRepository.settings
            .onEach { settings -> _state.update { it.copy(wifiOnly = settings.downloads.wifiOnly) } }
            .launchIn(viewModelScope)
    }

    fun retryLoad() {
        _state.update { it.copy(isLoading = true, error = null) }
        startObservingDownloads()
    }

    fun pause(item: DownloadItem) {
        viewModelScope.launch {
            val message = try {
                repository.pause(item)
                "已暂停「${item.chapterTitle}」"
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                "暂停失败，请稍后重试"
            }
            _state.update { it.copy(message = message) }
        }
    }

    fun resume(item: DownloadItem) {
        viewModelScope.launch {
            val message = try {
                if (repository.resume(item)) {
                    "已加入下载队列"
                } else {
                    "未能加入下载队列，请检查存储空间"
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                "未能加入下载队列，请稍后重试"
            }
            _state.update { it.copy(message = message) }
        }
    }

    fun retry(item: DownloadItem) {
        viewModelScope.launch {
            val message = try {
                if (repository.retry(item)) {
                    "正在重新尝试"
                } else {
                    "未能重新开始下载，请检查存储空间"
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                "未能重新开始下载，请稍后重试"
            }
            _state.update { it.copy(message = message) }
        }
    }

    fun delete(item: DownloadItem) {
        viewModelScope.launch {
            val message = try {
                repository.delete(item)
                "已删除下载"
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                "删除下载失败，请稍后重试"
            }
            _state.update { it.copy(message = message) }
        }
    }

    fun deleteGroup(group: DownloadGroup) {
        viewModelScope.launch {
            val message = try {
                repository.deleteGroup(group)
                "已删除《${group.mangaTitle}》的下载"
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                "删除下载失败，请稍后重试"
            }
            _state.update { it.copy(message = message) }
        }
    }

    fun clearMessage() {
        _state.update { it.copy(message = null) }
    }

    private fun startObservingDownloads() {
        observeJob?.cancel()
        observeJob = repository.observeGroups()
            .onEach { groups ->
                _state.update {
                    it.copy(
                        groups = groups,
                        totalBytes = groups.sumOf { group -> group.bytes },
                        isLoading = false,
                        error = null,
                    )
                }
            }
            .catch {
                _state.update {
                    it.copy(
                        isLoading = false,
                        error = "无法读取下载列表，请稍后重试",
                    )
                }
            }
            .launchIn(viewModelScope)
    }
}
