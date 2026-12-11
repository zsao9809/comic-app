package com.baimiao.reader.core.model

import androidx.compose.runtime.Immutable

@Immutable
data class Manga(
    val sourceId: String,
    val id: String,
    val title: String,
    val altTitle: String? = null,
    val description: String? = null,
    val coverUrl: String? = null,
    val author: String? = null,
    val artist: String? = null,
    val status: PublicationStatus = PublicationStatus.UNKNOWN,
    val contentRating: ContentRating = ContentRating.SAFE,
    val tags: List<String> = emptyList(),
    val year: Int? = null,
    val originalLanguage: String? = null,
    val availableLanguages: List<String> = emptyList(),
    val latestChapter: String? = null,
    val followedCount: Int? = null,
    val updatedAt: Long? = null,
) {
    val key: MangaKey get() = MangaKey(sourceId, id)
}

@Immutable
data class MangaKey(val sourceId: String, val mangaId: String) {
    val value: String get() = "$sourceId:$mangaId"
}

enum class PublicationStatus(val wireValue: String) {
    ONGOING("ongoing"),
    COMPLETED("completed"),
    HIATUS("hiatus"),
    CANCELLED("cancelled"),
    UNKNOWN("unknown");

    companion object {
        fun fromWire(value: String?): PublicationStatus =
            entries.firstOrNull { it.wireValue == value } ?: UNKNOWN
    }
}

enum class ContentRating(val wireValue: String) {
    SAFE("safe"),
    SUGGESTIVE("suggestive"),
    EROTICA("erotica"),
    PORNOGRAPHIC("pornographic");

    companion object {
        fun fromWire(value: String?): ContentRating =
            entries.firstOrNull { it.wireValue == value } ?: SAFE
    }
}

@Immutable
data class Chapter(
    val sourceId: String,
    val id: String,
    val mangaId: String,
    val title: String,
    val number: String? = null,
    val volume: String? = null,
    val language: String = "zh",
    val pageCount: Int = 0,
    val publishedAt: Long? = null,
    val scanlationGroup: String? = null,
    val externalUrl: String? = null,
) {
    val isReadable: Boolean get() = externalUrl.isNullOrBlank() && pageCount > 0

    val displayTitle: String
        get() {
            val chapterNumber = number?.trim()?.takeIf { it.isNotEmpty() } ?: return title.ifBlank { "无标题章节" }
            val label = "第 $chapterNumber 话"
            val clean = title.trim()
            if (clean.isEmpty()) return label
            val compact = clean.replace(" ", "")
            val alreadyNumbered = compact.contains("第${chapterNumber}话") ||
                compact.contains("第${chapterNumber}話") ||
                CHAPTER_MARKER.containsMatchIn(compact)
            return if (alreadyNumbered) clean else "$label · $clean"
        }
}

@Immutable
data class ComicPage(
    val index: Int,
    val imageUrl: String,
    val width: Int? = null,
    val height: Int? = null,
)

@Immutable
data class MangaListPage(
    val items: List<Manga>,
    val hasMore: Boolean,
    val total: Int? = null,
)

@Immutable
data class ChapterListPage(
    val items: List<Chapter>,
    val hasMore: Boolean,
    val total: Int? = null,
)

@Immutable
data class SourceTag(
    val id: String,
    val name: String,
    val group: String,
)

@Immutable
data class HomeSection(
    val id: String,
    val title: String,
    val subtitle: String? = null,
    val items: List<Manga>,
)

enum class MangaSort {
    POPULAR,
    LATEST,
    RELEVANCE,
    TITLE,
    YEAR,
}

private val CHAPTER_MARKER = Regex("^第[0-9一二三四五六七八九十百千零〇两.]+[话話回]")
