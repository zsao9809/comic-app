package com.baimiao.reader.data.source.dongman

import com.baimiao.reader.core.model.PublicationStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DongmanParserTest {
    private val parser = DongmanParser()

    @Test
    fun `search response maps catalog metadata`() {
        val page = parser.parseSearch(
            """
            {
              "total": 2,
              "titleList": [
                {
                  "titleNo": 42,
                  "title": "星海",
                  "writingAuthorName": "作者甲",
                  "thumbnailMobile": "/cover-a.jpg",
                  "synopsis": "一段故事",
                  "serviceStatus": "SERVICE",
                  "totalServiceEpisodeCount": 12,
                  "lastEpisodeRegisterYmdt": 1700000000000,
                  "genreNew": {"gnName": "奇幻"}
                },
                {
                  "titleNo": 43,
                  "title": "夜行",
                  "totalServiceEpisodeCount": 0
                }
              ]
            }
            """.trimIndent(),
        )

        assertEquals(2, page.total)
        assertEquals(listOf("42", "43"), page.items.map { it.id })
        val first = page.items.first()
        assertEquals("星海", first.title)
        assertEquals("作者甲", first.author)
        assertEquals("https://cdn.dongmanmanhua.cn/cover-a.jpg", first.coverUrl)
        assertEquals(listOf("奇幻"), first.tags)
        assertEquals(PublicationStatus.ONGOING, first.status)
        assertEquals("第 12 话", first.latestChapter)
        assertNull(page.items.last().latestChapter)
    }

    @Test
    fun `ranking cards map title cover genre and status`() {
        val items = parser.parseCards(
            """
            <ul>
              <li id="title_li_42" data-title-no="42">
                <a href="//m.dongmanmanhua.cn/FANTASY/xinghai/list?title_no=42">
                  <div class="pic"><img src="https://cdn.dongmanmanhua.cn/a.jpg"></div>
                  <div class="info">
                    <p class="genre">奇幻 搞笑</p>
                    <p class="subj"><span class="ellipsis">星海</span></p>
                  </div>
                  <span class="ico_complete_cn">COMPLETE</span>
                </a>
              </li>
              <li id="title_li_42" data-title-no="42">
                <a href="//m.dongmanmanhua.cn/FANTASY/xinghai/list?title_no=42">
                  <p class="subj"><span class="ellipsis">重复</span></p>
                </a>
              </li>
              <li id="title_li_43" data-title-no="43">
                <a href="//m.dongmanmanhua.cn/LOVE/yehang/list?title_no=43">
                  <div class="pic"><img src="/b.jpg"></div>
                  <div class="info"><p class="subj"><span class="ellipsis">夜行</span></p></div>
                  <span class="ico_hiatus_cn">HIATUS</span>
                </a>
              </li>
            </ul>
            """.trimIndent(),
        )

        assertEquals(2, items.size)
        assertEquals("42", items.first().id)
        assertEquals(listOf("奇幻", "搞笑"), items.first().tags)
        assertEquals(PublicationStatus.COMPLETED, items.first().status)
        assertEquals("https://cdn.dongmanmanhua.cn/b.jpg", items.last().coverUrl)
        assertEquals(PublicationStatus.HIATUS, items.last().status)
    }

    @Test
    fun `manga page maps details and complete chapter list`() {
        val page = parser.parseMangaPage(
            """
            <html>
              <head>
                <meta property="og:image" content="http://cdn-sns.dongmanmanhua.cn/cover.jpg">
                <meta property="og:description" content="一个关于星海的故事。">
                <meta property="com-dongman:webtoon:author" content="作者乙">
              </head>
              <body>
                <h1 class="subj">星海</h1>
                <h2 class="genre g_fantasy">奇幻 冒险</h2>
                <a class="workEpisodeListItem" data-episodeNo="1" data-href="/x/viewer?title_no=42&episode_no=1">
                  <p class="sub_title"><span class="ellipsis">第一话 启程</span></p>
                </a>
                <a class="workEpisodeListItem" data-episodeNo="2" data-href="/x/viewer?title_no=42&episode_no=2">
                  <p class="sub_title"><span class="ellipsis">第二话 夜航</span></p>
                </a>
              </body>
            </html>
            """.trimIndent(),
            mangaId = "42",
        )

        assertEquals("星海", page.manga.title)
        assertEquals("作者乙", page.manga.author)
        assertEquals("一个关于星海的故事。", page.manga.description)
        assertEquals("https://cdn-sns.dongmanmanhua.cn/cover.jpg", page.manga.coverUrl)
        assertEquals(listOf("奇幻", "冒险"), page.manga.tags)
        assertEquals("第 2 话", page.manga.latestChapter)
        assertEquals(listOf("42:1", "42:2"), page.chapters.map { it.id })
        assertEquals(listOf("第一话 启程", "第二话 夜航"), page.chapters.map { it.title })
    }

    @Test
    fun `viewer page extracts ordered image list`() {
        val pages = parser.parseViewerPages(
            """
            <script>
              var imageList = [
                { url : "https://cdn.dongmanmanhua.cn/1.jpg", spec: "JPG" },
                { url : "https://cdn.dongmanmanhua.cn/2.jpg", spec: "JPG" },
                { url : "https://cdn.dongmanmanhua.cn/2.jpg", spec: "JPG" }
              ];
            </script>
            """.trimIndent(),
        )

        assertEquals(2, pages.size)
        assertEquals("https://cdn.dongmanmanhua.cn/1.jpg", pages[0].imageUrl)
        assertEquals("https://cdn.dongmanmanhua.cn/2.jpg", pages[1].imageUrl)
        assertEquals(listOf(0, 1), pages.map { it.index })
    }
}
