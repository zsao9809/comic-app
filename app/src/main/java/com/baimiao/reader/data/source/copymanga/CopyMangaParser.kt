package com.baimiao.reader.data.source.copymanga

import com.baimiao.reader.core.model.Chapter
import com.baimiao.reader.core.model.ComicPage
import com.baimiao.reader.core.model.ContentRating
import com.baimiao.reader.core.model.Manga
import com.baimiao.reader.core.model.PublicationStatus
import com.baimiao.reader.core.model.SourceException
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json

@Serializable
internal data class CopyMangaResponse<T>(
    val code: Int = 0,
    val message: String? = null,
    val results: T? = null,
)

@Serializable
internal data class CopyMangaList(
    val list: List<CopyMangaComic> = emptyList(),
    val total: Int = 0,
    val offset: Int = 0,
)

@Serializable
internal data class CopyMangaComic(
    val name: String? = null,
    @SerialName("path_word") val pathWord: String = "",
    val cover: String? = null,
    val alias: String? = null,
    val author: List<CopyMangaTag> = emptyList(),
    val theme: List<CopyMangaTag> = emptyList(),
    val females: List<CopyMangaTag> = emptyList(),
    val males: List<CopyMangaTag> = emptyList(),
    val brief: String? = null,
    val status: CopyMangaValue? = null,
    val region: CopyMangaValue? = null,
    val restrict: CopyMangaValue? = null,
)

@Serializable
internal data class CopyMangaTag(val name: String = "")

@Serializable
internal data class CopyMangaValue(
    val value: Int = 0,
    val display: String? = null,
)

@Serializable
internal data class CopyMangaDetails(
    val comic: CopyMangaComic = CopyMangaComic(),
    val groups: Map<String, CopyMangaGroup> = emptyMap(),
)

@Serializable
internal data class CopyMangaGroup(
    @SerialName("path_word") val pathWord: String = "",
    val name: String = "",
)

@Serializable
internal data class CopyMangaChapterList(
    val list: List<CopyMangaChapter> = emptyList(),
    val total: Int = 0,
    val limit: Int = 0,
    val offset: Int = 0,
)

@Serializable
internal data class CopyMangaChapter(
    val uuid: String = "",
    val name: String = "",
    @SerialName("comic_path_word") val comicPathWord: String = "",
    @SerialName("datetime_created") val datetimeCreated: String? = null,
)

@Serializable
internal data class CopyMangaImage(val url: String = "")

@Serializable
internal data class CopyMangaChapterPayload(
    val chapter: CopyMangaChapterPayloadData? = null,
)

@Serializable
internal data class CopyMangaChapterPayloadData(
    val contents: List<CopyMangaImage> = emptyList(),
    val words: List<Int> = emptyList(),
)

internal data class CopyMangaDetailPage(
    val manga: Manga,
    val groups: List<CopyMangaGroup>,
)

internal class CopyMangaParser(
    private val sourceId: String = "copymanga",
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val coverSize = Regex("""\.\d+x\d+\.\w+$""")
    private val dateFormat = DateTimeFormatter.ISO_LOCAL_DATE
    private val zone = ZoneId.of("Asia/Shanghai")

    fun parseList(body: String): CopyMangaList =
        requireSuccess(json.decodeFromString<CopyMangaResponse<CopyMangaList>>(body))

    fun parseListItems(body: String): Pair<List<Manga>, Int> {
        val page = parseList(body)
        return page.list.mapNotNull(::toManga) to page.total
    }

    fun parseDetail(body: String): CopyMangaDetailPage {
        val response = json.decodeFromString<CopyMangaResponse<CopyMangaDetails>>(body)
        val detail = requireSuccess(response)
        val manga = toManga(detail.comic)
            ?: throw IllegalArgumentException("Missing CopyManga comic")
        val groups = detail.groups.values
            .filter { it.pathWord.isNotBlank() }
            .ifEmpty { listOf(CopyMangaGroup(pathWord = "default", name = "默认")) }
        return CopyMangaDetailPage(manga = manga, groups = groups)
    }

    fun parseChapters(body: String, mangaId: String, group: CopyMangaGroup): Pair<List<Chapter>, Int> {
        val response = json.decodeFromString<CopyMangaResponse<CopyMangaChapterList>>(body)
        val page = requireSuccess(response)
        val chapters = page.list.mapNotNull { chapter ->
            if (chapter.uuid.isBlank() || chapter.name.isBlank()) return@mapNotNull null
            val title = if (group.pathWord == "default") chapter.name else "${group.name}：${chapter.name}"
            Chapter(
                sourceId = sourceId,
                id = "$mangaId/${chapter.uuid}",
                mangaId = mangaId,
                title = title,
                number = chapterNumber(chapter.name),
                language = "zh",
                publishedAt = parseDate(chapter.datetimeCreated),
                scanlationGroup = group.name.takeIf { group.pathWord != "default" },
            )
        }
        return chapters to page.total
    }

    fun parsePages(body: String): List<ComicPage> {
        val response = json.decodeFromString<CopyMangaResponse<CopyMangaChapterPayload>>(body)
        val chapter = requireSuccess(response).chapter ?: throw SourceException.Parse()
        val contents = chapter.contents
        val ordered = when {
            chapter.words.isEmpty() -> contents
            chapter.words.size != contents.size -> throw SourceException.Parse()
            else -> {
                val orderedIndexes = IntArray(contents.size)
                chapter.words.forEachIndexed { contentsIndex, pageIndex ->
                    if (pageIndex !in contents.indices || orderedIndexes[pageIndex] != 0) {
                        throw SourceException.Parse()
                    }
                    orderedIndexes[pageIndex] = contentsIndex + 1
                }
                orderedIndexes.map { contents[it - 1] }
            }
        }
        return ordered.filter { it.url.isNotBlank() }
            .mapIndexed { index, image -> ComicPage(index = index, imageUrl = image.url) }
    }

    fun parseWebPages(key: String, contentKey: String): List<ComicPage> {
        if (key.length !in setOf(16, 24, 32) || contentKey.length <= 16) {
            throw IllegalArgumentException("Invalid CopyManga page key")
        }
        val cipherText = hexToBytes(contentKey.drop(16))
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(
            Cipher.DECRYPT_MODE,
            SecretKeySpec(key.toByteArray(Charsets.UTF_8), "AES"),
            IvParameterSpec(contentKey.take(16).toByteArray(Charsets.UTF_8)),
        )
        val plain = cipher.doFinal(cipherText).toString(Charsets.UTF_8)
        return json.decodeFromString<List<CopyMangaImage>>(plain)
            .filter { it.url.isNotBlank() }
            .mapIndexed { index, image -> ComicPage(index = index, imageUrl = image.url) }
    }

    private fun <T> requireSuccess(response: CopyMangaResponse<T>): T {
        if (response.code == 404) throw SourceException.NotFound()
        if (response.code != 200) throw SourceException.Parse()
        return response.results ?: throw SourceException.Parse()
    }

    private fun toManga(comic: CopyMangaComic): Manga? {
        val id = comic.pathWord.trim()
        val title = comic.name?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (id.isEmpty()) return null
        val tags = (comic.theme + comic.females + comic.males)
            .map { it.name.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
        return Manga(
            sourceId = sourceId,
            id = id,
            title = title,
            altTitle = comic.alias?.trim()?.takeIf { it.isNotEmpty() },
            description = comic.brief?.trim()?.takeIf { it.isNotEmpty() },
            coverUrl = comic.cover
                ?.replace(coverSize, "")
                ?.takeIf { it.isNotBlank() },
            author = comic.author.map { it.name.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
                .joinToString(", ")
                .takeIf { it.isNotEmpty() },
            status = when (comic.status?.value) {
                0 -> PublicationStatus.ONGOING
                1 -> PublicationStatus.COMPLETED
                else -> PublicationStatus.UNKNOWN
            },
            contentRating = ContentRating.SAFE,
            tags = tags,
            originalLanguage = "zh",
            availableLanguages = listOf("zh"),
        )
    }

    private fun parseDate(value: String?): Long? {
        val text = value?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return runCatching {
            LocalDateTime.parse(text.substringBefore('T'), dateFormat)
                .atZone(zone)
                .toInstant()
                .toEpochMilli()
        }.getOrNull()
    }

    private fun chapterNumber(title: String): String? =
        Regex("""第\s*(\d+(?:\.\d+)?)\s*[话話回]""").find(title)?.groupValues?.get(1)
            ?: Regex("""^\s*(\d+(?:\.\d+)?)""").find(title)?.groupValues?.get(1)

    private fun hexToBytes(text: String): ByteArray {
        require(text.length % 2 == 0) { "Invalid hex" }
        return ByteArray(text.length / 2) { index ->
            text.substring(index * 2, index * 2 + 2).toInt(16).toByte()
        }
    }
}
