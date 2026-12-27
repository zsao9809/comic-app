package com.baimiao.reader.data.source.ehentai

import com.baimiao.reader.core.model.Chapter
import com.baimiao.reader.core.model.ChapterListPage
import com.baimiao.reader.core.model.ComicPage
import com.baimiao.reader.core.model.ContentRating
import com.baimiao.reader.core.model.Manga
import com.baimiao.reader.core.model.MangaListPage
import com.baimiao.reader.core.model.MangaSort
import com.baimiao.reader.core.model.PublicationStatus
import com.baimiao.reader.core.model.SearchFilters
import com.baimiao.reader.core.model.SourceEndpointKind
import com.baimiao.reader.core.model.SourceEndpointProbe
import com.baimiao.reader.core.model.SourceException
import com.baimiao.reader.core.model.SourceTag
import com.baimiao.reader.data.source.ComicSource
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URLEncoder
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Debug-only E-Hentai / ExHentai source.
 *
 * Cursor-paged HTML listings (latest and search) are accumulated in per-query list sessions so
 * callers can page deterministically by `offset`/`limit` even though the site emits pages of
 * [EhConstants.LIST_PAGE_SIZE] items and cursor URLs. Detail pages are cached and single-flighted;
 * page lists fetch every gallery batch and refuse to return a truncated chapter.
 */
internal class EhSource(
    private val siteClient: EhSiteClient,
    private val runtime: EhRuntimeState = EhRuntimeState(),
    private val siteBaseUrl: String = siteClient.baseUrl,
    private val clock: () -> Long = { System.currentTimeMillis() },
) : ComicSource {
    private val baseUrl: String = siteBaseUrl.trim().trimEnd('/')

    override val id: String = EhConstants.SOURCE_ID
    override val name: String = EhConstants.SOURCE_NAME
    override val description: String = EhConstants.SOURCE_DESCRIPTION
    override val websiteUrl: String = baseUrl
    override val supportsLatest: Boolean = true
    override val isAdultContent: Boolean = true
    override val supportsDownload: Boolean = false
    override val supportsDataSaver: Boolean = false
    override val supportedSorts: Set<MangaSort> = emptySet()
    override val supportsStatusFilter: Boolean = false
    override val supportsStatusWithQuery: Boolean = false
    override val supportsTagFilter: Boolean = false
    override val supportsTagWithQuery: Boolean = false
    override val supportsMultiTagFilter: Boolean = false
    override val supportsAuthorSearch: Boolean = false
    override val supportsTagSearch: Boolean = false
    override val supportsNetworkReset: Boolean = false
    override val networkResetLabel: String = "线路"

    private val cacheLock = Any()
    private val cacheEpoch = AtomicLong(0L)

    private val detailCache = object : LinkedHashMap<String, EhGallery>(DETAIL_CACHE_SIZE, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, EhGallery>?): Boolean =
            size > DETAIL_CACHE_SIZE
    }
    private val detailLocks = Array(LOCK_STRIPES) { Mutex() }

    private val pageListCache =
        object : LinkedHashMap<String, CachedPageList>(PAGE_LIST_CACHE_SIZE, 0.75f, true) {
            override fun removeEldestEntry(
                eldest: MutableMap.MutableEntry<String, CachedPageList>?,
            ): Boolean = size > PAGE_LIST_CACHE_SIZE
        }
    private val pageLocks = Array(LOCK_STRIPES) { Mutex() }

    private var popularCache: List<Manga>? = null
    private val popularMutex = Mutex()

    private var latestSession: ListSession? = null
    private val searchSessions =
        object : LinkedHashMap<String, ListSession>(SEARCH_SESSION_CACHE_SIZE, 0.75f, true) {
            override fun removeEldestEntry(
                eldest: MutableMap.MutableEntry<String, ListSession>?,
            ): Boolean = size > SEARCH_SESSION_CACHE_SIZE
        }

    // Kept so the injected clock remains part of the debug source contract even though paging is
    // cursor driven and does not expire sessions by wall time.
    @Suppress("unused")
    private val now: () -> Long = clock

    override suspend fun tags(): List<SourceTag> = emptyList()

    override fun sortFor(query: String, sort: MangaSort): MangaSort = sort

    override suspend fun resetNetworkState() {
        clearTransientCache()
        siteClient.reset()
    }

    override fun clearTransientCache() {
        synchronized(cacheLock) {
            cacheEpoch.incrementAndGet()
            latestSession = null
            searchSessions.clear()
            popularCache = null
            detailCache.clear()
            pageListCache.clear()
        }
        runtime.clearResolved()
    }

    override suspend fun latest(limit: Int, offset: Int): MangaListPage = guarded {
        pagedList(key = LATEST_SESSION_KEY, search = false, limit = limit, offset = offset)
    }

    override suspend fun popular(limit: Int, offset: Int): MangaListPage = guarded {
        val safeLimit = limit.coerceAtLeast(1)
        val safeOffset = offset.coerceAtLeast(0)
        val all = synchronized(cacheLock) { popularCache } ?: fetchPopular()
        val endExclusive = minOf(
            all.size.toLong(),
            safeOffset.toLong() + safeLimit.toLong(),
        ).toInt()
        val items = if (safeOffset >= all.size || safeOffset >= endExclusive) {
            emptyList()
        } else {
            all.subList(safeOffset, endExclusive).toList()
        }
        MangaListPage(
            items = items,
            hasMore = safeOffset.toLong() + safeLimit.toLong() < all.size.toLong(),
            total = all.size,
        )
    }

    override suspend fun search(
        filters: SearchFilters,
        limit: Int,
        offset: Int,
    ): MangaListPage = guarded {
        val query = filters.query.trim()
        if (query.isEmpty()) return@guarded latest(limit, offset)
        pagedList(key = query, search = true, limit = limit, offset = offset)
    }

    override suspend fun manga(mangaId: String): Manga = guarded {
        val gallery = detail(mangaId)
        Manga(
            sourceId = EhConstants.SOURCE_ID,
            id = gallery.id,
            title = gallery.title,
            altTitle = gallery.japaneseTitle?.takeIf { it.isNotBlank() },
            description = null,
            coverUrl = coverUrl(gallery),
            author = gallery.uploader,
            status = PublicationStatus.UNKNOWN,
            contentRating = ContentRating.PORNOGRAPHIC,
            tags = gallery.tags,
            originalLanguage = gallery.languageCode ?: DEFAULT_LANGUAGE,
            availableLanguages = listOfNotNull(gallery.languageCode ?: DEFAULT_LANGUAGE),
            latestChapter = null,
            updatedAt = gallery.postedAt,
        )
    }

    override suspend fun chapters(
        mangaId: String,
        offset: Int,
        limit: Int,
    ): ChapterListPage = guarded {
        val gallery = detail(mangaId)
        val chapter = Chapter(
            sourceId = EhConstants.SOURCE_ID,
            id = gallery.id,
            mangaId = gallery.id,
            title = if (gallery.pageCount > 0) "全 ${gallery.pageCount} 页" else "全一话",
            number = "1",
            language = gallery.languageCode ?: DEFAULT_LANGUAGE,
            pageCount = gallery.pageCount,
            publishedAt = gallery.postedAt,
        )
        val all = listOf(chapter)
        val safeOffset = offset.coerceAtLeast(0)
        val safeLimit = limit.coerceAtLeast(1)
        val items = all.drop(safeOffset).take(safeLimit)
        ChapterListPage(
            items = items,
            hasMore = safeOffset.toLong() + items.size.toLong() < all.size.toLong(),
            total = all.size,
        )
    }

    override suspend fun pages(chapterId: String, dataSaver: Boolean): List<ComicPage> = guarded {
        parseGalleryId(chapterId) ?: throw SourceException.NotFound()
        synchronized(cacheLock) { pageListCache[chapterId] }?.let { cached ->
            return@guarded mapPages(cached)
        }
        val lock = pageLocks[Math.floorMod(chapterId.hashCode(), pageLocks.size)]
        lock.withLock {
            val snapshot = synchronized(cacheLock) {
                pageListCache[chapterId] to cacheEpoch.get()
            }
            snapshot.first?.let { cached -> return@withLock mapPages(cached) }
            val epoch = snapshot.second
            val gallery = detail(chapterId)
            val collected = collectPageRefs(gallery)
            val cached = CachedPageList(gallery.gid, gallery.token, collected)
            synchronized(cacheLock) {
                if (cacheEpoch.get() == epoch) pageListCache[chapterId] = cached
            }
            mapPages(cached)
        }
    }

    override fun speedTestEndpoints(): List<SourceEndpointProbe> {
        val headers = siteHeaders()
        val homeUrl = "$baseUrl/"
        val exhentaiUrl = "${EhConstants.EXHENTAI_BASE_URL.trimEnd('/')}/"
        val thumbUrl = "${EhConstants.THUMB_BASE_URL.trimEnd('/')}/"
        return listOf(
            SourceEndpointProbe(
                id = "ehentai-home",
                name = "网站首页",
                url = homeUrl,
                kind = SourceEndpointKind.API,
                headers = headers,
            ),
            SourceEndpointProbe(
                id = "ehentai-popular",
                name = "热门画廊",
                url = "$baseUrl/popular",
                kind = SourceEndpointKind.API,
                headers = headers,
            ),
            SourceEndpointProbe(
                id = "ehentai-toplist",
                name = "昨日排行",
                url = "$baseUrl/toplist.php?tl=15",
                kind = SourceEndpointKind.API,
                headers = headers,
            ),
            SourceEndpointProbe(
                id = "ehentai-exhentai",
                name = "ExHentai 域名",
                url = exhentaiUrl,
                kind = SourceEndpointKind.BACKUP,
                headers = headers,
                note = "需登录 Cookie；当前源匿名使用 e-hentai.org",
            ),
            SourceEndpointProbe(
                id = "ehentai-thumb",
                name = "缩略图 CDN",
                url = thumbUrl,
                kind = SourceEndpointKind.IMAGE,
                headers = headers,
            ),
        )
    }

    private fun siteHeaders(): Map<String, String> = linkedMapOf(
        "User-Agent" to EhConstants.USER_AGENT,
        "Accept" to EhConstants.ACCEPT_HTML,
        "Accept-Language" to EhConstants.ACCEPT_LANGUAGE,
        "Referer" to "$baseUrl/",
    )

    private suspend fun pagedList(
        key: String,
        search: Boolean,
        limit: Int,
        offset: Int,
    ): MangaListPage {
        val safeLimit = limit.coerceAtLeast(1)
        val safeOffset = offset.coerceAtLeast(0)
        val target = minOf(
            Int.MAX_VALUE.toLong(),
            safeOffset.toLong() + safeLimit.toLong(),
        ).toInt()
        val session = sessionFor(key, search)
        return session.mutex.withLock {
            var pagesFetched = 0
            if (!session.started) {
                val startUrl = if (search) searchStartUrl(key) else "/"
                val page = fetchListPage(session.search, startUrl)
                commitListPage(session, cursorKey(startUrl), page)
                pagesFetched++
            }
            while (!session.exhausted && session.items.size < target &&
                pagesFetched < MAX_PAGES_PER_CALL
            ) {
                val next = session.nextUrl?.takeIf { it.isNotBlank() }
                if (next == null) {
                    session.exhausted = true
                    session.nextUrl = null
                    break
                }
                val cursor = cursorKey(next)
                if (cursor in session.seenCursors) {
                    session.exhausted = true
                    session.nextUrl = null
                    break
                }
                val page = fetchListPage(session.search, next)
                commitListPage(session, cursor, page)
                pagesFetched++
            }
            val endExclusive = minOf(session.items.size, target)
            val slice = if (safeOffset >= session.items.size || safeOffset >= endExclusive) {
                emptyList()
            } else {
                session.items.subList(safeOffset, endExclusive).toList()
            }
            val hasMore = session.items.size.toLong() > safeOffset.toLong() + slice.size.toLong() ||
                (!session.exhausted && !session.nextUrl.isNullOrBlank())
            MangaListPage(items = slice, hasMore = hasMore, total = null)
        }
    }

    private fun sessionFor(key: String, search: Boolean): ListSession = synchronized(cacheLock) {
        val epoch = cacheEpoch.get()
        if (search) {
            val existing = searchSessions[key]
            if (existing != null && existing.epoch == epoch) {
                existing
            } else {
                ListSession(key, search = true, epoch = epoch).also { searchSessions[key] = it }
            }
        } else {
            val existing = latestSession
            if (existing != null && existing.epoch == epoch) {
                existing
            } else {
                ListSession(key, search = false, epoch = epoch).also { latestSession = it }
            }
        }
    }

    private suspend fun fetchListPage(search: Boolean, url: String): FetchedListPage {
        val html = if (search) {
            siteClient.getSearchPage(url)
        } else {
            siteClient.getPage(url)
        }
        val parsed = EhHtmlParser.parseList(html)
        return FetchedListPage(parsed.items.map { it.toManga() }, parsed.nextUrl)
    }

    private fun commitListPage(session: ListSession, cursor: String, page: FetchedListPage) {
        // Only mutate the session after a successful fetch/parse so transient failures can be
        // retried by the caller instead of poisoning the session as empty/exhausted.
        session.started = true
        session.seenCursors += cursor
        var added = 0
        for (item in page.items) {
            if (session.seenIds.add(item.id)) {
                session.items.add(item)
                added++
            }
        }
        if (added == 0) {
            session.noProgressPages++
        } else {
            session.noProgressPages = 0
        }
        val next = page.nextUrl?.trim()?.takeIf { it.isNotEmpty() }
        if (next == null || session.noProgressPages >= MAX_NO_PROGRESS_PAGES) {
            session.exhausted = true
            session.nextUrl = null
        } else {
            // A filtered search page can legitimately contain zero visible rows while still
            // exposing a cursor to later results; allow one such page, then stop if progress
            // stalls so a pathological repeating cursor cannot loop forever.
            session.nextUrl = next
        }
    }

    private suspend fun fetchPopular(): List<Manga> {
        val snapshot = synchronized(cacheLock) { popularCache to cacheEpoch.get() }
        snapshot.first?.let { return it }
        return popularMutex.withLock {
            val (cached, epoch) = synchronized(cacheLock) { popularCache to cacheEpoch.get() }
            if (cached != null) return@withLock cached
            val html = siteClient.getPage("/popular")
            val mapped = EhHtmlParser.parseList(html).items.map { it.toManga() }
            synchronized(cacheLock) {
                if (cacheEpoch.get() == epoch) popularCache = mapped
            }
            mapped
        }
    }

    private suspend fun detail(galleryId: String): EhGallery {
        val parsedId = parseGalleryId(galleryId) ?: throw SourceException.NotFound()
        synchronized(cacheLock) { detailCache[galleryId] }?.let { return it }
        val lock = detailLocks[Math.floorMod(galleryId.hashCode(), detailLocks.size)]
        return lock.withLock {
            val snapshot = synchronized(cacheLock) { detailCache[galleryId] to cacheEpoch.get() }
            snapshot.first?.let { return@withLock it }
            val epoch = snapshot.second
            val html = siteClient.getPage("/g/${parsedId.first}/${parsedId.second}/")
            val gallery = EhHtmlParser.parseGallery(html)
            if (gallery.gid != parsedId.first || gallery.token.isBlank()) {
                throw SourceException.Parse()
            }
            synchronized(cacheLock) {
                if (cacheEpoch.get() == epoch) {
                    detailCache[galleryId] = gallery
                    if (gallery.id != galleryId) detailCache[gallery.id] = gallery
                }
            }
            gallery
        }
    }

    private suspend fun collectPageRefs(gallery: EhGallery): List<EhPageRef> {
        val gid = gallery.gid
        val token = gallery.token
        var total = gallery.pageCount
        if (total > EhConstants.MAX_GALLERY_BATCHES * EhConstants.GALLERY_BATCH_SIZE) {
            // Fail fast instead of issuing hundreds of paced batch requests for an impossible
            // page count; the caller can retry/clear rather than receive a partial chapter.
            throw SourceException.Parse()
        }
        val refs = LinkedHashMap<Int, EhPageRef>()
        fun addBatch(batchRefs: List<EhPageRef>): Int {
            var added = 0
            for (ref in batchRefs) {
                if (ref.gid != gid || ref.pageNumber <= 0) continue
                if (refs.putIfAbsent(ref.pageNumber, ref) == null) added++
            }
            return added
        }
        addBatch(gallery.firstBatch)
        var batchIndex = 1
        var probingBoundary = false
        while (batchIndex <= EhConstants.MAX_GALLERY_BATCHES) {
            if (total > 0 && refs.size >= total) {
                val boundaryProbe = !probingBoundary &&
                    refs.size == total &&
                    total % EhConstants.GALLERY_BATCH_SIZE == 0
                if (boundaryProbe) {
                    // First batch(es) exactly fill a full 20-image page. Probe one extra batch so
                    // an understated Length (e.g. 20 pages when the gallery really has 27) cannot
                    // silently truncate the chapter.
                    probingBoundary = true
                } else {
                    break
                }
            }
            val html = siteClient.getPage("/g/$gid/$token/?p=$batchIndex")
            batchIndex++
            val batch = EhHtmlParser.parseGalleryBatch(html)
            val oldTotal = total
            val reportedTotal = batch.totalPages
            if (reportedTotal != null && reportedTotal > 0) {
                if (reportedTotal >
                    EhConstants.MAX_GALLERY_BATCHES * EhConstants.GALLERY_BATCH_SIZE
                ) {
                    throw SourceException.Parse()
                }
                // Reconcile with the batch's own showing/Length range (e.g. detail says 27 but
                // the batch reports 30, or detail says 20 while batch 1 reveals 27).
                total = reportedTotal
            }
            val added = addBatch(batch.refs)
            if (total <= 0) {
                if (added == 0) break
                continue
            }
            if (refs.size >= total) {
                probingBoundary = false
                if (added == 0 && total == oldTotal) break
            } else if (added == 0) {
                break
            }
        }
        val ordered = refs.values.sortedBy { it.pageNumber }
        if (ordered.isEmpty()) throw SourceException.Parse()
        val expectedTotal = if (total > 0) total else ordered.size
        val expectedNumbers = (1..expectedTotal).toList()
        if (ordered.size != expectedTotal || ordered.map { it.pageNumber } != expectedNumbers) {
            // Never return a truncated or gapped chapter: fail loudly so the reader can retry.
            throw SourceException.Parse()
        }
        return ordered
    }

    private fun mapPages(cached: CachedPageList): List<ComicPage> =
        cached.refs.mapIndexed { index, ref ->
            ComicPage(
                index = index,
                imageUrl = EhImageUrl.buildPage(cached.gid, cached.token, ref.pageNumber, ref.pToken),
            )
        }

    private fun EhListItem.toManga(): Manga = Manga(
        sourceId = EhConstants.SOURCE_ID,
        id = id,
        title = title,
        coverUrl = if (coverUrl.isNullOrBlank()) null else EhImageUrl.buildCover(gid, token, coverUrl),
        author = uploader,
        status = PublicationStatus.UNKNOWN,
        contentRating = ContentRating.PORNOGRAPHIC,
        tags = tags,
        originalLanguage = EhHtmlParser.parseLanguageCode(tags) ?: DEFAULT_LANGUAGE,
        availableLanguages = listOf(EhHtmlParser.parseLanguageCode(tags) ?: DEFAULT_LANGUAGE),
        latestChapter = null,
    )

    private fun coverUrl(gallery: EhGallery): String? =
        if (gallery.coverUrl.isNullOrBlank()) {
            null
        } else {
            EhImageUrl.buildCover(gallery.gid, gallery.token, gallery.coverUrl)
        }

    private fun parseGalleryId(raw: String): Pair<String, String>? {
        val match = GALLERY_ID.matchEntire(raw.trim()) ?: return null
        return match.groupValues[1] to match.groupValues[2]
    }

    private fun searchStartUrl(query: String): String {
        val encoded = URLEncoder.encode(query, "UTF-8").replace("+", "%20")
        return "/?f_search=$encoded"
    }

    private fun cursorKey(raw: String): String {
        val trimmed = raw.trim()
        return try {
            val uri = URI(trimmed)
            val path = uri.rawPath.orEmpty().ifEmpty { "/" }
            val query = uri.rawQuery
            if (query != null) "$path?$query" else path
        } catch (_: Exception) {
            trimmed
        }
    }

    private suspend fun <T> guarded(block: suspend () -> T): T {
        try {
            return block()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (timeout: SocketTimeoutException) {
            throw SourceException.Timeout(timeout)
        } catch (timeout: InterruptedIOException) {
            // OkHttp callTimeout surfaces as InterruptedIOException("timeout").
            throw SourceException.Timeout(timeout)
        } catch (io: IOException) {
            throw SourceException.Network(io)
        } catch (source: SourceException) {
            throw source
        } catch (unexpected: Exception) {
            throw SourceException.Unknown(unexpected)
        }
    }

    private data class FetchedListPage(
        val items: List<Manga>,
        val nextUrl: String?,
    )

    private class ListSession(
        val key: String,
        val search: Boolean,
        val epoch: Long,
    ) {
        val mutex = Mutex()
        val items = ArrayList<Manga>()
        val seenCursors = HashSet<String>()
        val seenIds = HashSet<String>()
        var started = false
        var nextUrl: String? = null
        var exhausted = false
        var noProgressPages = 0
    }

    private data class CachedPageList(
        val gid: String,
        val token: String,
        val refs: List<EhPageRef>,
    )

    private companion object {
        const val LATEST_SESSION_KEY = "latest"
        const val DEFAULT_LANGUAGE = "ja"
        const val DETAIL_CACHE_SIZE = 8
        const val PAGE_LIST_CACHE_SIZE = 4
        const val SEARCH_SESSION_CACHE_SIZE = 4
        const val LOCK_STRIPES = 16
        const val MAX_PAGES_PER_CALL = 50
        const val MAX_NO_PROGRESS_PAGES = 2
        val GALLERY_ID = Regex("""^(\d+)-([A-Za-z0-9]+)$""")
    }
}
