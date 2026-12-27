package com.baimiao.reader.data.source

import com.baimiao.reader.core.model.ChapterListPage
import com.baimiao.reader.core.model.ComicPage
import com.baimiao.reader.core.model.Manga
import com.baimiao.reader.core.model.MangaListPage
import com.baimiao.reader.core.model.MangaSort
import com.baimiao.reader.core.model.SearchFilters
import com.baimiao.reader.core.model.SourceEndpointProbe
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
     * before it can be selected. Only the debug-only adult sources (JMComic, E站/E-Hentai) opt in.
     */
    val isAdultContent: Boolean
        get() = id == SOURCE_ID_JMCOMIC || id == SOURCE_ID_EHENTAI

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
     * Which [MangaSort] values [search] actually honours.
     *
     * Sources that ignore sorting expose an empty set. This drives the sort options shown in the
     * Explore filter sheet so the UI never offers a sort that silently does nothing.
     */
    val supportedSorts: Set<MangaSort>
        get() = when (id) {
            SOURCE_ID_DONGMAN,
            SOURCE_ID_MANHUASHE,
            SOURCE_ID_ZAIMANHUA,
            SOURCE_ID_COPYMANGA,
            SOURCE_ID_EHENTAI -> emptySet()
            SOURCE_ID_JMCOMIC -> setOf(MangaSort.POPULAR, MangaSort.LATEST)
            else -> MangaSort.entries.toSet()
        }

    /** Whether sorting is supported at all. Derived from [supportedSorts]. */
    val supportsSortFilter: Boolean get() = supportedSorts.isNotEmpty()

    /**
     * Whether [SearchFilters.statuses] is honoured by this source.
     *
     * The UI hides the "连载状态" section when this is false. Sources whose search endpoint ignores
     * status filters opt out by id; unknown/custom sources default to supported.
     */
    val supportsStatusFilter: Boolean
        get() = when (id) {
            SOURCE_ID_JMCOMIC,
            SOURCE_ID_EHENTAI,
            SOURCE_ID_MANHUASHE,
            SOURCE_ID_ZAIMANHUA,
            SOURCE_ID_COPYMANGA -> false
            else -> true
        }

    /**
     * Whether [SearchFilters.statuses] is honoured together with a non-blank keyword query.
     * Sources that only filter status on discover rankings expose false; the UI hides status
     * options while a keyword is entered and clears stale status filters.
     */
    val supportsStatusWithQuery: Boolean
        get() = when (id) {
            SOURCE_ID_DONGMAN -> false
            else -> true
        }

    /**
     * Whether [SearchFilters.tagIds] is honoured together with a non-blank keyword query.
     * Sources that only accept a tag/category in place of a keyword expose false.
     */
    val supportsTagWithQuery: Boolean
        get() = when (id) {
            SOURCE_ID_MANHUASHE,
            SOURCE_ID_JMCOMIC,
            SOURCE_ID_EHENTAI -> false
            else -> true
        }

    /**
     * Whether [tags] exposes selectable tags and [SearchFilters.tagIds] is honoured by [search].
     *
     * A false value hides both quick tags and the tag groups in the filter sheet.
     */
    val supportsTagFilter: Boolean
        get() = when (id) {
            SOURCE_ID_DONGMAN,
            SOURCE_ID_ZAIMANHUA,
            SOURCE_ID_COPYMANGA,
            SOURCE_ID_EHENTAI -> false
            else -> true
        }

    /**
     * Whether more than one [SearchFilters.tagIds] entry can be selected at once.
     *
     * Multi-tag filtering uses AND semantics: a result must match every selected tag (as MangaDex
     * implements via `includedTagsMode=AND`). Sources that only honour the first tag id or combine
     * tags as OR must expose `false`; the filter sheet then keeps a single-tag selection.
     */
    val supportsMultiTagFilter: Boolean
        get() = when (id) {
            SOURCE_ID_MANGADEX -> true
            SOURCE_ID_DONGMAN,
            SOURCE_ID_JMCOMIC,
            SOURCE_ID_EHENTAI,
            SOURCE_ID_MANHUASHE,
            SOURCE_ID_ZAIMANHUA,
            SOURCE_ID_COPYMANGA,
            SOURCE_ID_DEMO -> false
            else -> true
        }

    /** Alias kept for callers that prefer the shorter capability name. */
    val supportsMultiTag: Boolean get() = supportsMultiTagFilter

    /**
     * Whether the current search API can look up works by author name.
     *
     * Defaults to `true` so every existing source keeps its behaviour. A source that only supports
     * title queries can opt out (E站/E-Hentai has no author search); the details screen then
     * explains that author search is unavailable instead of navigating to an empty result page.
     */
    val supportsAuthorSearch: Boolean get() = id != SOURCE_ID_EHENTAI

    /**
     * Whether tags can be searched directly by tag name from the details screen. E站/E-Hentai
     * returns free-form gallery tags without a searchable tag catalogue, so it opts out.
     */
    val supportsTagSearch: Boolean get() = id != SOURCE_ID_EHENTAI

    /**
     * Whether the source exposes a manual network-state reset in the source info screen.
     *
     * Defaults to `false`; sources that cache discovered hosts or health counters can opt in.
     */
    val supportsNetworkReset: Boolean get() = false

    /**
     * Short noun for what [resetNetworkState] clears, used in source-info labels and reset
     * messages. Defaults to "线路" (API/web endpoint candidates and health); JMComic overrides this
     * with "图床" because its reset only covers image hosts.
     */
    val networkResetLabel: String get() = "线路"

    /** Clears transient network state (cached hosts, health counters). No-op by default. */
    suspend fun resetNetworkState() {}

    /** Clears transient in-memory caches (rankings, details, tags). No-op by default. */
    fun clearTransientCache() {}

    /**
     * Known network endpoints used by this source for the "源站测速" screen.
     *
     * Defaults to an empty list for local sources that do not depend on remote hosts. Implementations
     * must not perform network calls or mutate caches while building this list.
     */
    fun speedTestEndpoints(): List<SourceEndpointProbe> = emptyList()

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
        const val SOURCE_ID_MANHUASHE = "manhuashe"
        const val SOURCE_ID_ZAIMANHUA = "zaimanhua"
        const val SOURCE_ID_COPYMANGA = "copymanga"
        const val SOURCE_ID_EHENTAI = "ehentai"
        const val SOURCE_ID_DEMO = "demo"
    }
}
