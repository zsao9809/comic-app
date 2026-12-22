package com.baimiao.reader.data.source.zaimanhua

import com.baimiao.reader.core.model.PublicationStatus
import com.baimiao.reader.core.model.SourceException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ZaimanhuaParserTest {
    private val parser = ZaimanhuaParser()

    @Test
    fun `list and search payloads map normalized manga`() {
        val items = parser.parseList(
            """
            {
              "errno": 0,
              "data": {
                "comicList": [
                  {
                    "id": 42,
                    "name": "星海",
                    "authors": "作者甲",
                    "types": "奇幻,冒险",
                    "status": "连载中",
                    "cover": "https://images.zaimanhua.com/42.png",
                    "last_updatetime": 1700000000,
                    "last_update_chapter_name": "第28话"
                  }
                ],
                "list": [
                  {
                    "id": 43,
                    "comic_id": 0,
                    "title": "夜航",
                    "authors": "作者乙",
                    "types": "悬疑",
                    "status": "已完结",
                    "cover": "https://images.zaimanhua.com/43.png",
                    "last_updatetime": 1700000100,
                    "last_name": "第8话"
                  }
                ]
              }
            }
            """.trimIndent(),
        )

        assertEquals(listOf("42", "43"), items.map { it.id })
        assertEquals("星海", items.first().title)
        assertEquals(listOf("奇幻", "冒险"), items.first().tags)
        assertEquals(PublicationStatus.ONGOING, items.first().status)
        assertEquals("第28话", items.first().latestChapter)
        assertEquals(PublicationStatus.COMPLETED, items.last().status)
    }

    @Test
    fun `detail maps metadata and chapter groups`() {
        val page = parser.parseDetail(
            """
            {
              "errno": 0,
              "data": {
                "data": {
                  "id": 42,
                  "title": "星海",
                  "cover": "https://images.zaimanhua.com/42.png",
                  "description": "一段故事",
                  "types": [{"tag_name": "奇幻"}, {"tag_name": "冒险"}],
                  "status": [{"tag_name": "连载中"}],
                  "authors": [{"tag_name": "作者甲"}],
                  "last_update_chapter_name": "第2话",
                  "last_updatetime": 1700000000,
                  "chapters": [
                    {
                      "title": "连载",
                      "data": [
                        {"chapter_id": 101, "chapter_name": "第2话 夜航", "chapter_title": "2话"},
                        {"chapter_id": 100, "chapter_name": "第1话 启程", "chapter_title": "1话"}
                      ]
                    }
                  ]
                }
              }
            }
            """.trimIndent(),
            mangaId = "42",
        )

        assertEquals("星海", page.manga.title)
        assertEquals("作者甲", page.manga.author)
        assertEquals("一段故事", page.manga.description)
        assertEquals(listOf("奇幻", "冒险"), page.manga.tags)
        assertEquals(PublicationStatus.ONGOING, page.manga.status)
        assertEquals("第2话", page.manga.latestChapter)
        assertEquals(listOf("42:101", "42:100"), page.chapters.map { it.id })
        assertEquals(listOf("2", "1"), page.chapters.map { it.number })
        assertEquals("第2话 夜航", page.chapters.first().displayTitle)
    }

    @Test
    fun `pages prefer the hd list and keep ordering`() {
        val pages = parser.parsePages(
            """
            {
              "errno": 0,
              "data": {
                "data": {
                  "page_url": ["https://images.zaimanhua.com/sd/1.jpg"],
                  "page_url_hd": ["https://images.zaimanhua.com/hd/1.jpg", "https://images.zaimanhua.com/hd/2.jpg"]
                }
              }
            }
            """.trimIndent(),
        )

        assertEquals(
            listOf("https://images.zaimanhua.com/hd/1.jpg", "https://images.zaimanhua.com/hd/2.jpg"),
            pages.map { it.imageUrl },
        )
        assertEquals(listOf(0, 1), pages.map { it.index })
    }

    @Test
    fun `null chapter group data is treated as empty`() {
        val page = parser.parseDetail(
            """
            {
              "errno": 0,
              "data": {
                "data": {
                  "id": 42,
                  "title": "星海",
                  "types": null,
                  "status": null,
                  "authors": null,
                  "chapters": [
                    {"title": "连载", "data": null}
                  ]
                }
              }
            }
            """.trimIndent(),
            mangaId = "42",
        )

        assertEquals(emptyList<com.baimiao.reader.core.model.Chapter>(), page.chapters)
        assertEquals("星海", page.manga.title)
    }

    @Test
    fun `protocol error envelopes map to parse errors`() {
        val list = runCatching {
            parser.parseList("""{"errno":500,"errmsg":"busy","data":null}""")
        }.exceptionOrNull()
        assertTrue("expected Parse, was $list", list is SourceException.Parse)
        val detail = runCatching {
            parser.parseDetail("""{"errno":500,"data":null}""", mangaId = "42")
        }.exceptionOrNull()
        assertTrue("expected Parse, was $detail", detail is SourceException.Parse)
        val pages = runCatching {
            parser.parsePages("""{"errno":500,"data":null}""")
        }.exceptionOrNull()
        assertTrue("expected Parse, was $pages", pages is SourceException.Parse)
    }

    @Test(expected = SourceException.NotFound::class)
    fun `removed comic detail maps to not found`() {
        parser.parseDetail(
            """{"errno": 2, "errmsg": "漫画不存在或已被删除", "data": {}}""",
            mangaId = "42",
        )
    }
}
