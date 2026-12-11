package com.baimiao.reader.ui.screens.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import coil3.ImageLoader
import com.baimiao.reader.core.model.AppSettings
import com.baimiao.reader.core.model.ImageFit
import com.baimiao.reader.core.model.ReaderBackground
import com.baimiao.reader.core.model.ReaderMode
import com.baimiao.reader.core.model.ReadingDirection
import com.baimiao.reader.core.model.ThemeMode
import com.baimiao.reader.data.preferences.SettingsRepository
import com.baimiao.reader.data.repository.ReadingRepository
import com.baimiao.reader.data.repository.SearchHistoryRepository
import com.baimiao.reader.data.source.SourceRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class SettingsUiState(
    val settings: AppSettings = AppSettings(),
    val imageCacheBytes: Long = 0L,
    val isClearingCache: Boolean = false,
    val message: String? = null,
    val sourceName: String = "MangaDex",
)

class SettingsViewModel(
    private val settingsRepository: SettingsRepository,
    private val imageLoader: ImageLoader,
    private val searchHistoryRepository: SearchHistoryRepository,
    private val readingRepository: ReadingRepository,
    private val sources: SourceRegistry,
) : ViewModel() {
    private val _state = MutableStateFlow(SettingsUiState())
    val state: StateFlow<SettingsUiState> = _state.asStateFlow()

    init {
        settingsRepository.settings
            .onEach { settings ->
                _state.update {
                    it.copy(
                        settings = settings,
                        sourceName = runCatching { sources.get(settings.activeSourceId).name }
                            .getOrDefault("内容源"),
                    )
                }
            }
            .launchIn(viewModelScope)
        refreshCacheSize()
    }

    fun refreshCacheSize() {
        viewModelScope.launch {
            val size = withContext(Dispatchers.IO) {
                runCatching { imageLoader.diskCache?.size ?: 0L }.getOrDefault(0L)
            }
            _state.update { it.copy(imageCacheBytes = size) }
        }
    }

    fun setThemeMode(mode: ThemeMode) = launchSetting { settingsRepository.setThemeMode(mode) }

    fun setReaderMode(mode: ReaderMode) = launchSetting { settingsRepository.setReaderMode(mode) }

    fun setReadingDirection(direction: ReadingDirection) =
        launchSetting { settingsRepository.setReadingDirection(direction) }

    fun setReaderBackground(background: ReaderBackground) =
        launchSetting { settingsRepository.setReaderBackground(background) }

    fun setImageFit(fit: ImageFit) = launchSetting { settingsRepository.setImageFit(fit) }

    fun setPageGap(gap: Int) = launchSetting { settingsRepository.setPageGap(gap) }

    fun setKeepScreenOn(enabled: Boolean) = launchSetting { settingsRepository.setKeepScreenOn(enabled) }

    fun setDataSaver(enabled: Boolean) = launchSetting { settingsRepository.setDataSaver(enabled) }

    fun setShowPageNumber(enabled: Boolean) = launchSetting { settingsRepository.setShowPageNumber(enabled) }

    fun setPreloadPages(count: Int) = launchSetting { settingsRepository.setPreloadPages(count) }

    fun setWifiOnly(enabled: Boolean) = launchSetting { settingsRepository.setWifiOnly(enabled) }

    fun clearImageCache() {
        if (_state.value.isClearingCache) return
        viewModelScope.launch {
            _state.update { it.copy(isClearingCache = true) }
            withContext(Dispatchers.IO) {
                runCatching {
                    imageLoader.memoryCache?.clear()
                    imageLoader.diskCache?.clear()
                }
            }
            val size = withContext(Dispatchers.IO) {
                runCatching { imageLoader.diskCache?.size ?: 0L }.getOrDefault(0L)
            }
            _state.update {
                it.copy(
                    isClearingCache = false,
                    imageCacheBytes = size,
                    message = "图片缓存已清除",
                )
            }
        }
    }

    fun clearSearchHistory() {
        viewModelScope.launch {
            searchHistoryRepository.clear()
            _state.update { it.copy(message = "搜索记录已清除") }
        }
    }

    fun clearReadingHistory() {
        viewModelScope.launch {
            readingRepository.clearHistory()
            _state.update { it.copy(message = "阅读记录已清除") }
        }
    }

    fun dismissMessage() {
        _state.update { it.copy(message = null) }
    }

    private fun launchSetting(block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }
}
