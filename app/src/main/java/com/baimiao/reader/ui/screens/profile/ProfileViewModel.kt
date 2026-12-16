package com.baimiao.reader.ui.screens.profile

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.baimiao.reader.core.model.DownloadItem
import com.baimiao.reader.core.model.DownloadStatus
import com.baimiao.reader.core.model.ReadingStats
import com.baimiao.reader.data.preferences.SettingsRepository
import com.baimiao.reader.data.repository.DownloadRepository
import com.baimiao.reader.data.repository.ReadingRepository
import com.baimiao.reader.data.source.SourceRegistry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update

data class ProfileUiState(
    val stats: ReadingStats = ReadingStats(),
    val completedDownloads: Int = 0,
    val activeDownloads: Int = 0,
    val pausedDownloads: Int = 0,
    val failedDownloads: Int = 0,
    val downloadedBytes: Long = 0L,
    val sourceName: String = "内容源",
    val sourceId: String = SourceRegistry.DEFAULT_SOURCE_ID,
    val isLoading: Boolean = true,
)

internal data class DownloadSummary(
    val completed: Int = 0,
    val active: Int = 0,
    val paused: Int = 0,
    val failed: Int = 0,
    val completedBytes: Long = 0L,
)

internal fun summarizeDownloads(items: List<DownloadItem>): DownloadSummary = DownloadSummary(
    completed = items.count { it.state == DownloadStatus.COMPLETED },
    active = items.count {
        it.state == DownloadStatus.QUEUED || it.state == DownloadStatus.DOWNLOADING
    },
    paused = items.count { it.state == DownloadStatus.PAUSED },
    failed = items.count { it.state == DownloadStatus.FAILED },
    completedBytes = items
        .filter { it.state == DownloadStatus.COMPLETED }
        .sumOf { it.bytes },
)

internal fun formatDownloadSummary(summary: DownloadSummary): String? {
    if (summary.completed == 0 && summary.active == 0 && summary.paused == 0 && summary.failed == 0) {
        return null
    }
    return buildList {
        if (summary.completed > 0) {
            add("${summary.completed} 话 · ${DownloadRepository.formatBytes(summary.completedBytes)}")
        }
        if (summary.active > 0) add("${summary.active} 个进行中")
        if (summary.paused > 0) add("${summary.paused} 个已暂停")
        if (summary.failed > 0) add("${summary.failed} 个失败")
    }.joinToString(" · ")
}

internal fun ProfileUiState.downloadSummaryText(): String? = formatDownloadSummary(
    DownloadSummary(
        completed = completedDownloads,
        active = activeDownloads,
        paused = pausedDownloads,
        failed = failedDownloads,
        completedBytes = downloadedBytes,
    ),
)

internal fun sourceDisplayName(sources: SourceRegistry, sourceId: String): String =
    runCatching { sources.get(sourceId).name }.getOrDefault("内容源")

class ProfileViewModel(
    readingRepository: ReadingRepository,
    downloadRepository: DownloadRepository,
    settingsRepository: SettingsRepository,
    sources: SourceRegistry,
) : ViewModel() {
    private val _state = MutableStateFlow(
        ProfileUiState(
            sourceId = SourceRegistry.DEFAULT_SOURCE_ID,
            sourceName = sourceDisplayName(sources, SourceRegistry.DEFAULT_SOURCE_ID),
        ),
    )
    val state: StateFlow<ProfileUiState> = _state.asStateFlow()

    private var scrollOffset = 0

    /** In-memory vertical scroll snapshot restored by a fresh Profile composition. */
    val initialScrollOffset: Int get() = scrollOffset

    fun onScrollChanged(offset: Int) {
        scrollOffset = offset.coerceAtLeast(0)
    }

    init {
        readingRepository.observeStats()
            .onEach { stats ->
                _state.update { it.copy(stats = stats, isLoading = false) }
            }
            .launchIn(viewModelScope)

        downloadRepository.observeAll()
            .onEach { items ->
                val summary = summarizeDownloads(items)
                _state.update {
                    it.copy(
                        completedDownloads = summary.completed,
                        activeDownloads = summary.active,
                        pausedDownloads = summary.paused,
                        failedDownloads = summary.failed,
                        downloadedBytes = summary.completedBytes,
                    )
                }
            }
            .launchIn(viewModelScope)

        settingsRepository.settings
            .onEach { settings ->
                _state.update {
                    it.copy(
                        sourceId = settings.activeSourceId,
                        sourceName = sourceDisplayName(sources, settings.activeSourceId),
                    )
                }
            }
            .launchIn(viewModelScope)
    }
}
