package com.baimiao.reader.ui.screens.explore

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.baimiao.reader.core.model.asSourceException
import com.baimiao.reader.core.model.Manga
import com.baimiao.reader.core.model.MangaSort
import com.baimiao.reader.core.model.PublicationStatus
import com.baimiao.reader.core.model.SearchFilters
import com.baimiao.reader.core.model.SourceException
import com.baimiao.reader.core.model.SourceTag
import com.baimiao.reader.data.preferences.SettingsRepository
import com.baimiao.reader.data.repository.CatalogRepository
import com.baimiao.reader.data.repository.SearchHistoryRepository
import com.baimiao.reader.ui.navigation.Destinations
import com.baimiao.reader.ui.screens.settings.AdultContentGate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun normalizeTagQuery(rawTag: String): String =
    rawTag.trim().trimStart('#').trim()

private const val KEY_FOCUS_SEARCH_REQUEST = "explore_focus_search_request"
// Matches the 20-entry retention cap enforced by SearchHistoryDao.trim(); the history overlay
// scrolls through the full list instead of truncating it.
private const val SEARCH_HISTORY_LIMIT = 20
private const val MIN_REFRESH_VISIBLE_MS = 350L

internal fun defaultSortFor(query: String, supportedSorts: Set<MangaSort>): MangaSort {
    val preferred = if (query.isBlank()) {
        listOf(MangaSort.POPULAR, MangaSort.LATEST)
    } else {
        listOf(MangaSort.RELEVANCE, MangaSort.POPULAR, MangaSort.LATEST)
    }
    if (supportedSorts.isEmpty()) return preferred.first()
    return preferred.firstOrNull { it in supportedSorts }
        ?: supportedSorts.firstOrNull()
        ?: preferred.first()
}

data class ExploreUiState(
    val sourceId: String = "dongman",
    val query: String = "",
    val activeQuery: String = "",
    val filters: SearchFilters = SearchFilters(sort = MangaSort.POPULAR),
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
    val supportsStatusWithQuery: Boolean = true,
    val focusSearchRequest: Int = 0,
    val supportsSortFilter: Boolean = true,
    val supportedSorts: Set<MangaSort> = MangaSort.entries.toSet(),
    val supportsTagFilter: Boolean = true,
    val supportsTagWithQuery: Boolean = true,
    val supportsMultiTagFilter: Boolean = true,
) {
    val activeFilterCount: Int
        get() {
            val defaultSort = defaultSortFor(activeQuery, supportedSorts)
            val sortCount = if (supportsSortFilter && filters.sort != defaultSort) 1 else 0
            return filters.tagIds.size + filters.statuses.size + sortCount
        }
}

class ExploreViewModel(
    private val catalogRepository: CatalogRepository,
    private val settingsRepository: SettingsRepository,
    private val searchHistoryRepository: SearchHistoryRepository,
    private val savedStateHandle: SavedStateHandle,
) : ViewModel() {
    private data class PendingSearch(val query: String, val sourceId: String?)
    private data class FilterCapabilities(
        val supportsStatus: Boolean,
        val supportsStatusWithQuery: Boolean,
        val supportedSorts: Set<MangaSort>,
        val supportsTag: Boolean,
        val supportsTagWithQuery: Boolean,
        val supportsMultiTag: Boolean,
    )

    private val _state = MutableStateFlow(
        ExploreUiState(
            focusSearchRequest = savedStateHandle[KEY_FOCUS_SEARCH_REQUEST] ?: 0,
        ),
    )
    val state: StateFlow<ExploreUiState> = _state.asStateFlow()

    private var searchJob: Job? = null
    private var initialJob: Job? = null
    private var popularJob: Job? = null
    private var searchGeneration = 0L
    private var initialGeneration = 0L
    private var popularGeneration = 0L
    private var refreshGeneration = 0L
    private var refreshStartedAtNanos = 0L
    private var lastSourceId: String? = null
    private var pendingSearch: PendingSearch? = null
    private var pendingSearchJob: Job? = null
    private var pendingSourceSwitchJob: Job? = null
    private var gridFirstVisibleItemIndex = 0
    private var gridFirstVisibleItemScrollOffset = 0
    private var gridResetCounter = 0

    /** Grid scroll snapshot restored by a fresh Explore composition for the shared session. */
    val initialGridFirstVisibleItemIndex: Int get() = gridFirstVisibleItemIndex
    val initialGridFirstVisibleItemScrollOffset: Int get() = gridFirstVisibleItemScrollOffset
    val gridResetVersion: Int get() = gridResetCounter

    fun onGridScrollChanged(index: Int, offset: Int) {
        gridFirstVisibleItemIndex = index.coerceAtLeast(0)
        gridFirstVisibleItemScrollOffset = offset.coerceAtLeast(0)
    }

    private fun resetGridScrollPosition() {
        gridFirstVisibleItemIndex = 0
        gridFirstVisibleItemScrollOffset = 0
        gridResetCounter++
    }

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

        searchHistoryRepository.observeRecent(SEARCH_HISTORY_LIMIT)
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
                    cancelPendingHandoff()
                }
                if (settings.activeSourceId != lastSourceId) {
                    lastSourceId = settings.activeSourceId
                    searchJob?.cancel()
                    initialJob?.cancel()
                    popularJob?.cancel()
                    pendingSearchJob?.cancel()
                    pendingSearchJob = null
                    pendingSourceSwitchJob?.cancel()
                    pendingSourceSwitchJob = null
                    searchGeneration++
                    initialGeneration++
                    popularGeneration++
                    refreshGeneration++
                    resetGridScrollPosition()
                    val capabilities = capabilitiesFor(settings.activeSourceId)
                    _state.update { current ->
                        ExploreUiState(
                            sourceId = settings.activeSourceId,
                            filters = SearchFilters(
                                sort = defaultSortFor("", capabilities.supportedSorts),
                            ),
                            searchHistory = current.searchHistory,
                            supportsSortFilter = capabilities.supportedSorts.isNotEmpty(),
                            supportedSorts = capabilities.supportedSorts,
                            supportsStatusFilter = capabilities.supportsStatus,
                            supportsStatusWithQuery = capabilities.supportsStatusWithQuery,
                            supportsTagFilter = capabilities.supportsTag,
                            supportsTagWithQuery = capabilities.supportsTagWithQuery,
                            supportsMultiTagFilter = capabilities.supportsMultiTag,
                            focusSearchRequest = current.focusSearchRequest,
                        )
                    }
                    loadInitial(settings.activeSourceId)
                    val pending = pendingSearch
                    if (pending != null) {
                        pendingSearch = null
                        pendingSearchJob?.cancel()
                        pendingSearchJob = viewModelScope.launch {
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
        cancelPendingHandoff()
        _state.update { it.copy(query = query) }
        if (query.isBlank() && _state.value.hasSearched) {
            resetToDiscover()
        }
    }

    fun submitQuery(query: String = _state.value.query) {
        cancelPendingHandoff()
        val clean = query.trim()
        if (clean.isBlank()) {
            _state.update { it.copy(query = "") }
            resetToDiscover()
            return
        }
        recordSearch(clean)
        val current = _state.value
        val previousDefault = defaultSortFor(current.activeQuery, current.supportedSorts)
        val nextDefault = defaultSortFor(clean, current.supportedSorts)
        val nextSort = if (current.filters.sort == previousDefault) {
            nextDefault
        } else {
            current.filters.sort
        }
        val keepStatuses = clean.isEmpty() || current.supportsStatusWithQuery
        val keepTags = clean.isEmpty() || current.supportsTagWithQuery
        _state.update {
            it.copy(
                query = query,
                activeQuery = clean,
                filters = it.filters.copy(
                    query = clean,
                    sort = nextSort,
                    statuses = if (keepStatuses) it.filters.statuses else emptySet(),
                    tagIds = if (keepTags) it.filters.tagIds else emptySet(),
                ),
            )
        }
        search(reset = true)
    }

    fun clearQuery() {
        cancelPendingHandoff()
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
        cancelPendingHandoff()
        val targetSourceId = sourceId
            ?.trim()
            ?.takeIf { it.isNotEmpty() && isKnownSource(it) }
        if (lastSourceId == null) {
            pendingSearch = PendingSearch(clean, targetSourceId)
            return
        }
        if (targetSourceId != null && targetSourceId != _state.value.sourceId) {
            val target = catalogRepository.availableSources.firstOrNull { it.id == targetSourceId }
            val allowed = target?.isAdultContent != true ||
                AdultContentGate.isConfirmed(targetSourceId)
            if (!allowed) return
            pendingSearch = PendingSearch(clean, targetSourceId)
            pendingSourceSwitchJob = viewModelScope.launch {
                settingsRepository.setActiveSource(targetSourceId)
            }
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
        cancelPendingHandoff()
        val current = _state.value
        val cleanQuery = current.query.trim()
        val supportedSorts = current.supportedSorts
        val defaultSort = defaultSortFor(cleanQuery, supportedSorts)
        var normalized = filters.copy(query = cleanQuery)
        if (!current.supportsStatusFilter ||
            (cleanQuery.isNotBlank() && !current.supportsStatusWithQuery)
        ) {
            normalized = normalized.copy(statuses = emptySet())
        }
        if (!current.supportsTagFilter ||
            (cleanQuery.isNotBlank() && !current.supportsTagWithQuery)
        ) {
            normalized = normalized.copy(tagIds = emptySet())
        } else if (!current.supportsMultiTagFilter && normalized.tagIds.size > 1) {
            normalized = normalized.copy(tagIds = setOf(normalized.tagIds.first()))
        }
        val sort = when {
            supportedSorts.isEmpty() -> defaultSort
            normalized.sort !in supportedSorts -> defaultSort
            cleanQuery.isBlank() &&
                normalized.sort == MangaSort.RELEVANCE &&
                MangaSort.POPULAR in supportedSorts -> MangaSort.POPULAR
            else -> normalized.sort
        }
        normalized = normalized.copy(sort = sort)
        val hasSortConstraint = current.supportsSortFilter && normalized.sort != defaultSort
        val hasConstraints = normalized.tagIds.isNotEmpty() ||
            normalized.statuses.isNotEmpty() ||
            hasSortConstraint ||
            cleanQuery.isNotBlank()
        _state.update {
            it.copy(
                filters = normalized,
                activeQuery = cleanQuery,
                query = current.query,
            )
        }
        if (hasConstraints) {
            if (cleanQuery.isNotBlank() && cleanQuery != current.activeQuery) {
                recordSearch(cleanQuery)
            }
            search(reset = true)
        } else {
            resetToDiscover()
        }
    }

    fun toggleQuickTag(tag: SourceTag) {
        val current = _state.value
        if (!current.supportsTagFilter) return
        val updated = when {
            tag.id in current.filters.tagIds -> current.filters.tagIds - tag.id
            current.supportsMultiTagFilter -> current.filters.tagIds + tag.id
            else -> setOf(tag.id)
        }
        applyFilters(current.filters.copy(tagIds = updated))
    }

    fun clearFilters() {
        cancelPendingHandoff()
        val current = _state.value
        val defaultSort = defaultSortFor(current.activeQuery, current.supportedSorts)
        _state.update {
            it.copy(
                filters = SearchFilters(
                    query = current.activeQuery,
                    sort = defaultSort,
                ),
            )
        }
        if (current.activeQuery.isNotBlank()) search(reset = true) else resetToDiscover()
    }

    /**
     * One-shot request from top-level navigation: let the screen focus its search field while
     * preserving the existing query, results and filters. Any unconsumed handoff is cancelled so
     * it cannot overwrite what the user is about to type.
     */
    fun requestFocusSearch() {
        cancelPendingHandoff()
        resetGridScrollPosition()
        val nextFocusRequest = _state.value.focusSearchRequest + 1
        savedStateHandle[KEY_FOCUS_SEARCH_REQUEST] = nextFocusRequest
        _state.update { current ->
            current.copy(focusSearchRequest = nextFocusRequest)
        }
        val current = _state.value
        if (
            lastSourceId != null &&
            !current.hasSearched &&
            current.popular.isEmpty() &&
            !current.isInitialLoading
        ) {
            loadInitial(current.sourceId)
        }
    }

    fun retry() {
        cancelPendingHandoff()
        val current = _state.value
        if (current.hasSearched) search(reset = true) else loadInitial(current.sourceId)
    }

    fun retryRanking() {
        cancelPendingHandoff()
        loadInitial(_state.value.sourceId)
    }

    fun retrySearch() {
        cancelPendingHandoff()
        val current = _state.value
        if (current.hasSearched) search(reset = true) else loadInitial(current.sourceId)
    }

    /** Pull-to-refresh: reloads the ranking or repeats the current search. */
    fun refresh() {
        cancelPendingHandoff()
        val current = _state.value
        val token = ++refreshGeneration
        refreshStartedAtNanos = System.nanoTime()
        catalogRepository.availableSources.forEach { it.clearTransientCache() }
        _state.update { it.copy(isRefreshing = true, error = null) }
        if (current.hasSearched) {
            search(reset = true, refreshToken = token)
        } else {
            loadInitial(current.sourceId, refreshToken = token)
        }
    }

    fun loadMore() {
        val current = _state.value
        if (
            !current.hasSearched ||
            !current.hasMore ||
            current.isSearching ||
            current.isLoadingMore ||
            current.isRefreshing
        ) {
            return
        }
        search(reset = false)
    }

    fun loadMorePopular() {
        val current = _state.value
        if (
            current.hasSearched ||
            !current.popularHasMore ||
            current.isInitialLoading ||
            current.isRefreshing ||
            current.isLoadingMorePopular
        ) {
            return
        }
        val generation = ++popularGeneration
        popularJob?.cancel()
        _state.update { it.copy(isLoadingMorePopular = true, error = null) }
        popularJob = viewModelScope.launch {
            try {
                val page = catalogRepository.popular(
                    sourceId = current.sourceId,
                    offset = current.popular.size,
                )
                if (generation != popularGeneration) return@launch
                _state.update { state ->
                    if (state.sourceId != current.sourceId || state.hasSearched) {
                        state.copy(isLoadingMorePopular = false)
                    } else {
                        val merged = (state.popular + page.items).distinctBy { it.key.value }
                        state.copy(
                            popular = merged,
                            popularHasMore = page.hasMore &&
                                page.items.isNotEmpty() &&
                                merged.size > state.popular.size,
                            isLoadingMorePopular = false,
                            error = null,
                        )
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (generation == popularGeneration) {
                    _state.update {
                        it.copy(
                            isLoadingMorePopular = false,
                            error = error.asSourceException(),
                        )
                    }
                }
            }
        }
    }

    fun selectHistory(query: String) {
        _state.update { it.copy(query = query) }
        submitQuery(query)
    }

    fun removeHistory(query: String) {
        viewModelScope.launch {
            withContext(NonCancellable) { searchHistoryRepository.remove(query) }
        }
    }

    fun clearHistory() {
        viewModelScope.launch {
            withContext(NonCancellable) { searchHistoryRepository.clear() }
        }
    }

    private fun cancelPendingHandoff() {
        pendingSearchJob?.cancel()
        pendingSearchJob = null
        pendingSourceSwitchJob?.cancel()
        pendingSourceSwitchJob = null
        pendingSearch = null
    }

    private fun isKnownSource(sourceId: String): Boolean =
        catalogRepository.availableSources.any { it.id == sourceId }

    private fun capabilitiesFor(sourceId: String): FilterCapabilities {
        val source = catalogRepository.availableSources.firstOrNull { it.id == sourceId }
        val supportsTag = source?.supportsTagFilter ?: true
        val supportsStatus = source?.supportsStatusFilter ?: true
        return FilterCapabilities(
            supportsStatus = supportsStatus,
            supportsStatusWithQuery = source?.supportsStatusWithQuery ?: true,
            supportedSorts = source?.supportedSorts ?: MangaSort.entries.toSet(),
            supportsTag = supportsTag,
            supportsTagWithQuery = source?.supportsTagWithQuery ?: true,
            supportsMultiTag = (source?.supportsMultiTagFilter ?: true) && supportsTag,
        )
    }

    private fun performExactSearch(query: String) {
        recordSearch(query)
        val defaultSort = defaultSortFor(query, _state.value.supportedSorts)
        // Update synchronously: search(reset = true) reads the latest state value.
        _state.update {
            it.copy(
                query = query,
                activeQuery = query,
                filters = SearchFilters(query = query, sort = defaultSort),
            )
        }
        search(reset = true)
    }

    private fun recordSearch(query: String) {
        val normalized = query.trim()
        if (normalized.isBlank()) return
        viewModelScope.launch {
            // Losing the ViewModel right after submit (tab switch/search handoff) must not drop
            // the history write halfway through Room's upsert.
            withContext(NonCancellable) { searchHistoryRepository.record(normalized) }
        }
    }

    private fun resetToDiscover() {
        resetGridScrollPosition()
        searchJob?.cancel()
        searchGeneration++
        popularJob?.cancel()
        popularGeneration++
        invalidateRefreshIndicator()
        val defaultSort = defaultSortFor("", _state.value.supportedSorts)
        _state.update {
            it.copy(
                hasSearched = false,
                activeQuery = "",
                results = emptyList(),
                hasMore = false,
                totalResults = null,
                isSearching = false,
                isLoadingMore = false,
                isLoadingMorePopular = false,
                isRefreshing = false,
                error = null,
                filters = SearchFilters(sort = defaultSort),
            )
        }
    }

    private fun invalidateRefreshIndicator() {
        refreshGeneration++
        if (_state.value.isRefreshing) {
            _state.update { it.copy(isRefreshing = false) }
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

    private fun loadInitial(sourceId: String, refreshToken: Long? = null) {
        if (refreshToken == null) invalidateRefreshIndicator()
        val generation = ++initialGeneration
        initialJob?.cancel()
        popularJob?.cancel()
        popularGeneration++
        initialJob = viewModelScope.launch {
            _state.update {
                it.copy(
                    isInitialLoading = it.popular.isEmpty(),
                    isLoadingMorePopular = false,
                    error = null,
                    isRefreshing = refreshToken != null && refreshToken == refreshGeneration,
                )
            }
            try {
                val capabilities = capabilitiesFor(sourceId)
                val (popular, tags) = coroutineScope {
                    val popularDeferred = async { catalogRepository.popular(sourceId = sourceId, offset = 0) }
                    val tagsDeferred = async {
                        if (capabilities.supportsTag) {
                            try {
                                catalogRepository.tags(sourceId)
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                emptyList()
                            }
                        } else {
                            emptyList()
                        }
                    }
                    popularDeferred.await() to tagsDeferred.await()
                }
                if (generation != initialGeneration) return@launch
                _state.update {
                    it.copy(
                        popular = popular.items,
                        popularHasMore = popular.hasMore,
                        tags = tags,
                        isInitialLoading = false,
                        error = null,
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (generation == initialGeneration) {
                    _state.update {
                        it.copy(
                            isInitialLoading = false,
                            error = error.asSourceException(),
                        )
                    }
                }
            } finally {
                val refreshCurrent = refreshToken != null &&
                    refreshToken == refreshGeneration &&
                    generation == initialGeneration
                if (refreshCurrent) {
                    awaitRefreshVisibilityWindow()
                    if (refreshToken == refreshGeneration && generation == initialGeneration) {
                        _state.update { it.copy(isRefreshing = false) }
                    }
                }
            }
        }
    }

    private fun search(reset: Boolean, refreshToken: Long? = null) {
        if (reset) resetGridScrollPosition()
        if (refreshToken == null) invalidateRefreshIndicator()
        val current = _state.value
        val generation = ++searchGeneration
        searchJob?.cancel()
        if (reset) {
            initialJob?.cancel()
            initialGeneration++
            popularJob?.cancel()
            popularGeneration++
        }
        searchJob = viewModelScope.launch {
            val offset = if (reset) 0 else current.results.size
            _state.update {
                it.copy(
                    isSearching = reset,
                    isLoadingMore = !reset,
                    isLoadingMorePopular = if (reset) false else it.isLoadingMorePopular,
                    hasSearched = true,
                    results = if (reset) emptyList() else it.results,
                    totalResults = if (reset) null else it.totalResults,
                    hasMore = if (reset) false else it.hasMore,
                    isRefreshing = refreshToken != null && refreshToken == refreshGeneration,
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
                if (generation != searchGeneration) return@launch
                _state.update { state ->
                    val merged = if (reset) {
                        page.items.distinctBy { it.key.value }
                    } else {
                        (state.results + page.items).distinctBy { it.key.value }
                    }
                    state.copy(
                        filters = filters,
                        results = merged,
                        hasMore = page.hasMore &&
                            page.items.isNotEmpty() &&
                            (reset || merged.size > state.results.size),
                        totalResults = if (reset) page.total else state.totalResults,
                        isSearching = false,
                        isLoadingMore = false,
                        error = null,
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (generation == searchGeneration) {
                    _state.update {
                        it.copy(
                            isSearching = false,
                            isLoadingMore = false,
                            error = error.asSourceException(),
                        )
                    }
                }
            } finally {
                val refreshCurrent = refreshToken != null &&
                    refreshToken == refreshGeneration &&
                    generation == searchGeneration
                if (refreshCurrent) {
                    awaitRefreshVisibilityWindow()
                    if (refreshToken == refreshGeneration && generation == searchGeneration) {
                        _state.update { it.copy(isRefreshing = false) }
                    }
                }
            }
        }
    }
}
