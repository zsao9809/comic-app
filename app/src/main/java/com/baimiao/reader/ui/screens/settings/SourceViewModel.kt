package com.baimiao.reader.ui.screens.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.baimiao.reader.core.model.AppSettings
import com.baimiao.reader.data.preferences.SettingsRepository
import com.baimiao.reader.data.source.ComicSource
import com.baimiao.reader.data.source.SourceRegistry
import kotlinx.coroutines.CancellationException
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
    val pendingAdultSource: ComicSource? = null,
    val confirmedAdultSourceIds: Set<String> = emptySet(),
)

class SourceViewModel(
    registry: SourceRegistry,
    private val settingsRepository: SettingsRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(
        SourceUiState(
            sources = registry.all,
            confirmedAdultSourceIds = registry.all
                .filter { it.isAdultContent && AdultContentGate.isConfirmed(it.id) }
                .map { it.id }
                .toSet(),
        ),
    )
    val state: StateFlow<SourceUiState> = _state.asStateFlow()

    init {
        settingsRepository.settings
            .onEach { settings ->
                _state.update { it.copy(activeSourceId = settings.activeSourceId, settings = settings) }
            }
            .launchIn(viewModelScope)
    }

    fun selectSource(sourceId: String) {
        val source = _state.value.sources.firstOrNull { it.id == sourceId } ?: return
        if (source.isAdultContent && !isAdultConfirmed(source.id)) {
            _state.update { it.copy(pendingAdultSource = source) }
            return
        }
        viewModelScope.launch { settingsRepository.setActiveSource(sourceId) }
    }

    fun confirmAdultSource() {
        val source = _state.value.pendingAdultSource ?: return
        AdultContentGate.confirm(source.id)
        _state.update {
            it.copy(
                pendingAdultSource = null,
                confirmedAdultSourceIds = it.confirmedAdultSourceIds + source.id,
            )
        }
        viewModelScope.launch { settingsRepository.setActiveSource(source.id) }
    }

    fun dismissAdultConfirmation() {
        _state.update { it.copy(pendingAdultSource = null) }
    }

    fun resetNetworkState(sourceId: String) {
        val source = _state.value.sources.firstOrNull { it.id == sourceId } ?: return
        viewModelScope.launch {
            val failure = try {
                source.resetNetworkState()
                null
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                error
            }
            val reason = failure?.message?.takeIf { it.isNotBlank() }
                ?: failure?.let { it::class.simpleName }
                ?: "未知错误"
            val message = if (failure == null) {
                "已重置「${source.name}」的图床候选与健康度"
            } else {
                "重置「${source.name}」失败：$reason"
            }
            _state.update { it.copy(message = message) }
        }
    }

    fun dismissMessage() {
        _state.update { it.copy(message = null) }
    }

    private fun isAdultConfirmed(sourceId: String): Boolean =
        sourceId in _state.value.confirmedAdultSourceIds || AdultContentGate.isConfirmed(sourceId)
}
