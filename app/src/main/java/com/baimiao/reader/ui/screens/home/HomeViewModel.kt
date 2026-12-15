package com.baimiao.reader.ui.screens.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.baimiao.reader.core.model.HomeSection
import com.baimiao.reader.core.model.HistoryItem
import com.baimiao.reader.core.model.LibraryItem
import com.baimiao.reader.core.model.Manga
import com.baimiao.reader.core.model.SourceException
import com.baimiao.reader.data.preferences.SettingsRepository
import com.baimiao.reader.data.repository.CatalogRepository
import com.baimiao.reader.data.repository.LibraryRepository
import com.baimiao.reader.data.repository.ReadingRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class HomeUiState(
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val continueReading: HistoryItem? = null,
    val updates: List<LibraryItem> = emptyList(),
    val sections: List<HomeSection> = emptyList(),
    val featured: Manga? = null,
    val error: SourceException? = null,
    val sourceId: String = "dongman",
)

class HomeViewModel(
    private val catalogRepository: CatalogRepository,
    private val libraryRepository: LibraryRepository,
    readingRepository: ReadingRepository,
    private val settingsRepository: SettingsRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(HomeUiState())
    val state: StateFlow<HomeUiState> = _state.asStateFlow()

    private var loadJob: Job? = null
    private var lastLoadedSource: String? = null

    init {
        readingRepository.observeHistory(limit = 5)
            .onEach { history ->
                _state.update { it.copy(continueReading = history.firstOrNull()) }
            }
            .launchIn(viewModelScope)

        libraryRepository.observeLibrary()
            .onEach { items ->
                _state.update {
                    it.copy(updates = items.filter { item -> !item.manga.latestChapter.isNullOrBlank() })
                }
            }
            .launchIn(viewModelScope)

        settingsRepository.settings
            .onEach { settings ->
                if (settings.activeSourceId != lastLoadedSource) {
                    lastLoadedSource = settings.activeSourceId
                    load(manual = false)
                }
            }
            .launchIn(viewModelScope)
    }

    fun refresh() = load(manual = true)

    private fun load(manual: Boolean) {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _state.update {
                it.copy(
                    isLoading = it.sections.isEmpty() && !manual,
                    isRefreshing = manual,
                    error = null,
                )
            }
            try {
                val sourceId = settingsRepository.current().activeSourceId
                val (latest, popular) = coroutineScope {
                    val latestDeferred = async { catalogRepository.latest(sourceId = sourceId, offset = 0) }
                    val popularDeferred = async { catalogRepository.popular(sourceId = sourceId, offset = 0) }
                    latestDeferred.await() to popularDeferred.await()
                }
                val featured = latest.items.firstOrNull() ?: popular.items.firstOrNull()
                val latestItems = latest.items
                    .filterNot { featured != null && it.key == featured.key }
                    .take(9)
                val popularItems = popular.items
                    .filterNot { featured != null && it.key == featured.key }
                    .take(12)
                val sections = buildList {
                    if (latestItems.isNotEmpty()) {
                        add(
                            HomeSection(
                                id = "latest",
                                title = if (sourceId == "demo") "今夜上新" else "最近更新",
                                items = latestItems,
                            ),
                        )
                    }
                    if (popularItems.isNotEmpty()) {
                        add(
                            HomeSection(
                                id = "popular",
                                title = if (sourceId == "demo") "值得再读" else "热门作品",
                                items = popularItems,
                            ),
                        )
                    }
                }
                _state.update {
                    it.copy(
                        isLoading = false,
                        isRefreshing = false,
                        sections = sections,
                        featured = featured,
                        sourceId = sourceId,
                        error = null,
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _state.update {
                    it.copy(
                        isLoading = false,
                        isRefreshing = false,
                        error = error.asSourceException(),
                    )
                }
            }
        }
    }
}

internal fun Throwable.asSourceException(): SourceException = when (this) {
    is SourceException -> this
    is java.net.SocketTimeoutException -> SourceException.Timeout(this)
    is java.io.IOException -> SourceException.Network(this)
    else -> SourceException.Unknown(this)
}
