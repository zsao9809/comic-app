package com.baimiao.reader.data.source

import com.baimiao.reader.core.model.ChapterListPage
import com.baimiao.reader.core.model.ComicPage
import com.baimiao.reader.core.model.Manga
import com.baimiao.reader.core.model.MangaListPage
import com.baimiao.reader.core.model.MangaSort
import com.baimiao.reader.core.model.SearchFilters
import com.baimiao.reader.core.model.SourceTag

/**
 * The boundary between the app and a legal content provider.
 *
 * Implementations translate provider payloads into the small domain vocabulary above. UI and
 * persistence never see provider-specific types, which keeps a future provider swap honest and
 * testable. Source calls are main-safe (they suspend) and cancellation-propagating.
 */
interface ComicSource {
    val id: String
    val name: String
    val description: String
    val websiteUrl: String
    val supportsLatest: Boolean

    /** Whether this source ships in release builds (Dongman, MangaDex). */
    val isOfficial: Boolean
        get() = id == SOURCE_ID_DONGMAN || id == SOURCE_ID_MANGADEX

    /**
     * Whether this source serves adult content and requires an explicit age/content confirmation
     * before it can be selected. Only the debug-only JMComic source currently opts in.
     */
    val isAdultContent: Boolean
        get() = id == SOURCE_ID_JMCOMIC

    /**
     * Whether [pages] honours the data-saver preference. Only MangaDex provides lower-resolution
     * data-saver page URLs; other sources ignore the flag.
     */
    val supportsDataSaver: Boolean
        get() = id == SOURCE_ID_MANGADEX

    /**
     * Whether chapters from this source can be archived for offline reading.
     *
     * Defaults to `true` so every existing source keeps its behaviour. A source whose page URLs are
     * not stable (login-gated or time-limited tokens) can opt out; the UI then hides the download
     * entry points.
     */
    val supportsDownload: Boolean get() = true

    /**
     * Whether [SearchFilters.statuses] is honoured by this source.
     *
     * Defaults to `true` so every existing source keeps its behaviour. A source without a
     * publication-status filter can opt out; the UI then hides the "连载状态" section.
     */
    val supportsStatusFilter: Boolean get() = true

    /**
     * Whether the current search API can look up works by author name.
     *
     * Defaults to `true` so every existing source keeps its behaviour. A source that only supports
     * title queries can opt out; the details screen then explains that author search is
     * unavailable instead of navigating to an empty result page.
     */
    val supportsAuthorSearch: Boolean get() = true

    /** Whether tags can be searched directly by tag name from the details screen. */
    val supportsTagSearch: Boolean get() = true

    /**
     * Whether the source exposes a manual network-state reset in the source info screen.
     *
     * Defaults to `false`; sources that cache discovered hosts or health counters can opt in.
     */
    val supportsNetworkReset: Boolean get() = false

    /** Clears transient network state (cached hosts, health counters). No-op by default. */
    suspend fun resetNetworkState() {}

    suspend fun popular(limit: Int, offset: Int): MangaListPage

    suspend fun latest(limit: Int, offset: Int): MangaListPage

    suspend fun search(
        filters: SearchFilters,
        limit: Int,
        offset: Int,
    ): MangaListPage

    suspend fun manga(mangaId: String): Manga

    suspend fun chapters(
        mangaId: String,
        offset: Int,
        limit: Int,
    ): ChapterListPage

    suspend fun pages(chapterId: String, dataSaver: Boolean): List<ComicPage>

    suspend fun tags(): List<SourceTag>

    fun sortFor(query: String, sort: MangaSort): MangaSort = sort

    companion object {
        const val SOURCE_ID_DONGMAN = "dongman"
        const val SOURCE_ID_MANGADEX = "mangadex"
        const val SOURCE_ID_JMCOMIC = "jmcomic"
    }
}
