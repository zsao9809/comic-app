package com.baimiao.reader.data.source.mangadex

import com.baimiao.reader.core.model.Chapter
import com.baimiao.reader.core.model.ContentRating
import com.baimiao.reader.core.model.Manga
import com.baimiao.reader.core.model.PublicationStatus
import com.baimiao.reader.core.model.SourceTag
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException

internal class MangaDexMapper(
    private val sourceId: String = "mangadex",
) {
    fun toManga(dto: MangaDto): Manga {
        val preferredTitle = dto.attributes.title.localizedStrict(CHINESE_KEYS)
            ?: dto.attributes.altTitles.firstNotNullOfOrNull { it.localizedStrict(CHINESE_KEYS) }
            ?: dto.attributes.title.localizedStrict(ENGLISH_KEYS)
            ?: dto.attributes.altTitles.firstNotNullOfOrNull { it.localizedStrict(ENGLISH_KEYS) }
            ?: dto.attributes.title.values.firstOrNull { it.isNotBlank() }
            ?: "未命名作品"
        val title = preferredTitle
        val altTitle = dto.attributes.altTitles
            .asSequence()
            .mapNotNull { it.localizedStrict(CHINESE_KEYS) ?: it.localizedStrict(ENGLISH_KEYS) }
            .firstOrNull { it != title }

        val author = relationshipNames(dto, "author")
        val artist = relationshipNames(dto, "artist")
        val coverFileName = dto.relationships
            .firstOrNull { it.type == "cover_art" }
            ?.attributes
            ?.fileName
        val coverUrl = coverFileName
            ?.takeIf { it.isNotBlank() }
            ?.let { "https://uploads.mangadex.org/covers/${dto.id}/$it.512.jpg" }

        return Manga(
            sourceId = sourceId,
            id = dto.id,
            title = title,
            altTitle = altTitle,
            description = dto.attributes.description.localized()
                ?.let(::plainDescription)
                ?.takeIf { it.isNotBlank() },
            coverUrl = coverUrl,
            author = author,
            artist = artist,
            status = PublicationStatus.fromWire(dto.attributes.status),
            contentRating = ContentRating.fromWire(dto.attributes.contentRating),
            tags = dto.attributes.tags
                .mapNotNull { tag -> tagLabel(tag.attributes) }
                .distinct(),
            year = dto.attributes.year,
            originalLanguage = dto.attributes.originalLanguage,
            availableLanguages = dto.attributes.availableTranslatedLanguages,
            latestChapter = dto.attributes.lastChapter?.takeIf { it.isNotBlank() },
            updatedAt = parseTimestamp(dto.attributes.updatedAt),
        )
    }

    fun toChapter(dto: ChapterDto, mangaId: String): Chapter {
        val attr = dto.attributes
        val rawTitle = attr.title?.trim().orEmpty()
        val display = when {
            rawTitle.isNotBlank() -> rawTitle
            !attr.chapter.isNullOrBlank() -> "第 ${attr.chapter} 话"
            else -> "无标题章节"
        }
        val group = dto.relationships
            .firstOrNull { it.type == "scanlation_group" }
            ?.attributes
            ?.name

        return Chapter(
            sourceId = sourceId,
            id = dto.id,
            mangaId = mangaId,
            title = display,
            number = attr.chapter?.takeIf { it.isNotBlank() },
            volume = attr.volume?.takeIf { it.isNotBlank() },
            language = attr.translatedLanguage,
            pageCount = attr.pages,
            publishedAt = parseTimestamp(attr.readableAt ?: attr.publishAt),
            scanlationGroup = group,
            externalUrl = attr.externalUrl,
        )
    }

    fun toTags(tags: List<TagDto>): List<SourceTag> = tags
        .asSequence()
        .filter { tag ->
            val english = tag.attributes.name["en"].orEmpty()
            english !in BLOCKED_FILTER_TAGS
        }
        .map { tag ->
            SourceTag(
                id = tag.id,
                name = tagLabel(tag.attributes) ?: "标签",
                group = MangaDexTagNames.groupLabel(tag.attributes.group),
            )
        }
        .sortedWith(compareBy<SourceTag> { TAG_GROUP_ORDER.indexOf(it.group).let { i -> if (i < 0) 99 else i } }
            .thenBy { it.name })
        .toList()

    private fun relationshipNames(dto: MangaDto, type: String): String? = dto.relationships
        .asSequence()
        .filter { it.type == type }
        .mapNotNull { it.attributes?.name?.trim()?.takeIf(String::isNotEmpty) }
        .distinct()
        .joinToString(", ")
        .takeIf { it.isNotBlank() }

    private fun tagLabel(attributes: TagAttributesDto): String? =
        attributes.name.localizedStrict(CHINESE_KEYS)
            ?: MangaDexTagNames.forTag(attributes.name["en"])
            ?: attributes.name.localizedStrict(ENGLISH_KEYS)
            ?: attributes.name["en"]

    private fun Map<String, String>.localizedStrict(keys: List<String>): String? {
        for (key in keys) {
            this[key]?.takeIf { it.isNotBlank() }?.let { return it }
        }
        return null
    }

    private fun Map<String, String>.localized(): String? =
        localizedStrict(LOCALIZED_KEYS) ?: entries.firstOrNull { it.value.isNotBlank() }?.value

    private fun plainDescription(raw: String): String = raw
        .replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
        .replace(Regex("</p>", RegexOption.IGNORE_CASE), "\n")
        .replace(Regex("<[^>]+>"), "")
        .replace("&amp;", "&")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace(Regex("\\n{3,}"), "\n\n")
        .trim()

    private fun parseTimestamp(raw: String?): Long? {
        val value = raw?.takeIf { it.isNotBlank() } ?: return null
        return try {
            OffsetDateTime.parse(value).toInstant().toEpochMilli()
        } catch (_: DateTimeParseException) {
            null
        }
    }

    private companion object {
        val CHINESE_KEYS = listOf("zh", "zh-hans", "zh-cn", "zh-hant", "zh-hk", "zh-tw")
        val ENGLISH_KEYS = listOf("en", "ja-ro", "ja")
        val LOCALIZED_KEYS = CHINESE_KEYS + ENGLISH_KEYS
        val BLOCKED_FILTER_TAGS = setOf(
            "Hentai", "Smut", "Gore", "Sexual Violence",
            "Loli", "Shota", "Incest", "Shotacon", "Lolicon",
        )
        val TAG_GROUP_ORDER = listOf("题材", "主题", "形式", "内容", "标签")
    }
}
