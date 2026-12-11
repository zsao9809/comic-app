package com.baimiao.reader.data.source.dongman

import com.baimiao.reader.core.model.Chapter
import com.baimiao.reader.core.model.ComicPage
import com.baimiao.reader.core.model.ContentRating
import com.baimiao.reader.core.model.Manga
import com.baimiao.reader.core.model.PublicationStatus
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import org.jsoup.Jsoup
import org.jsoup.nodes.Document

internal data class DongmanSearchPage(
    val items: List<Manga>,
    val total: Int,
)

internal data class DongmanMangaPage(
    val manga: Manga,
    val chapters: List<Chapter>,
)

internal class DongmanParser(
    private val sourceId: String = "dongman",
) {
    private val json = Json { ignoreUnknownKeys = true }

    fun parseSearch(body: String): DongmanSearchPage {
        val response = json.decodeFromString<DongmanSearchResponse>(body)
        return DongmanSearchPage(
            items = response.titleList.mapNotNull(::toManga),
            total = response.total,
        )
    }

    fun parseCards(html: String): List<Manga> {
        val document = Jsoup.parse(html)
        val seen = mutableSetOf<String>()
        return document.select("li[data-title-no]").mapNotNull { item ->
            val id = item.attr("data-title-no").trim()
            if (id.isBlank() || !seen.add(id)) return@mapNotNull null
            val title = item.selectFirst(".subj .ellipsis")?.text()?.trim()
                ?: item.selectFirst(".subj")?.text()?.trim()
                ?: return@mapNotNull null
            Manga(
                sourceId = sourceId,
                id = id,
                title = title,
                coverUrl = absoluteCover(item.selectFirst("img[src]")?.attr("src")),
                status = cardStatus(item),
                contentRating = ContentRating.SAFE,
                tags = genreTags(item.selectFirst(".genre")?.text()),
                originalLanguage = "zh",
                availableLanguages = listOf("zh"),
            )
        }
    }

    fun parseMangaPage(html: String, mangaId: String): DongmanMangaPage {
        val document = Jsoup.parse(html)
        val title = document.selectFirst("h1.subj")?.text()?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: metaContent(document, "og:title")
                ?.substringBefore("_")
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
            ?: "未命名作品"
        val coverUrl = absoluteCover(metaContent(document, "og:image"))
            ?: absoluteCover(document.selectFirst(".detail_info img[src]")?.attr("src"))
        val author = metaContent(document, "com-dongman:webtoon:author")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: document.selectFirst(".author")?.text()
                ?.substringBefore("作家信息")
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
        val description = metaContent(document, "og:description")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: document.selectFirst(".summary")?.text()?.trim()?.takeIf { it.isNotEmpty() }

        val chapters = document.select("a.workEpisodeListItem").mapNotNull { link ->
            val number = link.attr("data-episodeNo").trim().takeIf { it.isNotEmpty() }
                ?: return@mapNotNull null
            val chapterTitle = link.selectFirst(".sub_title .ellipsis")?.text()?.trim()
                ?: link.selectFirst(".sub_title")?.text()?.trim()
            Chapter(
                sourceId = sourceId,
                id = "$mangaId:$number",
                mangaId = mangaId,
                title = chapterTitle?.takeIf { it.isNotBlank() } ?: "第 $number 话",
                number = number,
                language = "zh",
                pageCount = 0,
            )
        }.distinctBy { it.id }

        val latestNumber = chapters.mapNotNull { it.number?.toIntOrNull() }.maxOrNull()
        val manga = Manga(
            sourceId = sourceId,
            id = mangaId,
            title = title,
            description = description,
            coverUrl = coverUrl,
            author = author,
            status = PublicationStatus.UNKNOWN,
            contentRating = ContentRating.SAFE,
            tags = genreTags(document.selectFirst("h2.genre")?.text()),
            originalLanguage = "zh",
            availableLanguages = listOf("zh"),
            latestChapter = latestNumber?.let { "第 $it 话" },
        )
        return DongmanMangaPage(manga = manga, chapters = chapters)
    }

    fun parseViewerPages(html: String): List<ComicPage> {
        val marker = html.indexOf("imageList")
        if (marker < 0) return emptyList()
        val end = html.indexOf("];", marker).let { if (it >= 0) it else html.length }
        val block = html.substring(marker, end)
        return IMAGE_URL.findAll(block)
            .map { it.groupValues[1] }
            .filter { it.isNotBlank() }
            .distinct()
            .mapIndexed { index, url -> ComicPage(index = index, imageUrl = url) }
            .toList()
    }

    private fun toManga(dto: DongmanTitleDto): Manga? {
        if (dto.titleNo <= 0 || dto.title.isBlank()) return null
        return Manga(
            sourceId = sourceId,
            id = dto.titleNo.toString(),
            title = dto.title.trim(),
            description = (dto.synopsis ?: dto.shortSynopsis)?.trim()?.takeIf { it.isNotEmpty() },
            coverUrl = absoluteCover(dto.thumbnailMobile),
            author = (dto.writingAuthorName ?: dto.pictureAuthorName)
                ?.trim()
                ?.takeIf { it.isNotEmpty() },
            status = serviceStatus(dto.serviceStatus),
            contentRating = ContentRating.SAFE,
            tags = listOfNotNull(dto.genreNew?.gnName?.trim()?.takeIf { it.isNotEmpty() }),
            originalLanguage = "zh",
            availableLanguages = listOf("zh"),
            latestChapter = dto.totalServiceEpisodeCount
                .takeIf { it > 0 }
                ?.let { "第 $it 话" },
            updatedAt = dto.lastEpisodeRegisterYmdt,
        )
    }

    private fun cardStatus(item: org.jsoup.nodes.Element): PublicationStatus = when {
        item.selectFirst(".ico_complete_cn") != null -> PublicationStatus.COMPLETED
        item.selectFirst(".ico_hiatus_cn") != null -> PublicationStatus.HIATUS
        else -> PublicationStatus.ONGOING
    }

    private fun serviceStatus(raw: String?): PublicationStatus = when (raw?.uppercase()) {
        "SERVICE" -> PublicationStatus.ONGOING
        "REST" -> PublicationStatus.HIATUS
        "COMPLETE", "COMPLETED" -> PublicationStatus.COMPLETED
        "CANCEL", "CANCELLED" -> PublicationStatus.CANCELLED
        else -> PublicationStatus.UNKNOWN
    }

    private fun genreTags(raw: String?): List<String> = raw
        ?.split(' ', '/', '、', ',', '，')
        ?.map { it.trim() }
        ?.filter { it.isNotEmpty() }
        ?.distinct()
        .orEmpty()

    private fun metaContent(document: Document, property: String): String? = document
        .select("meta[property]")
        .firstOrNull { it.attr("property") == property }
        ?.attr("content")

    private fun absoluteCover(raw: String?): String? {
        val value = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return when {
            value.startsWith("//") -> "https:$value"
            value.startsWith("/") -> "https://cdn.dongmanmanhua.cn$value"
            value.startsWith("http://") -> "https://" + value.removePrefix("http://")
            else -> value
        }
    }

    private companion object {
        val IMAGE_URL = Regex("""url\s*:\s*"([^"]+)"""")
    }
}
