package com.baimiao.reader.data.source.manhuashe

import com.baimiao.reader.core.model.Chapter
import com.baimiao.reader.core.model.ComicPage
import com.baimiao.reader.core.model.ContentRating
import com.baimiao.reader.core.model.Manga
import com.baimiao.reader.core.model.PublicationStatus
import com.baimiao.reader.core.model.SourceTag
import org.jsoup.Jsoup

internal data class ManhuasheMangaPage(
    val manga: Manga,
    val chapters: List<Chapter>,
)

internal class ManhuasheParser(
    private val sourceId: String = "manhuashe",
) {
    fun parseCards(html: String, baseUrl: String = DEFAULT_BASE_URL): List<Manga> {
        val document = Jsoup.parse(html)
        return document.select("div.comic-item").mapNotNull { item ->
            val link = item.selectFirst("h3 a[href*=/comic_]")
                ?: item.selectFirst("a.comic-cover[href*=/comic_]")
                ?: return@mapNotNull null
            val id = COMIC_LINK.find(link.attr("href"))?.groupValues?.get(1) ?: return@mapNotNull null
            val title = item.selectFirst("h3 a")?.attr("title")?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: item.selectFirst("h3 a")?.text()?.trim()?.takeIf { it.isNotEmpty() }
                ?: return@mapNotNull null
            Manga(
                sourceId = sourceId,
                id = id,
                title = title,
                coverUrl = absolute(item.selectFirst("a.comic-cover img[src]")?.attr("src"), baseUrl),
                author = item.selectFirst("p.comic-author")?.text()?.trim()?.takeIf { it.isNotEmpty() },
                status = when {
                    item.selectFirst("span.update-badge")?.text()?.contains("完结") == true ->
                        PublicationStatus.COMPLETED
                    item.selectFirst("span.update-badge")?.text()?.contains("连载") == true ->
                        PublicationStatus.ONGOING
                    else -> PublicationStatus.UNKNOWN
                },
                contentRating = ContentRating.SAFE,
                originalLanguage = "zh",
                availableLanguages = listOf("zh"),
            )
        }.distinctBy { it.id }
    }

    fun parseMangaPage(
        html: String,
        mangaId: String,
        baseUrl: String = DEFAULT_BASE_URL,
    ): ManhuasheMangaPage {
        val document = Jsoup.parse(html)
        val title = document.selectFirst(".comic-main-info h1")?.text()?.trim()?.takeIf { it.isNotEmpty() }
            ?: document.selectFirst("h1")?.text()?.trim()?.takeIf { it.isNotEmpty() }
            ?: "未命名作品"
        val cover = absolute(
            document.selectFirst(".comic-cover-large img[src]")?.attr("src")
                ?: document.selectFirst("meta[property=og:image]")?.attr("content"),
            baseUrl,
        )
        val stats = document.select(".comic-stats .stat-item span").map { it.text().trim() }
        val author = stats.firstOrNull { it.startsWith("作者") }
            ?.substringAfter("作者")
            ?.trimStart('：', ':', ' ')
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
        val description = document.select(".comic-description p")
            .map { it.text().trim() }
            .filter { it.isNotEmpty() }
            .joinToString("\n")
            .takeIf { it.isNotEmpty() }
        val tagSpans = document.select(".comic-tags span.tag").map { it.text().trim() }.filter { it.isNotEmpty() }
        val genreTags = tagSpans
            .firstOrNull { it.contains(" ") || (!it.contains("连载") && !it.contains("完结") && !it.contains("已完结")) }
            ?.split(" ", "　", "/", "、", ",", "，")
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.distinct()
            .orEmpty()
        val status = when {
            tagSpans.any { it.contains("完结") } -> PublicationStatus.COMPLETED
            tagSpans.any { it.contains("连载") } -> PublicationStatus.ONGOING
            else -> PublicationStatus.UNKNOWN
        }
        val chapters = document.select(".chapter-list .chapter-item a[href*=/chapter_]").mapNotNull { link ->
            val key = CHAPTER_LINK.find(link.attr("href"))?.groupValues?.get(1) ?: return@mapNotNull null
            val rawTitle = link.attr("title").trim().takeIf { it.isNotEmpty() }
                ?: link.text().trim().takeIf { it.isNotEmpty() }
                ?: "第 $key 话"
            val number = chapterNumber(rawTitle)
            Chapter(
                sourceId = sourceId,
                id = key,
                mangaId = mangaId,
                title = cleanChapterTitle(rawTitle, number),
                number = number,
                language = "zh",
                pageCount = 0,
            )
        }.distinctBy { it.id }
        val latest = chapters.maxByOrNull { it.number?.toDoubleOrNull() ?: 0.0 } ?: chapters.lastOrNull()
        val manga = Manga(
            sourceId = sourceId,
            id = mangaId,
            title = title,
            description = description,
            coverUrl = cover,
            author = author,
            status = status,
            contentRating = ContentRating.SAFE,
            tags = genreTags,
            originalLanguage = "zh",
            availableLanguages = listOf("zh"),
            latestChapter = latest?.number?.let { "第 $it 话" } ?: latest?.title,
        )
        return ManhuasheMangaPage(manga = manga, chapters = chapters)
    }

    fun parsePages(html: String, baseUrl: String = DEFAULT_BASE_URL): List<ComicPage> {
        val document = Jsoup.parse(html)
        return document.select("div.comic-content img.comic-image")
            .mapNotNull { image ->
                absolute(
                    image.attr("src").takeIf { it.isNotBlank() } ?: image.attr("data-src"),
                    baseUrl,
                )
            }
            .distinct()
            .mapIndexed { index, url -> ComicPage(index = index, imageUrl = url) }
    }

    fun parseTags(html: String): List<SourceTag> {
        val document = Jsoup.parse(html)
        return document.select("a[href^=/category/tags/]").mapNotNull { link ->
            val id = TAG_LINK.find(link.attr("href"))?.groupValues?.get(1) ?: return@mapNotNull null
            val name = link.text().trim().takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            SourceTag(id = id, name = name, group = "题材")
        }.distinctBy { it.id }
    }

    private fun chapterNumber(title: String): String? {
        val leading = Regex("""^\s*(\d+(?:\.\d+)?)\s*[-—:：·]?\s*""").find(title)
            ?.groupValues?.get(1)
        if (!leading.isNullOrBlank()) return leading
        return Regex("""第\s*(\d+(?:\.\d+)?)\s*[话話章节節回]""").find(title)
            ?.groupValues?.get(1)
    }

    private fun cleanChapterTitle(title: String, number: String?): String {
        if (number == null) return title
        val leading = Regex("""^\s*${Regex.escape(number)}\s*[-—:：·]?\s*""").find(title)
        if (leading != null && leading.range.first == 0) {
            return title.substring(leading.range.last + 1).trim().ifBlank { title }
        }
        return title
    }

    private fun absolute(raw: String?, baseUrl: String): String? {
        val value = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val origin = baseUrl.trimEnd('/')
        return when {
            value.startsWith("//") -> "https:$value"
            value.startsWith("/") -> "$origin$value"
            value.startsWith("http://") -> "https://" + value.removePrefix("http://")
            value.startsWith("https://") -> value
            else -> "$origin/$value"
        }
    }

    private companion object {
        const val DEFAULT_BASE_URL = "https://www.311s.com"
        val COMIC_LINK = Regex("""/comic_(\d+)\.html""")
        val CHAPTER_LINK = Regex("""/chapter_(\d+_\d+)\.html""")
        val TAG_LINK = Regex("""/category/tags/(\d+)""")
    }
}
