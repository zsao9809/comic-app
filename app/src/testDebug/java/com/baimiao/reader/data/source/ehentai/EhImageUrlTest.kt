package com.baimiao.reader.data.source.ehentai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class EhImageUrlTest {

    @Test
    fun `page url round trips through build and parse`() {
        val raw = EhImageUrl.buildPage(
            gid = "3316027",
            galleryToken = "8c4fbe8822",
            pageNumber = 5,
            pToken = "f7ee85eea1",
        )
        assertEquals("ehimg://page/3316027/5/f7ee85eea1?token=8c4fbe8822", raw)

        val parsed = EhImageUrl.parse(raw) ?: error("failed to parse $raw")
        assertEquals(EhImageKind.PAGE, parsed.kind)
        assertEquals("3316027", parsed.gid)
        assertEquals("8c4fbe8822", parsed.galleryToken)
        assertEquals(5, parsed.pageNumber)
        assertEquals("f7ee85eea1", parsed.pToken)
        assertEquals("", parsed.coverUrl)
        assertEquals("/s/f7ee85eea1/3316027-5", parsed.viewerPath)
    }

    @Test
    fun `cover url round trips through build and parse`() {
        val coverUrl = "https://ehgt.org/w/01/821/96198-dosfycmu.webp"
        val raw = EhImageUrl.buildCover("3316027", "8c4fbe8822", coverUrl)
            ?: error("cover url was not built")
        assertTrue(raw.startsWith("ehimg://cover/3316027/8c4fbe8822?url="))
        assertTrue(raw.contains("https%3A%2F%2Fehgt.org%2F"))
        assertFalse(raw.contains("https://"))

        val parsed = EhImageUrl.parse(raw) ?: error("failed to parse $raw")
        assertEquals(EhImageKind.COVER, parsed.kind)
        assertEquals("3316027", parsed.gid)
        assertEquals("8c4fbe8822", parsed.galleryToken)
        assertEquals(coverUrl, parsed.coverUrl)
        assertEquals(0, parsed.pageNumber)
        assertEquals("", parsed.pToken)
        assertEquals("/s//3316027-0", parsed.viewerPath)
    }

    @Test
    fun `cover url preserves query strings and special characters`() {
        val covers = listOf(
            "https://img.example.test/a b/c.jpg?x=1&y=2+3&z=%20&next=https://other.test/#frag",
            "http://localhost:8080/cover.jpg?token=a+b&name=c%20d",
            "https://img.example.test/path(image)/cover.webp?q=a=b&empty=",
            "https://例子.test/封面 1.jpg?q=测试",
            "HTTP://LOCALHOST:9000/upper.jpg",
        )
        for (cover in covers) {
            val raw = EhImageUrl.buildCover("27", "0123456789", cover)
                ?: error("cover url was not built for $cover")
            val parsed = EhImageUrl.parse(raw) ?: error("failed to parse $raw")
            assertEquals(EhImageKind.COVER, parsed.kind)
            assertEquals("27", parsed.gid)
            assertEquals("0123456789", parsed.galleryToken)
            assertEquals(cover, parsed.coverUrl)
        }
    }

    @Test
    fun `build cover returns null for blank input`() {
        assertNull(EhImageUrl.buildCover("27", "0123456789", null))
        assertNull(EhImageUrl.buildCover("27", "0123456789", ""))
        assertNull(EhImageUrl.buildCover("27", "0123456789", "   "))
    }

    @Test
    fun `parse accepts case insensitive scheme and surrounding whitespace`() {
        val parsed = EhImageUrl.parse("  EHIMG://page/27/3/ptok?token=abcd1234  ")
        assertNotNull(parsed)
        assertEquals(EhImageKind.PAGE, parsed?.kind)
        assertEquals("27", parsed?.gid)
        assertEquals(3, parsed?.pageNumber)
        assertEquals("ptok", parsed?.pToken)
        assertEquals("abcd1234", parsed?.galleryToken)
    }

    @Test
    fun `parse decodes percent encoded query values`() {
        val raw = "ehimg://cover/1/tok?url=https%3A%2F%2Fexample.test%2Fa.jpg%3Fx%3D1%26y%3D2%2B3"
        val parsed = EhImageUrl.parse(raw) ?: error("failed to parse $raw")
        assertEquals("https://example.test/a.jpg?x=1&y=2+3", parsed.coverUrl)

        val page = EhImageUrl.parse("ehimg://page/1/2/ptok?token=abc%31def")
        assertEquals("abc1def", page?.galleryToken)
    }

    @Test
    fun `invalid urls return null for parse and cache key`() {
        val invalid = listOf(
            "",
            "   ",
            "https://e-hentai.org/g/3316027/8c4fbe8822/",
            "jmimg://page/3316027/5/f7ee85eea1?token=8c4fbe8822",
            "ehimg://",
            "ehimg://page",
            "ehimg://page/3316027/5/f7ee85eea1",
            "ehimg://page/3316027/5/f7ee85eea1?token=",
            "ehimg://page/3316027/5/f7ee85eea1?token",
            "ehimg://page/abc/5/f7ee85eea1?token=8c4fbe8822",
            "ehimg://page//5/f7ee85eea1?token=8c4fbe8822",
            "ehimg://page/3316027/0/f7ee85eea1?token=8c4fbe8822",
            "ehimg://page/3316027/-1/f7ee85eea1?token=8c4fbe8822",
            "ehimg://page/3316027/x/f7ee85eea1?token=8c4fbe8822",
            "ehimg://page/3316027/5/?token=8c4fbe8822",
            "ehimg://page/3316027/5/f7ee85eea1/extra?token=8c4fbe8822",
            "ehimg://page/3316027/5/f7ee85eea1?token=%E0%A4%A",
            "ehimg://page/3316027/5/f7ee85eea1?token=8c4fbe8822#frag",
            "ehimg://cache/page/3316027/5/f7ee85eea1",
            "ehimg://cover/3316027/8c4fbe8822",
            "ehimg://cover/3316027/8c4fbe8822?url=",
            "ehimg://cover/abc/8c4fbe8822?url=https%3A%2F%2Fehgt.org%2Fa.webp",
            "ehimg://cover/3316027/?url=https%3A%2F%2Fehgt.org%2Fa.webp",
            "ehimg://cover/3316027/8c4fbe8822?url=ftp%3A%2F%2Fexample.test%2Fa.jpg",
            "ehimg://cover/3316027/8c4fbe8822?url=javascript%3Aalert(1)",
            "ehimg://cover/3316027/8c4fbe8822?url=https%3A%2F%2F",
            "ehimg://cover/3316027/8c4fbe8822?url=https%3A%2F%2F%2Fbad",
            "ehimg://cover/3316027/8c4fbe8822?url=%E0%A4%A",
            "ehimg://other/3316027/8c4fbe8822",
            "ehimg://page/3316027/5/..?token=8c4fbe8822",
            "ehimg://page/3316027/5/%2e%2e?token=8c4fbe8822",
            "ehimg://page/3316027/5/ptok?token=..",
            "ehimg://page/3316027/5/ptok?token=a%2Fb",
            "ehimg://page/3316027/5/p%2Ftok?token=8c4fbe8822",
            "ehimg://cover/3316027/..?url=https%3A%2F%2Fehgt.org%2Fa.webp",
            "ehimg://cover/3316027/a%20b?url=https%3A%2F%2Fehgt.org%2Fa.webp",
            "ehimg://page/3316027/+5/f7ee85eea1?token=8c4fbe8822",
            "ehimg://page/3316027/0005/f7ee85eea1?token=8c4fbe8822",
            "ehimg://page/3316027/5/f7ee85eea1?token=8c4fbe8822&token=other",
            "ehimg://cover/3316027/8c4fbe8822?url=http%3A%2F%2F%3Fx",
            "ehimg://cover/3316027/8c4fbe8822?url=http%3A%2F%2F%40",
            "ehimg://cover/3316027/8c4fbe8822?url=https%3A%2F%2F%3A443%2Fa.webp",
        )
        for (raw in invalid) {
            assertNull("expected null parse for $raw", EhImageUrl.parse(raw))
            assertNull("expected null cacheKey for $raw", EhImageUrl.cacheKey(raw))
        }
    }

    @Test
    fun `cache key is host independent and stable`() {
        val page = EhImageUrl.buildPage("3316027", "8c4fbe8822", 5, "f7ee85eea1")
        assertEquals("ehimg://cache/page/3316027/5/f7ee85eea1", EhImageUrl.cacheKey(page))
        assertEquals(
            EhImageUrl.cacheKey(page),
            EhImageUrl.cacheKey(EhImageUrl.buildPage("3316027", "othertoken", 5, "f7ee85eea1")),
        )
        assertNotEquals(
            EhImageUrl.cacheKey(page),
            EhImageUrl.cacheKey(EhImageUrl.buildPage("3316027", "8c4fbe8822", 6, "f7ee85eea1")),
        )
        assertNotEquals(
            EhImageUrl.cacheKey(page),
            EhImageUrl.cacheKey(EhImageUrl.buildPage("3316027", "8c4fbe8822", 5, "otherptoken")),
        )

        val coverA = EhImageUrl.buildCover("3316027", "8c4fbe8822", "https://ehgt.org/a.webp")
            ?: error("missing cover A")
        val coverB = EhImageUrl.buildCover(
            "3316027",
            "8c4fbe8822",
            "https://mirror.example.test/b.webp?x=1",
        ) ?: error("missing cover B")
        assertEquals("ehimg://cache/cover/3316027/8c4fbe8822", EhImageUrl.cacheKey(coverA))
        assertEquals(EhImageUrl.cacheKey(coverA), EhImageUrl.cacheKey(coverB))
        assertNotEquals(EhImageUrl.cacheKey(coverA), EhImageUrl.cacheKey(page))
        val otherCover = EhImageUrl.buildCover("3316027", "other", "https://ehgt.org/a.webp")
            ?: error("missing other cover")
        assertNotEquals(EhImageUrl.cacheKey(coverA), EhImageUrl.cacheKey(otherCover))
        assertNull(EhImageUrl.cacheKey(EhImageUrl.cacheKey(coverA) ?: error("missing cache key")))
        assertNull(EhImageUrl.cacheKey(EhImageUrl.cacheKey(page) ?: error("missing cache key")))
    }

    // ---------------------------------------------------------------------------------------------
    // EhRuntimeState
    // ---------------------------------------------------------------------------------------------

    @Test
    fun `buildPage rejects non alphanumeric tokens and invalid page values`() {
        val bad = listOf(
            runCatching { EhImageUrl.buildPage("abc", "tok", 1, "ptok") },
            runCatching { EhImageUrl.buildPage("27", "a&b=c", 1, "ptok") },
            runCatching { EhImageUrl.buildPage("27", "tok", 0, "ptok") },
            runCatching { EhImageUrl.buildPage("27", "tok", 1, "p/tok") },
        )
        assertTrue(bad.all { it.exceptionOrNull() is IllegalArgumentException })
    }

    @Test
    fun `runtime state expires entries when clock moves backwards`() {
        var now = 10_000L
        val state = EhRuntimeState(clock = { now }, ttlMs = 1_000L, maxEntries = 4)
        state.putResolved("a", resolved(now))
        now = 0L
        assertNull(state.getResolved("a"))
    }

    @Test
    fun `runtime state stores and expires resolved images`() {
        var now = 1_000L
        val state = EhRuntimeState(clock = { now }, ttlMs = 100L, maxEntries = 8)
        val image = resolved(now, "https://img.example.test/a.webp")

        state.putResolved("/s/ptok/27-1", image)
        assertSame(image, state.getResolved("/s/ptok/27-1"))

        now = 1_100L
        assertSame(image, state.getResolved("/s/ptok/27-1"))

        now = 1_101L
        assertNull(state.getResolved("/s/ptok/27-1"))

        // Re-put after expiry works.
        val refreshed = resolved(now, "https://img.example.test/a2.webp")
        state.putResolved("/s/ptok/27-1", refreshed)
        assertSame(refreshed, state.getResolved("/s/ptok/27-1"))
    }

    @Test
    fun `runtime state expiry uses stored resolved timestamp`() {
        var now = 5_000L
        val state = EhRuntimeState(clock = { now }, ttlMs = 100L, maxEntries = 8)
        val older = resolved(now - 60L, "https://img.example.test/old.webp")
        state.putResolved("/s/ptok/27-1", older)

        now = 5_040L
        assertSame(older, state.getResolved("/s/ptok/27-1"))

        now = 5_041L
        assertNull(state.getResolved("/s/ptok/27-1"))
    }

    @Test
    fun `runtime state with non positive ttl never returns entries`() {
        var now = 1_000L
        val zeroTtl = EhRuntimeState(clock = { now }, ttlMs = 0L, maxEntries = 8)
        zeroTtl.putResolved("/s/ptok/27-1", resolved(now))
        assertNull(zeroTtl.getResolved("/s/ptok/27-1"))

        now = 1_000L
        val negativeTtl = EhRuntimeState(clock = { now }, ttlMs = -1L, maxEntries = 8)
        negativeTtl.putResolved("/s/ptok/27-1", resolved(now))
        assertNull(negativeTtl.getResolved("/s/ptok/27-1"))
    }

    @Test
    fun `runtime state evicts least recently used entry beyond max entries`() {
        val now = 1_000L
        val state = EhRuntimeState(clock = { now }, ttlMs = 10_000L, maxEntries = 2)
        val a = resolved(now, "https://img.example.test/a.webp")
        val b = resolved(now, "https://img.example.test/b.webp")
        val c = resolved(now, "https://img.example.test/c.webp")
        val d = resolved(now, "https://img.example.test/d.webp")

        state.putResolved("a", a)
        state.putResolved("b", b)
        assertSame(a, state.getResolved("a")) // a becomes most recently used

        state.putResolved("c", c)
        assertNull(state.getResolved("b"))
        assertSame(a, state.getResolved("a"))
        assertSame(c, state.getResolved("c"))

        state.putResolved("d", d)
        assertNull(state.getResolved("a"))
        assertSame(c, state.getResolved("c"))
        assertSame(d, state.getResolved("d"))
    }

    @Test
    fun `runtime state evicts oldest inserted when nothing is re-read`() {
        val now = 2_000L
        val state = EhRuntimeState(clock = { now }, ttlMs = 10_000L, maxEntries = 2)
        val a = resolved(now, "https://img.example.test/a.webp")
        val b = resolved(now, "https://img.example.test/b.webp")
        val c = resolved(now, "https://img.example.test/c.webp")

        state.putResolved("a", a)
        state.putResolved("b", b)
        state.putResolved("c", c)

        assertNull(state.getResolved("a"))
        assertSame(b, state.getResolved("b"))
        assertSame(c, state.getResolved("c"))
    }

    @Test
    fun `runtime state updates invalidates and clears entries`() {
        val now = 3_000L
        val state = EhRuntimeState(clock = { now }, ttlMs = 10_000L, maxEntries = 2)
        val a = resolved(now, "https://img.example.test/a.webp")
        val b = resolved(now, "https://img.example.test/b.webp")
        val a2 = resolved(now, "https://img.example.test/a2.webp")

        state.putResolved("a", a)
        state.putResolved("b", b)
        state.putResolved("a", a2) // update, not a new slot
        assertSame(a2, state.getResolved("a"))
        assertSame(b, state.getResolved("b"))

        state.invalidateResolved("a")
        assertNull(state.getResolved("a"))
        assertSame(b, state.getResolved("b"))
        state.invalidateResolved("missing")

        state.putResolved("c", a)
        state.clearResolved()
        assertNull(state.getResolved("b"))
        assertNull(state.getResolved("c"))

        val zeroCapacity = EhRuntimeState(clock = { now }, ttlMs = 10_000L, maxEntries = 0)
        zeroCapacity.putResolved("a", a)
        assertNull(zeroCapacity.getResolved("a"))
    }

    private fun resolved(
        now: Long,
        imageUrl: String = "https://img.example.test/page.webp",
    ): EhResolvedImage = EhResolvedImage(
        imageUrl = imageUrl,
        reloadKey = "49812-499548",
        width = 1280,
        height = 731,
        resolvedAtMs = now,
    )
}
