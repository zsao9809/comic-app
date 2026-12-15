package com.baimiao.reader.ui.screens.explore

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.baimiao.reader.core.model.Manga
import com.baimiao.reader.core.model.MangaSort
import com.baimiao.reader.core.model.PublicationStatus
import com.baimiao.reader.core.model.SearchFilters
import com.baimiao.reader.core.model.SourceException
import com.baimiao.reader.core.model.SourceTag
import com.baimiao.reader.data.preferences.SettingsRepository
import com.baimiao.reader.data.repository.CatalogRepository
import com.baimiao.reader.data.repository.SearchHistoryRepository
import com.baimiao.reader.data.source.dongman.DongmanSource
import com.baimiao.reader.ui.navigation.Destinations
import com.baimiao.reader.ui.screens.settings.AdultContentGate
import com.baimiao.reader.ui.screens.home.asSourceException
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

internal fun normalizeTagQuery(rawTag: String): String =
    rawTag.trim().trimStart('#').trim()

data class ExploreUiState(
    val sourceId: String = "dongman",
    val query: String = "",
    val activeQuery: String = "",
    val filters: SearchFilters = SearchFilters(),
    val tags: List<SourceTag> = emptyList(),
    val popular: List<Manga> = emptyList(),
    val results: List<Manga> = emptyList(),
    val searchHistory: List<String> = emptyList(),
    val hasSearched: Boolean = false,
    val isInitialLoading: Boolean = true,
    val isSearching: Boolean = false,
    val isLoadingMore: Boolean = false,
    val hasMore: Boolean = false,
    val totalResults: Int? = null,
    val popularHasMore: Boolean = false,
    val isLoadingMorePopular: Boolean = false,
    val isRefreshing: Boolean = false,
    val error: SourceException? = null,
    val supportsStatusFilter: Boolean = true,
    val focusSearchRequest: Int = 0,
) {
    val activeFilterCount: Int
        get() = filters.tagIds.size + filters.statuses.size
}

class ExploreViewModel(
    private val catalogRepository: CatalogRepository,
    private val settingsRepository: SettingsRepository,
    private val searchHistoryRepository: SearchHistoryRepository,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {
    private data class PendingSearch(val query: String, val sourceId: String?)

    private val _state = MutableStateFlow(ExploreUiState())
    val state: StateFlow<ExploreUiState> = _state.asStateFlow()

    private var searchJob: Job? = null
    private var initialJob: Job? = null
    private var popularJob: Job? = null
    private var lastSourceId: String? = null
    private var pendingSearch: PendingSearch? = null

    init {
        val authorQuery = savedStateHandle
            .remove<String>(Destinations.ARG_AUTHOR_QUERY)
            ?.trim()
            ?.takeIf { it.isNotBlank() }
        val searchQuery = savedStateHandle
            .remove<String>(Destinations.ARG_SEARCH_QUERY)
            ?.trim()
            ?.takeIf { it.isNotBlank() }
        val handoffSourceId = (
            savedStateHandle.remove<String>(Destinations.ARG_SEARCH_SOURCE_ID)
                ?: savedStateHandle.remove<String>(Destinations.ARG_AUTHOR_SOURCE_ID)
            )
            ?.trim()
            ?.takeIf { it.isNotBlank() }
        val handoffQuery = authorQuery ?: searchQuery
        if (handoffQuery != null) {
            pendingSearch = PendingSearch(handoffQuery, handoffSourceId)
        }
        if (savedStateHandle.remove<Boolean>(Destinations.ARG_FOCUS_SEARCH) == true) {
            requestFocusSearch()
        }
        savedStateHandle.getStateFlow(Destinations.ARG_FOCUS_SEARCH, false)
            .onEach { requested ->
                if (requested) {
                    requestFocusSearch()
                    savedStateHandle.remove<Boolean>(Destinations.ARG_FOCUS_SEARCH)
                }
            }
            .launchIn(viewModelScope)
        // getStateFlow materializes the key with its initial value; keep the one-shot hand-off
        // absent from the saved state so recreation cannot focus twice.
        savedStateHandle.remove<Boolean>(Destinations.ARG_FOCUS_SEARCH)

        searchHistoryRepository.observeRecent(8)
            .onEach { history -> _state.update { it.copy(searchHistory = history) } }
            .launchIn(viewModelScope)

        settingsRepository.settings
            .onEach { settings ->
                val pendingSourceId = pendingSearch?.sourceId
                if (
                    pendingSourceId != null &&
                    pendingSourceId != settings.activeSourceId &&
                    isKnownSource(pendingSourceId)
                ) {
                    val target = catalogRepository.availableSources
                        .firstOrNull { it.id == pendingSourceId }
                    val allowed = target?.isAdultContent != true ||
                        AdultContentGate.isConfirmed(pendingSourceId)
                    if (allowed) {
                        settingsRepository.setActiveSource(pendingSourceId)
                        return@onEach
                    }
                    pendingSearch = null
                }
                if (settings.activeSourceId != lastSourceId) {
                    lastSourceId = settings.activeSourceId
                    searchJob?.cancel()
                    initialJob?.cancel()
                    popularJob?.cancel()
                    val focusRequest = _state.value.focusSearchRequest
                    _state.value = ExploreUiState(
                        sourceId = settings.activeSourceId,
                        supportsStatusFilter = catalogRepository.availableSources
                            .firstOrNull { it.id == settings.activeSourceId }
                            ?.supportsStatusFilter ?: true,
                        focusSearchRequest = focusRequest,
                    )
                    loadInitial(settings.activeSourceId)
                    val pending = pendingSearch
                    if (pending != null) {
                        pendingSearch = null
                        viewModelScope.launch {
                            // Let discovery settle first so its state updates cannot clobber the
                            // handed-off search results, and consume the hand-off only once.
                            initialJob?.join()
                            performExactSearch(pending.query)
                        }
                    }
                }
            }
            .launchIn(viewModelScope)
    }

    fun onQueryChange(query: String) {
        _state.update { it.copy(query = query) }
        if (query.isBlank() && _state.value.hasSearched) {
            resetToDiscover()
        }
    }

    fun submitQuery(query: String = _state.value.query) {
        pendingSearch = null
        val clean = query.trim()
        if (clean.isBlank()) {
            _state.update { it.copy(query = "") }
            resetToDiscover()
            return
        }
        _state.update { it.copy(query = query, activeQuery = clean) }
        search(reset = true)
    }

    fun clearQuery() {
        pendingSearch = null
        _state.update { it.copy(query = "") }
        resetToDiscover()
    }

    /**
     * Searches for an exact query against the active source (or [sourceId] when supplied),
     * clearing any tag/status filters from the previous search. Used by author and tag hand-offs
     * from the details screen; the complete string is kept and never split.
     */
    fun searchExact(query: String, sourceId: String? = null) {
        val clean = query.trim()
        if (clean.isBlank()) return
        val targetSourceId = sourceId
            ?.trim()
            ?.takeIf { it.isNotEmpty() && isKnownSource(it) }
        if (lastSourceId == null) {
            pendingSearch = PendingSearch(clean, targetSourceId)
            return
        }
        if (targetSourceId != null && targetSourceId != _state.value.sourceId) {
            pendingSearch = PendingSearch(clean, targetSourceId)
            viewModelScope.launch { settingsRepository.setActiveSource(targetSourceId) }
            return
        }
        pendingSearch = null
        performExactSearch(clean)
    }

    /**
     * Searches the source for a full author credit, clearing any tag/status filters from the
     * previous search. The complete string is kept (e.g. "A / B"); it is never split.
     */
    fun searchAuthor(author: String) {
        searchExact(author)
    }

    fun searchAuthor(author: String, sourceId: String?) {
        searchExact(author, sourceId)
    }

    /** Searches for a tag, stripping any leading '#' from the source value before searching. */
    fun searchTag(tag: String) {
        searchTag(tag, null)
    }

    fun searchTag(tag: String, sourceId: String?) {
        val clean = normalizeTagQuery(tag)
        if (clean.isBlank()) return
        searchExact(clean, sourceId)
    }

    fun applyFilters(filters: SearchFilters) {
        pendingSearch = null
        val cleanQuery = _state.value.query.trim()
        val normalized = filters.copy(
            query = cleanQuery,
            statuses = if (_state.value.supportsStatusFilter) filters.statuses else emptySet<PublicationStatus>(),
        )
        val hasConstraints = normalized.tagIds.isNotEmpty() || normalized.statuses.isNotEmpty()
        _state.update {
            it.copy(
                filters = normalized,
                activeQuery = cleanQuery,
                query = _state.value.query,
            )
        }
        if (hasConstraints || cleanQuery.isNotBlank()) {
            search(reset = true)
        } else {
            resetToDiscover()
        }
    }

    fun toggleQuickTag(tag: SourceTag) {
        val current = _state.value
        val updated = if (tag.id in current.filters.tagIds) {
            current.filters.tagIds - tag.id
        } else {
            current.filters.tagIds + tag.id
        }
        applyFilters(current.filters.copy(tagIds = updated))
    }

    fun clearFilters() {
        pendingSearch = null
        val current = _state.value
        _state.update {
            it.copy(
                filters = SearchFilters(
                    query = current.activeQuery,
                    sort = if (current.activeQuery.isBlank()) MangaSort.POPULAR else MangaSort.RELEVANCE,
                ),
            )
        }
        if (current.activeQuery.isNotBlank()) search(reset = true) else resetToDiscover()
    }

    /**
     * One-shot request from top-level navigation: clear any previous search state and let the
     * screen focus its search field.
     */
    fun requestFocusSearch() {
        pendingSearch = null
        searchJob?.cancel()
        _state.update { current ->
            current.copy(
                query = "",
                activeQuery = "",
                hasSearched = false,
                results = emptyList(),
                hasMore = false,
                totalResults = null,
                isSearching = false,
                isLoadingMore = false,
                isRefreshing = false,
                error = null,
                filters = SearchFilters(sort = MangaSort.POPULAR),
                focusSearchRequest = current.focusSearchRequest + 1,
            )
        }
        val current = _state.value
        if (lastSourceId != null && current.popular.isEmpty() && !current.isInitialLoading) {
            loadInitial(current.sourceId)
        }
    }

    fun retry() {
        val current = _state.value
        if (current.hasSearched) search(reset = true) else loadInitial(current.sourceId)
    }

    fun retryRanking() {
        loadInitial(_state.value.sourceId)
    }

    fun retrySearch() {
        val current = _state.value
        if (current.hasSearched) search(reset = true) else loadInitial(current.sourceId)
    }

    /** Pull-to-refresh: reloads the ranking or repeats the current search. */
    fun refresh() {
        val current = _state.value
        if (current.isRefreshing) return
        catalogRepository.availableSources
            .filterIsInstance<DongmanSource>()
            .forEach { it.clearTransientCache() }
        _state.update { it.copy(isRefreshing = true) }
        if (current.hasSearched) search(reset = true) else loadInitial(current.sourceId)
    }

    fun loadMore() {
        val current = _state.value
        if (!current.hasSearched || !current.hasMore || current.isSearching || current.isLoadingMore) return
        search(reset = false)
    }

    fun loadMorePopular() {
        val current = _state.value
        if (
            current.hasSearched ||
            !current.popularHasMore ||
            current.isInitialLoading ||
            current.isLoadingMorePopular
        ) {
            return
        }
        _state.update { it.copy(isLoadingMorePopular = true, error = null) }
        popularJob?.cancel()
        popularJob = viewModelScope.launch {
            try {
                val page = catalogRepository.popular(
                    sourceId = current.sourceId,
                    offset = current.popular.size,
                )
                _state.update { state ->
                    if (state.sourceId != current.sourceId || state.hasSearched) {
                        state.copy(isLoadingMorePopular = false)
                    } else {
                        state.copy(
                            popular = (state.popular + page.items).distinctBy { it.key.value },
                            popularHasMore = page.hasMore,
                            isLoadingMorePopular = false,
                            error = null,
                        )
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _state.update {
                    it.copy(
                        isLoadingMorePopular = false,
                        error = error.asSourceException(),
                    )
                }
            }
        }
    }

    fun selectHistory(query: String) {
        _state.update { it.copy(query = query) }
        submitQuery(query)
    }

    fun removeHistory(query: String) {
        viewModelScope.launch { searchHistoryRepository.remove(query) }
    }

    fun clearHistory() {
        viewModelScope.launch { searchHistoryRepository.clear() }
    }

    private fun isKnownSource(sourceId: String): Boolean =
        catalogRepository.availableSources.any { it.id == sourceId }

    private fun performExactSearch(query: String) {
        // Update synchronously: search(reset = true) reads the latest state value.
        _state.update {
            it.copy(
                query = query,
                activeQuery = query,
                filters = SearchFilters(query = query, sort = MangaSort.RELEVANCE),
            )
        }
        search(reset = true)
    }

    private fun resetToDiscover() {
        searchJob?.cancel()
        _state.update {
            it.copy(
                hasSearched = false,
                activeQuery = "",
                results = emptyList(),
                hasMore = false,
                totalResults = null,
                isSearching = false,
                isLoadingMore = false,
                isRefreshing = false,
                error = null,
                filters = SearchFilters(sort = MangaSort.POPULAR),
            )
        }
    }

    private fun loadInitial(sourceId: String) {
        initialJob?.cancel()
        popularJob?.cancel()
        initialJob = viewModelScope.launch {
            _state.update { it.copy(isInitialLoading = it.popular.isEmpty(), isLoadingMorePopular = false, error = null) }
            try {
                val (popular, tags) = coroutineScope {
                    val popularDeferred = async { catalogRepository.popular(sourceId = sourceId, offset = 0) }
                    val tagsDeferred = async { runCatching { catalogRepository.tags(sourceId) }.getOrDefault(emptyList()) }
                    popularDeferred.await() to tagsDeferred.await()
                }
                _state.update {
                    it.copy(
                        popular = popular.items,
                        popularHasMore = popular.hasMore,
                        tags = tags,
                        isInitialLoading = false,
                        isRefreshing = false,
                        error = null,
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _state.update {
                    it.copy(isInitialLoading = false, isRefreshing = false, error = error.asSourceException())
                }
            }
        }
    }

    private fun search(reset: Boolean) {
        val current = _state.value
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            val offset = if (reset) 0 else current.results.size
            _state.update {
                it.copy(
                    isSearching = reset,
                    isLoadingMore = !reset,
                    hasSearched = true,
                    results = if (reset) emptyList() else it.results,
                    totalResults = if (reset) null else it.totalResults,
                    hasMore = if (reset) false else it.hasMore,
                    error = null,
                )
            }
            try {
                val filters = current.filters.copy(query = current.activeQuery)
                val page = catalogRepository.search(
                    filters = filters,
                    offset = offset,
                    sourceId = current.sourceId,
                )
                _state.update { state ->
                    state.copy(
                        filters = filters,
                        results = if (reset) page.items else (state.results + page.items).distinctBy { it.key.value },
                        hasMore = page.hasMore,
                        totalResults = if (reset) page.total else state.totalResults,
                        isSearching = false,
                        isLoadingMore = false,
                        isRefreshing = false,
                        error = null,
                    )
                }
                if (reset && current.activeQuery.isNotBlank()) {
                    searchHistoryRepository.record(current.activeQuery)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _state.update {
                    it.copy(
                        isSearching = false,
                        isLoadingMore = false,
                        isRefreshing = false,
                        error = error.asSourceException(),
                    )
                }
            }
        }
    }
}
