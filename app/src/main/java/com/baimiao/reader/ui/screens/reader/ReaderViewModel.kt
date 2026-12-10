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
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class ReaderUiState(
    val manga: Manga? = null,
    val chapters: List<Chapter> = emptyList(),
    val currentChapter: Chapter? = null,
    val pages: List<ComicPage> = emptyList(),
    val initialPage: Int = 0,
    val currentPage: Int = 0,
    val chapterIndex: Int = -1,
    val isLoading: Boolean = true,
    val isChapterLoading: Boolean = false,
    val isRefreshingPages: Boolean = false,
    val isLocal: Boolean = false,
    val error: SourceException? = null,
    val readerSettings: ReaderSettings = ReaderSettings(),
) {
    val hasNextChapter: Boolean get() = chapterIndex in 0 until chapters.lastIndex
    val hasPreviousChapter: Boolean get() = chapterIndex > 0
    val totalPages: Int get() = pages.size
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
    private var lastRequestedPage: Int = -1
    private var pendingChapterId: String? = null
    private var chapterJob: Job? = null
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
        val chapterToLoad = when {
            target != null -> target
            current.pages.isNotEmpty() -> current.currentChapter?.id ?: initialChapterId
            else -> initialChapterId
        }
        // If the failed request is still unwinding, let it finish before starting its replacement.
        // Otherwise a late cancellation/error write can race the fresh request and leave the reader
        // stuck on the old error.
        viewModelScope.launch {
            chapterJob?.cancelAndJoin()
            if (current.pages.isEmpty()) {
                loadInitial()
            } else {
                openChapter(chapterToLoad, force = true)
            }
        }
    }

    fun openChapter(
        chapterId: String,
        startAtEnd: Boolean = false,
        force: Boolean = false,
    ) {
        if (!force && chapterId == _state.value.currentChapter?.id && _state.value.pages.isNotEmpty()) return
        chapterJob?.cancel()
        val requestId = ++chapterRequestId
        pendingChapterId = chapterId
        chapterJob = viewModelScope.launch {
            _state.update {
                it.copy(isChapterLoading = true, isRefreshingPages = false, error = null)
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
                lastRequestedPage = -1
                _state.update {
                    it.copy(
                        currentChapter = chapter,
                        pages = pages,
                        initialPage = resume,
                        currentPage = resume,
                        chapterIndex = it.chapters.indexOfFirst { candidate -> candidate.id == chapterId },
                        isChapterLoading = false,
                        isLocal = local.isNotEmpty(),
                        error = null,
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
                        error = error.asSourceException(),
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

    fun dismissError() {
        _state.update { it.copy(error = null) }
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
        chapterJob?.cancel()
        val requestId = ++chapterRequestId
        _state.update { it.copy(isRefreshingPages = true, error = null) }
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
                val page = _state.value.currentPage.coerceIn(0, pages.lastIndex)
                lastRequestedPage = -1
                _state.update {
                    it.copy(
                        pages = pages,
                        initialPage = page,
                        currentPage = page,
                        isRefreshingPages = false,
                        isLocal = local.isNotEmpty(),
                        error = null,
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
                    )
                }
            }
        }
    }

    fun onPageChanged(index: Int) {
        val current = _state.value
        if (current.pages.isEmpty()) return
        val safe = index.coerceIn(0, current.pages.lastIndex)
        if (safe == lastRequestedPage) return
        lastRequestedPage = safe
        _state.update { it.copy(currentPage = safe) }
        val manga = current.manga ?: return
        val chapter = current.currentChapter ?: return
        viewModelScope.launch {
            runCatching {
                saveMutex.withLock {
                    if (_state.value.currentPage != safe) return@withLock
                    readingRepository.saveProgress(
                        manga = manga,
                        chapter = chapter,
                        pageIndex = safe,
                        pageCount = current.pages.size,
                    )
                }
            }

        }
    }

    fun setMode(mode: ReaderMode) = updateReader { it.copy(mode = mode) }

    fun setDirection(direction: ReadingDirection) = updateReader { it.copy(direction = direction) }

    fun setBackground(background: ReaderBackground) = updateReader { it.copy(background = background) }

    fun setImageFit(fit: ImageFit) = updateReader { it.copy(imageFit = fit) }

    fun setDataSaver(enabled: Boolean) = updateReader { it.copy(dataSaver = enabled) }

    private fun updateReader(transform: (ReaderSettings) -> ReaderSettings) {
        viewModelScope.launch {
            runCatching {
                val updated = transform(settingsRepository.current().reader)
                settingsRepository.setReaderSettings(updated)
            }
        }
    }

    private fun loadInitial() {
        viewModelScope.launch {
            _state.update { it.copy(isLoading = true, error = null) }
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
                    lastRequestedPage = -1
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
                            initialPage = resume,
                            currentPage = resume,
                            chapterIndex = effectiveLocalChapters.indexOfFirst { it.id == initialChapterId },
                            isLoading = false,
                            isLocal = true,
                            error = null,
                        )
                    }
                    enrichCatalogAfterLocalOpen(initialChapterId)
                    return@launch
                }

                val mangaResult = runCatching {
                    catalogRepository.manga(mangaId = mangaId, sourceId = sourceId)
                }
                val chaptersResult = runCatching { loadAllChapters() }
                val manga = mangaResult.getOrNull() ?: Manga(
                    sourceId = sourceId,
                    id = mangaId,
                    title = localItem?.mangaTitle ?: "阅读",
                    coverUrl = localItem?.coverUrl,
                )
                val chapters = chaptersResult.getOrDefault(emptyList())
                val pages = catalogRepository.pages(
                    chapterId = initialChapterId,
                    sourceId = sourceId,
                    dataSaver = settingsRepository.current().reader.dataSaver,
                )
                if (pages.isEmpty()) throw SourceException.NotFound()
                val chapter = chapters.firstOrNull { it.id == initialChapterId }
                    ?: Chapter(
                        sourceId = sourceId,
                        id = initialChapterId,
                        mangaId = mangaId,
                        title = localItem?.chapterTitle ?: "当前章节",
                        pageCount = pages.size,
                    )
                val sorted = sortChapters(chapters)
                val effectiveChapters = sorted.ifEmpty { listOf(chapter) }
                val resume = readingRepository.resumePage(sourceId, initialChapterId)
                    .coerceIn(0, pages.lastIndex)
                lastRequestedPage = -1
                _state.update {
                    it.copy(
                        manga = manga,
                        chapters = effectiveChapters,
                        currentChapter = chapter,
                        pages = pages,
                        initialPage = resume,
                        currentPage = resume,
                        chapterIndex = effectiveChapters.indexOfFirst { c -> c.id == chapter.id },
                        isLoading = false,
                        isChapterLoading = false,
                        isLocal = false,
                        error = null,
                    )
                }
                pendingChapterId = null
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (BuildConfig.DEBUG) Log.w(TAG, "Could not load initial reader state", error)
                _state.update {
                    it.copy(
                        isLoading = false,
                        isChapterLoading = false,
                        error = error.asSourceException(),
                    )
                }
            }
        }
    }

    private suspend fun enrichCatalogAfterLocalOpen(currentChapterIdToKeep: String) {
        val onlineManga = try {
            catalogRepository.manga(mangaId = mangaId, sourceId = sourceId)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
        val onlineChapters = try {
            loadAllChapters()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            emptyList()
        }
        _state.update { current ->
            val activeId = current.currentChapter?.id ?: currentChapterIdToKeep
            if (onlineChapters.isEmpty()) {
                return@update if (onlineManga != null) current.copy(manga = onlineManga) else current
            }
            val currentChapter = current.currentChapter
            val merged = if (currentChapter != null && onlineChapters.none { it.id == currentChapter.id }) {
                onlineChapters + currentChapter
            } else {
                onlineChapters
            }
            val sorted = ChapterOrdering.dedupeAndSort(merged)
            val index = sorted.indexOfFirst { it.id == activeId }
            current.copy(
                manga = onlineManga ?: current.manga,
                chapters = if (index >= 0) sorted else current.chapters,
                chapterIndex = if (index >= 0) index else current.chapterIndex,
            )
        }
    }

    private suspend fun loadAllChapters(): List<Chapter> {
        val raw = mutableListOf<Chapter>()
        var offset = 0
        var hasMore = true
        var pagesFetched = 0
        while (hasMore && pagesFetched < 5) {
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
    }

    private fun dedupeChapters(chapters: List<Chapter>): List<Chapter> =
        ChapterOrdering.dedupeAndSort(chapters)

    private fun sortChapters(chapters: List<Chapter>): List<Chapter> =
        ChapterOrdering.sortedAscending(chapters)
}
