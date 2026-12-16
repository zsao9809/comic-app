package com.baimiao.reader.ui.screens.search

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.baimiao.reader.core.model.Manga
import com.baimiao.reader.core.model.MangaSort
import com.baimiao.reader.core.model.SearchFilters
import com.baimiao.reader.core.model.SourceException
import com.baimiao.reader.core.model.asSourceException
import com.baimiao.reader.data.repository.CatalogRepository
import com.baimiao.reader.data.repository.SearchHistoryRepository
import com.baimiao.reader.data.source.ComicSource
import com.baimiao.reader.data.source.SourceRegistry
import com.baimiao.reader.ui.navigation.Destinations
import com.baimiao.reader.ui.screens.explore.defaultSortFor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class SearchResultsUiState(
    val query: String = "",
    val sourceId: String = "",
    val sourceName: String = "",
    val results: List<Manga> = emptyList(),
    val total: Int? = null,
    val hasMore: Boolean = false,
    val isLoading: Boolean = true,
    val isLoadingMore: Boolean = false,
    val error: SourceException? = null,
)

class SearchResultsViewModel(
    savedStateHandle: SavedStateHandle,
    private val catalogRepository: CatalogRepository,
    private val searchHistoryRepository: SearchHistoryRepository,
    sources: SourceRegistry,
) : ViewModel() {
    private val initialQuery: String =
        savedStateHandle.get<String>("query")?.trim().orEmpty()
    private val initialSourceId: String =
        savedStateHandle.get<String>(Destinations.ARG_SOURCE_ID)?.trim().orEmpty()
    private val resolvedSource: ComicSource? =
        if (initialSourceId.isBlank()) {
            null
        } else {
            runCatching {
                if (sources.contains(initialSourceId)) sources.get(initialSourceId) else null
            }.getOrNull()
        }
    private val initialError: SourceException? = when {
        initialQuery.isBlank() -> SourceException.NotFound()
        resolvedSource == null -> SourceException.Unknown()
        else -> null
    }

    private val _state = MutableStateFlow(
        SearchResultsUiState(
            query = initialQuery,
            sourceId = initialSourceId,
            sourceName = resolvedSource?.name.orEmpty(),
            isLoading = initialError == null,
            error = initialError,
        ),
    )
    val state: StateFlow<SearchResultsUiState> = _state.asStateFlow()

    private var loadJob: Job? = null
    private var generation = 0L

    init {
        if (initialQuery.isNotBlank()) {
            recordSearch(initialQuery)
        }
        val source = resolvedSource
        if (initialQuery.isNotBlank() && source != null) {
            loadFirstPage(
                query = initialQuery,
                sourceId = initialSourceId,
                source = source,
                resetState = false,
            )
        }
    }

    fun loadMore() {
        val current = _state.value
        if (!current.hasMore || current.isLoading || current.isLoadingMore) return
        val source = resolvedSource ?: return
        val query = current.query
        if (query.isBlank()) return
        val sourceId = current.sourceId
        val offset = current.results.size

        val requestGeneration = ++generation
        loadJob?.cancel()
        _state.update { it.copy(isLoadingMore = true, error = null) }
        loadJob = viewModelScope.launch {
            val filters = SearchFilters(
                query = query,
                sort = defaultSortFor(query, supportedSortsFor(source)),
            )
            try {
                val page = catalogRepository.search(
                    filters = filters,
                    offset = offset,
                    sourceId = sourceId,
                )
                if (requestGeneration != generation) return@launch
                _state.update { state ->
                    val merged = (state.results + page.items).distinctBy { it.key.value }
                    val grew = merged.size > state.results.size
                    state.copy(
                        results = merged,
                        hasMore = page.hasMore && page.items.isNotEmpty() && grew,
                        isLoadingMore = false,
                        error = null,
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (requestGeneration == generation) {
                    _state.update {
                        it.copy(
                            isLoadingMore = false,
                            error = error.asSourceException(),
                        )
                    }
                }
            }
        }
    }

    fun retry() {
        val current = _state.value
        val source = resolvedSource
        if (current.query.isBlank() || source == null) {
            ++generation
            loadJob?.cancel()
            loadJob = null
            _state.update {
                it.copy(
                    results = emptyList(),
                    total = null,
                    hasMore = false,
                    isLoading = false,
                    isLoadingMore = false,
                    error = if (current.query.isBlank()) {
                        SourceException.NotFound()
                    } else {
                        SourceException.Unknown()
                    },
                )
            }
            return
        }
        loadFirstPage(
            query = current.query,
            sourceId = current.sourceId,
            source = source,
            resetState = true,
        )
    }

    private fun loadFirstPage(
        query: String,
        sourceId: String,
        source: ComicSource,
        resetState: Boolean,
    ) {
        val requestGeneration = ++generation
        loadJob?.cancel()
        if (resetState) {
            _state.update {
                it.copy(
                    results = emptyList(),
                    total = null,
                    hasMore = false,
                    isLoading = true,
                    isLoadingMore = false,
                    error = null,
                )
            }
        }
        val supportedSorts = supportedSortsFor(source)
        loadJob = viewModelScope.launch {
            val filters = SearchFilters(
                query = query,
                sort = defaultSortFor(query, supportedSorts),
            )
            try {
                val page = catalogRepository.search(
                    filters = filters,
                    offset = 0,
                    sourceId = sourceId,
                )
                if (requestGeneration != generation) return@launch
                _state.update { state ->
                    val items = page.items.distinctBy { it.key.value }
                    state.copy(
                        results = items,
                        total = page.total,
                        hasMore = page.hasMore && items.isNotEmpty(),
                        isLoading = false,
                        isLoadingMore = false,
                        error = null,
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (requestGeneration == generation) {
                    _state.update {
                        it.copy(
                            isLoading = false,
                            isLoadingMore = false,
                            error = error.asSourceException(),
                        )
                    }
                }
            }
        }
    }

    private fun supportedSortsFor(source: ComicSource): Set<MangaSort> =
        runCatching { source.supportedSorts }
            .getOrNull()
            ?.ifEmpty { MangaSort.entries.toSet() }
            ?: MangaSort.entries.toSet()

    private fun recordSearch(query: String) {
        val normalized = query.trim()
        if (normalized.isBlank()) return
        viewModelScope.launch {
            // Losing the screen right after navigation must not drop the history write halfway
            // through Room's upsert.
            withContext(NonCancellable) { searchHistoryRepository.record(normalized) }
        }
    }
}
