package com.baimiao.reader.data.source.jmcomic

import android.net.Uri
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class JmImageUrlTest {

    @Test
    fun `page url roundtrips through build and parse`() {
        val raw = JmImageUrl.build(
            photoId = 350_234L,
            stripCount = 4,
            fileName = "00001.webp",
            path = "/media/photos/350234/00001.webp",
        )
        assertTrue(raw.startsWith("jmimg://img/350234/4/00001.webp?path="))
        assertFalse(raw.contains("https://"))
        assertFalse(raw.contains("http://"))

        val parsed = JmImageUrl.parse(raw) ?: error("failed to parse $raw")
        assertEquals("/media/photos/350234/00001.webp", parsed.path)
        assertEquals(350_234L, parsed.photoId)
        assertEquals(4, parsed.stripCount)
        assertEquals("00001.webp", parsed.fileName)
        assertFalse(parsed.isGif)
    }

    @Test
    fun `cover url uses album path and zero strips`() {
        val raw = JmImageUrl.buildCover("1493891")
        val parsed = JmImageUrl.parse(raw) ?: error("failed to parse $raw")
        assertEquals("/media/albums/1493891_3x4.jpg", parsed.path)
        assertEquals(0, parsed.stripCount)
        assertEquals(1_493_891L, parsed.photoId)
        assertEquals("1493891_3x4.jpg", parsed.fileName)
        assertFalse(parsed.isGif)
    }

    @Test
    fun `non numeric album id still builds a parseable cover`() {
        val raw = JmImageUrl.buildCover("abc")
        val parsed = JmImageUrl.parse(raw) ?: error("failed to parse $raw")
        assertEquals("/media/albums/abc_3x4.jpg", parsed.path)
        assertEquals(0, parsed.stripCount)
        assertEquals(0L, parsed.photoId)
        assertEquals("abc_3x4.jpg", parsed.fileName)
    }

    @Test
    fun `cache key depends only on photo strip and file name`() {
        val original = JmImageRequest(
            path = "/media/photos/350234/00001.webp",
            photoId = 350_234L,
            stripCount = 4,
            fileName = "00001.webp",
        )
        val sameIdentityDifferentPath = original.copy(path = "/mirror/photos/other/00001.webp")
        val built = JmImageUrl.parse(
            JmImageUrl.build(
                photoId = 350_234L,
                stripCount = 4,
                fileName = "00001.webp",
                path = "/some/other/path.webp",
            ),
        ) ?: error("failed to parse built page url")

        assertEquals("jmimg://cache/350234/4/00001.webp", JmImageUrl.cacheKey(original))
        assertEquals(
            JmImageUrl.cacheKey(original),
            JmImageUrl.cacheKey(sameIdentityDifferentPath),
        )
        assertEquals(JmImageUrl.cacheKey(original), JmImageUrl.cacheKey(built))

        assertNotEquals(
            JmImageUrl.cacheKey(original),
            JmImageUrl.cacheKey(original.copy(photoId = 350_235L)),
        )
        assertNotEquals(
            JmImageUrl.cacheKey(original),
            JmImageUrl.cacheKey(original.copy(stripCount = 6)),
        )
        assertNotEquals(
            JmImageUrl.cacheKey(original),
            JmImageUrl.cacheKey(original.copy(fileName = "00002.webp")),
        )
    }

    @Test
    fun `legacy url query parses its host free path`() {
        val legacy =
            "jmimg://img/350234/2/00001.webp?url=https://cdn.example.com/media/photos/350234/00001.webp"
        val parsed = JmImageUrl.parse(legacy) ?: error("failed to parse legacy url")
        assertEquals("/media/photos/350234/00001.webp", parsed.path)
        assertEquals(350_234L, parsed.photoId)
        assertEquals(2, parsed.stripCount)
        assertEquals("00001.webp", parsed.fileName)
        assertFalse(parsed.isGif)
    }

    @Test
    fun `legacy encoded url query parses its host free path`() {
        val legacy = "jmimg://img/350234/2/00001.webp?url=" +
            Uri.encode("https://cdn.example.com/media/photos/350234/00001.webp")
        val parsed = JmImageUrl.parse(legacy) ?: error("failed to parse legacy encoded url")
        assertEquals("/media/photos/350234/00001.webp", parsed.path)
        assertEquals(350_234L, parsed.photoId)
        assertEquals(2, parsed.stripCount)
        assertEquals("00001.webp", parsed.fileName)
    }

    @Test
    fun `gif detection is case insensitive`() {
        assertTrue(requestWith("00002.gif").isGif)
        assertTrue(requestWith("00002.GIF").isGif)
        assertTrue(requestWith("00002.GiF").isGif)
        assertFalse(requestWith("00002.webp").isGif)
        assertFalse(requestWith("00002.gif.webp").isGif)

        val parsed = JmImageUrl.parse(
            JmImageUrl.build(
                photoId = 350_234L,
                stripCount = 0,
                fileName = "00002.GIF",
                path = "/media/photos/350234/00002.GIF",
            ),
        ) ?: error("failed to parse gif page url")
        assertTrue(parsed.isGif)
        assertEquals("00002.GIF", parsed.fileName)
    }

    @Test
    fun `invalid urls return null`() {
        val validPath = Uri.encode("/media/photos/350234/00001.webp")
        val invalid = listOf(
            "",
            "https://cdn.example.com/media/photos/350234/00001.webp",
            "http://img/350234/2/00001.webp?path=$validPath",
            "jmimg://img/350234?path=$validPath",
            "jmimg://img/350234/2?path=$validPath",
            "jmimg://img/",
            "jmimg://img/notanumber/2/00001.webp?path=$validPath",
            "jmimg://img/350234/notanumber/00001.webp?path=$validPath",
            "jmimg://img/350234/2/00001.webp",
            "jmimg://img/350234/2/00001.webp?foo=bar",
            "jmimg://img/350234/2/00001.webp?path=",
            "jmimg://img/350234/2/00001.webp?path=" + Uri.encode("media/photos/350234/00001.webp"),
            "jmimg://img/350234/2/00001.webp?url=" + Uri.encode("media/photos/350234/00001.webp"),
            "jmimg://img/350234/2/00001.webp?url=" + Uri.encode("https://cdn.example.com"),
        )
        for (raw in invalid) {
            assertNull("expected null for $raw", JmImageUrl.parse(raw))
        }
    }

    private fun requestWith(fileName: String) = JmImageRequest(
        path = "/media/photos/350234/$fileName",
        photoId = 350_234L,
        stripCount = 0,
        fileName = fileName,
    )
}
