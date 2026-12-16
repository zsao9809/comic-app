package com.baimiao.reader.ui.screens.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.baimiao.reader.core.model.HomeSection
import com.baimiao.reader.core.model.HistoryItem
import com.baimiao.reader.core.model.LibraryItem
import com.baimiao.reader.core.model.Manga
import com.baimiao.reader.core.model.SourceException
import com.baimiao.reader.core.model.asSourceException
import com.baimiao.reader.data.preferences.SettingsRepository
import com.baimiao.reader.data.repository.CatalogRepository
import com.baimiao.reader.data.repository.LibraryRepository
import com.baimiao.reader.data.repository.ReadingRepository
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
import kotlin.random.Random
import kotlinx.coroutines.withContext

private const val MIN_REFRESH_VISIBLE_MS = 350L

data class HomeUiState(
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val continueReading: HistoryItem? = null,
    val updates: List<LibraryItem> = emptyList(),
    val sections: List<HomeSection> = emptyList(),
    val featured: Manga? = null,
    val error: SourceException? = null,
    val sourceId: String = "dongman",
    val canShuffleRecommendations: Boolean = false,
)

class HomeViewModel(
    private val catalogRepository: CatalogRepository,
    private val libraryRepository: LibraryRepository,
    readingRepository: ReadingRepository,
    private val settingsRepository: SettingsRepository,
    private val random: Random = Random.Default,
) : ViewModel() {

    private val _state = MutableStateFlow(HomeUiState())
    val state: StateFlow<HomeUiState> = _state.asStateFlow()

    private var loadJob: Job? = null
    private var loadGeneration = 0L
    private var lastLoadedSource: String? = null
    private var latestPool: List<Manga> = emptyList()
    private var popularPool: List<Manga> = emptyList()
    private var latestOrder: List<Manga> = emptyList()
    private var popularOrder: List<Manga> = emptyList()
    private var featuredKey: String? = null
    private var listFirstVisibleItemIndex = 0
    private var listFirstVisibleItemScrollOffset = 0

    /** In-memory list scroll snapshot restored by a fresh Home composition. */
    val initialFirstVisibleItemIndex: Int get() = listFirstVisibleItemIndex
    val initialFirstVisibleItemScrollOffset: Int get() = listFirstVisibleItemScrollOffset

    fun onListScrollChanged(index: Int, offset: Int) {
        listFirstVisibleItemIndex = index.coerceAtLeast(0)
        listFirstVisibleItemScrollOffset = offset.coerceAtLeast(0)
    }

    init {
        readingRepository.observeHistory(limit = 5)
            .onEach { history ->
                _state.update { it.copy(continueReading = history.firstOrNull()) }
            }
            .launchIn(viewModelScope)

        libraryRepository.observeLibrary()
            .onEach { items ->
                _state.update {
                    it.copy(updates = updateFeed(items))
                }
            }
            .launchIn(viewModelScope)

        settingsRepository.settings
            .onEach { settings ->
                if (settings.activeSourceId != lastLoadedSource) {
                    lastLoadedSource = settings.activeSourceId
                    load(manual = false, requestedSourceId = settings.activeSourceId)
                }
            }
            .launchIn(viewModelScope)
    }

    fun refresh() {
        val current = _state.value
        if (current.isLoading || current.isRefreshing) return
        load(manual = true)
    }

    /** Randomly reshuffles the cached recommendation pools without issuing a network request. */
    fun shuffleRecommendations() {
        val candidates = recommendationCandidates()
        if (candidates.size <= 1) return
        val previousKey = _state.value.featured?.key?.value
        val nextFeatured = candidates
            .filter { it.key.value != previousKey }
            .shuffled(random)
            .firstOrNull()
            ?: candidates.first()
        latestOrder = latestPool.shuffled(random)
        popularOrder = popularPool.shuffled(random)
        featuredKey = nextFeatured.key.value
        applyCatalogPools(sourceId = _state.value.sourceId, fromLoad = false)
    }

    private fun updateFeed(items: List<LibraryItem>): List<LibraryItem> = items.filter { item ->
        val latest = item.manga.latestChapter?.trim().orEmpty()
        if (latest.isEmpty()) return@filter false
        val lastRead = item.lastReadChapterTitle?.trim().orEmpty()
        // Keep titles that have a visible latest chapter and are not already read up to it.
        lastRead != latest
    }

    private fun load(manual: Boolean, requestedSourceId: String? = null) {
        val generation = ++loadGeneration
        loadJob?.cancel()
        val refreshStartedAtNanos = if (manual) System.nanoTime() else 0L
        if (manual) {
            catalogRepository.availableSources.forEach { it.clearTransientCache() }
            _state.update { it.copy(isRefreshing = true, error = null) }
        }
        loadJob = viewModelScope.launch {
            try {
                val sourceId = requestedSourceId ?: settingsRepository.current().activeSourceId
                val previous = _state.value
                val sourceChanged = previous.sourceId != sourceId
                if (sourceChanged) {
                    onListScrollChanged(0, 0)
                    latestPool = emptyList()
                    popularPool = emptyList()
                    latestOrder = emptyList()
                    popularOrder = emptyList()
                    featuredKey = null
                }
                _state.update { current ->
                    current.copy(
                        sourceId = sourceId,
                        sections = if (sourceChanged) emptyList() else current.sections,
                        featured = if (sourceChanged) null else current.featured,
                        canShuffleRecommendations = if (sourceChanged) {
                            false
                        } else {
                            current.canShuffleRecommendations
                        },
                        isLoading = sourceChanged ||
                            (current.sections.isEmpty() && current.featured == null),
                        isRefreshing = manual,
                        error = null,
                    )
                }
                val (latest, popular) = coroutineScope {
                    val latestDeferred = async { catalogRepository.latest(sourceId = sourceId, offset = 0) }
                    val popularDeferred = async { catalogRepository.popular(sourceId = sourceId, offset = 0) }
                    latestDeferred.await() to popularDeferred.await()
                }
                if (generation != loadGeneration) return@launch
                latestPool = latest.items
                popularPool = popular.items
                latestOrder = latest.items
                popularOrder = popular.items
                featuredKey = null
                applyCatalogPools(sourceId = sourceId, fromLoad = true)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (generation == loadGeneration) {
                    _state.update {
                        it.copy(
                            isLoading = false,
                            error = error.asSourceException(),
                        )
                    }
                }
            } finally {
                if (generation == loadGeneration) {
                    if (manual && _state.value.isRefreshing) {
                        val elapsedMs = (System.nanoTime() - refreshStartedAtNanos) / 1_000_000L
                        val remainingMs = MIN_REFRESH_VISIBLE_MS - elapsedMs
                        if (remainingMs > 0) {
                            withContext(NonCancellable + Dispatchers.Default) {
                                delay(remainingMs)
                            }
                        }
                    }
                    if (generation == loadGeneration) {
                        _state.update {
                            it.copy(
                                isLoading = false,
                                isRefreshing = false,
                            )
                        }
                    }
                }
            }
        }
    }

    private fun recommendationCandidates(): List<Manga> =
        (latestOrder + popularOrder).ifEmpty { latestPool + popularPool }.distinctBy { it.key }

    private fun applyCatalogPools(sourceId: String, fromLoad: Boolean) {
        val candidates = recommendationCandidates()
        val featured = when {
            candidates.isEmpty() -> null
            featuredKey != null -> candidates.firstOrNull { it.key.value == featuredKey }
                ?: candidates.first()
            else -> candidates.first()
        }
        if (featured != null) featuredKey = featured.key.value
        val latestSource = latestOrder.ifEmpty { latestPool }
        val popularSource = popularOrder.ifEmpty { popularPool }
        val latestItems = latestSource
            .filterNot { featured != null && it.key == featured.key }
            .take(9)
        val popularItems = popularSource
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
        _state.update { current ->
            current.copy(
                isLoading = if (fromLoad) false else current.isLoading,
                sections = sections,
                featured = featured,
                canShuffleRecommendations = candidates.size > 1,
                sourceId = sourceId,
                error = if (fromLoad) null else current.error,
            )
        }
    }
}
