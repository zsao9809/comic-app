package com.baimiao.reader.ui.screens.details

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.baimiao.reader.core.model.asSourceException
import com.baimiao.reader.core.model.Chapter
import com.baimiao.reader.core.model.ChapterOrdering
import com.baimiao.reader.core.model.ChapterReadState
import com.baimiao.reader.core.model.DownloadItem
import com.baimiao.reader.core.model.DownloadStatus
import com.baimiao.reader.core.model.HistoryItem
import com.baimiao.reader.core.model.Manga
import com.baimiao.reader.core.model.SourceException
import com.baimiao.reader.data.repository.CatalogRepository
import com.baimiao.reader.data.repository.DownloadRepository
import com.baimiao.reader.data.repository.LibraryRepository
import com.baimiao.reader.data.repository.ReadingRepository
import com.baimiao.reader.data.preferences.SettingsRepository
import com.baimiao.reader.data.source.SourceRegistry
import com.baimiao.reader.data.source.dongman.DongmanSource
import com.baimiao.reader.ui.navigation.Destinations
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class DetailsUiState(
    val sourceId: String = "",
    val mangaId: String = "",
    val manga: Manga? = null,
    val chapters: List<Chapter> = emptyList(),
    val readStates: Map<String, ChapterReadState> = emptyMap(),
    val downloads: Map<String, DownloadItem> = emptyMap(),
    val history: HistoryItem? = null,
    val continueChapter: Chapter? = null,
    val continuePage: Int = 0,
    val isFollowed: Boolean = false,
    val historyLoaded: Boolean = false,
    val detailsLoading: Boolean = true,
    val chaptersLoading: Boolean = true,
    val isLoadingMoreChapters: Boolean = false,
    val hasMoreChapters: Boolean = false,
    val chapterPage: Int = 0,
    val chapterPageSize: Int = 7,
    val totalChapters: Int? = null,
    val sourceName: String = "MangaDex",
    val supportsDownload: Boolean = true,
    val supportsAuthorSearch: Boolean = true,
    val supportsTagSearch: Boolean = true,
    val detailsError: SourceException? = null,
    val chaptersError: SourceException? = null,
    val message: String? = null,
) {
    val readCount: Int get() = readStates.values.count { it.completed }
    val chaptersCount: Int get() = chapters.size
    val chapterPageCount: Int
        get() = ((chapters.size + chapterPageSize - 1) / chapterPageSize).coerceAtLeast(1)
    val pagedChapters: List<Chapter>
        get() {
            val page = chapterPage.coerceIn(0, chapterPageCount - 1)
            return chapters.drop(page * chapterPageSize).take(chapterPageSize)
        }
}

class DetailsViewModel(
    savedStateHandle: SavedStateHandle,
    private val catalogRepository: CatalogRepository,
    private val libraryRepository: LibraryRepository,
    private val readingRepository: ReadingRepository,
    private val downloadRepository: DownloadRepository? = null,
    private val settingsRepository: SettingsRepository,
    sources: SourceRegistry,
) : ViewModel() {
    private val sourceId: String = savedStateHandle[Destinations.ARG_SOURCE_ID]
        ?: error("Missing sourceId")
    private val mangaId: String = savedStateHandle[Destinations.ARG_MANGA_ID]
        ?: error("Missing mangaId")
    private val sourceName = runCatching { sources.get(sourceId).name }.getOrDefault("内容源")
    private val supportsDownload =
        runCatching { sources.get(sourceId).supportsDownload }.getOrDefault(true)
    private val supportsAuthorSearch =
        runCatching { sources.get(sourceId).supportsAuthorSearch }.getOrDefault(true)
    private val supportsTagSearch =
        runCatching { sources.get(sourceId).supportsTagSearch }.getOrDefault(true)

    private val _state = MutableStateFlow(
        DetailsUiState(
            sourceId = sourceId,
            mangaId = mangaId,
            sourceName = sourceName,
            supportsDownload = supportsDownload,
            supportsAuthorSearch = supportsAuthorSearch,
            supportsTagSearch = supportsTagSearch,
        ),
    )
    val state: StateFlow<DetailsUiState> = _state.asStateFlow()

    private var loadedRawChapterOffset = 0
    private var loadedRawChapters: List<Chapter> = emptyList()
    private var autoLoadJob: kotlinx.coroutines.Job? = null
    private var autoLoadGeneration = 0

    init {
        libraryRepository.observeIsFollowed(sourceId, mangaId)
            .onEach { followed -> _state.update { it.copy(isFollowed = followed) } }
            .launchIn(viewModelScope)

        readingRepository.observeChapterStates(sourceId, mangaId)
            .onEach { progress ->
                _state.update { current ->
                    val map = progress.associateBy { it.chapterId }
                    val withStates = current.copy(readStates = map)
                    val continueChapter = resolveContinueChapter(withStates, current.history, map)
                    withStates.copy(
                        continueChapter = continueChapter,
                        continuePage = resolveContinuePage(current.history, continueChapter, map),
                    )
                }
            }
            .launchIn(viewModelScope)

        readingRepository.observeHistoryForManga(sourceId, mangaId)
            .onEach { history ->
                _state.update { current ->
                    val withHistory = current.copy(history = history, historyLoaded = true)
                    val continueChapter = resolveContinueChapter(withHistory, history, current.readStates)
                    withHistory.copy(
                        continueChapter = continueChapter,
                        continuePage = resolveContinuePage(history, continueChapter, current.readStates),
                    )
                }
            }
            .launchIn(viewModelScope)

        downloadRepository?.observeForManga(sourceId, mangaId)
            ?.onEach { items ->
                _state.update { it.copy(downloads = items.associateBy { item -> item.chapterId }) }
            }
            ?.launchIn(viewModelScope)

        settingsRepository.settings
            .onEach { settings ->
                _state.update { current ->
                    val size = settings.chapterPageSize.coerceIn(5, 20)
                    val pageCount = pageCountFor(current.chapters, size)
                    current.copy(
                        chapterPageSize = size,
                        chapterPage = current.chapterPage.coerceIn(0, pageCount - 1),
                    )
                }
            }
            .launchIn(viewModelScope)

        load(refresh = false)
    }

    fun retryDetails() {
        invalidateDongmanCache()
        load(refresh = false)
    }

    fun retryChapters() {
        invalidateDongmanCache()
        val current = _state.value
        when {
            current.chapters.isEmpty() -> loadChapters(reset = true)
            current.chaptersError != null && current.hasMoreChapters -> autoLoadAllChapters()
            current.chaptersError != null -> loadChapters(reset = true)
            else -> loadChapters(reset = false)
        }
    }

    fun retry() {
        if (_state.value.manga == null) retryDetails() else retryChapters()
    }

    private fun load(refresh: Boolean) {
        cancelAutoLoadChapters()
        viewModelScope.launch {
            _state.update {
                it.copy(
                    detailsLoading = it.manga == null,
                    chaptersLoading = it.chapters.isEmpty(),
                    detailsError = null,
                    chaptersError = null,
                )
            }
            try {
                val (manga, chapterPage) = coroutineScope {
                    val mangaDeferred = async {
                        catalogRepository.manga(mangaId = mangaId, sourceId = sourceId)
                    }
                    val chaptersDeferred = async {
                        catalogRepository.chapters(
                            mangaId = mangaId,
                            sourceId = sourceId,
                            offset = 0,
                            limit = 100,
                        )
                    }
                    mangaDeferred.await() to chaptersDeferred.await()
                }
                _state.update { it.copy(manga = manga, detailsLoading = false) }
                loadedRawChapterOffset = chapterPage.items.size
                loadedRawChapters = ChapterOrdering.dedupe(chapterPage.items)
                _state.update { current ->
                    val shown = ChapterOrdering.sorted(loadedRawChapters, descending = true)
                    val next = current.copy(
                        manga = manga,
                        chapters = shown,
                        chapterPage = current.chapterPage.coerceIn(0, pageCountFor(shown, current.chapterPageSize) - 1),
                        chaptersLoading = false,
                        hasMoreChapters = chapterPage.hasMore,
                        totalChapters = chapterPage.total,
                        chaptersError = null,
                    )
                    val continueChapter = resolveContinueChapter(next, current.history, current.readStates)
                    next.copy(
                        continueChapter = continueChapter,
                        continuePage = resolveContinuePage(current.history, continueChapter, current.readStates),
                    )
                }
                if (chapterPage.hasMore) autoLoadAllChapters()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                val mapped = error.asSourceException()
                _state.update {
                    it.copy(
                        detailsLoading = false,
                        chaptersLoading = false,
                        detailsError = if (it.manga == null) mapped else null,
                        chaptersError = if (it.chapters.isEmpty()) mapped else null,
                    )
                }
            }
        }
    }

    private fun loadChapters(reset: Boolean) {
        if (reset) {
            cancelAutoLoadChapters()
            _state.update { it.copy(isLoadingMoreChapters = false) }
        }
        if (_state.value.isLoadingMoreChapters) return
        _state.update {
            it.copy(
                isLoadingMoreChapters = true,
                chaptersLoading = it.chapters.isEmpty(),
                chaptersError = null,
            )
        }
        viewModelScope.launch {
            try {
                val page = catalogRepository.chapters(
                    mangaId = mangaId,
                    sourceId = sourceId,
                    offset = if (reset) 0 else loadedRawChapterOffset,
                    limit = 100,
                )
                loadedRawChapterOffset = if (reset) {
                    page.items.size
                } else {
                    loadedRawChapterOffset + page.items.size
                }
                val raw = if (reset) page.items else loadedRawChapters + page.items
                loadedRawChapters = ChapterOrdering.dedupe(raw)
                _state.update { current ->
                    val shown = ChapterOrdering.sorted(loadedRawChapters, descending = true)
                    val next = current.copy(
                        chapters = shown,
                        chapterPage = current.chapterPage.coerceIn(0, pageCountFor(shown, current.chapterPageSize) - 1),
                        chaptersLoading = false,
                        isLoadingMoreChapters = false,
                        hasMoreChapters = page.hasMore,
                        totalChapters = page.total ?: current.totalChapters,
                        chaptersError = null,
                    )
                    val continueChapter = resolveContinueChapter(next, current.history, current.readStates)
                    next.copy(
                        continueChapter = continueChapter,
                        continuePage = resolveContinuePage(current.history, continueChapter, current.readStates),
                    )
                }
                if (page.hasMore) autoLoadAllChapters()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _state.update {
                    it.copy(
                        isLoadingMoreChapters = false,
                        chaptersLoading = false,
                        chaptersError = error.asSourceException(),
                    )
                }
            }
        }
    }

    fun loadMoreChapters() {
        val current = _state.value
        if (current.chaptersError != null && current.hasMoreChapters) {
            autoLoadAllChapters()
        } else {
            loadChapters(reset = false)
        }
    }

    private fun cancelAutoLoadChapters() {
        autoLoadGeneration++
        autoLoadJob?.cancel()
        autoLoadJob = null
    }

    private fun autoLoadAllChapters() {
        cancelAutoLoadChapters()
        val generation = autoLoadGeneration
        _state.update { it.copy(isLoadingMoreChapters = true) }
        autoLoadJob = viewModelScope.launch {
            try {
                var attempts = 0
                while (_state.value.hasMoreChapters && attempts < MAX_AUTO_CHAPTER_PAGES) {
                    val offset = loadedRawChapterOffset
                    val page = catalogRepository.chapters(
                        mangaId = mangaId,
                        sourceId = sourceId,
                        offset = offset,
                        limit = 100,
                    )
                    if (page.items.isEmpty()) {
                        _state.update { it.copy(hasMoreChapters = false) }
                        break
                    }
                    loadedRawChapterOffset = offset + page.items.size
                    loadedRawChapters = ChapterOrdering.dedupe(loadedRawChapters + page.items)
                    _state.update { current ->
                        val shown = ChapterOrdering.sorted(loadedRawChapters, descending = true)
                        val next = current.copy(
                            chapters = shown,
                            chapterPage = current.chapterPage.coerceIn(0, pageCountFor(shown, current.chapterPageSize) - 1),
                            hasMoreChapters = page.hasMore,
                            totalChapters = page.total ?: current.totalChapters,
                            chaptersError = null,
                        )
                        val continueChapter = resolveContinueChapter(next, current.history, current.readStates)
                        next.copy(
                            continueChapter = continueChapter,
                            continuePage = resolveContinuePage(current.history, continueChapter, current.readStates),
                        )
                    }
                    if (!page.hasMore) break
                    attempts++
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _state.update { it.copy(chaptersError = error.asSourceException()) }
            } finally {
                if (generation == autoLoadGeneration) {
                    _state.update { it.copy(isLoadingMoreChapters = false) }
                }
            }
        }
    }

    fun setChapterPage(page: Int) {
        _state.update {
            it.copy(chapterPage = page.coerceIn(0, it.chapterPageCount - 1))
        }
    }

    fun setChapterPageSize(count: Int) {
        val size = count.coerceIn(5, 20)
        _state.update { current ->
            val pageCount = pageCountFor(current.chapters, size)
            current.copy(
                chapterPageSize = size,
                chapterPage = current.chapterPage.coerceIn(0, pageCount - 1),
            )
        }
        viewModelScope.launch {
            settingsRepository.setChapterPageSize(size)
        }
    }

    fun firstChapterPage() = setChapterPage(0)

    fun lastChapterPage() = setChapterPage(_state.value.chapterPageCount - 1)

    fun nextChapterPage() = setChapterPage(_state.value.chapterPage + 1)

    fun previousChapterPage() = setChapterPage(_state.value.chapterPage - 1)

    fun toggleFollow() {
        val manga = _state.value.manga ?: return
        viewModelScope.launch {
            val nowFollowed = libraryRepository.toggle(manga)
            _state.update {
                it.copy(message = if (nowFollowed) "已加入书架" else "已从书架移除")
            }
        }
    }

    fun downloadChapter(chapter: Chapter) {
        if (!_state.value.supportsDownload) {
            _state.update { it.copy(message = "该内容源暂不支持下载") }
            return
        }
        val manga = _state.value.manga ?: return
        val downloads = downloadRepository ?: return
        viewModelScope.launch {
            val existing = _state.value.downloads[chapter.id]
            if (existing?.state == DownloadStatus.COMPLETED) {
                _state.update { it.copy(message = "这一话已经下载好了") }
                return@launch
            }
            runCatching { downloads.enqueue(manga, chapter) }
                .onSuccess { item ->
                    val message = if (item.state == DownloadStatus.FAILED) {
                        item.error ?: "暂时无法下载，请稍后重试"
                    } else {
                        "已加入下载队列"
                    }
                    _state.update { it.copy(message = message) }
                }
                .onFailure { _state.update { it.copy(message = "暂时无法下载，请稍后重试") } }
        }
    }

    fun markChapterRead(chapter: Chapter) {
        val manga = _state.value.manga ?: return
        viewModelScope.launch {
            readingRepository.markCompleted(manga, chapter)
            _state.update { it.copy(message = "已标记为读过") }
        }
    }

    fun clearMessage() {
        _state.update { it.copy(message = null) }
    }

    private fun resolveContinueChapter(
        current: DetailsUiState,
        history: HistoryItem?,
        readStates: Map<String, ChapterReadState>,
    ): Chapter? {
        if (history == null && !current.historyLoaded) return null
        if (history != null) {
            val loaded = current.chapters.firstOrNull { it.id == history.chapter.id }
            val historyChapter = loaded ?: Chapter(
                sourceId = history.manga.sourceId,
                id = history.chapter.id,
                mangaId = history.manga.id,
                title = history.chapter.displayTitle,
                number = history.chapter.number,
                pageCount = history.chapter.pageCount,
                language = "zh",
            )
            if (readStates[history.chapter.id]?.completed != true) return historyChapter
            val ascending = ChapterOrdering.sortedAscending(current.chapters)
            val historyIndex = ascending.indexOfFirst { it.id == history.chapter.id }
            if (historyIndex >= 0) {
                val nextUnread = ascending
                    .drop(historyIndex + 1)
                    .firstOrNull { readStates[it.id]?.completed != true }
                if (nextUnread != null) return nextUnread
            }
            return historyChapter
        }
        val ascending = ChapterOrdering.sortedAscending(current.chapters)
        // If history was hidden while progress was kept, continue at the most recently read
        // unfinished chapter so the library/details entry points agree.
        val latestInProgress = readStates.values
            .filter { !it.completed }
            .maxByOrNull { it.updatedAt }
            ?.let { state -> ascending.firstOrNull { it.id == state.chapterId } }
        if (latestInProgress != null) return latestInProgress
        return ascending.firstOrNull { readStates[it.id]?.completed != true } ?: ascending.firstOrNull()
    }

    private fun resolveContinuePage(
        history: HistoryItem?,
        continueChapter: Chapter?,
        readStates: Map<String, ChapterReadState>,
    ): Int {
        if (continueChapter == null) return 0
        if (history == null) {
            val state = readStates[continueChapter.id] ?: return 0
            return if (state.completed) 0 else state.pageIndex.coerceAtLeast(0)
        }
        if (continueChapter.id != history.chapter.id) return 0
        if (readStates[history.chapter.id]?.completed == true) return 0
        return history.pageIndex.coerceAtLeast(0)
    }

    private fun invalidateDongmanCache() {
        catalogRepository.availableSources
            .filterIsInstance<DongmanSource>()
            .forEach { it.clearMangaCache(mangaId) }
    }

    private fun pageCountFor(chapters: List<Chapter>, pageSize: Int): Int =
        ((chapters.size + pageSize - 1) / pageSize).coerceAtLeast(1)

    private companion object {
        const val MAX_AUTO_CHAPTER_PAGES = 50
    }
}
