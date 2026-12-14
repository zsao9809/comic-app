package com.baimiao.reader.ui.screens.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.baimiao.reader.core.model.AppSettings
import com.baimiao.reader.data.preferences.SettingsRepository
import com.baimiao.reader.data.source.ComicSource
import com.baimiao.reader.data.source.SourceRegistry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SourceUiState(
    val sources: List<ComicSource> = emptyList(),
    val activeSourceId: String = "dongman",
    val settings: AppSettings = AppSettings(),
    val message: String? = null,
)

class SourceViewModel(
    registry: SourceRegistry,
    private val settingsRepository: SettingsRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(SourceUiState(sources = registry.all))
    val state: StateFlow<SourceUiState> = _state.asStateFlow()

    init {
        settingsRepository.settings
            .onEach { settings ->
                _state.update { it.copy(activeSourceId = settings.activeSourceId, settings = settings) }
            }
            .launchIn(viewModelScope)
    }

    fun selectSource(sourceId: String) {
        viewModelScope.launch { settingsRepository.setActiveSource(sourceId) }
    }

    fun resetNetworkState() {
        val current = _state.value
        val source = current.sources.firstOrNull { it.id == current.activeSourceId } ?: return
        viewModelScope.launch {
            runCatching { source.resetNetworkState() }
            _state.update { it.copy(message = "已重置「${source.name}」的图床候选与健康度") }
        }
    }
}
