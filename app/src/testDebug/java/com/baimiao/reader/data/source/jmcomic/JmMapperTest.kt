package com.baimiao.reader.data.source.jmcomic

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class JmMapperTest {

    private fun obj(text: String) = Json.parseToJsonElement(text).jsonObject

    @Test
    fun `album payload maps to manga`() {
        val manga = JmMapper.mangaFromAlbum(
            obj(
                """
                {"id":1493891,"name":"作品名","author":["作者A","作者B"],"tags":["韩漫","连载中"],
                 "description":"简介","total_photos":"100","series_id":"1493891","addtime":"1700000000",
                 "likes":"12","series":[{"id":"1493891","sort":"1","name":""},{"id":"1493933","sort":"2","name":"第二话"}]}
                """.trimIndent(),
            ),
        )
        assertEquals("jmcomic", manga.sourceId)
        assertEquals("1493891", manga.id)
        assertEquals("作品名", manga.title)
        assertEquals("作者A / 作者B", manga.author)
        val cover = JmImageUrl.parse(manga.coverUrl ?: error("missing cover")) ?: error("bad cover url")
        assertEquals("/media/albums/1493891_3x4.jpg", cover.path)
        assertEquals(0, cover.stripCount)
        assertEquals(1493891L, cover.photoId)
        assertEquals(listOf("韩漫", "连载中"), manga.tags)
        assertEquals("第二话", manga.latestChapter)
        assertEquals(1_700_000_000_000L, manga.updatedAt)
        assertEquals(2023, manga.year)
    }

    @Test
    fun `album chapters keep photo ids and sort numbers`() {
        val chapters = JmMapper.chaptersFromAlbum(
            obj("""{"series":[{"id":"1493891","sort":"1","name":""},{"id":"1493933","sort":"2","name":"第二话"}]}"""),
            albumId = "1493891",
        )
        assertEquals(2, chapters.size)
        assertEquals("1493891", chapters[0].id)
        assertEquals("1493891", chapters[0].mangaId)
        assertEquals("1", chapters[0].number)
        assertEquals(0, chapters[0].pageCount)
        assertEquals("第二话", chapters[1].title)
    }

    @Test
    fun `chapter payload becomes descramble aware pages`() {
        val pages = JmMapper.pagesFromChapter(
            chapter = obj("""{"images":["00001.webp","00002.gif"],"series_id":"1493891"}"""),
            chapterId = "350234",
            scrambleId = 220_980L,
        )
        assertEquals(2, pages.size)
        val first = JmImageUrl.parse(pages[0].imageUrl) ?: error("missing first page")
        assertEquals("/media/photos/350234/00001.webp", first.path)
        assertEquals(2, first.stripCount)
        assertEquals(350_234L, first.photoId)
        assertEquals("00001.webp", first.fileName)

        val second = JmImageUrl.parse(pages[1].imageUrl) ?: error("missing second page")
        assertEquals("/media/photos/350234/00002.gif", second.path)
        assertEquals("00002.gif", second.fileName)
        assertTrue(second.isGif)
    }

    @Test
    fun `list item maps cover tags and timestamps`() {
        val manga = JmMapper.mangaFromListItem(
            obj(
                """
                {"id":"1497997","name":"新作","author":"某人",
                 "category":{"id":"doujin","title":"同人"},
                 "category_sub":{"id":"chinese","title":"汉化"},
                 "adddate":"1700000000","update_at":"1700000100"}
                """.trimIndent(),
            ),
        )
        assertEquals("1497997", manga.id)
        assertEquals("某人", manga.author)
        assertEquals(listOf("同人", "汉化"), manga.tags)
        assertEquals(1_700_000_100_000L, manga.updatedAt)
        val cover = JmImageUrl.parse(manga.coverUrl ?: error("missing cover")) ?: error("bad cover url")
        assertEquals("/media/albums/1497997_3x4.jpg", cover.path)
        assertEquals(0, cover.stripCount)
        assertEquals(1497997L, cover.photoId)
    }

    @Test
    fun `single photo album becomes its own only chapter`() {
        val chapters = JmMapper.chaptersFromAlbum(
            obj("""{"id":"302569","series":[],"series_id":"0","total_photos":"199","images":[]}"""),
            albumId = "302569",
        )
        assertEquals(1, chapters.size)
        assertEquals("302569", chapters[0].id)
        assertEquals("302569", chapters[0].mangaId)
        assertEquals("1", chapters[0].number)
        assertEquals(199, chapters[0].pageCount)
    }

    @Test
    fun `album without pages has no chapters`() {
        val chapters = JmMapper.chaptersFromAlbum(
            obj("""{"id":"1497997","series":[],"series_id":"0","total_photos":"0","images":[]}"""),
            albumId = "1497997",
        )
        assertTrue(chapters.isEmpty())
    }

    @Test
    fun `single photo album labels its latest chapter`() {
        val manga = JmMapper.mangaFromAlbum(
            obj("""{"id":"302569","name":"单话作品","series":[],"total_photos":"199"}"""),
        )
        assertEquals("全一话", manga.latestChapter)
    }
}
