package com.baimiao.reader.data.source.jmcomic

import com.baimiao.reader.core.model.Chapter
import com.baimiao.reader.core.model.ComicPage
import com.baimiao.reader.core.model.ContentRating
import com.baimiao.reader.core.model.Manga
import com.baimiao.reader.core.model.PublicationStatus
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.serialization.json.JsonObject

/** Translates the raw JM payloads into the app's domain model. */
internal object JmMapper {

    fun mangaFromAlbum(album: JsonObject, imageDomain: String): Manga {
        val id = album.jmText("id").orEmpty()
        val addtime = album.jmText("addtime")?.toLongOrNull()
        val series = album.jmObjects("series")
        return Manga(
            sourceId = JmConstants.SOURCE_ID,
            id = id,
            title = album.jmText("name").orEmpty().ifBlank { "JM$id" },
            description = album.jmText("description"),
            coverUrl = coverUrl(id, imageDomain),
            author = album.jmStrings("author").joinToString(" / ").ifBlank { album.jmText("author") },
            status = PublicationStatus.UNKNOWN,
            contentRating = ContentRating.PORNOGRAPHIC,
            tags = album.jmStrings("tags"),
            year = addtime?.let { seconds -> yearOf(seconds) },
            originalLanguage = "zh",
            availableLanguages = listOf("zh"),
            latestChapter = when {
                series.isNotEmpty() -> series.lastOrNull()?.let { seriesLabel(it) }
                standalonePageCount(album) > 0 -> "全一话"
                else -> null
            },
            followedCount = album.jmText("likes")?.toIntOrNull(),
            updatedAt = addtime?.times(1_000L),
        )
    }

    fun mangaFromListItem(item: JsonObject, imageDomain: String): Manga {
        val id = item.jmText("id").orEmpty()
        val adddate = item.jmText("adddate")?.toLongOrNull()
        val update = item.jmText("update_at")?.toLongOrNull()
        val tags = listOfNotNull(
            item.jmObject("category")?.jmText("title"),
            item.jmObject("category_sub")?.jmText("title"),
        ).distinct()
        return Manga(
            sourceId = JmConstants.SOURCE_ID,
            id = id,
            title = item.jmText("name").orEmpty().ifBlank { "JM$id" },
            coverUrl = coverUrl(id, imageDomain),
            author = item.jmText("author").orEmpty().ifBlank { item.jmStrings("author").joinToString(" / ") },
            status = PublicationStatus.UNKNOWN,
            contentRating = ContentRating.PORNOGRAPHIC,
            tags = tags,
            year = adddate?.let { seconds -> yearOf(seconds) },
            originalLanguage = "zh",
            availableLanguages = listOf("zh"),
            updatedAt = (update?.takeIf { it > 0L }?.times(1_000L)) ?: adddate?.times(1_000L),
        )
    }

    fun chaptersFromAlbum(album: JsonObject, albumId: String): List<Chapter> {
        val series = album.jmObjects("series")
        if (series.isEmpty()) {
            // Single-photo albums (`series_id == 0`) have no `series` entries: the album itself is
            // the only chapter, and `/chapter?id=<albumId>` returns its pages.
            val pageCount = standalonePageCount(album)
            if (pageCount <= 0) return emptyList()
            return listOf(
                Chapter(
                    sourceId = JmConstants.SOURCE_ID,
                    id = albumId,
                    mangaId = albumId,
                    title = "",
                    number = "1",
                    language = "zh",
                    pageCount = pageCount,
                ),
            )
        }
        return series.mapNotNull { item ->
            val photoId = item.jmText("id") ?: return@mapNotNull null
            Chapter(
                sourceId = JmConstants.SOURCE_ID,
                id = photoId,
                mangaId = albumId,
                title = item.jmText("name").orEmpty(),
                number = item.jmText("sort"),
                language = "zh",
                pageCount = 0,
            )
        }
    }

    fun pagesFromChapter(
        chapter: JsonObject,
        chapterId: String,
        scrambleId: Long,
        imageDomain: String,
    ): List<ComicPage> {
        val photoId = chapterId.toLongOrNull() ?: 0L
        return chapter.jmStrings("images").mapIndexedNotNull { index, fileName ->
            if (fileName.isBlank()) return@mapIndexedNotNull null
            val baseName = fileName.substringBeforeLast('.', fileName)
            val realUrl = "https://$imageDomain/media/photos/$chapterId/$fileName"
            ComicPage(
                index = index + 1,
                imageUrl = JmImageUrl.build(
                    photoId = photoId,
                    stripCount = JmStripRules.stripCount(scrambleId, photoId, baseName),
                    fileName = fileName,
                    realUrl = realUrl,
                ),
            )
        }
    }

    fun coverUrl(albumId: String, imageDomain: String): String =
        "https://$imageDomain/media/albums/${albumId}_3x4.jpg"

    /** Page count of a single-photo album (no `series` entries), or 0 when it has no pages. */
    private fun standalonePageCount(album: JsonObject): Int {
        val total = album.jmText("total_photos")?.toIntOrNull() ?: 0
        if (total > 0) return total
        return album.jmStrings("images").size
    }

    private fun seriesLabel(item: JsonObject): String? {
        val name = item.jmText("name").orEmpty()
        if (name.isNotBlank()) return name
        val sort = item.jmText("sort") ?: return null
        return "第 $sort 话"
    }

    private fun yearOf(epochSeconds: Long): Int =
        Instant.ofEpochSecond(epochSeconds).atZone(ZoneOffset.UTC).year
}
