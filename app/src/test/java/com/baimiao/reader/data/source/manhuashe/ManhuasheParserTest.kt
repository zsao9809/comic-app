package com.baimiao.reader.data.source.manhuashe

import com.baimiao.reader.core.model.PublicationStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ManhuasheParserTest {
    private val parser = ManhuasheParser()

    @Test
    fun `list cards map title author cover and status`() {
        val manga = parser.parseCards(
            """
            <div class="comic-item">
              <a href="/comic_42.html" class="comic-cover">
                <img src="https://comic.5um.net/comic/cover/42.webp" alt="星海">
                <span class="update-badge">连载中</span>
              </a>
              <h3><a href="/comic_42.html" title="星海">星海</a></h3>
              <p class="comic-author">作者甲</p>
            </div>
            <div class="comic-item">
              <a href="/comic_42.html" class="comic-cover"><img src="/duplicate.webp"></a>
              <h3><a href="/comic_42.html" title="重复">重复</a></h3>
            </div>
            <div class="comic-item">
              <a href="/comic_43.html" class="comic-cover">
                <img src="/comic/cover/43.webp">
                <span class="update-badge">已完结</span>
              </a>
              <h3><a href="/comic_43.html" title="夜航">夜航</a></h3>
            </div>
            """.trimIndent(),
        )

        assertEquals(2, manga.size)
        assertEquals("42", manga.first().id)
        assertEquals("星海", manga.first().title)
        assertEquals("作者甲", manga.first().author)
        assertEquals("https://comic.5um.net/comic/cover/42.webp", manga.first().coverUrl)
        assertEquals(PublicationStatus.ONGOING, manga.first().status)
        assertEquals(PublicationStatus.COMPLETED, manga.last().status)
        assertEquals("https://www.311s.com/comic/cover/43.webp", manga.last().coverUrl)
    }

    @Test
    fun `detail page maps chapters and removes redundant leading numbers`() {
        val page = parser.parseMangaPage(
            """
            <div class="comic-cover-large"><img src="https://comic.5um.net/comic/cover/42.webp"></div>
            <div class="comic-main-info">
              <h1>星海</h1>
              <div class="comic-stats">
                <div class="stat-item"><span>作者：作者甲</span></div>
              </div>
              <div class="comic-tags">
                <span class="tag">奇幻 冒险</span>
                <span class="tag">连载中</span>
              </div>
              <div class="comic-description"><p>第一段</p><p>第二段</p></div>
              <div class="chapter-list">
                <div class="chapter-item"><a href="/chapter_42_100.html" title="1 启程">1 启程</a></div>
                <div class="chapter-item"><a href="/chapter_42_101.html" title="第2话 夜航">第2话 夜航</a></div>
                <div class="chapter-item"><a href="/chapter_42_101.html" title="第2话 夜航">重复</a></div>
              </div>
            </div>
            """.trimIndent(),
            mangaId = "42",
        )

        assertEquals("星海", page.manga.title)
        assertEquals("作者甲", page.manga.author)
        assertEquals(listOf("奇幻", "冒险"), page.manga.tags)
        assertEquals(PublicationStatus.ONGOING, page.manga.status)
        assertEquals("第一段\n第二段", page.manga.description)
        assertEquals("第 2 话", page.manga.latestChapter)
        assertEquals(listOf("42_100", "42_101"), page.chapters.map { it.id })
        assertEquals("启程", page.chapters.first().title)
        assertEquals("第 1 话 · 启程", page.chapters.first().displayTitle)
        assertEquals("第2话 夜航", page.chapters.last().title)
    }

    @Test
    fun `reader page extracts only comic content images`() {
        val pages = parser.parsePages(
            """
            <div class="comic-content">
              <img src="https://manhua.5um.net/a/1.webp" class="comic-image">
              <img data-src="https://manhua.5um.net/a/2.webp" class="comic-image">
              <img src="https://comic.5um.net/cover.webp">
            </div>
            """.trimIndent(),
        )

        assertEquals(2, pages.size)
        assertEquals("https://manhua.5um.net/a/1.webp", pages[0].imageUrl)
        assertEquals("https://manhua.5um.net/a/2.webp", pages[1].imageUrl)
    }

    @Test
    fun `category tags are mapped to source tags`() {
        val tags = parser.parseTags(
            """
            <a href="/category/tags/4">冒险</a>
            <a href="/category/tags/8">爱情</a>
            <a href="/category/tags/4">重复</a>
            """.trimIndent(),
        )

        assertEquals(listOf("4" to "冒险", "8" to "爱情"), tags.map { it.id to it.name })
        assertTrue(tags.all { it.group == "题材" })
    }
}
