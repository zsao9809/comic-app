package com.baimiao.reader.ui.screens.profile

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.baimiao.reader.core.model.ReadingStats
import com.baimiao.reader.data.preferences.SettingsRepository
import com.baimiao.reader.data.repository.DownloadRepository
import com.baimiao.reader.data.repository.ReadingRepository
import com.baimiao.reader.data.source.SourceRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ProfileUiState(
    val stats: ReadingStats = ReadingStats(),
    val completedDownloads: Int = 0,
    val downloadedBytes: Long = 0L,
    val diskUsageBytes: Long = 0L,
    val sourceName: String = "MangaDex",
    val sourceId: String = "mangadex",
    val isLoading: Boolean = true,
)

class ProfileViewModel(
    readingRepository: ReadingRepository,
    private val downloadRepository: DownloadRepository,
    settingsRepository: SettingsRepository,
    sources: SourceRegistry,
) : ViewModel() {
    private val _state = MutableStateFlow(ProfileUiState())
    val state: StateFlow<ProfileUiState> = _state.asStateFlow()

    init {
        readingRepository.observeStats()
            .onEach { stats ->
                _state.update { it.copy(stats = stats, isLoading = false) }
            }
            .launchIn(viewModelScope)

        downloadRepository.observeCompletedCount()
            .onEach { count -> _state.update { it.copy(completedDownloads = count) } }
            .launchIn(viewModelScope)

        downloadRepository.observeCompletedBytes()
            .onEach { bytes -> _state.update { it.copy(downloadedBytes = bytes) } }
            .launchIn(viewModelScope)

        settingsRepository.settings
            .onEach { settings ->
                _state.update {
                    it.copy(
                        sourceId = settings.activeSourceId,
                        sourceName = runCatching { sources.get(settings.activeSourceId).name }
                            .getOrDefault("内容源"),
                    )
                }
            }
            .launchIn(viewModelScope)

        refreshDiskUsage()
    }

    fun refreshDiskUsage() {
        viewModelScope.launch(Dispatchers.IO) {
            val usage = downloadRepository.diskUsage()
            _state.update { it.copy(diskUsageBytes = usage) }
        }
    }
}
