package com.baimiao.reader.ui.screens.reader

import android.util.Log
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.baimiao.reader.core.model.Chapter
import com.baimiao.reader.core.model.ChapterOrdering
import com.baimiao.reader.BuildConfig
import com.baimiao.reader.core.model.ComicPage
import com.baimiao.reader.core.model.ImageFit
import com.baimiao.reader.core.model.Manga
import com.baimiao.reader.core.model.ReaderBackground
import com.baimiao.reader.core.model.ReaderMode
import com.baimiao.reader.core.model.ReaderSettings
import com.baimiao.reader.core.model.ReadingDirection
import com.baimiao.reader.core.model.SourceException
import com.baimiao.reader.data.preferences.SettingsRepository
import com.baimiao.reader.data.repository.CatalogRepository
import com.baimiao.reader.data.repository.DownloadReader
import com.baimiao.reader.data.repository.ReadingRepository
import com.baimiao.reader.ui.navigation.Destinations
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.abs

enum class ReaderErrorContext {
    INITIAL,
    CHAPTER,
    PAGE_REFRESH,
    PRELOAD_NEXT,
    PRELOAD_PREVIOUS,
}

data class ReaderUiState(
    val manga: Manga? = null,
    val chapters: List<Chapter> = emptyList(),
    val currentChapter: Chapter? = null,
    val pages: List<ComicPage> = emptyList(),
    val sections: List<LoadedChapter> = emptyList(),
    val entries: List<ReaderEntry> = emptyList(),
    val initialPage: Int = 0,
    val currentItemIndex: Int = 0,
    val currentPage: Int = 0,
    val chapterIndex: Int = -1,
    val windowVersion: Int = 0,
    val pageRefreshVersion: Int = 0,
    val chapterLoadTargetId: String? = null,
    val isPreloadingNext: Boolean = false,
    val isPreloadingPrevious: Boolean = false,
    val isLoading: Boolean = true,
    val isChapterLoading: Boolean = false,
    val isRefreshingPages: Boolean = false,
    val isLocal: Boolean = false,
    val catalogFailed: Boolean = false,
    val isLocalOnly: Boolean = false,
    val isCatalogLoading: Boolean = false,
    val error: SourceException? = null,
    val errorContext: ReaderErrorContext? = null,
    val readerSettings: ReaderSettings = ReaderSettings(),
) {
    val hasNextChapter: Boolean get() = chapterIndex in 0 until chapters.lastIndex
    val hasPreviousChapter: Boolean get() = chapterIndex > 0
    val totalPages: Int get() = entries.size
    val totalItems: Int get() = entries.size
    fun chapterPageCount(chapterId: String): Int =
        sections.firstOrNull { it.chapter.id == chapterId }?.pages?.size ?: 0
    val nextChapter: Chapter?
        get() = if (chapterIndex in 0 until chapters.lastIndex) chapters.getOrNull(chapterIndex + 1) else null
    val previousChapter: Chapter?
        get() = if (chapterIndex > 0) chapters.getOrNull(chapterIndex - 1) else null
}

class ReaderViewModel(
    private val savedStateHandle: SavedStateHandle,
    private val catalogRepository: CatalogRepository,
    private val readingRepository: ReadingRepository,
    private val downloadRepository: DownloadReader,
    private val settingsRepository: SettingsRepository,
) : ViewModel() {
    private val sourceId: String = savedStateHandle[Destinations.ARG_SOURCE_ID]
        ?: error("Missing sourceId")
    private val mangaId: String = savedStateHandle[Destinations.ARG_MANGA_ID]
        ?: error("Missing mangaId")
    private val routeChapterId: String = savedStateHandle[Destinations.ARG_CHAPTER_ID]
        ?: error("Missing chapterId")
    private var initialChapterId: String =
        savedStateHandle[KEY_CURRENT_CHAPTER] ?: routeChapterId

    private val _state = MutableStateFlow(ReaderUiState())
    val state: StateFlow<ReaderUiState> = _state.asStateFlow()

    private val saveMutex = Mutex()
    private var lastReportedKey: String? = null
    private var pendingChapterId: String? = null
    private var chapterJob: Job? = null
    private var catalogJob: Job? = null
    private var nextPreloadJob: Job? = null
    private var previousPreloadJob: Job? = null
    private val preloadMutex = Mutex()
    private var chapterRequestId = 0L

    init {
        settingsRepository.settings
            .onEach { settings ->
                _state.update { it.copy(readerSettings = settings.reader) }
            }
            .launchIn(viewModelScope)
        loadInitial()
    }

    fun retry() {
        val current = _state.value
        val target = pendingChapterId
        when {
            current.errorContext == ReaderErrorContext.PAGE_REFRESH -> refreshPages()
            target != null -> openChapter(target, force = true)
            current.entries.isEmpty() -> loadInitial()
            current.error != null && current.currentChapter != null -> {
                val index = current.chapters.indexOfFirst { it.id == current.currentChapter?.id }
                val missingPrevious = index > 0 &&
                    current.sections.none { it.chapter.id == current.chapters[index - 1].id }
                val missingNext = index in 0 until current.chapters.lastIndex &&
                    current.sections.none { it.chapter.id == current.chapters[index + 1].id }
                when {
                    missingPrevious -> preloadPreviousChapter()
                    missingNext -> preloadNextChapter()
                    else -> openChapter(current.currentChapter?.id ?: initialChapterId, force = true)
                }
            }
            else -> openChapter(current.currentChapter?.id ?: initialChapterId, force = true)
        }
    }

    fun retryCatalog() {
        if (_state.value.isCatalogLoading) return
        _state.update { it.copy(isCatalogLoading = true) }
        val fallbackChapterId = _state.value.currentChapter?.id ?: initialChapterId
        val localMode = _state.value.isLocal || _state.value.isLocalOnly
        catalogJob?.cancel()
        catalogJob = viewModelScope.launch {
            try {
                fetchAndApplyCatalog(
                    fallbackChapterId = fallbackChapterId,
                    localMode = localMode,
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (BuildConfig.DEBUG) Log.w(TAG, "Could not retry reader catalog", error)
                _state.update {
                    it.copy(
                        isCatalogLoading = false,
                        catalogFailed = true,
                        error = error.asSourceException(),
                        errorContext = ReaderErrorContext.INITIAL,
                    )
                }
            }
        }
    }

    fun openChapter(
        chapterId: String,
        startAtEnd: Boolean = false,
        force: Boolean = false,
    ) {
        if (!force && chapterId == _state.value.currentChapter?.id && _state.value.pages.isNotEmpty()) return
        nextPreloadJob?.cancel()
        previousPreloadJob?.cancel()
        chapterJob?.cancel()
        val requestId = ++chapterRequestId
        pendingChapterId = chapterId
        chapterJob = viewModelScope.launch {
            _state.update {
                it.copy(
                    isChapterLoading = true,
                    isRefreshingPages = false,
                    isPreloadingNext = false,
                    isPreloadingPrevious = false,
                    chapterLoadTargetId = chapterId,
                    error = null,
                    errorContext = null,
                )
            }
            try {
                val local = downloadRepository.localPages(sourceId, chapterId)
                val pages = if (local.isNotEmpty()) {
                    local
                } else {
                    catalogRepository.pages(
                        chapterId = chapterId,
                        sourceId = sourceId,
                        dataSaver = settingsRepository.current().reader.dataSaver,
                    )
                }
                if (pages.isEmpty()) throw SourceException.NotFound()
                val current = _state.value
                val chapter = current.chapters.firstOrNull { it.id == chapterId }
                    ?: downloadRepository.findDownload(sourceId, chapterId)?.let { item ->
                        Chapter(
                            sourceId = sourceId,
                            id = item.chapterId,
                            mangaId = item.mangaId,
                            title = item.chapterTitle,
                            number = item.chapterNumber,
                            pageCount = item.pageCount,
                        )
                    }
                    ?: current.currentChapter?.copy(id = chapterId)
                    ?: Chapter(
                        sourceId = sourceId,
                        id = chapterId,
                        mangaId = mangaId,
                        title = "当前章节",
                        pageCount = pages.size,
                    )
                val resume = if (startAtEnd) {
                    pages.lastIndex
                } else {
                    readingRepository.resumePage(sourceId, chapterId)
                        .coerceIn(0, pages.lastIndex)
                }
                if (requestId != chapterRequestId) return@launch
                val section = LoadedChapter(chapter, pages, local.isNotEmpty())
                val sections = listOf(section)
                val entries = buildEntries(sections)
                val itemIndex = indexOfPage(entries, chapter.id, resume)
                lastReportedKey = null
                _state.update {
                    it.copy(
                        currentChapter = chapter,
                        pages = pages,
                        sections = sections,
                        entries = entries,
                        initialPage = itemIndex,
                        currentItemIndex = itemIndex,
                        currentPage = resume,
                        chapterIndex = it.chapters.indexOfFirst { candidate -> candidate.id == chapterId },
                        isChapterLoading = false,
                        isPreloadingNext = false,
                        chapterLoadTargetId = null,
                        isLocal = local.isNotEmpty(),
                        error = null,
                        errorContext = null,
                        windowVersion = it.windowVersion + 1,
                    )
                }
                pendingChapterId = null
                initialChapterId = chapterId
                savedStateHandle[KEY_CURRENT_CHAPTER] = chapterId
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (requestId != chapterRequestId) return@launch
                if (BuildConfig.DEBUG) Log.w(TAG, "Could not open chapter $chapterId", error)
                _state.update {
                    it.copy(
                        isChapterLoading = false,
                        chapterLoadTargetId = null,
                        error = error.asSourceException(),
                        errorContext = ReaderErrorContext.CHAPTER,
                    )
                }
            }
        }
    }

    fun nextChapter() {
        _state.value.nextChapter?.let { openChapter(it.id) }
    }

    fun previousChapter(startAtEnd: Boolean = true) {
        _state.value.previousChapter?.let { openChapter(it.id, startAtEnd = startAtEnd) }
    }

    fun preloadNextChapter() {
        val current = _state.value
        if (current.isChapterLoading || current.isPreloadingNext) return
        val currentIndex = current.chapters.indexOfFirst { it.id == current.currentChapter?.id }
        if (currentIndex < 0 || currentIndex >= current.chapters.lastIndex) return
        val next = current.chapters[currentIndex + 1]
        if (current.sections.any { it.chapter.id == next.id }) return
        nextPreloadJob?.cancel()
        _state.update { it.copy(isPreloadingNext = true) }
        nextPreloadJob = viewModelScope.launch {
            try {
                val loaded = loadChapter(next)
                preloadMutex.withLock {
                    val now = _state.value
                    val anchorIndex = now.chapters.indexOfFirst { it.id == now.currentChapter?.id }
                    val loadedIndex = now.chapters.indexOfFirst { it.id == next.id }
                    if (
                        anchorIndex < 0 ||
                        loadedIndex != anchorIndex + 1 ||
                        now.sections.any { it.chapter.id == next.id }
                    ) {
                        _state.update { it.copy(isPreloadingNext = false) }
                        return@withLock
                    }
                    val merged = (now.sections + loaded).sortedBy { section ->
                        now.chapters.indexOfFirst { it.id == section.chapter.id }
                    }
                    val trimmed = trimSections(
                        merged,
                        now.currentChapter?.id ?: loaded.chapter.id,
                        towardEnd = true,
                    )
                    val beforeChapter = now.currentChapter?.id
                    _state.update {
                        applySections(it, trimmed).copy(
                            isPreloadingNext = false,
                            error = null,
                            errorContext = null,
                        )
                    }
                    if (beforeChapter != _state.value.currentChapter?.id) {
                        persistCurrentProgress()
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (BuildConfig.DEBUG) Log.w(TAG, "Could not preload next chapter", error)
                _state.update {
                    it.copy(
                        isPreloadingNext = false,
                        error = error.asSourceException(),
                        errorContext = ReaderErrorContext.PRELOAD_NEXT,
                    )
                }
            }
        }
    }

    fun preloadPreviousChapter() {
        val current = _state.value
        if (current.isChapterLoading || current.isPreloadingPrevious) return
        val currentIndex = current.chapters.indexOfFirst { it.id == current.currentChapter?.id }
        if (currentIndex <= 0) return
        val previous = current.chapters[currentIndex - 1]
        if (current.sections.any { it.chapter.id == previous.id }) return
        previousPreloadJob?.cancel()
        _state.update { it.copy(isPreloadingPrevious = true) }
        previousPreloadJob = viewModelScope.launch {
            try {
                val loaded = loadChapter(previous)
                preloadMutex.withLock {
                    val now = _state.value
                    val anchorIndex = now.chapters.indexOfFirst { it.id == now.currentChapter?.id }
                    val loadedIndex = now.chapters.indexOfFirst { it.id == previous.id }
                    if (
                        anchorIndex < 0 ||
                        loadedIndex != anchorIndex - 1 ||
                        now.sections.any { it.chapter.id == previous.id }
                    ) {
                        _state.update { it.copy(isPreloadingPrevious = false) }
                        return@withLock
                    }
                    val merged = (listOf(loaded) + now.sections).sortedBy { section ->
                        now.chapters.indexOfFirst { it.id == section.chapter.id }
                    }
                    val trimmed = trimSections(
                        merged,
                        now.currentChapter?.id ?: loaded.chapter.id,
                        towardEnd = false,
                    )
                    val beforeChapter = now.currentChapter?.id
                    _state.update {
                        applySections(it, trimmed).copy(
                            isPreloadingPrevious = false,
                            error = null,
                            errorContext = null,
                        )
                    }
                    if (beforeChapter != _state.value.currentChapter?.id) {
                        persistCurrentProgress()
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (BuildConfig.DEBUG) Log.w(TAG, "Could not preload previous chapter", error)
                _state.update {
                    it.copy(
                        isPreloadingPrevious = false,
                        error = error.asSourceException(),
                        errorContext = ReaderErrorContext.PRELOAD_PREVIOUS,
                    )
                }
            }
        }
    }

    fun dismissError() {
        _state.update { it.copy(error = null, errorContext = null) }
    }

    /**
     * Re-fetches page URLs for the current chapter. MangaDex@Home URLs expire, so recreating only
     * the image request is not enough when a page token has gone stale.
     */
    fun refreshPages() {
        val current = _state.value
        val chapter = current.currentChapter ?: return
        if (current.isChapterLoading || current.isRefreshingPages) return
        // Use the same generation counter and job slot as a chapter switch so a late page refresh
        // can never overwrite a chapter the user has since opened.
        nextPreloadJob?.cancel()
        previousPreloadJob?.cancel()
        chapterJob?.cancel()
        pendingChapterId = null
        val requestId = ++chapterRequestId
        _state.update {
            it.copy(
                isRefreshingPages = true,
                isPreloadingNext = false,
                isPreloadingPrevious = false,
                chapterLoadTargetId = null,
                error = null,
                errorContext = null,
            )
        }
        chapterJob = viewModelScope.launch {
            try {
                val local = downloadRepository.localPages(sourceId, chapter.id)
                val pages = if (local.isNotEmpty()) {
                    local
                } else {
                    catalogRepository.pages(
                        chapterId = chapter.id,
                        sourceId = sourceId,
                        dataSaver = settingsRepository.current().reader.dataSaver,
                    )
                }
                if (pages.isEmpty()) throw SourceException.NotFound()
                if (requestId != chapterRequestId || _state.value.currentChapter?.id != chapter.id) {
                    return@launch
                }
                val current = _state.value
                val page = current.currentPage.coerceIn(0, pages.lastIndex)
                val sections = current.sections.map { section ->
                    if (section.chapter.id == chapter.id) {
                        section.copy(pages = pages, isLocal = local.isNotEmpty())
                    } else {
                        section
                    }
                }
                val entries = buildEntries(sections)
                val itemIndex = indexOfPage(entries, chapter.id, page)
                lastReportedKey = null
                _state.update {
                    it.copy(
                        pages = pages,
                        sections = sections,
                        entries = entries,
                        initialPage = itemIndex,
                        currentItemIndex = itemIndex,
                        currentPage = page,
                        isRefreshingPages = false,
                        isLocal = local.isNotEmpty(),
                        error = null,
                        errorContext = null,
                        pageRefreshVersion = it.pageRefreshVersion + 1,
                        windowVersion = it.windowVersion + 1,
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (requestId != chapterRequestId) return@launch
                if (BuildConfig.DEBUG) Log.w(TAG, "Could not refresh reader pages", error)
                _state.update {
                    it.copy(
                        isRefreshingPages = false,
                        error = error.asSourceException(),
                        errorContext = ReaderErrorContext.PAGE_REFRESH,
                    )
                }
            }
        }
    }

    fun onEntryChanged(entryKey: String) {
        val current = _state.value
        val index = current.entries.indexOfFirst { it.key == entryKey }
        if (index < 0) return
        if (entryKey == lastReportedKey) return
        val entry = current.entries[index]
        if (entry !is ReaderEntry.Page) return
        lastReportedKey = entryKey
        val chapter = entry.chapter
        val pageIndex = entry.pageIndex
        val section = current.sections.firstOrNull { it.chapter.id == chapter.id }
        val chapterChanged = current.currentChapter?.id != chapter.id
        _state.update {
            it.copy(
                currentItemIndex = index,
                currentChapter = chapter,
                currentPage = pageIndex,
                pages = section?.pages ?: it.pages,
                chapterIndex = it.chapters.indexOfFirst { candidate -> candidate.id == chapter.id },
                isLocal = section?.isLocal ?: it.isLocal,
            )
        }
        if (chapterChanged) {
            initialChapterId = chapter.id
            savedStateHandle[KEY_CURRENT_CHAPTER] = chapter.id
        }
        saveCurrentProgress(entryKey)
    }

    fun onItemChanged(index: Int) {
        val current = _state.value
        val entry = current.entries.getOrNull(index) ?: return
        onEntryChanged(entry.key)
    }

    fun onPageChanged(index: Int) {
        val current = _state.value
        val chapter = current.currentChapter ?: return
        val entry = current.entries.firstOrNull { candidate ->
            candidate is ReaderEntry.Page &&
                candidate.chapter.id == chapter.id &&
                candidate.pageIndex == index
        } ?: return
        onEntryChanged(entry.key)
    }

    fun setMode(mode: ReaderMode) = updateReader { it.copy(mode = mode) }

    fun setDirection(direction: ReadingDirection) = updateReader { it.copy(direction = direction) }

    fun setBackground(background: ReaderBackground) = updateReader { it.copy(background = background) }

    fun setImageFit(fit: ImageFit) = updateReader { it.copy(imageFit = fit) }

    fun setDataSaver(enabled: Boolean) = updateReader { it.copy(dataSaver = enabled) }

    fun setPreloadPages(count: Int) = updateReader { it.copy(preloadPages = count.coerceIn(0, 4)) }

    private fun updateReader(transform: (ReaderSettings) -> ReaderSettings) {
        viewModelScope.launch {
            runCatching {
                val updated = transform(settingsRepository.current().reader)
                settingsRepository.setReaderSettings(updated)
            }
        }
    }

    private fun loadInitial() {
        catalogJob?.cancel()
        viewModelScope.launch {
            _state.update {
                it.copy(
                    isLoading = true,
                    error = null,
                    errorContext = null,
                    catalogFailed = false,
                    isLocalOnly = false,
                    isCatalogLoading = true,
                    chapterLoadTargetId = null,
                )
            }
            try {
                val localItem = downloadRepository.findDownload(sourceId, initialChapterId)
                val localPages = downloadRepository.localPages(sourceId, initialChapterId)
                if (localItem != null && localPages.isNotEmpty()) {
                    val localDownloads = downloadRepository.downloadsForManga(sourceId, mangaId)
                        .filter { it.state.name == "COMPLETED" }
                    val localChapters = localDownloads.map { item ->
                        Chapter(
                            sourceId = sourceId,
                            id = item.chapterId,
                            mangaId = item.mangaId,
                            title = item.chapterTitle,
                            number = item.chapterNumber,
                            pageCount = item.pageCount,
                        )
                    }.let { ChapterOrdering.sortedAscending(it) }
                    val chapter = localChapters.firstOrNull { it.id == initialChapterId }
                        ?: Chapter(
                            sourceId = sourceId,
                            id = initialChapterId,
                            mangaId = mangaId,
                            title = localItem.chapterTitle,
                            number = localItem.chapterNumber,
                            pageCount = localItem.pageCount,
                        )
                    val effectiveLocalChapters = localChapters.ifEmpty { listOf(chapter) }
                    val resume = readingRepository.resumePage(sourceId, initialChapterId)
                        .coerceIn(0, localPages.lastIndex)
                    val sections = listOf(LoadedChapter(chapter, localPages, isLocal = true))
                    val entries = buildEntries(sections)
                    val itemIndex = indexOfPage(entries, chapter.id, resume)
                    lastReportedKey = null
                    _state.update {
                        it.copy(
                            manga = Manga(
                                sourceId = sourceId,
                                id = mangaId,
                                title = localItem.mangaTitle,
                                coverUrl = localItem.coverUrl,
                            ),
                            chapters = effectiveLocalChapters,
                            currentChapter = chapter,
                            pages = localPages,
                            sections = sections,
                            entries = entries,
                            initialPage = itemIndex,
                            currentItemIndex = itemIndex,
                            currentPage = resume,
                            chapterIndex = effectiveLocalChapters.indexOfFirst { it.id == initialChapterId },
                            isLoading = false,
                            isLocal = true,
                            isLocalOnly = true,
                            catalogFailed = false,
                            isCatalogLoading = true,
                            error = null,
                            errorContext = null,
                            windowVersion = it.windowVersion + 1,
                        )
                    }
                    catalogJob = viewModelScope.launch {
                        try {
                            fetchAndApplyCatalog(
                                fallbackChapterId = initialChapterId,
                                localMode = true,
                            )
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (error: Exception) {
                            if (BuildConfig.DEBUG) Log.w(TAG, "Could not enrich local reader catalog", error)
                            _state.update {
                                it.copy(
                                    isCatalogLoading = false,
                                    catalogFailed = true,
                                    isLocalOnly = true,
                                )
                            }
                        }
                    }
                    return@launch
                }

                coroutineScope {
                    // Prioritize pages so the first image is not blocked by metadata requests.
                    val pagesDeferred = async {
                        catalogRepository.pages(
                            chapterId = initialChapterId,
                            sourceId = sourceId,
                            dataSaver = settingsRepository.current().reader.dataSaver,
                        )
                    }
                    val metadataJob = launch {
                        fetchAndApplyCatalog(
                            fallbackChapterId = initialChapterId,
                            localMode = false,
                        )
                    }
                    catalogJob = metadataJob
                    val pages = pagesDeferred.await()
                    if (pages.isEmpty()) throw SourceException.NotFound()
                    val resume = readingRepository.resumePage(sourceId, initialChapterId)
                        .coerceIn(0, pages.lastIndex)
                    lastReportedKey = null
                    // Clear before exposing the reader: a chapter change triggered after the first
                    // screen must own pendingChapterId, not lose it to the initial load.
                    pendingChapterId = null
                    _state.update { current ->
                        val fallbackChapter = current.chapters.firstOrNull { it.id == initialChapterId }
                            ?: Chapter(
                                sourceId = sourceId,
                                id = initialChapterId,
                                mangaId = mangaId,
                                title = localItem?.chapterTitle ?: "当前章节",
                                pageCount = pages.size,
                            )
                        val baseChapters = current.chapters.ifEmpty { listOf(fallbackChapter) }
                        val chapters = if (baseChapters.any { it.id == fallbackChapter.id }) {
                            baseChapters
                        } else {
                            ChapterOrdering.dedupeAndSort(baseChapters + fallbackChapter)
                        }
                        val chapter = chapters.firstOrNull { it.id == initialChapterId } ?: fallbackChapter
                        val sections = listOf(LoadedChapter(chapter, pages, isLocal = false))
                        val entries = buildEntries(sections)
                        val itemIndex = indexOfPage(entries, chapter.id, resume)
                        current.copy(
                            manga = current.manga ?: Manga(
                                sourceId = sourceId,
                                id = mangaId,
                                title = localItem?.mangaTitle ?: "阅读",
                                coverUrl = localItem?.coverUrl,
                            ),
                            chapters = chapters,
                            currentChapter = chapter,
                            pages = pages,
                            sections = sections,
                            entries = entries,
                            initialPage = itemIndex,
                            currentItemIndex = itemIndex,
                            currentPage = resume,
                            chapterIndex = chapters.indexOfFirst { c -> c.id == chapter.id },
                            isLoading = false,
                            isChapterLoading = false,
                            chapterLoadTargetId = null,
                            isLocal = false,
                            error = null,
                            errorContext = null,
                            windowVersion = current.windowVersion + 1,
                        )
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (BuildConfig.DEBUG) Log.w(TAG, "Could not load initial reader state", error)
                _state.update {
                    it.copy(
                        isLoading = false,
                        isChapterLoading = false,
                        isCatalogLoading = false,
                        error = error.asSourceException(),
                        errorContext = ReaderErrorContext.INITIAL,
                    )
                }
            }
        }
    }

    private suspend fun fetchAndApplyCatalog(
        fallbackChapterId: String,
        localMode: Boolean,
    ) = coroutineScope {
        val mangaDeferred = async {
            runCatchingSource { catalogRepository.manga(mangaId = mangaId, sourceId = sourceId) }
        }
        val chaptersDeferred = async {
            runCatchingSource { loadAllChapters() }
        }
        val mangaResult = mangaDeferred.await()
        val chaptersResult = chaptersDeferred.await()
        if (BuildConfig.DEBUG) {
            chaptersResult.exceptionOrNull()?.let { Log.w(TAG, "Could not load reader chapters", it) }
        }
        _state.update { current ->
            applyCatalogResult(
                current = current,
                mangaResult = mangaResult,
                chaptersResult = chaptersResult,
                fallbackChapterId = fallbackChapterId,
                localMode = localMode,
            )
        }
    }

    private suspend fun <T> runCatchingSource(block: suspend () -> T): Result<T> =
        try {
            Result.success(block())
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(error)
        }

    private fun applyCatalogResult(
        current: ReaderUiState,
        mangaResult: Result<Manga>,
        chaptersResult: Result<List<Chapter>>,
        fallbackChapterId: String,
        localMode: Boolean,
    ): ReaderUiState {
        val onlineManga = mangaResult.getOrNull()
        val onlineChapters = chaptersResult.getOrNull()?.let { sortChapters(it) }
        val usableOnline = onlineChapters?.takeIf { it.isNotEmpty() }
        val chaptersFailed = chaptersResult.isFailure
        val activeId = current.currentChapter?.id ?: fallbackChapterId
        val currentChapter = current.currentChapter
        val merged = when {
            usableOnline != null -> {
                if (currentChapter != null && usableOnline.none { it.id == currentChapter.id }) {
                    usableOnline + currentChapter
                } else {
                    usableOnline
                }
            }
            current.chapters.isNotEmpty() -> current.chapters
            currentChapter != null -> listOf(currentChapter)
            else -> emptyList()
        }
        val sorted = if (merged.isEmpty()) emptyList() else ChapterOrdering.dedupeAndSort(merged)
        val index = sorted.indexOfFirst { it.id == activeId }
        val localOnly = when {
            chaptersFailed -> current.isLocalOnly || localMode
            usableOnline == null -> current.isLocalOnly || localMode
            else -> false
        }
        return current.copy(
            manga = onlineManga ?: current.manga,
            chapters = if (sorted.isNotEmpty()) sorted else current.chapters,
            chapterIndex = if (index >= 0) index else current.chapterIndex,
            catalogFailed = chaptersFailed,
            isLocalOnly = localOnly,
            isCatalogLoading = false,
        )
    }

    private suspend fun loadChapter(chapter: Chapter): LoadedChapter {
        val local = downloadRepository.localPages(sourceId, chapter.id)
        val pages = if (local.isNotEmpty()) {
            local
        } else {
            catalogRepository.pages(
                chapterId = chapter.id,
                sourceId = sourceId,
                dataSaver = settingsRepository.current().reader.dataSaver,
            )
        }
        if (pages.isEmpty()) throw SourceException.NotFound()
        return LoadedChapter(chapter = chapter, pages = pages, isLocal = local.isNotEmpty())
    }

    private fun buildEntries(sections: List<LoadedChapter>): List<ReaderEntry> = buildList {
        sections.forEachIndexed { index, section ->
            if (index > 0) add(ReaderEntry.Divider(section.chapter))
            section.pages.forEachIndexed { pageIndex, page ->
                add(ReaderEntry.Page(section.chapter, page, pageIndex))
            }
        }
    }

    private fun findPageIndex(
        entries: List<ReaderEntry>,
        chapterId: String,
        pageIndex: Int,
    ): Int = entries.indexOfFirst { entry ->
        entry is ReaderEntry.Page &&
            entry.chapter.id == chapterId &&
            entry.pageIndex == pageIndex
    }

    private fun indexOfPage(
        entries: List<ReaderEntry>,
        chapterId: String,
        pageIndex: Int,
    ): Int = findPageIndex(entries, chapterId, pageIndex).coerceAtLeast(0)

    private fun applySections(
        base: ReaderUiState,
        sections: List<LoadedChapter>,
    ): ReaderUiState {
        val entries = buildEntries(sections)
        if (entries.isEmpty()) {
            return base.copy(sections = sections, entries = entries)
        }
        val chapterId = base.currentChapter?.id
        var itemIndex = chapterId?.let { findPageIndex(entries, it, base.currentPage) } ?: -1
        var anchorLost = false
        if (itemIndex < 0 && chapterId != null) {
            itemIndex = nearestPageIndex(entries, chapterId, base.currentPage)
            anchorLost = itemIndex >= 0
        }
        if (itemIndex < 0) {
            itemIndex = entries.indexOfFirst { it is ReaderEntry.Page }
                .takeIf { it >= 0 }
                ?: entries.lastIndex
            anchorLost = true
        }
        val entry = entries[itemIndex]
        val chapter = entry.chapter
        val pageIndex = (entry as? ReaderEntry.Page)?.pageIndex ?: 0
        val section = sections.firstOrNull { it.chapter.id == chapter.id }
        return base.copy(
            sections = sections,
            entries = entries,
            currentItemIndex = itemIndex,
            initialPage = itemIndex,
            currentChapter = chapter,
            currentPage = pageIndex,
            pages = section?.pages ?: base.pages,
            chapterIndex = base.chapters.indexOfFirst { it.id == chapter.id },
            isLocal = section?.isLocal ?: base.isLocal,
            windowVersion = base.windowVersion + if (anchorLost) 1 else 0,
        )
    }

    private fun nearestPageIndex(
        entries: List<ReaderEntry>,
        chapterId: String,
        pageIndex: Int,
    ): Int {
        return entries.withIndex()
            .filter { it.value is ReaderEntry.Page && it.value.chapter.id == chapterId }
            .minByOrNull { item ->
                abs((item.value as ReaderEntry.Page).pageIndex - pageIndex)
            }
            ?.index ?: -1
    }

    private fun persistCurrentProgress() {
        val current = _state.value
        val entry = current.entries.getOrNull(current.currentItemIndex) ?: return
        saveCurrentProgress(entry.key)
    }

    private fun saveCurrentProgress(entryKey: String) {
        val current = _state.value
        val entry = current.entries.firstOrNull { it.key == entryKey } ?: return
        val manga = current.manga ?: return
        val chapter = entry.chapter
        val page = (entry as? ReaderEntry.Page)?.pageIndex ?: 0
        val section = current.sections.firstOrNull { it.chapter.id == chapter.id } ?: return
        val pageCount = section.pages.size
        if (pageCount <= 0) return
        viewModelScope.launch {
            runCatching {
                saveMutex.withLock {
                    val now = _state.value
                    if (now.entries.getOrNull(now.currentItemIndex)?.key != entryKey) {
                        return@withLock
                    }
                    readingRepository.saveProgress(
                        manga = manga,
                        chapter = chapter,
                        pageIndex = page,
                        pageCount = pageCount,
                    )
                }
            }
        }
    }

    private fun trimSections(
        sections: List<LoadedChapter>,
        currentChapterId: String,
        towardEnd: Boolean,
    ): List<LoadedChapter> {
        if (sections.size <= 1) return sections
        val current = sections.indexOfFirst { it.chapter.id == currentChapterId }
        if (current < 0) return sections
        var result = if (sections.size <= MAX_LOADED_CHAPTERS) {
            sections
        } else if (towardEnd) {
            val tail = sections.takeLast(MAX_LOADED_CHAPTERS)
            if (tail.any { it.chapter.id == currentChapterId }) {
                tail
            } else {
                sections.subList(
                    current,
                    (current + MAX_LOADED_CHAPTERS).coerceAtMost(sections.size),
                )
            }
        } else {
            val head = sections.take(MAX_LOADED_CHAPTERS)
            if (head.any { it.chapter.id == currentChapterId }) {
                head
            } else {
                sections.subList(
                    (current - MAX_LOADED_CHAPTERS + 1).coerceAtLeast(0),
                    current + 1,
                )
            }
        }
        while (
            result.size > 1 &&
            result.sumOf { it.pages.size } > MAX_LOADED_PAGES
        ) {
            val firstIsCurrent = result.first().chapter.id == currentChapterId
            val lastIsCurrent = result.last().chapter.id == currentChapterId
            result = when {
                !firstIsCurrent -> result.drop(1)
                !lastIsCurrent -> result.dropLast(1)
                else -> break
            }
        }
        return result
    }

    private suspend fun loadAllChapters(): List<Chapter> {
        val raw = mutableListOf<Chapter>()
        var offset = 0
        var hasMore = true
        var pagesFetched = 0
        while (hasMore && pagesFetched < MAX_CHAPTER_PAGES) {
            val page = catalogRepository.chapters(
                mangaId = mangaId,
                sourceId = sourceId,
                offset = offset,
                limit = 100,
            )
            raw += page.items
            offset += page.items.size
            hasMore = page.hasMore && page.items.isNotEmpty()
            pagesFetched++
        }
        return dedupeChapters(raw)
    }

    private companion object {
        const val TAG = "ReaderViewModel"
        const val KEY_CURRENT_CHAPTER = "reader_current_chapter"
        const val MAX_CHAPTER_PAGES = 50
        const val MAX_LOADED_CHAPTERS = 3
        const val MAX_LOADED_PAGES = 600
    }

    private fun dedupeChapters(chapters: List<Chapter>): List<Chapter> =
        ChapterOrdering.dedupeAndSort(chapters)

    private fun sortChapters(chapters: List<Chapter>): List<Chapter> =
        ChapterOrdering.sortedAscending(chapters)
}
