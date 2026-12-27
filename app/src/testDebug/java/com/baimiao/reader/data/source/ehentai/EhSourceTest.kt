package com.baimiao.reader.data.source.ehentai

import com.baimiao.reader.core.model.ContentRating
import com.baimiao.reader.core.model.PublicationStatus
import com.baimiao.reader.core.model.SearchFilters
import com.baimiao.reader.core.model.SourceException
import java.io.IOException
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class EhSourceTest {
    private lateinit var server: MockWebServer
    private lateinit var client: OkHttpClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        client = OkHttpClient.Builder()
            .callTimeout(5, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    // ---------------------------------------------------------------------------------------------
    // latest / cursor pagination
    // ---------------------------------------------------------------------------------------------

    @Test
    fun `latest pages through html cursors without duplicates or skips`() = runBlocking {
        val page1 = (1001..1025).map { listRow(it.toString()) }
        val page2 = (1026..1050).map { listRow(it.toString()) }
        val page3 = (1051..1059).map { listRow(it.toString()) } + listRow("1060", coverUrl = null)
        val requests = server.route { req ->
            when {
                req.encodedPath == "/" && req.encodedQuery == null ->
                    htmlResponse(listPageHtml(page1, "https://e-hentai.org/?next=page2"))
                req.encodedPath == "/" && req.queryParameter("next") == "page2" ->
                    htmlResponse(listPageHtml(page2, "https://e-hentai.org/?next=page3"))
                req.encodedPath == "/" && req.queryParameter("next") == "page3" ->
                    htmlResponse(listPageHtml(page3, nextUrl = null))
                else -> null
            }
        }
        val source = EhSource(siteClient())

        val first = source.latest(limit = 20, offset = 0)
        assertEquals(20, first.items.size)
        assertEquals((1001..1020).map { "$it-${tokenFor(it.toString())}" }, first.items.map { it.id })
        assertTrue(first.hasMore)
        assertEquals(1, requests.requests.size)

        val firstRequest = requests.requests[0]
        assertEquals("/", firstRequest.encodedPath)
        assertNull(firstRequest.encodedQuery)
        assertEquals(EhConstants.USER_AGENT, firstRequest.getHeader("User-Agent"))
        assertEquals(EhConstants.ACCEPT_HTML, firstRequest.getHeader("Accept"))
        assertEquals(EhConstants.ACCEPT_LANGUAGE, firstRequest.getHeader("Accept-Language"))
        assertEquals("${siteBase()}/", firstRequest.getHeader("Referer"))
        assertNull(firstRequest.getHeader("Cookie"))

        val token1001 = tokenFor("1001")
        val firstManga = first.items.first()
        assertEquals("ehentai", firstManga.sourceId)
        assertEquals("1001-$token1001", firstManga.id)
        assertEquals("Gallery 1001", firstManga.title)
        assertEquals(
            EhImageUrl.buildCover("1001", token1001, "https://ehgt.org/t/1001-01.jpg"),
            firstManga.coverUrl,
        )
        assertTrue(firstManga.coverUrl!!.startsWith("ehimg://cover/1001/"))
        assertEquals("uploader1001", firstManga.author)
        assertEquals(PublicationStatus.UNKNOWN, firstManga.status)
        assertEquals(ContentRating.PORNOGRAPHIC, firstManga.contentRating)
        assertEquals(listOf("female:big breasts", "language:japanese"), firstManga.tags)
        assertEquals("ja", firstManga.originalLanguage)
        assertEquals(listOf("ja"), firstManga.availableLanguages)
        assertNull(firstManga.latestChapter)

        // Only 5 items of the first HTML page were consumed; the session keeps the remaining 20
        // cached and fetches the next cursor with no extra request for page 1.
        val second = source.latest(limit = 20, offset = 20)
        assertEquals(20, second.items.size)
        assertEquals((1021..1040).map { "$it-${tokenFor(it.toString())}" }, second.items.map { it.id })
        assertTrue(second.hasMore)
        assertEquals(2, requests.requests.size)
        val secondRequest = requests.requests[1]
        assertEquals("/", secondRequest.encodedPath)
        assertEquals("next=page2", secondRequest.encodedQuery)
        assertNull(secondRequest.queryParameter("page"))

        val third = source.latest(limit = 20, offset = 40)
        assertEquals(20, third.items.size)
        assertEquals((1041..1060).map { "$it-${tokenFor(it.toString())}" }, third.items.map { it.id })
        assertFalse(third.hasMore)
        assertEquals(3, requests.requests.size)
        assertEquals("next=page3", requests.requests[2].encodedQuery)
        assertNull(requests.requests[2].queryParameter("page"))
        assertNull(third.items.last().coverUrl)
        assertEquals("1060-${tokenFor("1060")}", third.items.last().id)

        val beyond = source.latest(limit = 20, offset = 60)
        assertTrue(beyond.items.isEmpty())
        assertFalse(beyond.hasMore)
        assertEquals(3, requests.requests.size)

        val allIds = first.items.map { it.id } + second.items.map { it.id } + third.items.map { it.id }
        assertEquals(60, allIds.toSet().size)
        assertEquals((1001..1060).map { "$it-${tokenFor(it.toString())}" }, allIds)
        assertTrue(requests.requests.none { it.queryParameter("page") != null })
    }

    @Test
    fun `latest stops when a cursor page returns zero items`() = runBlocking {
        val requests = server.route { req ->
            when {
                req.encodedPath == "/" && req.encodedQuery == null ->
                    htmlResponse(
                        listPageHtml((1001..1025).map { listRow(it.toString()) }, "https://e-hentai.org/?next=empty"),
                    )
                req.encodedPath == "/" && req.queryParameter("next") == "empty" ->
                    htmlResponse(listPageHtml(emptyList(), nextUrl = null))
                else -> null
            }
        }
        val source = EhSource(siteClient())

        val first = source.latest(limit = 20, offset = 0)
        assertEquals(20, first.items.size)
        assertTrue(first.hasMore)

        val second = source.latest(limit = 20, offset = 20)
        assertEquals(5, second.items.size)
        assertEquals((1021..1025).map { "$it-${tokenFor(it.toString())}" }, second.items.map { it.id })
        assertFalse(second.hasMore)
        assertEquals(2, requests.requests.size)

        val third = source.latest(limit = 20, offset = 25)
        assertTrue(third.items.isEmpty())
        assertFalse(third.hasMore)
        assertEquals(2, requests.requests.size)
    }

    @Test
    fun `latest initial transient failure can be retried instead of poisoning the session`() = runBlocking {
        var attempts = 0
        val requests = server.route { req ->
            if (req.encodedPath == "/" && req.encodedQuery == null) {
                attempts++
                if (attempts == 1) {
                    MockResponse().setResponseCode(500)
                } else {
                    htmlResponse(listPageHtml((1001..1025).map { listRow(it.toString()) }, null))
                }
            } else {
                null
            }
        }
        val source = EhSource(siteClient(maxAttempts = 1))

        expectFailure<SourceException.Http> { source.latest(limit = 20, offset = 0) }
        val page = source.latest(limit = 20, offset = 0)

        assertEquals((1001..1020).map { "$it-${tokenFor(it.toString())}" }, page.items.map { it.id })
        assertTrue(page.hasMore)
        assertEquals(2, attempts)
        assertEquals(2, requests.requests.size)
    }

    @Test
    fun `search cursor failure can be retried without skipping or truncating results`() = runBlocking {
        val page1 = (1001..1025).map { listRow(it.toString()) }
        val page2 = (1026..1050).map { listRow(it.toString()) }
        var page2Attempts = 0
        server.route { req ->
            when {
                req.encodedPath != "/" || req.queryParameter("f_search") == null -> null
                req.queryParameter("next") == "next-page" -> {
                    page2Attempts++
                    if (page2Attempts == 1) {
                        MockResponse().setResponseCode(500)
                    } else {
                        htmlResponse(listPageHtml(page2, nextUrl = null))
                    }
                }
                else -> htmlResponse(
                    listPageHtml(
                        page1,
                        nextUrl = "https://e-hentai.org/?f_search=q&next=next-page",
                    ),
                )
            }
        }
        val source = EhSource(siteClient(maxAttempts = 1))

        val first = source.search(SearchFilters(query = "q"), limit = 20, offset = 0)
        assertEquals(20, first.items.size)
        assertTrue(first.hasMore)
        expectFailure<SourceException.Http> {
            source.search(SearchFilters(query = "q"), limit = 20, offset = 20)
        }

        val retried = source.search(SearchFilters(query = "q"), limit = 20, offset = 20)
        assertEquals(
            (1021..1040).map { "$it-${tokenFor(it.toString())}" },
            retried.items.map { it.id },
        )
        assertTrue(retried.hasMore)
        assertEquals(2, page2Attempts)
    }

    @Test
    fun `repeating duplicate items with fresh cursors stop after bounded no progress`() = runBlocking {
        val counter = AtomicInteger(0)
        val requests = server.route { req ->
            if (req.encodedPath == "/") {
                val index = counter.incrementAndGet()
                htmlResponse(
                    listPageHtml(
                        listOf(listRow("5001")),
                        "https://e-hentai.org/?next=loop&i=$index",
                    ),
                )
            } else {
                null
            }
        }
        val source = EhSource(siteClient())
        val page = withTimeout(2_000L) { source.latest(limit = 3, offset = 0) }

        assertEquals(listOf("5001-${tokenFor("5001")}"), page.items.map { it.id })
        assertFalse(page.hasMore)
        assertEquals(3, requests.requests.size)
    }

    @Test
    fun `empty filtered cursor page with a next cursor does not truncate later pages`() = runBlocking {
        val requests = server.route { req ->
            when {
                req.encodedPath == "/" && req.encodedQuery == null ->
                    htmlResponse(
                        listPageHtml((1001..1025).map { listRow(it.toString()) }, "https://e-hentai.org/?next=empty"),
                    )
                req.queryParameter("next") == "empty" ->
                    htmlResponse(listPageHtml(emptyList(), "https://e-hentai.org/?next=page3"))
                req.queryParameter("next") == "page3" ->
                    htmlResponse(listPageHtml((1026..1050).map { listRow(it.toString()) }, null))
                else -> null
            }
        }
        val source = EhSource(siteClient())

        val first = source.latest(limit = 20, offset = 0)
        assertEquals(20, first.items.size)
        assertTrue(first.hasMore)

        val second = source.latest(limit = 20, offset = 20)
        assertEquals(
            (1021..1040).map { "$it-${tokenFor(it.toString())}" },
            second.items.map { it.id },
        )
        assertTrue(second.hasMore)
        assertEquals(3, requests.requests.size)
    }

    @Test
    fun `latest stops when a cursor repeats`() = runBlocking {
        val requests = server.route { req ->
            when {
                req.encodedPath == "/" && req.encodedQuery == null ->
                    htmlResponse(
                        listPageHtml((1001..1025).map { listRow(it.toString()) }, "https://e-hentai.org/?next=loop"),
                    )
                req.encodedPath == "/" && req.queryParameter("next") == "loop" ->
                    htmlResponse(
                        listPageHtml((1026..1050).map { listRow(it.toString()) }, "https://e-hentai.org/?next=loop"),
                    )
                else -> null
            }
        }
        val source = EhSource(siteClient())

        val first = source.latest(limit = 20, offset = 0)
        assertTrue(first.hasMore)
        val second = source.latest(limit = 20, offset = 20)
        assertEquals(20, second.items.size)
        assertTrue(second.hasMore)
        assertEquals(2, requests.requests.size)

        val third = source.latest(limit = 20, offset = 40)
        assertEquals((1041..1050).map { "$it-${tokenFor(it.toString())}" }, third.items.map { it.id })
        assertEquals(10, third.items.size)
        assertFalse(third.hasMore)
        // The repeated cursor must not be fetched a third time.
        assertEquals(2, requests.requests.size)

        val fourth = source.latest(limit = 20, offset = 50)
        assertTrue(fourth.items.isEmpty())
        assertFalse(fourth.hasMore)
        assertEquals(2, requests.requests.size)
    }

    // ---------------------------------------------------------------------------------------------
    // search
    // ---------------------------------------------------------------------------------------------

    @Test
    fun `search encodes the query pages by cursor and paces cursor pages with the search gate`() = runBlocking {
        val fakeNow = AtomicLong(0L)
        val sleeps = CopyOnWriteArrayList<Long>()
        val searchGate = EhRequestGate(
            minIntervalMs = EhConstants.SEARCH_INTERVAL_MS,
            clock = { fakeNow.get() },
            sleep = { ms ->
                sleeps += ms
                fakeNow.addAndGet(ms)
            },
        )
        val requests = server.route { req ->
            when {
                req.encodedPath == "/" && req.queryParameter("f_search") == "blue archive" &&
                    req.queryParameter("next") == null ->
                    htmlResponse(
                        listPageHtml(
                            (2001..2025).map { listRow(it.toString(), title = "Blue $it") },
                            "https://e-hentai.org/?f_search=blue%20archive&next=s2",
                        ),
                    )
                req.encodedPath == "/" && req.queryParameter("f_search") == "blue archive" &&
                    req.queryParameter("next") == "s2" ->
                    htmlResponse(
                        listPageHtml((2026..2050).map { listRow(it.toString(), title = "Blue $it") }, null),
                    )
                else -> null
            }
        }
        val site = EhSiteClient(
            client = client,
            baseUrl = siteBase(),
            generalGate = EhRequestGate(0L),
            searchGate = searchGate,
            maxAttempts = 1,
            retryDelay = {},
        )
        val source = EhSource(site)

        val first = source.search(SearchFilters(query = "  blue archive  "), limit = 20, offset = 0)
        assertEquals(20, first.items.size)
        assertEquals((2001..2020).map { "$it-${tokenFor(it.toString())}" }, first.items.map { it.id })
        assertTrue(first.hasMore)
        assertEquals("Blue 2001", first.items.first().title)
        assertTrue(first.items.first().coverUrl!!.startsWith("ehimg://cover/2001/"))
        assertEquals(ContentRating.PORNOGRAPHIC, first.items.first().contentRating)
        assertEquals(1, requests.requests.size)
        val firstRequest = requests.requests[0]
        assertEquals("/", firstRequest.encodedPath)
        assertEquals("f_search=blue%20archive", firstRequest.encodedQuery)
        assertNull(firstRequest.queryParameter("next"))
        assertNull(firstRequest.queryParameter("page"))
        assertEquals(EhConstants.USER_AGENT, firstRequest.getHeader("User-Agent"))
        assertEquals(EhConstants.ACCEPT_HTML, firstRequest.getHeader("Accept"))
        assertEquals(EhConstants.ACCEPT_LANGUAGE, firstRequest.getHeader("Accept-Language"))
        assertEquals("${siteBase()}/", firstRequest.getHeader("Referer"))
        assertTrue(sleeps.isEmpty())

        val second = source.search(SearchFilters(query = "blue archive"), limit = 20, offset = 20)
        assertEquals(20, second.items.size)
        assertEquals((2021..2040).map { "$it-${tokenFor(it.toString())}" }, second.items.map { it.id })
        assertTrue(second.hasMore)
        assertEquals(2, requests.requests.size)
        val secondRequest = requests.requests[1]
        assertEquals("/", secondRequest.encodedPath)
        assertEquals("blue archive", secondRequest.queryParameter("f_search"))
        assertEquals("s2", secondRequest.queryParameter("next"))
        assertNull(secondRequest.queryParameter("page"))
        assertEquals(EhConstants.USER_AGENT, secondRequest.getHeader("User-Agent"))
        assertEquals("${siteBase()}/", secondRequest.getHeader("Referer"))
        assertEquals(
            "cursor pages must acquire the search gate",
            listOf(EhConstants.SEARCH_INTERVAL_MS),
            sleeps.toList(),
        )

        val third = source.search(SearchFilters(query = "blue archive"), limit = 20, offset = 40)
        assertEquals(10, third.items.size)
        assertEquals((2041..2050).map { "$it-${tokenFor(it.toString())}" }, third.items.map { it.id })
        assertFalse(third.hasMore)
        assertEquals(2, requests.requests.size)
        assertEquals(listOf(EhConstants.SEARCH_INTERVAL_MS), sleeps.toList())
    }

    @Test
    fun `search sessions are keyed by trimmed query and isolated`() = runBlocking {
        val requests = server.route { req ->
            when {
                req.encodedPath == "/" && req.queryParameter("f_search") == "blue" &&
                    req.queryParameter("next") == null ->
                    htmlResponse(
                        listPageHtml((2101..2125).map { listRow(it.toString()) }, "https://e-hentai.org/?next=blue2"),
                    )
                req.encodedPath == "/" && req.queryParameter("next") == "blue2" ->
                    htmlResponse(listPageHtml((2126..2130).map { listRow(it.toString()) }, null))
                req.encodedPath == "/" && req.queryParameter("f_search") == "other" ->
                    htmlResponse(listPageHtml((2201..2205).map { listRow(it.toString()) }, null))
                else -> null
            }
        }
        val source = EhSource(siteClient())

        val blueFirst = source.search(SearchFilters(query = "blue"), limit = 20, offset = 0)
        assertEquals(20, blueFirst.items.size)
        assertTrue(blueFirst.hasMore)
        assertEquals(1, requests.requests.size)

        val other = source.search(SearchFilters(query = "other"), limit = 20, offset = 0)
        assertEquals((2201..2205).map { "$it-${tokenFor(it.toString())}" }, other.items.map { it.id })
        assertFalse(other.hasMore)
        assertEquals(2, requests.requests.size)
        assertEquals("other", requests.requests[1].queryParameter("f_search"))
        assertNull(requests.requests[1].queryParameter("next"))

        // A trimmed spelling of "blue" resumes the blue session, including its stored cursor.
        val blueNext = source.search(SearchFilters(query = "  blue  "), limit = 20, offset = 20)
        assertEquals((2121..2130).map { "$it-${tokenFor(it.toString())}" }, blueNext.items.map { it.id })
        assertEquals(10, blueNext.items.size)
        assertFalse(blueNext.hasMore)
        assertEquals(3, requests.requests.size)
        assertEquals("blue2", requests.requests[2].queryParameter("next"))

        // Re-reading offset 0 uses the accumulated session without any request.
        val blueAgain = source.search(SearchFilters(query = "blue"), limit = 20, offset = 0)
        assertEquals((2101..2120).map { "$it-${tokenFor(it.toString())}" }, blueAgain.items.map { it.id })
        assertTrue(blueAgain.hasMore)
        assertEquals(3, requests.requests.size)
    }

    @Test
    fun `search blank query uses latest and no hits returns an empty page`() = runBlocking {
        val requests = server.route { req ->
            when {
                req.encodedPath == "/" && req.encodedQuery == null ->
                    htmlResponse(listPageHtml(listOf(listRow("2301"), listRow("2302")), null))
                req.encodedPath == "/" && req.queryParameter("f_search") == "zzz" -> htmlResponse(noHitsHtml())
                req.encodedPath == "/" && req.queryParameter("f_search") == "empty" ->
                    htmlResponse(listPageHtml(emptyList(), null))
                else -> null
            }
        }
        val source = EhSource(siteClient())

        val blank = source.search(SearchFilters(query = "   "), limit = 20, offset = 0)
        assertEquals(
            listOf("2301-${tokenFor("2301")}", "2302-${tokenFor("2302")}"),
            blank.items.map { it.id },
        )
        assertFalse(blank.hasMore)
        assertEquals("/", requests.requests[0].encodedPath)
        assertNull(requests.requests[0].encodedQuery)

        val noHits = source.search(SearchFilters(query = "zzz"), limit = 20, offset = 0)
        assertTrue(noHits.items.isEmpty())
        assertFalse(noHits.hasMore)
        assertEquals("f_search=zzz", requests.requests[1].encodedQuery)

        val emptyPage = source.search(SearchFilters(query = "empty"), limit = 20, offset = 0)
        assertTrue(emptyPage.items.isEmpty())
        assertFalse(emptyPage.hasMore)
        assertEquals(3, requests.requests.size)
    }

    // ---------------------------------------------------------------------------------------------
    // popular
    // ---------------------------------------------------------------------------------------------

    @Test
    fun `popular slices one cached fetch and never follows cursors`() = runBlocking {
        val requests = server.route { req ->
            if (req.encodedPath == "/popular" && req.encodedQuery == null) {
                htmlResponse(
                    listPageHtml(
                        (3001..3070).map { listRow(it.toString()) },
                        "https://e-hentai.org/?next=never",
                    ),
                )
            } else {
                null
            }
        }
        val source = EhSource(siteClient())

        val first = source.popular(limit = 20, offset = 0)
        assertEquals(20, first.items.size)
        assertEquals((3001..3020).map { "$it-${tokenFor(it.toString())}" }, first.items.map { it.id })
        assertTrue(first.hasMore)
        assertEquals(70, first.total)
        assertEquals(1, requests.requests.size)
        assertEquals("/popular", requests.requests[0].encodedPath)
        assertNull(requests.requests[0].encodedQuery)
        assertEquals(EhConstants.USER_AGENT, requests.requests[0].getHeader("User-Agent"))
        assertTrue(first.items.first().coverUrl!!.startsWith("ehimg://cover/3001/"))
        assertEquals(ContentRating.PORNOGRAPHIC, first.items.first().contentRating)
        assertEquals(listOf("female:big breasts", "language:japanese"), first.items.first().tags)

        val second = source.popular(limit = 20, offset = 20)
        assertEquals((3021..3040).map { "$it-${tokenFor(it.toString())}" }, second.items.map { it.id })
        assertTrue(second.hasMore)
        assertEquals(70, second.total)
        assertEquals(1, requests.requests.size)

        val last = source.popular(limit = 20, offset = 60)
        assertEquals((3061..3070).map { "$it-${tokenFor(it.toString())}" }, last.items.map { it.id })
        assertFalse(last.hasMore)
        assertEquals(70, last.total)
        assertEquals(1, requests.requests.size)

        val edge = source.popular(limit = 5, offset = 68)
        assertEquals((3069..3070).map { "$it-${tokenFor(it.toString())}" }, edge.items.map { it.id })
        assertFalse(edge.hasMore)
        assertEquals(70, edge.total)

        val beyond = source.popular(limit = 20, offset = 70)
        assertTrue(beyond.items.isEmpty())
        assertFalse(beyond.hasMore)
        assertEquals(70, beyond.total)
        assertEquals(1, requests.requests.size)
        assertTrue(requests.requests.none { it.queryParameter("next") != null })
    }

    // ---------------------------------------------------------------------------------------------
    // manga / chapters / pages
    // ---------------------------------------------------------------------------------------------

    @Test
    fun `manga detail and chapters map fields and share one cached fetch`() = runBlocking {
        val gid = "5001"
        val token = tokenFor(gid)
        val galleryId = "$gid-$token"
        val postedAt = LocalDateTime.of(2024, 5, 6, 7, 8).toInstant(ZoneOffset.UTC).toEpochMilli()
        val requests = server.route { req ->
            if (req.encodedPath == "/g/$gid/$token/" && req.encodedQuery == null) {
                htmlResponse(galleryDetailHtml(gid))
            } else {
                null
            }
        }
        val source = EhSource(siteClient())

        val manga = source.manga(galleryId)
        assertEquals("ehentai", manga.sourceId)
        assertEquals(galleryId, manga.id)
        assertEquals("Gallery 5001", manga.title)
        assertEquals("Japanese 5001", manga.altTitle)
        assertNull(manga.description)
        assertEquals(EhImageUrl.buildCover(gid, token, "https://ehgt.org/g/5001-cover.jpg"), manga.coverUrl)
        assertTrue(manga.coverUrl!!.startsWith("ehimg://cover/5001/"))
        assertEquals("uploader5001", manga.author)
        assertEquals(PublicationStatus.UNKNOWN, manga.status)
        assertEquals(ContentRating.PORNOGRAPHIC, manga.contentRating)
        assertEquals(
            listOf("language:japanese", "female:big breasts", "female:stockings"),
            manga.tags,
        )
        assertEquals("ja", manga.originalLanguage)
        assertEquals(listOf("ja"), manga.availableLanguages)
        assertNull(manga.latestChapter)
        assertEquals(postedAt, manga.updatedAt)

        val chapters = source.chapters(galleryId, offset = 0, limit = 10)
        assertEquals(1, chapters.items.size)
        assertFalse(chapters.hasMore)
        assertEquals(1, chapters.total)
        val chapter = chapters.items.single()
        assertEquals("ehentai", chapter.sourceId)
        assertEquals(galleryId, chapter.id)
        assertEquals(galleryId, chapter.mangaId)
        assertEquals("全 27 页", chapter.title)
        assertEquals("1", chapter.number)
        assertEquals("ja", chapter.language)
        assertEquals(27, chapter.pageCount)
        assertEquals(postedAt, chapter.publishedAt)
        assertTrue(chapter.isReadable)
        assertFalse(chapter.id.contains('/'))

        val slicePastEnd = source.chapters(galleryId, offset = 1, limit = 10)
        assertTrue(slicePastEnd.items.isEmpty())
        assertFalse(slicePastEnd.hasMore)
        assertEquals(1, slicePastEnd.total)

        assertEquals(manga, source.manga(galleryId))
        assertEquals(chapters, source.chapters(galleryId, offset = 0, limit = 10))
        assertEquals(1, requests.requests.size)
    }

    @Test
    fun `pages collect every gallery batch in order and cache the page list`() = runBlocking {
        val gid = "5001"
        val token = tokenFor(gid)
        val galleryId = "$gid-$token"
        val requests = server.route { req ->
            when {
                req.encodedPath == "/g/$gid/$token/" && req.encodedQuery == null ->
                    htmlResponse(galleryDetailHtml(gid))
                req.encodedPath == "/g/$gid/$token/" && req.encodedQuery == "p=1" ->
                    htmlResponse(
                        galleryBatchHtml(
                            gid = gid,
                            pages = listOf(27, 22, 21, 25, 23, 27, 24, 26),
                            showingStart = 21,
                            showingEnd = 27,
                            totalPages = 27,
                        ),
                    )
                else -> null
            }
        }
        val source = EhSource(siteClient())

        val pages = source.pages(galleryId, dataSaver = false)
        assertEquals(27, pages.size)
        assertEquals((0..26).toList(), pages.map { it.index })
        assertEquals(
            (1..27).map { page -> EhImageUrl.buildPage(gid, token, page, pTokenFor(gid, page)) },
            pages.map { it.imageUrl },
        )
        pages.forEachIndexed { index, page ->
            assertTrue(page.imageUrl.startsWith("ehimg://page/"))
            val parsed = EhImageUrl.parse(page.imageUrl)!!
            assertEquals(gid, parsed.gid)
            assertEquals(token, parsed.galleryToken)
            assertEquals(index + 1, parsed.pageNumber)
            assertEquals(pTokenFor(gid, index + 1), parsed.pToken)
        }
        assertEquals(listOf("p=1"), requests.requests.filter { it.encodedQuery != null }.map { it.encodedQuery })
        assertEquals(1, requests.requests.count { it.encodedQuery == null })

        // Repeat calls return the same full list from cache; dataSaver is ignored.
        val again = source.pages(galleryId, dataSaver = true)
        assertEquals(pages, again)
        assertEquals(2, requests.requests.size)

        // Detail fetched by pages() is cached for manga()/chapters() too.
        assertEquals("Gallery 5001", source.manga(galleryId).title)
        assertEquals(1, source.chapters(galleryId, 0, 10).items.size)
        assertEquals(2, requests.requests.size)
    }

    @Test
    fun `concurrent manga chapters and pages share one detail and batch fetch`() = runBlocking {
        val gid = "5001"
        val token = tokenFor(gid)
        val galleryId = "$gid-$token"
        val requests = server.route { req ->
            when {
                req.encodedPath == "/g/$gid/$token/" && req.encodedQuery == null ->
                    htmlResponse(galleryDetailHtml(gid)).setBodyDelay(150, TimeUnit.MILLISECONDS)
                req.encodedPath == "/g/$gid/$token/" && req.encodedQuery == "p=1" ->
                    htmlResponse(
                        galleryBatchHtml(
                            gid = gid,
                            pages = listOf(21, 22, 23, 24, 25, 26, 27),
                            showingStart = 21,
                            showingEnd = 27,
                            totalPages = 27,
                        ),
                    ).setBodyDelay(150, TimeUnit.MILLISECONDS)
                else -> null
            }
        }
        val source = EhSource(siteClient())

        withTimeout(8_000L) {
            coroutineScope {
                val mangaA = async(Dispatchers.Default) { source.manga(galleryId) }
                val chaptersA = async(Dispatchers.Default) { source.chapters(galleryId, 0, 10) }
                val pagesA = async(Dispatchers.Default) { source.pages(galleryId, false) }
                val pagesB = async(Dispatchers.Default) { source.pages(galleryId, false) }
                val mangaB = async(Dispatchers.Default) { source.manga(galleryId) }
                listOf(mangaA, chaptersA, pagesA, pagesB, mangaB).awaitAll()

                assertEquals("Gallery 5001", mangaA.await().title)
                assertEquals("Gallery 5001", mangaB.await().title)
                assertEquals(27, chaptersA.await().items.single().pageCount)
                val pages = pagesA.await()
                assertEquals(27, pages.size)
                assertEquals(pages, pagesB.await())
                assertEquals(
                    EhImageUrl.buildPage(gid, token, 27, pTokenFor(gid, 27)),
                    pages.last().imageUrl,
                )
            }
        }

        assertEquals(1, requests.requests.count { it.encodedQuery == null })
        assertEquals(1, requests.requests.count { it.encodedQuery == "p=1" })
        assertEquals(2, requests.requests.size)
    }

    @Test
    fun `pages reconciles understated detail length with batch total and does not truncate`() =
        runBlocking {
            val gid = "8101"
            val token = tokenFor(gid)
            val galleryId = "$gid-$token"
            server.route { req ->
                if (req.encodedPath != "/g/$gid/$token/") return@route null
                when (req.queryParameter("p")) {
                    null -> htmlResponse(
                        galleryDetailHtml(gid, pageCount = 20, pages = (1..20).toList()),
                    )
                    "1" -> htmlResponse(
                        galleryBatchHtml(
                            gid = gid,
                            pages = (21..27).toList(),
                            showingStart = 21,
                            showingEnd = 27,
                            totalPages = 27,
                        ),
                    )
                    else -> null
                }
            }
            val source = EhSource(siteClient())
            val pages = source.pages(galleryId, dataSaver = false)
            assertEquals(27, pages.size)
            assertEquals(0, pages.first().index)
            assertEquals(26, pages.last().index)
            assertTrue(pages.last().imageUrl.contains("/27/"))
        }

    @Test
    fun `pages rejects detail count when batch reports more pages than returned`() = runBlocking {
        val gid = "8201"
        val token = tokenFor(gid)
        val galleryId = "$gid-$token"
        server.route { req ->
            if (req.encodedPath != "/g/$gid/$token/") return@route null
            when (req.queryParameter("p")) {
                null -> htmlResponse(
                    galleryDetailHtml(gid, pageCount = 27, pages = (1..20).toList()),
                )
                "1" -> htmlResponse(
                    galleryBatchHtml(
                        gid = gid,
                        pages = (21..27).toList(),
                        showingStart = 21,
                        showingEnd = 27,
                        totalPages = 30,
                    ),
                )
                else -> htmlResponse(galleryBatchHtml(gid, emptyList()))
            }
        }
        val source = EhSource(siteClient())
        expectFailure<SourceException.Parse> { source.pages(galleryId, dataSaver = false) }
        Unit
    }

    @Test
    fun `pages never returns a truncated chapter`() = runBlocking {
        data class Case(
            val name: String,
            val batchPages: List<Int>,
            val expectSecondBatch: Boolean,
        )

        val cases = listOf(
            Case("missing pages", listOf(21, 22, 23, 24, 25), expectSecondBatch = true),
            Case("duplicate refs", listOf(21, 22, 21, 22, 23, 24, 25, 25), expectSecondBatch = true),
            Case("clamped to first batch", (1..20).toList(), expectSecondBatch = false),
            Case("gap and out-of-range pages", listOf(21, 22, 23, 24, 25, 26, 28), expectSecondBatch = false),
        )
        val gid = "5002"
        val token = tokenFor(gid)
        val galleryId = "$gid-$token"

        for (case in cases) {
            val requests = server.route { req ->
                when {
                    req.encodedPath == "/g/$gid/$token/" && req.encodedQuery == null ->
                        htmlResponse(galleryDetailHtml(gid))
                    req.encodedPath == "/g/$gid/$token/" && req.encodedQuery == "p=1" ->
                        htmlResponse(
                            galleryBatchHtml(
                                gid = gid,
                                pages = case.batchPages,
                                showingStart = 21,
                                showingEnd = 27,
                                totalPages = 27,
                            ),
                        )
                    req.encodedPath == "/g/$gid/$token/" && req.encodedQuery?.startsWith("p=") == true ->
                        htmlResponse(galleryBatchHtml(gid, pages = emptyList()))
                    else -> null
                }
            }
            val source = EhSource(siteClient())

            expectFailure<SourceException.Parse> { source.pages(galleryId, dataSaver = false) }

            val batchRequests = requests.requests.filter { it.encodedQuery != null }
            assertEquals(
                "${case.name}: p=1 fetch count",
                1,
                batchRequests.count { it.encodedQuery == "p=1" },
            )
            assertEquals(
                "${case.name}: p=2 fetch count",
                if (case.expectSecondBatch) 1 else 0,
                batchRequests.count { it.encodedQuery == "p=2" },
            )
            assertEquals(
                "${case.name}: detail fetch count",
                1,
                requests.requests.count { it.encodedQuery == null },
            )
        }
    }

    @Test
    fun `invalid ids never hit the network and broken gallery pages surface typed errors`() =
        runBlocking {
            val requests = server.route { req ->
                when (req.encodedPath) {
                    "/g/9999/deadbeef00/" ->
                        htmlResponse(
                            "<html><head><title>E-Hentai Galleries</title></head>" +
                                "<body><h1>Gallery Not Found</h1></body></html>",
                        )
                    "/g/9998/deadbeef00/" -> MockResponse().setResponseCode(404)
                    "/g/9997/deadbeef00/" -> htmlResponse("<html><body><p>hello</p></body></html>")
                    "/g/9996/deadbeef00/" -> htmlResponse(
                        galleryDetailHtml(gid = "1111", token = tokenFor("1111")),
                    )
                    else -> null
                }
            }
            val source = EhSource(siteClient())

            val invalidIds = listOf(
                "",
                "5001",
                "5001-",
                "-abc123",
                "abc-123",
                "5001-abc_def",
                "5001/abc",
                "5001-abc/def",
                "5001-abc#1",
                "5001-abc?x=1",
            )
            for (id in invalidIds) {
                expectFailure<SourceException.NotFound> { source.manga(id) }
                expectFailure<SourceException.NotFound> { source.chapters(id, 0, 10) }
                expectFailure<SourceException.NotFound> { source.pages(id, false) }
            }
            assertTrue("invalid ids must not reach the server", requests.requests.isEmpty())

            expectFailure<SourceException.NotFound> { source.manga("9999-deadbeef00") }
            assertEquals(1, requests.requests.size)
            assertEquals("/g/9999/deadbeef00/", requests.requests[0].encodedPath)

            expectFailure<SourceException.NotFound> { source.manga("9998-deadbeef00") }
            assertEquals(2, requests.requests.size)

            expectFailure<SourceException.Parse> { source.manga("9997-deadbeef00") }
            assertEquals(3, requests.requests.size)

            expectFailure<SourceException.Parse> { source.manga("9996-deadbeef00") }
            assertEquals(4, requests.requests.size)
        }

    // ---------------------------------------------------------------------------------------------
    // cache clearing / reset
    // ---------------------------------------------------------------------------------------------

    @Test
    fun `clearTransientCache clears list search popular detail and page caches and resolved runtime`() =
        runBlocking {
            val gid = "5001"
            val token = tokenFor(gid)
            val galleryId = "$gid-$token"
            val fresh = AtomicBoolean(false)
            val requests = server.route { req ->
                when {
                    req.encodedPath == "/" && req.encodedQuery == null ->
                        htmlResponse(listPageHtml(listOf(listRow(if (fresh.get()) "7101" else "7001")), null))
                    req.encodedPath == "/popular" ->
                        htmlResponse(listPageHtml(listOf(listRow(if (fresh.get()) "7201" else "7002")), null))
                    req.encodedPath == "/" && req.queryParameter("f_search") == "q" ->
                        htmlResponse(listPageHtml(listOf(listRow(if (fresh.get()) "7301" else "7003")), null))
                    req.encodedPath == "/g/$gid/$token/" && req.encodedQuery == null ->
                        htmlResponse(galleryDetailHtml(gid))
                    req.encodedPath == "/g/$gid/$token/" && req.encodedQuery == "p=1" ->
                        htmlResponse(galleryBatchHtml(gid, (21..27).toList(), 21, 27, 27))
                    else -> null
                }
            }
            val runtime = EhRuntimeState(clock = { 1_000L })
            val source = EhSource(siteClient(), runtime = runtime)

            assertEquals("7001-${tokenFor("7001")}", source.latest(20, 0).items.single().id)
            assertEquals("7001-${tokenFor("7001")}", source.latest(20, 0).items.single().id)
            assertEquals("7002-${tokenFor("7002")}", source.popular(20, 0).items.single().id)
            assertEquals("7002-${tokenFor("7002")}", source.popular(20, 0).items.single().id)
            assertEquals(
                "7003-${tokenFor("7003")}",
                source.search(SearchFilters(query = "q"), 20, 0).items.single().id,
            )
            assertEquals(
                "7003-${tokenFor("7003")}",
                source.search(SearchFilters(query = "q"), 20, 0).items.single().id,
            )
            assertEquals("Gallery 5001", source.manga(galleryId).title)
            assertEquals("Gallery 5001", source.manga(galleryId).title)
            assertEquals(27, source.pages(galleryId, false).size)
            assertEquals(27, source.pages(galleryId, false).size)
            assertEquals(5, requests.requests.size)

            runtime.putResolved(
                "/s/ptoken/$gid-1",
                EhResolvedImage("https://img.example/1.jpg", null, null, null, 1_000L),
            )
            assertNotNull(runtime.getResolved("/s/ptoken/$gid-1"))

            fresh.set(true)
            source.clearTransientCache()
            assertNull(runtime.getResolved("/s/ptoken/$gid-1"))

            assertEquals("7101-${tokenFor("7101")}", source.latest(20, 0).items.single().id)
            assertEquals("7201-${tokenFor("7201")}", source.popular(20, 0).items.single().id)
            assertEquals(
                "7301-${tokenFor("7301")}",
                source.search(SearchFilters(query = "q"), 20, 0).items.single().id,
            )
            assertEquals("Gallery 5001", source.manga(galleryId).title)
            assertEquals(27, source.pages(galleryId, false).size)
            assertEquals(10, requests.requests.size)
        }

    @Test
    fun `resetNetworkState clears caches runtime and resets site gates`() = runBlocking {
        val gid = "5001"
        val token = tokenFor(gid)
        val galleryId = "$gid-$token"
        val requests = server.route { req ->
            when {
                req.encodedPath == "/" && req.encodedQuery == null ->
                    htmlResponse(listPageHtml(listOf(listRow("8001")), null))
                req.encodedPath == "/g/$gid/$token/" && req.encodedQuery == null ->
                    htmlResponse(galleryDetailHtml(gid))
                else -> null
            }
        }
        val now = AtomicLong(0L)
        val sleeps = CopyOnWriteArrayList<Long>()
        val generalGate = EhRequestGate(
            minIntervalMs = EhConstants.SITE_INTERVAL_MS,
            clock = { now.get() },
            sleep = { ms ->
                sleeps += ms
                now.addAndGet(ms)
            },
        )
        val site = EhSiteClient(
            client = client,
            baseUrl = siteBase(),
            generalGate = generalGate,
            searchGate = EhRequestGate(0L),
            maxAttempts = 1,
            retryDelay = {},
        )
        val runtime = EhRuntimeState(clock = { now.get() })
        val source = EhSource(siteClient = site, runtime = runtime)

        runtime.putResolved(
            "/s/ptoken/$gid-1",
            EhResolvedImage("https://img.example/1.jpg", "rk", 100, 200, now.get()),
        )
        assertNotNull(runtime.getResolved("/s/ptoken/$gid-1"))
        assertEquals("8001-${tokenFor("8001")}", source.latest(20, 0).items.single().id)
        assertEquals("Gallery 5001", source.manga(galleryId).title)
        assertEquals(listOf(EhConstants.SITE_INTERVAL_MS), sleeps.toList())
        assertEquals(2, requests.requests.size)

        source.resetNetworkState()

        assertNull(runtime.getResolved("/s/ptoken/$gid-1"))
        assertEquals("8001-${tokenFor("8001")}", source.latest(20, 0).items.single().id)
        assertEquals("latest session cache must be cleared", 3, requests.requests.size)
        // The site gate was reset, so the refetch did not sleep even though fake time has not
        // advanced past the interval since the previous grant.
        assertEquals(listOf(EhConstants.SITE_INTERVAL_MS), sleeps.toList())

        assertEquals("Gallery 5001", source.manga(galleryId).title)
        assertEquals("detail cache must be cleared", 4, requests.requests.size)
        assertEquals(
            listOf(EhConstants.SITE_INTERVAL_MS, EhConstants.SITE_INTERVAL_MS),
            sleeps.toList(),
        )
    }

    @Test
    fun `clearTransientCache ignores stale in-flight detail write`() = runBlocking {
        val gid = "6001"
        val token = tokenFor(gid)
        val galleryId = "$gid-$token"
        val started = CompletableDeferred<Unit>()
        val detailRequests = AtomicInteger(0)
        server.route { req ->
            if (req.encodedPath == "/g/$gid/$token/" && req.encodedQuery == null) {
                if (detailRequests.incrementAndGet() == 1) {
                    started.complete(Unit)
                    htmlResponse(galleryDetailHtml(gid)).setBodyDelay(300, TimeUnit.MILLISECONDS)
                } else {
                    htmlResponse(galleryDetailHtml(gid))
                }
            } else {
                null
            }
        }
        val source = EhSource(siteClient())

        val first = async(Dispatchers.Default) { source.manga(galleryId) }
        withTimeout(5_000L) { started.await() }
        source.clearTransientCache()
        assertEquals("Gallery 6001", first.await().title)

        assertEquals("Gallery 6001", source.manga(galleryId).title)
        assertEquals(2, detailRequests.get())
    }

    // ---------------------------------------------------------------------------------------------
    // EhSiteClient behavior
    // ---------------------------------------------------------------------------------------------

    @Test
    fun `site failures map to typed source exceptions`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(509))
        val limitedSource = EhSource(siteClient(maxAttempts = 3, retryDelay = {}))
        val limited = expectFailure<SourceException.RateLimited> { limitedSource.latest(20, 0) }
        assertEquals(60L, limited.retryAfterSeconds)
        assertEquals(1, server.requestCount)

        server.enqueue(htmlResponse("<html><body><p>hello</p></body></html>"))
        expectFailure<SourceException.Parse> { EhSource(siteClient()).latest(20, 0) }

        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST))
        expectFailure<SourceException.Network> { EhSource(siteClient()).latest(20, 0) }

        server.enqueue(MockResponse().setResponseCode(404))
        expectFailure<SourceException.NotFound> { EhSource(siteClient()).latest(20, 0) }
        Unit
    }

    @Test
    fun `site client retries transient errors with exponential backoff and rethrows the last failure`() =
        runBlocking {
            val delays = mutableListOf<Long>()
            val site = siteClient(maxAttempts = 3, retryDelay = { delays += it })

            server.enqueue(MockResponse().setResponseCode(500))
            server.enqueue(MockResponse().setResponseCode(502))
            server.enqueue(htmlResponse("<html>ok</html>"))
            assertEquals("<html>ok</html>", site.getPage("/"))
            assertEquals(listOf(1_000L, 2_000L), delays)
            assertEquals(3, server.requestCount)

            delays.clear()
            val failing = siteClient(maxAttempts = 3, retryDelay = { delays += it })
            repeat(3) { server.enqueue(MockResponse().setResponseCode(503)) }
            val error = expectFailure<SourceException.Http> { failing.getPage("/") }
            assertEquals(503, error.code)
            assertEquals(listOf(1_000L, 2_000L), delays)
            assertEquals(6, server.requestCount)

            delays.clear()
            server.route { req ->
                if (req.encodedPath == "/" && req.encodedQuery == null) {
                    htmlResponse(listPageHtml(listOf(listRow("4101")), null))
                } else {
                    null
                }
            }
            val attempts = AtomicInteger(0)
            val flakyClient = OkHttpClient.Builder()
                .callTimeout(5, TimeUnit.SECONDS)
                .retryOnConnectionFailure(false)
                .addInterceptor { chain ->
                    if (attempts.incrementAndGet() <= 2) throw IOException("temporary network failure")
                    chain.proceed(chain.request())
                }
                .build()
            val flakySite = EhSiteClient(
                client = flakyClient,
                baseUrl = siteBase(),
                generalGate = EhRequestGate(0L),
                searchGate = EhRequestGate(0L),
                maxAttempts = 3,
                retryDelay = { delays += it },
            )
            val page = EhSource(flakySite).latest(20, 0)
            assertEquals(listOf("4101-${tokenFor("4101")}"), page.items.map { it.id })
            assertEquals(listOf(1_000L, 2_000L), delays)
            assertEquals(3, attempts.get())
        }

    @Test
    fun `huge retry-after is not slept under source locks`() = runBlocking {
        val delays = mutableListOf<Long>()
        server.enqueue(
            MockResponse()
                .setResponseCode(429)
                .setHeader("Retry-After", "3600"),
        )
        val site = siteClient(maxAttempts = 3, retryDelay = { delays += it })
        val source = EhSource(site)

        val error = expectFailure<SourceException.RateLimited> { source.latest(20, 0) }
        assertEquals(3600L, error.retryAfterSeconds)
        assertTrue(delays.isEmpty())
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `site client honors retry-after on 429 and fails fast on 509`() = runBlocking {
        val delays = mutableListOf<Long>()
        val site = siteClient(maxAttempts = 3, retryDelay = { delays += it })

        server.enqueue(MockResponse().setResponseCode(429).setHeader("Retry-After", "5"))
        server.enqueue(htmlResponse("<html>ok</html>"))
        assertEquals("<html>ok</html>", site.getPage("/"))
        assertEquals(listOf(5_000L), delays)

        delays.clear()
        server.enqueue(MockResponse().setResponseCode(429).setHeader("Retry-After", "1"))
        server.enqueue(htmlResponse("<html>ok</html>"))
        assertEquals("<html>ok</html>", site.getPage("/"))
        assertEquals(listOf(1_000L), delays)

        delays.clear()
        server.enqueue(MockResponse().setResponseCode(429))
        server.enqueue(htmlResponse("<html>ok</html>"))
        assertEquals("<html>ok</html>", site.getPage("/"))
        assertEquals(listOf(1_000L), delays)

        delays.clear()
        val before = server.requestCount
        server.enqueue(MockResponse().setResponseCode(509))
        server.enqueue(htmlResponse("<html>never used</html>"))
        val limited = expectFailure<SourceException.RateLimited> { site.getPage("/") }
        assertEquals(60L, limited.retryAfterSeconds)
        assertTrue(delays.isEmpty())
        assertEquals(before + 1, server.requestCount)
    }

    @Test
    fun `site client does not retry 403 404 or 400 but retries 408`() = runBlocking {
        val delays = mutableListOf<Long>()
        val site = siteClient(maxAttempts = 3, retryDelay = { delays += it })

        server.enqueue(MockResponse().setResponseCode(403))
        val forbidden = expectFailure<SourceException.Http> { site.getPage("/g/1/aaaa111111/") }
        assertEquals(403, forbidden.code)
        assertEquals(1, server.requestCount)

        server.enqueue(MockResponse().setResponseCode(404))
        expectFailure<SourceException.NotFound> { site.getPage("/g/1/aaaa111111/") }
        assertEquals(2, server.requestCount)

        server.enqueue(MockResponse().setResponseCode(400))
        val bad = expectFailure<SourceException.Http> { site.getPage("/") }
        assertEquals(400, bad.code)
        assertEquals(3, server.requestCount)
        assertTrue(delays.isEmpty())

        server.enqueue(MockResponse().setResponseCode(408))
        server.enqueue(htmlResponse("<html>ok</html>"))
        assertEquals("<html>ok</html>", site.getPage("/"))
        assertEquals(listOf(1_000L), delays)
        assertEquals(5, server.requestCount)
    }

    @Test
    fun `site client rebases absolute and relative urls and sends browser headers`() = runBlocking {
        val site = siteClient()
        val base = siteBase()
        repeat(6) { server.enqueue(htmlResponse("<html>ok$it</html>")) }

        assertEquals("<html>ok0</html>", site.getPage("https://e-hentai.org/?next=123&f_search=a%20b"))
        val first = server.takeRequest()
        assertEquals("GET", first.method)
        assertEquals("/", first.requestUrl!!.encodedPath)
        assertEquals("next=123&f_search=a%20b", first.requestUrl!!.encodedQuery)
        assertEquals("$base", "${first.requestUrl!!.scheme}://${first.requestUrl!!.host}:${first.requestUrl!!.port}")
        assertEquals(EhConstants.USER_AGENT, first.getHeader("User-Agent"))
        assertEquals(EhConstants.ACCEPT_HTML, first.getHeader("Accept"))
        assertEquals(EhConstants.ACCEPT_LANGUAGE, first.getHeader("Accept-Language"))
        assertEquals("$base/", first.getHeader("Referer"))
        assertNull(first.getHeader("Cookie"))

        assertEquals(
            "<html>ok1</html>",
            site.getSearchPage("https://exhentai.org/?f_search=blue%20archive&next=abc"),
        )
        val second = server.takeRequest()
        assertEquals("/", second.requestUrl!!.encodedPath)
        assertEquals("f_search=blue%20archive&next=abc", second.requestUrl!!.encodedQuery)
        assertEquals(EhConstants.USER_AGENT, second.getHeader("User-Agent"))
        assertEquals("$base/", second.getHeader("Referer"))

        assertEquals("<html>ok2</html>", site.getViewer("/s/ptoken/123-1?nl=abc"))
        val third = server.takeRequest()
        assertEquals("/s/ptoken/123-1", third.requestUrl!!.encodedPath)
        assertEquals("nl=abc", third.requestUrl!!.query)
        assertEquals(EhConstants.ACCEPT_HTML, third.getHeader("Accept"))

        assertEquals("<html>ok3</html>", site.getPage("/popular"))
        assertEquals("/popular", server.takeRequest().requestUrl!!.encodedPath)

        assertEquals("<html>ok4</html>", site.getPage(server.url("/toplist.php?tl=15").toString()))
        val fifth = server.takeRequest()
        assertEquals("/toplist.php", fifth.requestUrl!!.encodedPath)
        assertEquals("tl=15", fifth.requestUrl!!.query)

        assertEquals("<html>ok5</html>", site.getPage(""))
        assertEquals("/", server.takeRequest().requestUrl!!.encodedPath)
    }

    @Test
    fun `site client reset clears general and search pacing gates`() = runBlocking {
        val now = AtomicLong(0L)
        val sleeps = mutableListOf<Long>()
        fun gate(interval: Long) = EhRequestGate(
            minIntervalMs = interval,
            clock = { now.get() },
            sleep = { ms ->
                sleeps += ms
                now.addAndGet(ms)
            },
        )
        val site = EhSiteClient(
            client = client,
            baseUrl = siteBase(),
            generalGate = gate(800L),
            searchGate = gate(3_000L),
            maxAttempts = 1,
            retryDelay = {},
        )
        repeat(6) { server.enqueue(htmlResponse("<html>ok$it</html>")) }

        site.getPage("/a")
        site.getPage("/b")
        assertEquals(listOf(800L), sleeps.toList())

        site.reset()
        site.getPage("/c")
        assertEquals(listOf(800L), sleeps.toList())

        site.getSearchPage("/?f_search=x")
        assertEquals(listOf(800L), sleeps.toList())
        site.getSearchPage("/?f_search=x&next=2")
        assertEquals(listOf(800L, 3_000L), sleeps.toList())

        site.reset()
        site.getSearchPage("/?f_search=x&next=3")
        assertEquals(listOf(800L, 3_000L), sleeps.toList())
        assertEquals(6, server.requestCount)
    }

    // ---------------------------------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------------------------------

    private fun siteBase(): String = server.url("/").toString().trimEnd('/')

    private fun siteClient(
        maxAttempts: Int = 1,
        retryDelay: suspend (Long) -> Unit = {},
        generalGate: EhRequestGate = EhRequestGate(0L),
        searchGate: EhRequestGate = EhRequestGate(0L),
    ): EhSiteClient = EhSiteClient(
        client = client,
        baseUrl = siteBase(),
        generalGate = generalGate,
        searchGate = searchGate,
        maxAttempts = maxAttempts,
        retryDelay = retryDelay,
    )

    private fun MockWebServer.route(handler: (RecordedRequest) -> MockResponse?): RecordingDispatcher {
        val recording = RecordingDispatcher(handler)
        dispatcher = recording
        return recording
    }

    private fun htmlResponse(html: String): MockResponse = MockResponse()
        .setResponseCode(200)
        .setHeader("Content-Type", "text/html; charset=utf-8")
        .setBody(html)

    private suspend inline fun <reified T : Throwable> expectFailure(
        block: suspend () -> Unit,
    ): T {
        try {
            block()
        } catch (error: Throwable) {
            if (error is T) return error
            throw AssertionError(
                "Expected ${T::class.java.simpleName} but got " +
                    "${error::class.java.simpleName}: ${error.message}",
                error,
            )
        }
        throw AssertionError("Expected ${T::class.java.simpleName} but nothing was thrown")
    }

    private class RecordingDispatcher(
        private val handler: (RecordedRequest) -> MockResponse?,
    ) : Dispatcher() {
        val requests = CopyOnWriteArrayList<RecordedRequest>()

        override fun dispatch(request: RecordedRequest): MockResponse {
            requests += request
            return handler(request) ?: MockResponse().setResponseCode(404).setBody("not found")
        }
    }

    private val RecordedRequest.encodedPath: String get() = requestUrl?.encodedPath.orEmpty()
    private val RecordedRequest.encodedQuery: String? get() = requestUrl?.encodedQuery
    private fun RecordedRequest.queryParameter(name: String): String? =
        requestUrl?.queryParameter(name)

    // Lowercase hex tokens (the parser only accepts [0-9a-f]).
    private fun tokenFor(gid: String): String = "a" + gid.padStart(9, '0')

    private fun pTokenFor(gid: String, page: Int): String = "p${gid}x$page"

    private fun listRow(
        gid: String,
        title: String = "Gallery $gid",
        coverUrl: String? = "https://ehgt.org/t/$gid-01.jpg",
        uploader: String = "uploader$gid",
        pages: Int = 25,
        category: String = "Doujinshi",
        tags: List<String> = listOf("female:big breasts", "language:japanese"),
    ): String {
        val token = tokenFor(gid)
        val href = "https://e-hentai.org/g/$gid/$token/"
        val image = if (coverUrl != null) {
            """<img alt="$title" src="https://ehgt.org/g/blank.gif" data-src="$coverUrl" />"""
        } else {
            """<img alt="$title" />"""
        }
        val tagHtml = tags.joinToString("") { """<div class="gt" title="$it">$it</div>""" }
        return """
            <tr>
              <td class="gl1c glcat"><div class="cn">$category</div></td>
              <td class="gl2c"><a href="$href">$image</a></td>
              <td class="gl3c glname">
                <a href="$href"><div class="glink">$title</div></a>
                $tagHtml
              </td>
              <td class="gl4c glhide">
                <div><a href="https://e-hentai.org/uploader/$uploader">$uploader</a></div>
                <div><div class="gt">$pages pages</div></div>
              </td>
            </tr>
        """.trimIndent()
    }

    private fun listPageHtml(rows: List<String>, nextUrl: String?): String {
        val nextScript = if (nextUrl != null) {
            """<script type="text/javascript">var nexturl = "$nextUrl";</script>"""
        } else {
            ""
        }
        return """
            <!DOCTYPE html>
            <html><head><title>E-Hentai Galleries</title></head>
            <body>
            <table class="itg gltc"><tbody>
            ${rows.joinToString("\n")}
            </tbody></table>
            $nextScript
            </body></html>
        """.trimIndent()
    }

    private fun noHitsHtml(): String = """
        <!DOCTYPE html>
        <html><head><title>E-Hentai Galleries</title></head>
        <body>
        <table class="itg gltc"><tbody></tbody></table>
        <div id="toppane">No hits found</div>
        </body></html>
    """.trimIndent()

    private fun galleryDetailHtml(
        gid: String,
        token: String = tokenFor(gid),
        title: String = "Gallery $gid",
        japaneseTitle: String? = "Japanese $gid",
        coverUrl: String? = "https://ehgt.org/g/$gid-cover.jpg",
        category: String = "Doujinshi",
        uploader: String = "uploader$gid",
        pageCount: Int = 27,
        pages: List<Int> = (1..minOf(pageCount, 20)).toList(),
        posted: String? = "2024-05-06 07:08",
        rating: Double? = 4.5,
        tags: List<Pair<String, String>> = listOf(
            "language" to "japanese",
            "female" to "big breasts",
            "female" to "stockings",
        ),
    ): String {
        val jp = japaneseTitle?.let { """<h1 id="gj">$it</h1>""" }.orEmpty()
        val cover = if (coverUrl != null) {
            """<div id="gd1"><img data-src="$coverUrl" /></div>"""
        } else {
            """<div id="gd1"></div>"""
        }
        val ratingHtml = rating?.let { """<div id="rating_label">Average: $it</div>""" }.orEmpty()
        val postedRow = posted?.let {
            """<tr><td class="gdt1">Posted:</td><td class="gdt2">$it</td></tr>"""
        }.orEmpty()
        val tagRows = tags.joinToString("\n") { (namespace, value) ->
            """<tr><td class="tc">$namespace:</td><td><a href="https://e-hentai.org/tag/$namespace:$value">$value</a></td></tr>"""
        }
        val refs = pages.joinToString("\n") { page ->
            """<a href="https://e-hentai.org/s/${pTokenFor(gid, page)}/$gid-$page"><div class="gdtm"><img src="https://ehgt.org/t/$gid-$page.jpg" /></div></a>"""
        }
        return """
            <!DOCTYPE html>
            <html><head><title>Gallery $gid</title>
            <link rel="canonical" href="https://e-hentai.org/g/$gid/$token/" />
            </head><body>
            <h1 id="gn">$title</h1>
            $jp
            $cover
            $ratingHtml
            <div id="gdc"><div class="cn">$category</div></div>
            <div id="gdn"><a href="https://e-hentai.org/uploader/$uploader">$uploader</a></div>
            <table id="gdd">
              <tr><td class="gdt1">Length:</td><td class="gdt2">$pageCount pages</td></tr>
              $postedRow
            </table>
            <div id="taglist"><table>
            $tagRows
            </table></div>
            <div id="gdt">
            $refs
            </div>
            </body></html>
        """.trimIndent()
    }

    private fun galleryBatchHtml(
        gid: String,
        pages: List<Int>,
        showingStart: Int? = null,
        showingEnd: Int? = null,
        totalPages: Int? = null,
    ): String {
        val token = tokenFor(gid)
        val anchors = pages.joinToString("\n") { page ->
            """<a href="https://e-hentai.org/s/${pTokenFor(gid, page)}/$gid-$page"><div class="gdtm"><img src="https://ehgt.org/t/$gid-$page.jpg" /></div></a>"""
        }
        val gpc = if (showingStart != null && showingEnd != null && totalPages != null) {
            """<p class="gpc">Showing $showingStart-$showingEnd of $totalPages images</p>"""
        } else {
            ""
        }
        return """
            <!DOCTYPE html>
            <html><head><title>Gallery $gid</title>
            <link rel="canonical" href="https://e-hentai.org/g/$gid/$token/" />
            </head><body>
            $gpc
            <div id="gdt">
            $anchors
            </div>
            </body></html>
        """.trimIndent()
    }
}
