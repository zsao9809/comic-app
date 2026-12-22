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
        val state = _state.value
        val source = state.sources.firstOrNull { it.id == sourceId } ?: return
        if (source.isAdultContent && !isAdultConfirmed(source.id)) {
            _state.update { it.copy(pendingAdultSource = source) }
            return
        }
        if (state.activeSourceId == sourceId) {
            _state.update { it.copy(message = "当前已是「${source.name}」") }
            return
        }
        switchTo(source, adultConfirmed = false)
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
        switchTo(source, adultConfirmed = true)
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
                "已重置「${source.name}」的${source.networkResetLabel}候选与健康度"
            } else {
                "重置「${source.name}」失败：$reason"
            }
            _state.update { it.copy(message = message) }
        }
    }

    fun reportOpenWebsiteFailed(sourceId: String) {
        val source = _state.value.sources.firstOrNull { it.id == sourceId } ?: return
        _state.update { it.copy(message = "无法打开「${source.name}」的网站链接") }
    }

    fun dismissMessage() {
        _state.update { it.copy(message = null) }
    }

    private fun switchTo(source: ComicSource, adultConfirmed: Boolean) {
        val successMessage = if (adultConfirmed || source.isAdultContent) {
            "已切换到「${source.name}」（已确认成人内容）"
        } else {
            "已切换到「${source.name}」"
        }
        viewModelScope.launch {
            val failure = try {
                settingsRepository.setActiveSource(source.id)
                null
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                error
            }
            if (failure == null) {
                _state.update { it.copy(activeSourceId = source.id, message = successMessage) }
            } else {
                val reason = failure.message?.takeIf { it.isNotBlank() }
                    ?: failure::class.simpleName
                    ?: "未知错误"
                _state.update { it.copy(message = "切换到「${source.name}」失败：$reason") }
            }
        }
    }

    private fun isAdultConfirmed(sourceId: String): Boolean =
        sourceId in _state.value.confirmedAdultSourceIds || AdultContentGate.isConfirmed(sourceId)
}
