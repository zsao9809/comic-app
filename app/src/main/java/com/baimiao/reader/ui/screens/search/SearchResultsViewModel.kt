package com.baimiao.reader.ui.screens.search

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.baimiao.reader.core.model.Manga
import com.baimiao.reader.core.model.MangaSort
import com.baimiao.reader.core.model.SearchFilters
import com.baimiao.reader.core.model.SourceException
import com.baimiao.reader.core.model.SourceTag
import com.baimiao.reader.core.model.asSourceException
import com.baimiao.reader.data.repository.CatalogRepository
import com.baimiao.reader.data.repository.SearchHistoryRepository
import com.baimiao.reader.data.source.ComicSource
import com.baimiao.reader.data.source.SourceRegistry
import com.baimiao.reader.ui.navigation.Destinations
import com.baimiao.reader.ui.screens.explore.defaultSortFor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val MIN_REFRESH_VISIBLE_MS = 350L

data class SearchResultsUiState(
    val query: String = "",
    val sourceId: String = "",
    val sourceName: String = "",
    val results: List<Manga> = emptyList(),
    val total: Int? = null,
    val hasMore: Boolean = false,
    val isLoading: Boolean = true,
    val isLoadingMore: Boolean = false,
    val isRefreshing: Boolean = false,
    val error: SourceException? = null,
    val refreshError: SourceException? = null,
    val filters: SearchFilters = SearchFilters(),
    val tags: List<SourceTag> = emptyList(),
    val supportsStatusFilter: Boolean = true,
    val supportsStatusWithQuery: Boolean = true,
    val supportedSorts: Set<MangaSort> = MangaSort.entries.toSet(),
    val supportsSortFilter: Boolean = supportedSorts.isNotEmpty(),
    val supportsTagFilter: Boolean = true,
    val supportsTagWithQuery: Boolean = true,
    val supportsMultiTagFilter: Boolean = true,
) {
    val activeFilterCount: Int
        get() {
            val cleanQuery = query.trim()
            val defaultSort = defaultSortFor(cleanQuery, supportedSorts)
            val sortCount = if (supportsSortFilter && filters.sort != defaultSort) 1 else 0
            return filters.tagIds.size + filters.statuses.size + sortCount
        }
}

private data class SourceFilterCapabilities(
    val supportedSorts: Set<MangaSort>,
    val supportsSortFilter: Boolean,
    val supportsStatusFilter: Boolean,
    val supportsStatusWithQuery: Boolean,
    val supportsTagFilter: Boolean,
    val supportsTagWithQuery: Boolean,
    val supportsMultiTagFilter: Boolean,
)

private fun resolveCapabilities(source: ComicSource?): SourceFilterCapabilities {
    if (source == null) {
        return SourceFilterCapabilities(
            supportedSorts = MangaSort.entries.toSet(),
            supportsSortFilter = true,
            supportsStatusFilter = true,
            supportsStatusWithQuery = true,
            supportsTagFilter = true,
            supportsTagWithQuery = true,
            supportsMultiTagFilter = true,
        )
    }
    val supportedSorts = runCatching { source.supportedSorts }
        .getOrNull()
        ?: MangaSort.entries.toSet()
    return SourceFilterCapabilities(
        supportedSorts = supportedSorts,
        supportsSortFilter = runCatching { source.supportsSortFilter }
            .getOrNull()
            ?: supportedSorts.isNotEmpty(),
        supportsStatusFilter = runCatching { source.supportsStatusFilter }.getOrDefault(true),
        supportsStatusWithQuery = runCatching { source.supportsStatusWithQuery }.getOrDefault(true),
        supportsTagFilter = runCatching { source.supportsTagFilter }.getOrDefault(true),
        supportsTagWithQuery = runCatching { source.supportsTagWithQuery }.getOrDefault(true),
        supportsMultiTagFilter = runCatching { source.supportsMultiTagFilter }.getOrDefault(true),
    )
}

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
    private val initialCapabilities: SourceFilterCapabilities =
        resolveCapabilities(resolvedSource)
    private val initialFilters: SearchFilters = SearchFilters(
        query = initialQuery,
        sort = defaultSortFor(initialQuery, initialCapabilities.supportedSorts),
    )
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
            filters = initialFilters,
            supportsStatusFilter = initialCapabilities.supportsStatusFilter,
            supportsStatusWithQuery = initialCapabilities.supportsStatusWithQuery,
            supportedSorts = initialCapabilities.supportedSorts,
            supportsSortFilter = initialCapabilities.supportsSortFilter,
            supportsTagFilter = initialCapabilities.supportsTagFilter,
            supportsTagWithQuery = initialCapabilities.supportsTagWithQuery,
            supportsMultiTagFilter = initialCapabilities.supportsMultiTagFilter,
            isLoading = initialError == null,
            error = initialError,
        ),
    )
    val state: StateFlow<SearchResultsUiState> = _state.asStateFlow()

    private var loadJob: Job? = null
    private var generation = 0L
    private var refreshStartedAtNanos = 0L
    private var tagsLoaded = false
    private var tagsLoading = false

    init {
        if (initialQuery.isNotBlank()) {
            recordSearch(initialQuery)
        }
        val source = resolvedSource
        if (initialQuery.isNotBlank() && source != null) {
            loadFirstPage(
                filters = initialFilters,
                sourceId = initialSourceId,
                resetState = false,
            )
        }
        ensureTagsLoaded()
    }

    fun loadMore() {
        val current = _state.value
        if (!current.hasMore || current.isLoading || current.isLoadingMore || current.isRefreshing) return
        if (current.refreshError != null) return
        if (resolvedSource == null) return
        val query = current.query
        if (query.isBlank()) return
        val sourceId = current.sourceId
        if (sourceId.isBlank()) return
        val offset = current.results.size
        val filters = current.filters.copy(query = query)

        val requestGeneration = ++generation
        loadJob?.cancel()
        _state.update { it.copy(isLoadingMore = true, error = null) }
        loadJob = viewModelScope.launch {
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
        if (current.query.isBlank() || current.sourceId.isBlank() || resolvedSource == null) {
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
                    isRefreshing = false,
                    error = if (current.query.isBlank()) {
                        SourceException.NotFound()
                    } else {
                        SourceException.Unknown()
                    },
                    refreshError = null,
                )
            }
            return
        }
        loadFirstPage(
            filters = current.filters.copy(query = current.query),
            sourceId = current.sourceId,
            resetState = true,
        )
    }

    fun refresh() {
        val current = _state.value
        if (current.query.isBlank() || current.sourceId.isBlank() || resolvedSource == null) return
        if (current.isLoading || current.isRefreshing) return
        ensureTagsLoaded()

        val requestGeneration = ++generation
        refreshStartedAtNanos = System.nanoTime()
        loadJob?.cancel()
        _state.update {
            it.copy(
                isLoadingMore = false,
                isRefreshing = true,
                error = if (it.results.isNotEmpty()) null else it.error,
                refreshError = null,
            )
        }
        val filters = current.filters.copy(query = current.query)
        val sourceId = current.sourceId
        loadJob = viewModelScope.launch {
            try {
                val page = catalogRepository.search(
                    filters = filters,
                    offset = 0,
                    sourceId = sourceId,
                )
                if (requestGeneration != generation) return@launch
                awaitRefreshVisibilityWindow()
                if (requestGeneration != generation) return@launch
                _state.update { state ->
                    val items = page.items.distinctBy { it.key.value }
                    state.copy(
                        results = items,
                        total = page.total,
                        hasMore = page.hasMore && items.isNotEmpty(),
                        isLoading = false,
                        isLoadingMore = false,
                        isRefreshing = false,
                        error = null,
                        refreshError = null,
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (requestGeneration == generation) {
                    val failure = error.asSourceException()
                    awaitRefreshVisibilityWindow()
                    if (requestGeneration == generation) {
                        _state.update {
                            it.copy(
                                isLoading = false,
                                isLoadingMore = false,
                                isRefreshing = false,
                                error = failure,
                                refreshError = if (it.results.isNotEmpty()) failure else null,
                            )
                        }
                    }
                }
            }
        }
    }

    private suspend fun awaitRefreshVisibilityWindow() {
        val elapsedMs = (System.nanoTime() - refreshStartedAtNanos) / 1_000_000L
        val remainingMs = MIN_REFRESH_VISIBLE_MS - elapsedMs
        if (remainingMs > 0) {
            withContext(NonCancellable + Dispatchers.Default) {
                delay(remainingMs)
            }
        }
    }

    fun applyFilters(filters: SearchFilters) {
        val current = _state.value
        if (current.query.isBlank() || current.sourceId.isBlank() || resolvedSource == null) return
        val cleanQuery = current.query.trim()
        if (cleanQuery.isBlank()) return
        val supportedSorts = current.supportedSorts
        val defaultSort = defaultSortFor(cleanQuery, supportedSorts)
        var normalized = filters.copy(query = cleanQuery)
        if (!current.supportsStatusFilter || !current.supportsStatusWithQuery) {
            normalized = normalized.copy(statuses = emptySet())
        }
        if (!current.supportsTagFilter || !current.supportsTagWithQuery) {
            normalized = normalized.copy(tagIds = emptySet())
        } else if (!current.supportsMultiTagFilter && normalized.tagIds.size > 1) {
            normalized = normalized.copy(tagIds = setOf(normalized.tagIds.first()))
        }
        val sort = when {
            supportedSorts.isEmpty() -> defaultSort
            normalized.sort !in supportedSorts -> defaultSort
            else -> normalized.sort
        }
        normalized = normalized.copy(sort = sort)
        if (normalized == current.filters) return
        _state.update { it.copy(filters = normalized) }
        loadFirstPage(
            filters = normalized,
            sourceId = current.sourceId,
            resetState = true,
        )
    }

    private fun loadFirstPage(
        filters: SearchFilters,
        sourceId: String,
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
                    isRefreshing = false,
                    error = null,
                    refreshError = null,
                )
            }
        }
        loadJob = viewModelScope.launch {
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
                        isRefreshing = false,
                        error = null,
                        refreshError = null,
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
                            isRefreshing = false,
                            error = error.asSourceException(),
                            refreshError = null,
                        )
                    }
                }
            }
        }
    }

    fun ensureTagsLoaded() {
        loadTags()
    }

    private fun loadTags() {
        if (resolvedSource == null || initialQuery.isBlank()) return
        if (!initialCapabilities.supportsTagFilter ||
            !initialCapabilities.supportsTagWithQuery
        ) {
            return
        }
        if (tagsLoading || tagsLoaded) return
        tagsLoading = true
        viewModelScope.launch {
            try {
                val loaded = catalogRepository.tags(initialSourceId)
                _state.update { it.copy(tags = loaded) }
                tagsLoaded = true
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _state.update { it.copy(tags = emptyList()) }
                tagsLoaded = false
            } finally {
                tagsLoading = false
            }
        }
    }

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
