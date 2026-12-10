package com.baimiao.reader.ui.screens.details

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.baimiao.reader.core.model.Chapter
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
import com.baimiao.reader.ui.navigation.Destinations
import com.baimiao.reader.ui.screens.home.asSourceException
import java.math.BigDecimal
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
    val detailsLoading: Boolean = true,
    val chaptersLoading: Boolean = true,
    val isLoadingMoreChapters: Boolean = false,
    val hasMoreChapters: Boolean = false,
    val chaptersDescending: Boolean = true,
    val detailsError: SourceException? = null,
    val chaptersError: SourceException? = null,
    val message: String? = null,
) {
    val readCount: Int get() = readStates.values.count { it.completed }
    val chaptersCount: Int get() = chapters.size
}

class DetailsViewModel(
    savedStateHandle: SavedStateHandle,
    private val catalogRepository: CatalogRepository,
    private val libraryRepository: LibraryRepository,
    private val readingRepository: ReadingRepository,
    private val downloadRepository: DownloadRepository,
) : ViewModel() {
    private val sourceId: String = savedStateHandle[Destinations.ARG_SOURCE_ID]
        ?: error("Missing sourceId")
    private val mangaId: String = savedStateHandle[Destinations.ARG_MANGA_ID]
        ?: error("Missing mangaId")

    private val _state = MutableStateFlow(
        DetailsUiState(sourceId = sourceId, mangaId = mangaId),
    )
    val state: StateFlow<DetailsUiState> = _state.asStateFlow()

    private var loadedRawChapterOffset = 0

    init {
        libraryRepository.observeIsFollowed(sourceId, mangaId)
            .onEach { followed -> _state.update { it.copy(isFollowed = followed) } }
            .launchIn(viewModelScope)

        readingRepository.observeChapterStates(sourceId, mangaId)
            .onEach { progress ->
                _state.update { current ->
                    val map = progress.associateBy { it.chapterId }
                    current.copy(
                        readStates = map,
                        continueChapter = resolveContinueChapter(current, current.history, map),
                    )
                }
            }
            .launchIn(viewModelScope)

        readingRepository.observeHistoryForManga(sourceId, mangaId)
            .onEach { history ->
                _state.update { current ->
                    current.copy(
                        history = history,
                        continueChapter = resolveContinueChapter(current, history, current.readStates),
                        continuePage = history?.pageIndex ?: 0,
                    )
                }
            }
            .launchIn(viewModelScope)

        downloadRepository.observeForManga(sourceId, mangaId)
            .onEach { items ->
                _state.update { it.copy(downloads = items.associateBy { item -> item.chapterId }) }
            }
            .launchIn(viewModelScope)

        load(refresh = false)
    }

    fun retry() {
        if (_state.value.manga == null) load(refresh = false) else loadChapters(reset = true)
    }

    private fun load(refresh: Boolean) {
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
                val deduped = dedupe(chapterPage.items)
                _state.update { current ->
                    val sorted = sortChapters(deduped)
                    val shown = if (current.chaptersDescending) sorted.asReversed() else sorted
                    current.copy(
                        chapters = shown,
                        chaptersLoading = false,
                        hasMoreChapters = chapterPage.hasMore,
                        chaptersError = null,
                        continueChapter = resolveContinueChapter(
                            current.copy(manga = manga, chapters = shown),
                            current.history,
                            current.readStates,
                        ),
                    )
                }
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
        if (_state.value.isLoadingMoreChapters) return
        viewModelScope.launch {
            _state.update {
                it.copy(
                    isLoadingMoreChapters = true,
                    chaptersLoading = it.chapters.isEmpty(),
                    chaptersError = null,
                )
            }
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
                val merged = if (reset) page.items else _state.value.chapters + page.items
                val deduped = dedupe(merged)
                _state.update { current ->
                    val sorted = sortChapters(deduped)
                    val shown = if (current.chaptersDescending) sorted.asReversed() else sorted
                    current.copy(
                        chapters = shown,
                        chaptersLoading = false,
                        isLoadingMoreChapters = false,
                        hasMoreChapters = page.hasMore,
                        chaptersError = null,
                    )
                }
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

    fun loadMoreChapters() = loadChapters(reset = false)

    fun toggleSort() {
        _state.update { current ->
            current.copy(
                chaptersDescending = !current.chaptersDescending,
                chapters = current.chapters.reversed(),
            )
        }
    }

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
        val manga = _state.value.manga ?: return
        viewModelScope.launch {
            val existing = _state.value.downloads[chapter.id]
            if (existing?.state == DownloadStatus.COMPLETED) {
                _state.update { it.copy(message = "这一话已经下载好了") }
                return@launch
            }
            runCatching { downloadRepository.enqueue(manga, chapter) }
                .onSuccess { _state.update { it.copy(message = "已加入下载队列") } }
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
        if (history != null) {
            val loaded = current.chapters.firstOrNull { it.id == history.chapter.id }
            if (loaded != null) return loaded
            return Chapter(
                sourceId = history.manga.sourceId,
                id = history.chapter.id,
                mangaId = history.manga.id,
                title = history.chapter.displayTitle,
                number = history.chapter.number,
                pageCount = history.chapter.pageCount,
                language = "zh",
            )
        }
        val ascending = sortChapters(current.chapters)
        return ascending.firstOrNull { readStates[it.id]?.completed != true } ?: ascending.firstOrNull()
    }

    private fun dedupe(chapters: List<Chapter>): List<Chapter> {
        return chapters
            .groupBy { chapter ->
                val numberKey = chapter.number ?: chapter.title
                "${chapter.volume.orEmpty()}|$numberKey"
            }
            .map { (_, options) ->
                options.sortedWith(
                    compareByDescending<Chapter> { it.language == "zh" }
                        .thenByDescending { it.pageCount }
                        .thenByDescending { it.publishedAt ?: 0L },
                ).first()
            }
    }

    private fun sortChapters(chapters: List<Chapter>): List<Chapter> =
        chapters.sortedWith { first, second ->
            compareNullableNumbers(first.number, second.number)
                .takeIf { it != 0 }
                ?: compareNullableNumbers(first.volume, second.volume)
                    .takeIf { it != 0 }
                    ?: ((first.publishedAt ?: 0L).compareTo(second.publishedAt ?: 0L))
        }

    private fun compareNullableNumbers(first: String?, second: String?): Int {
        val firstNumber = first?.toBigDecimalOrNull()
        val secondNumber = second?.toBigDecimalOrNull()
        return when {
            firstNumber != null && secondNumber != null -> firstNumber.compareTo(secondNumber)
            firstNumber != null -> -1
            secondNumber != null -> 1
            else -> 0
        }
    }

    private fun String.toBigDecimalOrNull(): BigDecimal? =
        runCatching { BigDecimal(this) }.getOrNull()
}
