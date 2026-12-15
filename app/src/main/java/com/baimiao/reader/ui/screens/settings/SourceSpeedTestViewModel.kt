package com.baimiao.reader.ui.screens.settings

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.baimiao.reader.core.model.EndpointProbeState
import com.baimiao.reader.core.model.SourceEndpointProbe
import com.baimiao.reader.core.model.SourceSpeedProber
import com.baimiao.reader.data.preferences.SettingsRepository
import com.baimiao.reader.data.source.ComicSource
import com.baimiao.reader.data.source.SourceRegistry
import com.baimiao.reader.ui.navigation.Destinations
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

data class SpeedProbeRow(
    val endpoint: SourceEndpointProbe,
    val state: EndpointProbeState = EndpointProbeState.Idle,
)

data class SourceSpeedTestUiState(
    val sourceId: String,
    val sourceName: String = "",
    val sourceDescription: String = "",
    val websiteUrl: String = "",
    val isActiveSource: Boolean = false,
    val rows: List<SpeedProbeRow> = emptyList(),
    val isRunning: Boolean = false,
    val hasRun: Boolean = false,
    val message: String? = null,
) {
    val endpointCount: Int get() = rows.size

    val completedCount: Int
        get() = rows.count { it.state is EndpointProbeState.Reachable || it.state is EndpointProbeState.Failed }

    val reachableCount: Int get() = rows.count { it.state is EndpointProbeState.Reachable }

    val failedCount: Int get() = rows.count { it.state is EndpointProbeState.Failed }

    /** True when the requested source id could not be resolved in the registry. */
    val isSourceMissing: Boolean get() = sourceName.isBlank()
}

class SourceSpeedTestViewModel(
    savedStateHandle: SavedStateHandle,
    registry: SourceRegistry,
    private val settingsRepository: SettingsRepository,
    private val prober: SourceSpeedProber,
) : ViewModel() {
    private val sourceId: String =
        savedStateHandle.get<String>(Destinations.ARG_SOURCE_ID).orEmpty()

    private val source: ComicSource? = sourceId
        .takeIf { it.isNotBlank() }
        ?.let { id ->
            if (!registry.contains(id)) {
                null
            } else {
                runCatching { registry.get(id) }.getOrNull()
            }
        }

    private val endpoints: List<SourceEndpointProbe> = runCatching {
        source?.speedTestEndpoints().orEmpty()
    }.getOrDefault(emptyList())

    private val _state = MutableStateFlow(
        SourceSpeedTestUiState(
            sourceId = sourceId,
            sourceName = source?.name.orEmpty(),
            sourceDescription = source?.description.orEmpty(),
            websiteUrl = source?.websiteUrl.orEmpty(),
            isActiveSource = false,
            rows = endpoints.map { endpoint -> SpeedProbeRow(endpoint = endpoint) },
            message = if (source == null) "未找到该内容源" else null,
        ),
    )
    val state: StateFlow<SourceSpeedTestUiState> = _state.asStateFlow()

    private val runLock = Any()
    private val runGeneration = AtomicInteger(0)

    init {
        settingsRepository.settings
            .onEach { settings ->
                _state.update { current ->
                    current.copy(
                        isActiveSource = current.sourceId.isNotBlank() &&
                            settings.activeSourceId == current.sourceId,
                    )
                }
            }
            .launchIn(viewModelScope)
    }

    fun runTest() {
        val generation: Int
        val probeEndpoints: List<SourceEndpointProbe>
        synchronized(runLock) {
            val snapshot = _state.value
            if (snapshot.isRunning || snapshot.rows.isEmpty()) return
            generation = runGeneration.incrementAndGet()
            probeEndpoints = snapshot.rows.map { row -> row.endpoint }
            _state.update { current ->
                if (current.isRunning || current.rows.isEmpty()) {
                    current
                } else {
                    current.copy(
                        rows = current.rows.map { row -> row.copy(state = EndpointProbeState.Testing) },
                        isRunning = true,
                        hasRun = true,
                        message = null,
                    )
                }
            }
        }
        viewModelScope.launch {
            val semaphore = Semaphore(3)
            try {
                coroutineScope {
                    probeEndpoints.forEachIndexed { index, endpoint ->
                        launch {
                            semaphore.withPermit {
                                val result = try {
                                    prober.probe(endpoint)
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (_: Exception) {
                                    EndpointProbeState.Failed("测速失败")
                                }
                                if (runGeneration.get() == generation) {
                                    _state.update { current ->
                                        if (index !in current.rows.indices) {
                                            current
                                        } else {
                                            current.copy(
                                                rows = current.rows.mapIndexed { rowIndex, row ->
                                                    if (rowIndex == index) {
                                                        row.copy(state = result)
                                                    } else {
                                                        row
                                                    }
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (runGeneration.get() == generation) {
                    _state.update { current ->
                        current.copy(
                            rows = current.rows.map { row ->
                                if (row.state is EndpointProbeState.Testing) {
                                    row.copy(state = EndpointProbeState.Failed("测速失败"))
                                } else {
                                    row
                                }
                            },
                            message = "测速失败",
                        )
                    }
                }
            } finally {
                if (runGeneration.get() == generation) {
                    _state.update { current -> current.copy(isRunning = false) }
                }
            }
        }
    }

    fun dismissMessage() {
        _state.update { current -> current.copy(message = null) }
    }
}
