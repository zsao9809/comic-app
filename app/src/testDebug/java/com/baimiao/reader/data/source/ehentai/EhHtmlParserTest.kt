package com.baimiao.reader.data.source.ehentai

import com.baimiao.reader.core.model.SourceException
import java.time.LocalDateTime
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class EhHtmlParserTest {

    // ---------------------------------------------------------------------------------------------
    // List
    // ---------------------------------------------------------------------------------------------

    @Test
    fun `compact list parses lazy covers tags pages uploader and category`() {
        val card1 = """
            <tr>
              <td class="gl1c glcat"><div class="cn ct9">Non-H</div></td>
              <td class="gl2c">
                <div class="glthumb"><div>
                  <img src="data:image/gif;base64,R0lGODlhAQABAAAAACw="
                       data-src="//ehgt.org/w/01/001/sample-a.webp" />
                </div></div>
              </td>
              <td class="gl3c glname">
                <a href="https://e-hentai.org/g/1001/abcdef1234/">
                  <div class="glink">Sample Gallery &amp; Friends</div>
                  <div>
                    <div class="gt" title="language:japanese">japanese</div>
                    <div class="gt" title="female:glasses">f:glasses</div>
                    <div class="gt" title="artist:some artist">some artist</div>
                  </div>
                </a>
              </td>
              <td class="gl4c glhide">
                <div><a href="https://e-hentai.org/uploader/alice">alice</a></div>
                <div>1,307 pages</div>
              </td>
            </tr>
        """.trimIndent()
        val card2 = """
            <tr>
              <td class="gl1c"><div class="cn ct1">Misc</div></td>
              <td class="gl2c"><img src="http://localhost:8080/cover-b.jpg" /></td>
              <td class="gl3c">
                <a href="/g/1002/0123abcd45/">
                  <div class="glink">Second Sample</div>
                  <div class="gt">language:chinese</div>
                </a>
              </td>
              <td class="gl4c">
                <div><a href="/uploader/bob">bob</a></div>
                <div>12 pages</div>
              </td>
            </tr>
        """.trimIndent()
        val duplicate = """
            <tr>
              <td class="gl1c"><div class="cn ct1">Misc</div></td>
              <td class="gl2c"><img src="https://ehgt.org/w/02/002/other.webp" /></td>
              <td class="gl3c">
                <a href="https://e-hentai.org/g/1001/abcdef1234/">
                  <div class="glink">Duplicate Should Be Ignored</div>
                </a>
              </td>
              <td class="gl4c"><div>99 pages</div></td>
            </tr>
        """.trimIndent()
        val placeholderCover = """
            <tr>
              <td class="gl1c"><div class="cn">Misc</div></td>
              <td class="gl2c">
                <img src="data:image/gif;base64,R0lGODlhAQABAAAAACw="
                     data-src="https://ehgt.org/g/td.png" />
              </td>
              <td class="gl3c">
                <a href="https://e-hentai.org/g/1003/9999aaaa00/">
                  <div class="glink">Placeholder Cover</div>
                </a>
              </td>
              <td class="gl4c"><div>3 pages</div></td>
            </tr>
        """.trimIndent()
        val relativeCover = """
            <tr>
              <td class="gl1c"><div class="cs">Doujin</div></td>
              <td class="gl2c"><img src="/w/01/relative.webp" /></td>
              <td class="gl3c">
                <a href="https://e-hentai.org/g/1004/feedbeef00/">
                  <div class="glink">Relative Cover</div>
                </a>
              </td>
              <td class="gl4c"><div>5 pages</div></td>
            </tr>
        """.trimIndent()
        val malformed = """
            <tr>
              <td class="gl3c">
                <a href="https://e-hentai.org/g/not-a-gallery/"><div class="glink">Broken</div></a>
              </td>
            </tr>
        """.trimIndent()
        val html = listHtml(
            cards = listOf(card1, card2, duplicate, placeholderCover, relativeCover, malformed)
                .joinToString("\n"),
            nextUrl = "https://e-hentai.org/?f_search=sample&amp;next=12345",
        )

        val page = EhHtmlParser.parseList(html)

        assertEquals("https://e-hentai.org/?f_search=sample&next=12345", page.nextUrl)
        assertEquals(
            listOf("1001-abcdef1234", "1002-0123abcd45", "1003-9999aaaa00", "1004-feedbeef00"),
            page.items.map { it.id },
        )

        val first = page.items[0]
        assertEquals("1001", first.gid)
        assertEquals("abcdef1234", first.token)
        assertEquals("Sample Gallery & Friends", first.title)
        assertEquals("https://ehgt.org/w/01/001/sample-a.webp", first.coverUrl)
        assertEquals("alice", first.uploader)
        assertEquals("Non-H", first.category)
        assertEquals(1307, first.pageCount)
        assertEquals(
            listOf("language:japanese", "female:glasses", "artist:some artist"),
            first.tags,
        )

        val second = page.items[1]
        assertEquals("Second Sample", second.title)
        assertEquals("http://localhost:8080/cover-b.jpg", second.coverUrl)
        assertEquals("bob", second.uploader)
        assertEquals("Misc", second.category)
        assertEquals(12, second.pageCount)
        assertEquals(listOf("language:chinese"), second.tags)

        val third = page.items[2]
        assertNull(third.coverUrl)
        assertEquals(3, third.pageCount)

        val fourth = page.items[3]
        assertEquals("https://e-hentai.org/w/01/relative.webp", fourth.coverUrl)
        assertEquals("Doujin", fourth.category)
    }

    @Test
    fun `list falls back to glname rows and gt text tags`() {
        val html = """
            <!DOCTYPE html>
            <html><head><title>E-Hentai Galleries</title></head><body>
            <table>
              <tr>
                <td class="glname">
                  <a href="https://e-hentai.org/g/555/abc1234567/">
                    <div class="glink">Fallback Row</div>
                    <div class="gt">language:english</div>
                  </a>
                </td>
                <td class="glname"><div><a href="/uploader/carol">carol</a></div><div>5 pages</div></td>
              </tr>
            </table>
            </body></html>
        """.trimIndent()

        val page = EhHtmlParser.parseList(html)

        assertEquals(1, page.items.size)
        val item = page.items.single()
        assertEquals("555-abc1234567", item.id)
        assertEquals("Fallback Row", item.title)
        assertEquals("carol", item.uploader)
        assertEquals(5, item.pageCount)
        assertEquals(listOf("language:english"), item.tags)
        assertNull(item.coverUrl)
    }

    @Test
    fun `extended layout rows parse metadata and tags while malformed-only rows throw`() {
        val extended = """
            <!DOCTYPE html>
            <html><head><title>E-Hentai Galleries</title></head><body>
            <table class="itg glte">
              <tr>
                <td class="gl1e"><div><a href="https://e-hentai.org/g/3316027/8c4fbe8822/">
                  <img src="https://ehgt.org/w/01/821/cover.webp" /></a></div></td>
                <td class="gl2e"><div>
                  <div class="gl3e">
                    <div class="cn ct9">Non-H</div>
                    <div><a href="https://e-hentai.org/uploader/up1">up1</a></div>
                    <div>27 pages</div>
                  </div>
                  <a href="https://e-hentai.org/g/3316027/8c4fbe8822/">
                    <div class="gl4e glname">
                      <div class="glink">Extended Layout Gallery</div>
                      <div><table><tr><td class="tc">language:</td>
                        <td><div class="gt" title="language:english">english</div></td></tr></table></div>
                    </div>
                  </a>
                </div></td>
              </tr>
            </table>
            </body></html>
        """.trimIndent()
        val page = EhHtmlParser.parseList(extended)
        val item = page.items.single()
        assertEquals("3316027-8c4fbe8822", item.id)
        assertEquals("Extended Layout Gallery", item.title)
        assertEquals("https://ehgt.org/w/01/821/cover.webp", item.coverUrl)
        assertEquals("up1", item.uploader)
        assertEquals(27, item.pageCount)
        assertEquals("Non-H", item.category)
        assertEquals(listOf("language:english"), item.tags)

        val malformedOnly = """
            <html><head><title>E-Hentai Galleries</title></head><body>
            <table class="itg gltc"><tr><td class="gl3c">
              <a href="https://e-hentai.org/g/not-a-valid-gallery">bad</a>
            </td></tr></table>
            </body></html>
        """.trimIndent()
        expectError<SourceException.Parse> { EhHtmlParser.parseList(malformedOnly) }
    }

    @Test
    fun `next url reads js variable with entities and single quotes`() {
        assertEquals(
            "https://e-hentai.org/?f_search=a&next=42",
            EhHtmlParser.parseNextUrl(
                """<html><head></head><body><script>var nexturl="https://e-hentai.org/?f_search=a&amp;next=42";</script></body></html>""",
            ),
        )
        assertEquals(
            "https://e-hentai.org/?next=7",
            EhHtmlParser.parseNextUrl(
                """<html><body><script>var  nexturl = 'https://e-hentai.org/?next=7' ;</script></body></html>""",
            ),
        )
        assertEquals(
            "https://e-hentai.org/?f_search=x&next=9",
            EhHtmlParser.parseNextUrl(
                """<html><body><script>var nexturl="https://e-hentai.org/?f_search=x&amp;next=9";</script></body></html>""",
            ),
        )
    }

    @Test
    fun `next url falls back to dnext and unext links`() {
        assertEquals(
            "https://e-hentai.org/?next=77",
            EhHtmlParser.parseNextUrl(
                """<html><body><script>var nexturl="";</script><a id="dnext" href="https://e-hentai.org/?next=77">Next</a></body></html>""",
            ),
        )
        assertEquals(
            "/?next=88",
            EhHtmlParser.parseNextUrl(
                """<html><body><a id="unext" href="/?next=88">Next</a></body></html>""",
            ),
        )
        assertEquals(
            "https://e-hentai.org/?next=99&x=1",
            EhHtmlParser.parseNextUrl(
                """<html><body><a id="dnext" href="https://e-hentai.org/?next=99&amp;x=1">Next</a></body></html>""",
            ),
        )
        assertNull(EhHtmlParser.parseNextUrl("""<html><body><a id="dnext" href="#">Next</a></body></html>"""))
        assertNull(EhHtmlParser.parseNextUrl("""<html><body><script>var nexturl="";</script></body></html>"""))
        assertNull(EhHtmlParser.parseNextUrl(""))
        assertEquals(
            "https://e-hentai.org/?next=5",
            EhHtmlParser.parseNextUrl(
                """<script>var nexturl="#";</script><a id="dnext" href="https://e-hentai.org/?next=5">Next</a>""",
            ),
        )
        assertNull(
            EhHtmlParser.parseNextUrl(
                """<script>var nexturl="javascript:void(0)";</script><a id="dnext" href="#">Next</a>""",
            ),
        )
    }

    @Test
    fun `no hits and valid empty list pages return empty items`() {
        val noHits = """
            <!DOCTYPE html>
            <html><head><title>E-Hentai Galleries</title></head>
            <body><div id="nb"></div><div id="searchbox"></div>
            <p style="text-align:center; font-style:italic">No hits found</p></body></html>
        """.trimIndent()
        val noHitsPage = EhHtmlParser.parseList(noHits)
        assertTrue(noHitsPage.items.isEmpty())
        assertNull(noHitsPage.nextUrl)

        val emptyTable = """
            <html><body>
            <table class="itg gltc"><tr><th>Title</th></tr></table>
            <a id="dnext" href="https://e-hentai.org/?next=42">Next</a>
            </body></html>
        """.trimIndent()
        val emptyPage = EhHtmlParser.parseList(emptyTable)
        assertTrue(emptyPage.items.isEmpty())
        assertEquals("https://e-hentai.org/?next=42", emptyPage.nextUrl)

        val plainNoHits = EhHtmlParser.parseList("<p>No hits found</p>")
        assertTrue(plainNoHits.items.isEmpty())
        assertNull(plainNoHits.nextUrl)
    }

    @Test
    fun `list rejects empty bodies cloudflare and unexpected pages`() {
        expectError<SourceException.Parse> { EhHtmlParser.parseList("   ") }
        expectError<SourceException.Parse> {
            EhHtmlParser.parseList(
                "<html><head><title>Just a moment...</title></head><body>Checking your browser</body></html>",
            )
        }
        expectError<SourceException.Parse> { EhHtmlParser.parseList("<p>Just a moment</p>") }
        expectError<SourceException.Parse> {
            EhHtmlParser.parseList(
                """<html><body><script src="/cdn-cgi/challenge-platform/h/b/orchestrate/chl_page/v1"></script></body></html>""",
            )
        }
        expectError<SourceException.Parse> {
            EhHtmlParser.parseList("""<html><body><div id="cf-chl-widget-abc"></div></body></html>""")
        }
        expectError<SourceException.Parse> {
            EhHtmlParser.parseList("<html><body><p>Something unexpected happened.</p></body></html>")
        }
    }

    @Test
    fun `list maps quota gallery errors and cloudflare to typed errors`() {
        expectError<SourceException.RateLimited> {
            EhHtmlParser.parseList("You are viewing too many pages at once. Please wait.")
        }
        expectError<SourceException.RateLimited> {
            EhHtmlParser.parseList(
                "Your IP address has been temporarily banned for excessive pageloads.",
            )
        }
        expectError<SourceException.RateLimited> {
            EhHtmlParser.parseList("<html><body>Bandwidth Limit Exceeded</body></html>")
        }
        expectError<SourceException.RateLimited> {
            EhHtmlParser.parseList("You have exceeded your quota.")
        }
        expectError<SourceException.NotFound> {
            EhHtmlParser.parseList("Gallery not found. If you just added this gallery...")
        }
        expectError<SourceException.NotFound> {
            EhHtmlParser.parseList("Key missing, or incorrect key provided.")
        }
    }

    @Test
    fun `list with normal title and chrome still maps quota and ban pages`() {
        val quotaHtml = listHtml(cards = "").replace(
            "</body>",
            """<div id="searchbox">You are viewing too many pages at once. Please wait.</div></body>""",
        )
        expectError<SourceException.RateLimited> { EhHtmlParser.parseList(quotaHtml) }

        val banHtml = listHtml(cards = "").replace(
            "</body>",
            """<div id="toppane">Your IP address has been temporarily banned for excessive pageloads.</div></body>""",
        )
        expectError<SourceException.RateLimited> { EhHtmlParser.parseList(banHtml) }
    }

    @Test
    fun `list does not misclassify a normal page whose title contains common words`() {
        val html = listHtml(
            cards = """
                <tr>
                  <td class="gl1c"><div class="cn">Misc</div></td>
                  <td class="gl2c"><img src="https://ehgt.org/w/01/a.webp" /></td>
                  <td class="gl3c">
                    <a href="https://e-hentai.org/g/321/abcdef0123/">
                      <div class="glink">Slow Down and Gallery Not Found</div>
                    </a>
                  </td>
                  <td class="gl4c"><div>4 pages</div></td>
                </tr>
            """.trimIndent(),
        )
        val page = EhHtmlParser.parseList(html)
        assertEquals(1, page.items.size)
        assertEquals("Slow Down and Gallery Not Found", page.items.single().title)
    }

    // ---------------------------------------------------------------------------------------------
    // Gallery
    // ---------------------------------------------------------------------------------------------

    @Test
    fun `gallery parses metadata tags and sorts dedupes first batch`() {
        val gallery = EhHtmlParser.parseGallery(defaultGalleryHtml())

        assertEquals("27", gallery.gid)
        assertEquals("0123456789", gallery.token)
        assertEquals("27-0123456789", gallery.id)
        assertEquals("Sample Gallery Title", gallery.title)
        assertEquals("サンプル", gallery.japaneseTitle)
        assertEquals("https://ehgt.org/w/01/002/cover.webp", gallery.coverUrl)
        assertEquals("Non-H", gallery.category)
        assertEquals("artist_one", gallery.uploader)
        assertEquals(27, gallery.pageCount)
        assertEquals(
            LocalDateTime.of(2025, 4, 15, 8, 13).toInstant(ZoneOffset.UTC).toEpochMilli(),
            gallery.postedAt,
        )
        assertEquals(4.25, gallery.rating ?: 0.0, 0.0001)
        assertEquals(
            listOf(
                "female:glasses",
                "artist:some artist",
                "language:chinese",
                "already:prefixed",
            ),
            gallery.tags,
        )
        assertEquals("zh", gallery.languageCode)

        assertEquals(20, gallery.firstBatch.size)
        assertEquals((1..20).toList(), gallery.firstBatch.map { it.pageNumber })
        assertEquals((1..20).map { "tok$it" }, gallery.firstBatch.map { it.pToken })
        assertTrue(gallery.firstBatch.all { it.gid == "27" })
        val pageSeven = gallery.firstBatch[6]
        assertEquals(EhPageRef(gid = "27", pageNumber = 7, pToken = "tok7"), pageSeven)
        assertEquals("/s/tok7/27-7", pageSeven.viewerPath)
    }

    @Test
    fun `gallery falls back to gpc for page count and js for rating`() {
        val html = galleryHtml(
            gddBlock = """<div id="gdd"><table></table></div>""",
            gpcBlock = """<p class="gpc">Showing 1 - 20 of 1,307 images</p>""",
            ratingBlock = "",
            headExtra = """<script>var gid = 27; var token = "0123456789"; var average_rating = 3.75;</script>""",
        )

        val gallery = EhHtmlParser.parseGallery(html)

        assertEquals(1307, gallery.pageCount)
        assertEquals(3.75, gallery.rating ?: 0.0, 0.0001)
        assertNull(gallery.postedAt)
    }

    @Test
    fun `gallery leaves rating null when not rated`() {
        val html = galleryHtml(
            ratingBlock = """<div id="rating_label">Not rated</div>""",
            headExtra = """<script>var gid = 27; var token = "0123456789"; var average_rating = 0;</script>""",
        )
        assertNull(EhHtmlParser.parseGallery(html).rating)
    }

    @Test
    fun `gallery falls back to gj or h1 title and rejects missing titles`() {
        val gjOnly = galleryHtml(
            titleBlock = """<h1 id="gj">Fallback Japanese Title</h1>""",
        )
        val gjGallery = EhHtmlParser.parseGallery(gjOnly)
        assertEquals("Fallback Japanese Title", gjGallery.title)
        assertEquals("Fallback Japanese Title", gjGallery.japaneseTitle)

        val h1Only = galleryHtml(
            titleBlock = """<h1>Plain Heading Title</h1>""",
        )
        assertEquals("Plain Heading Title", EhHtmlParser.parseGallery(h1Only).title)

        val untitled = galleryHtml(titleBlock = "")
        expectError<SourceException.Parse> { EhHtmlParser.parseGallery(untitled) }
    }

    @Test
    fun `gallery rejects missing or zero page count`() {
        val noLengthNoGpc = galleryHtml(
            gddBlock = """<div id="gdd"><table></table></div>""",
            gpcBlock = "",
        )
        expectError<SourceException.Parse> { EhHtmlParser.parseGallery(noLengthNoGpc) }

        val zeroPages = galleryHtml(
            gddBlock = """
                <div id="gdd"><table>
                  <tr><td class="gdt1">Length:</td><td class="gdt2">0 pages</td></tr>
                </table></div>
            """.trimIndent(),
            gpcBlock = "",
        )
        expectError<SourceException.Parse> { EhHtmlParser.parseGallery(zeroPages) }
    }

    @Test
    fun `gallery requires at least one viewer ref matching the gallery gid`() {
        val noRefs = galleryHtml(gdtBlock = """<div id="gdt" class="gt200"></div>""")
        expectError<SourceException.Parse> { EhHtmlParser.parseGallery(noRefs) }

        val wrongGidOnly = galleryHtml(
            gdtBlock = """
                <div id="gdt" class="gt200">
                  <a href="https://e-hentai.org/s/abc123/999-1"><div title="Page 1"></div></a>
                </div>
            """.trimIndent(),
        )
        expectError<SourceException.Parse> { EhHtmlParser.parseGallery(wrongGidOnly) }
    }

    @Test
    fun `gallery tags fall back to tag anchors and decode url encoding`() {
        val html = galleryHtml(
            tagsBlock = """
                <div id="taglist">
                  <a href="https://e-hentai.org/tag/parody:the+idolmaster">the idolmaster</a>
                  <a href="/tag/female:big%20breasts">big breasts</a>
                  <a href="https://e-hentai.org/tag/language:japanese">japanese</a>
                  <a href="https://e-hentai.org/tag/parody:the+idolmaster">duplicate</a>
                </div>
            """.trimIndent(),
        )

        val gallery = EhHtmlParser.parseGallery(html)

        assertEquals(
            listOf("parody:the idolmaster", "female:big breasts", "language:japanese"),
            gallery.tags,
        )
        assertEquals("ja", gallery.languageCode)
    }

    @Test
    fun `gallery language codes map common values and normalize others`() {
        fun galleryWithLanguage(value: String): EhGallery = EhHtmlParser.parseGallery(
            galleryHtml(
                tagsBlock = """
                    <div id="taglist"><table>
                      <tr><td class="tc">language:</td><td><a href="/tag/language:$value">$value</a></td></tr>
                      <tr><td class="tc">female:</td><td><a href="/tag/female:glasses">glasses</a></td></tr>
                    </table></div>
                """.trimIndent(),
            ),
        )

        assertEquals("ja", galleryWithLanguage("japanese").languageCode)
        assertEquals("en", galleryWithLanguage("english").languageCode)
        assertEquals("ko", galleryWithLanguage("korean").languageCode)
        assertEquals("zh", galleryWithLanguage("chinese").languageCode)
        assertEquals("zh", galleryWithLanguage("Chinese").languageCode)
        assertEquals("zh", galleryWithLanguage("zh").languageCode)
        assertEquals("spanish", galleryWithLanguage("Spanish").languageCode)

        val noLanguageTag = EhHtmlParser.parseGallery(
            galleryHtml(
                tagsBlock = """
                    <div id="taglist"><table>
                      <tr><td class="tc">female:</td><td><a href="/tag/female:glasses">glasses</a></td></tr>
                    </table></div>
                """.trimIndent(),
            ),
        )
        assertNull(noLanguageTag.languageCode)
    }

    @Test
    fun `gallery cover uses css url and falls back to img with normalization`() {
        val cssProtocolRelative = galleryHtml(
            coverBlock = """
                <div id="gd1"><div style="width:250px; background:url(//ehgt.org/w/01/proto.webp) 0 0 no-repeat"></div></div>
            """.trimIndent(),
        )
        assertEquals(
            "https://ehgt.org/w/01/proto.webp",
            EhHtmlParser.parseGallery(cssProtocolRelative).coverUrl,
        )

        val cssQuotedRelative = galleryHtml(
            coverBlock = """
                <div id="gd1"><div style="background: url('/w/01/relative.webp') no-repeat"></div></div>
            """.trimIndent(),
        )
        assertEquals(
            "https://e-hentai.org/w/01/relative.webp",
            EhHtmlParser.parseGallery(cssQuotedRelative).coverUrl,
        )

        val imgHttp = galleryHtml(
            coverBlock = """<div id="gd1"><img src="http://localhost:8080/cover.jpg?a=1&amp;b=2" /></div>""",
        )
        assertEquals(
            "http://localhost:8080/cover.jpg?a=1&b=2",
            EhHtmlParser.parseGallery(imgHttp).coverUrl,
        )

        val imgProtocolRelative = galleryHtml(
            coverBlock = """<div id="gd1"><img src="//ehgt.org/w/01/img.webp" /></div>""",
        )
        assertEquals(
            "https://ehgt.org/w/01/img.webp",
            EhHtmlParser.parseGallery(imgProtocolRelative).coverUrl,
        )

        val placeholderOnly = galleryHtml(
            coverBlock = """
                <div id="gd1"><div style="background: url(data:image/gif;base64,R0lGODlhAQABAAAAACw=)"></div>
                <img src="https://ehgt.org/g/td.png" /></div>
            """.trimIndent(),
        )
        assertNull(EhHtmlParser.parseGallery(placeholderOnly).coverUrl)
    }

    @Test
    fun `gallery supports canonical identity and tagless galleries`() {
        val html = galleryHtml(
            headExtra = """<link rel="canonical" href="https://e-hentai.org/g/27/0123456789/" />""",
            tagsBlock = """<div id="taglist"></div>""",
            categoryBlock = """<div id="gdc"><div class="cn ct9">Doujinshi</div></div>""",
            gdtBlock = """
                <div id="gdt" class="gt200">
                  <a href="https://e-hentai.org/s/only000001/27-1"><div title="Page 1"></div></a>
                  <a href="https://e-hentai.org/s/only000002/27-2"><div title="Page 2"></div></a>
                </div>
            """.trimIndent(),
        )

        val gallery = EhHtmlParser.parseGallery(html)

        assertEquals("27-0123456789", gallery.id)
        assertEquals("Doujinshi", gallery.category)
        assertTrue(gallery.tags.isEmpty())
        assertNull(gallery.languageCode)
        assertEquals(listOf(1, 2), gallery.firstBatch.map { it.pageNumber })
    }

    @Test
    fun `gallery derives gid from refs when no identity script is present`() {
        val html = galleryHtml(
            headExtra = "",
            tagsBlock = """<div id="taglist"></div>""",
            gdtBlock = """
                <div id="gdt" class="gt200">
                  <a href="/s/abc123/27-1"><div title="Page 1"></div></a>
                  <a href="/s/abc124/27-2"><div title="Page 2"></div></a>
                </div>
            """.trimIndent(),
        )

        val gallery = EhHtmlParser.parseGallery(html)

        assertEquals("27", gallery.gid)
        assertEquals("", gallery.token)
        assertEquals("27-", gallery.id)
        assertEquals(listOf(1, 2), gallery.firstBatch.map { it.pageNumber })
    }

    @Test
    fun `gallery error bodies map to not found or rate limited`() {
        val notFoundBodies = listOf(
            "Gallery not found.",
            "Gallery not found. If you just added this gallery, you may have to wait a short while.",
            "Key missing, or incorrect key provided.",
            "This gallery has been removed.",
            "Gallery Not Available",
            "Sorry, this gallery is pining for the fjords.",
        )
        for (body in notFoundBodies) {
            expectError<SourceException.NotFound> { EhHtmlParser.parseGallery(body) }
            expectError<SourceException.NotFound> { EhHtmlParser.parseGalleryBatch(body) }
        }

        val rateLimitedBodies = listOf(
            "<p>You are viewing too many pages at once.</p>",
            "Your IP address has been temporarily banned for excessive pageloads.",
            "Bandwidth Limit Exceeded",
            "You have exceeded your image viewing limits.",
        )
        for (body in rateLimitedBodies) {
            expectError<SourceException.RateLimited> { EhHtmlParser.parseGallery(body) }
            expectError<SourceException.RateLimited> { EhHtmlParser.parseGalleryBatch(body) }
        }

        expectError<SourceException.Parse> { EhHtmlParser.parseGallery("") }
        expectError<SourceException.Parse> { EhHtmlParser.parseGalleryBatch("   ") }
        expectError<SourceException.Parse> {
            EhHtmlParser.parseGallery("<html><body><p>Unexpected response</p></body></html>")
        }
        expectError<SourceException.Parse> {
            EhHtmlParser.parseGalleryBatch("<html><body><p>Unexpected response</p></body></html>")
        }
        expectError<SourceException.Parse> {
            EhHtmlParser.parseGallery(
                "<html><head><title>Just a moment...</title></head><body></body></html>",
            )
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Gallery batch
    // ---------------------------------------------------------------------------------------------

    @Test
    fun `gallery batch parses showing range and sorts dedupes refs`() {
        val order = listOf(26, 21, 27, 23, 22, 24, 25, 23)
        val refsHtml = order.mapIndexed { index, page ->
            val token = if (page == 23 && index == order.lastIndex) "dup0000023" else "b$page"
            """<a href="https://e-hentai.org/s/$token/27-$page"><div title="Page $page"></div></a>"""
        }.joinToString("\n") + """
            <a href="https://e-hentai.org/s/bad/27-abc"><div>bad</div></a>
            <a href="https://e-hentai.org/s/neg/27-0"><div>bad</div></a>
        """.trimIndent()
        val html = galleryHtml(
            gpcBlock = """<p class="gpc">Showing 21 - 27 of 27 images</p>""",
            gdtBlock = """<div id="gdt" class="gt200">$refsHtml</div>""",
        )

        val batch = EhHtmlParser.parseGalleryBatch(html)

        assertEquals(listOf(21, 22, 23, 24, 25, 26, 27), batch.refs.map { it.pageNumber })
        assertEquals(
            listOf("b21", "b22", "b23", "b24", "b25", "b26", "b27"),
            batch.refs.map { it.pToken },
        )
        assertTrue(batch.refs.all { it.gid == "27" })
        assertEquals(21, batch.showingStart)
        assertEquals(27, batch.showingEnd)
        assertEquals(27, batch.totalPages)
    }

    @Test
    fun `gallery batch falls back to length and returns empty refs for valid empty page`() {
        val html = galleryHtml(
            gpcBlock = "",
            gddBlock = """
                <div id="gdd"><table>
                  <tr><td class="gdt1">Length:</td><td class="gdt2">42 pages</td></tr>
                </table></div>
            """.trimIndent(),
            gdtBlock = """
                <div id="gdt" class="gt200">
                  <a href="https://e-hentai.org/s/e2/27-2"><div title="Page 2"></div></a>
                  <a href="https://e-hentai.org/s/e1/27-1"><div title="Page 1"></div></a>
                </div>
            """.trimIndent(),
        )
        val batch = EhHtmlParser.parseGalleryBatch(html)
        assertEquals(listOf(1, 2), batch.refs.map { it.pageNumber })
        assertEquals(42, batch.totalPages)
        assertNull(batch.showingStart)
        assertNull(batch.showingEnd)

        val emptyPage = galleryHtml(
            gpcBlock = """<p class="gpc">Showing 0 - 0 of 0 images</p>""",
            gdtBlock = """<div id="gdt" class="gt200"></div>""",
        )
        val emptyBatch = EhHtmlParser.parseGalleryBatch(emptyPage)
        assertTrue(emptyBatch.refs.isEmpty())
        assertEquals(0, emptyBatch.totalPages)
        assertEquals(0, emptyBatch.showingStart)
        assertEquals(0, emptyBatch.showingEnd)
    }

    // ---------------------------------------------------------------------------------------------
    // Viewer
    // ---------------------------------------------------------------------------------------------

    @Test
    fun `viewer parses image js dimensions and reload key from onerror`() {
        val html = """
            <!DOCTYPE html>
            <html>
            <head>
              <title>Sample Gallery Title</title>
              <script type="text/javascript">
                var gid=27; var startpage=1; var xres=1280; var yres=731;
              </script>
            </head>
            <body>
            <div id="i1"><h1>Sample Gallery Title</h1>
              <img id="img" src="https://img.example.test/h/abc/123.webp?keystamp=1"
                   style="height:731px;width:1280px"
                   onerror="this.onerror=null; nl('49812-499548')" />
              <a id="loadfail" onclick="return nl('11111-222222')">Reload broken image</a>
            </div>
            </body>
            </html>
        """.trimIndent()

        val page = EhHtmlParser.parseViewer(html)

        assertEquals("https://img.example.test/h/abc/123.webp?keystamp=1", page.imageUrl)
        assertEquals("49812-499548", page.reloadKey)
        assertEquals(1280, page.width)
        assertEquals(731, page.height)

        val doubleQuoted = EhHtmlParser.parseViewer(
            """<html><body><img id="img" src="https://img.example.test/a.webp" onerror='return nl("111-222")' /></body></html>""",
        )
        assertEquals("111-222", doubleQuoted.reloadKey)
    }

    @Test
    fun `viewer preserves http and normalizes protocol relative image urls`() {
        val http = EhHtmlParser.parseViewer(
            """<html><body><img id="img" src="http://localhost:8080/image.webp?x=1" /></body></html>""",
        )
        assertEquals("http://localhost:8080/image.webp?x=1", http.imageUrl)
        assertNull(http.reloadKey)
        assertNull(http.width)
        assertNull(http.height)

        val protocolRelative = EhHtmlParser.parseViewer(
            """<html><body><img id="img" src="//img.example.test/a.webp" /></body></html>""",
        )
        assertEquals("https://img.example.test/a.webp", protocolRelative.imageUrl)
    }

    @Test
    fun `viewer ignores error-like title and tag phrases when img is valid`() {
        val html = """
            <html><head><title>Too Many Pages - E-Hentai Galleries</title></head>
            <body>
            <h1>Page Out of Range / Invalid Page / Temporarily Banned</h1>
            <img id="img" src="https://img.example.test/h/abc/page.webp?keystamp=1" />
            </body></html>
        """.trimIndent()
        val page = EhHtmlParser.parseViewer(html)
        assertEquals("https://img.example.test/h/abc/page.webp?keystamp=1", page.imageUrl)
    }

    @Test
    fun `viewer falls back to style dimensions and loadfail or whole html reload key`() {
        val styleFallback = EhHtmlParser.parseViewer(
            """
            <html><body>
              <img id="img" src="https://img.example.test/a.webp" style="height:600px;width:800px" />
              <a id="loadfail" onclick="return nl('77777-88888')">Reload</a>
            </body></html>
            """.trimIndent(),
        )
        assertEquals(800, styleFallback.width)
        assertEquals(600, styleFallback.height)
        assertEquals("77777-88888", styleFallback.reloadKey)

        val wholeHtmlFallback = EhHtmlParser.parseViewer(
            """
            <html><body>
              <img id="img" src="https://img.example.test/a.webp" />
              <script>function nl(key){ return true; } var retry = nl('12345-67890');</script>
            </body></html>
            """.trimIndent(),
        )
        assertNull(wholeHtmlFallback.width)
        assertNull(wholeHtmlFallback.height)
        assertEquals("12345-67890", wholeHtmlFallback.reloadKey)
    }

    @Test
    fun `viewer treats 509 placeholder images as rate limited`() {
        val brokenUrls = listOf(
            "https://ehgt.org/g/509.gif",
            "https://ehgt.org/g/509.gif?download=1",
            "http://ehgt.org/g/509s.gif",
            "//ehgt.org/g/509.gif",
            "https://ehgt.org/g/509%2Egif",
            "https://ehgt.org/g/509s%2Egif?x=1",
        )
        for (url in brokenUrls) {
            expectError<SourceException.RateLimited> {
                EhHtmlParser.parseViewer("""<html><body><img id="img" src="$url" /></body></html>""")
            }
        }
    }

    @Test
    fun `viewer rejects malformed image urls instead of returning them`() {
        val badUrls = listOf("//", "https://", "http://", "https://bad host/a.jpg", "https://:443/a.jpg")
        for (url in badUrls) {
            expectError<SourceException.Parse> {
                EhHtmlParser.parseViewer("""<html><body><img id="img" src="$url" /></body></html>""")
            }
        }
    }

    @Test
    fun `empty structured gallery batch ignores error-like page title`() {
        val html = """
            <html><head><title>Gallery Not Found / Too Many Pages</title></head>
            <body><p class="gpc">Showing 0 - 0 of 0 images</p><div id="gdt"></div></body></html>
        """.trimIndent()
        val batch = EhHtmlParser.parseGalleryBatch(html)
        assertTrue(batch.refs.isEmpty())
        assertEquals(0, batch.totalPages)
    }

    @Test
    fun `viewer error bodies map to typed errors`() {
        val notFoundBodies = listOf(
            "Page out of range.",
            "<html><body><p>Invalid page.</p></body></html>",
            "Gallery not found.",
            "Key missing, or incorrect key provided.",
        )
        for (body in notFoundBodies) {
            expectError<SourceException.NotFound> { EhHtmlParser.parseViewer(body) }
        }

        val rateLimitedBodies = listOf(
            "You are viewing too many pages at once.",
            "Your IP address has been temporarily banned for excessive pageloads.",
            "Bandwidth Limit Exceeded",
            "You have exceeded your image viewing limits.",
            "exceeded your image limit reached",
        )
        for (body in rateLimitedBodies) {
            expectError<SourceException.RateLimited> { EhHtmlParser.parseViewer(body) }
        }

        val parseBodies = listOf(
            "",
            "   ",
            "sad panda",
            "<html><body><p>Sad Panda</p></body></html>",
            "<html><body><p>No image here.</p></body></html>",
            """<html><body><img id="img" src="/g/relative.webp" /></body></html>""",
            """<html><body><img id="img" src="data:image/gif;base64,R0lGODlhAQABAAAAACw=" /></body></html>""",
            """<html><body><img id="img" src="   " /></body></html>""",
            "<html><head><title>Just a moment...</title></head><body></body></html>",
        )
        for (body in parseBodies) {
            expectError<SourceException.Parse> { EhHtmlParser.parseViewer(body) }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Fixtures
    // ---------------------------------------------------------------------------------------------

    private fun listHtml(
        cards: String,
        nextUrl: String = "",
        dnext: String? = null,
    ): String = """
        <!DOCTYPE html>
        <html>
        <head><title>E-Hentai Galleries</title></head>
        <body>
        <div id="nb"><a href="https://e-hentai.org/">Front Page</a></div>
        <table class="itg gltc">
          <tr><th></th><th>Published</th><th>Title</th><th class="glhide">Uploader</th></tr>
          $cards
        </table>
        <script type="text/javascript">var nexturl="$nextUrl";</script>
        ${dnext?.let { """<a id="dnext" href="$it">Next</a>""" } ?: ""}
        </body>
        </html>
    """.trimIndent()

    private fun defaultGalleryHtml(): String = galleryHtml()

    private fun galleryHtml(
        titleBlock: String = """<h1 id="gn">Sample Gallery Title</h1><h1 id="gj">サンプル</h1>""",
        headExtra: String = """<script type="text/javascript">var gid = 27; var token = "0123456789";</script>""",
        coverBlock: String = """<div id="gd1"><div style="width:250px; height:350px; background:transparent url(https://ehgt.org/w/01/002/cover.webp) 0 0 no-repeat"></div></div>""",
        categoryBlock: String = """<div id="gdc"><div class="cs ct9">Non-H</div></div>""",
        uploaderBlock: String = """<div id="gdn"><a href="https://e-hentai.org/uploader/artist_one">artist_one</a></div>""",
        gddBlock: String = """
            <div id="gdd"><table>
              <tr><td class="gdt1">Posted:</td><td class="gdt2">2025-04-15 08:13</td></tr>
              <tr><td class="gdt1">Language:</td><td class="gdt2">Chinese</td></tr>
              <tr><td class="gdt1">Length:</td><td class="gdt2">27 pages</td></tr>
            </table></div>
        """.trimIndent(),
        tagsBlock: String = """
            <div id="taglist"><table>
              <tr><td class="tc">female:</td><td><div class="gt"><a href="https://e-hentai.org/tag/female:glasses">glasses</a></div></td></tr>
              <tr><td class="tc">artist:</td><td><div class="gt"><a href="https://e-hentai.org/tag/artist:some+artist">some artist</a></div></td></tr>
              <tr><td class="tc">language:</td><td><div class="gt"><a href="https://e-hentai.org/tag/language:chinese">chinese</a></div></td></tr>
              <tr><td class="tc">female:</td><td><div class="gt"><a href="https://e-hentai.org/tag/female:glasses">glasses</a></div></td></tr>
              <tr><td class="tc">other:</td><td><div class="gt"><a href="https://e-hentai.org/tag/other:already:prefixed">already:prefixed</a></div></td></tr>
            </table></div>
        """.trimIndent(),
        ratingBlock: String = """<div id="rating_label">Average: 4.25</div>""",
        gpcBlock: String = """<p class="gpc">Showing 1 - 20 of 27 images</p>""",
        gdtBlock: String = defaultGdtBlock(),
    ): String = """
        <!DOCTYPE html>
        <html>
        <head>
          <title>Sample Gallery Title - E-Hentai Galleries</title>
          $headExtra
        </head>
        <body>
        <div id="nb"><a href="https://e-hentai.org/">Front Page</a></div>
        $titleBlock
        $coverBlock
        $categoryBlock
        $uploaderBlock
        $gddBlock
        $tagsBlock
        $ratingBlock
        $gpcBlock
        $gdtBlock
        </body>
        </html>
    """.trimIndent()

    private fun defaultGdtBlock(): String {
        val order = listOf(20, 3, 19, 1, 7, 5, 12, 2, 18, 4, 7, 17, 6, 16, 8, 15, 9, 14, 10, 13, 11)
        val links = order.mapIndexed { index, page ->
            val token = if (page == 7 && index > 10) "dup0000007" else "tok$page"
            """<a href="https://e-hentai.org/s/$token/27-$page"><div title="Page $page"></div></a>"""
        }.joinToString("\n")
        val invalid = """
            <a href="https://e-hentai.org/s/tokbad/27-abc"><div>bad</div></a>
            <a href="https://e-hentai.org/s/tokzero/27-0"><div>bad</div></a>
            <a href="https://e-hentai.org/s/tokother/999-99"><div>other gallery</div></a>
            <a href="https://e-hentai.org/s/tokneg/27--1"><div>bad</div></a>
        """.trimIndent()
        return """<div id="gdt" class="gt200">$links
$invalid</div>"""
    }

    private inline fun <reified T : SourceException> expectError(block: () -> Unit) {
        try {
            block()
        } catch (error: SourceException) {
            assertTrue(
                "Expected ${T::class.simpleName} but was ${error::class.simpleName}",
                error is T,
            )
            return
        }
        fail("Expected ${T::class.simpleName} but no exception was thrown")
    }
}
