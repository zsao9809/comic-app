package com.baimiao.reader.data.source.mangadex

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
internal data class MangaListResponseDto(
    val result: String = "",
    val response: String = "collection",
    val data: List<MangaDto> = emptyList(),
    val limit: Int = 0,
    val offset: Int = 0,
    val total: Int = 0,
)

@Serializable
internal data class MangaResponseDto(
    val result: String = "",
    val response: String = "entity",
    val data: MangaDto,
)

@Serializable
internal data class MangaDto(
    val id: String,
    val type: String = "manga",
    val attributes: MangaAttributesDto = MangaAttributesDto(),
    val relationships: List<RelationshipDto> = emptyList(),
)

@Serializable
internal data class MangaAttributesDto(
    val title: Map<String, String> = emptyMap(),
    val altTitles: List<Map<String, String>> = emptyList(),
    val description: Map<String, String> = emptyMap(),
    val originalLanguage: String? = null,
    @SerialName("lastVolume") val lastVolume: String? = null,
    @SerialName("lastChapter") val lastChapter: String? = null,
    val contentRating: String? = null,
    val status: String? = null,
    val year: Int? = null,
    val tags: List<TagDto> = emptyList(),
    @SerialName("availableTranslatedLanguages") val availableTranslatedLanguages: List<String> = emptyList(),
    @SerialName("updatedAt") val updatedAt: String? = null,
)

@Serializable
internal data class RelationshipDto(
    val id: String,
    val type: String,
    val attributes: RelationshipAttributesDto? = null,
)

@Serializable
internal data class RelationshipAttributesDto(
    @SerialName("fileName") val fileName: String? = null,
    val name: String? = null,
    val volume: String? = null,
    val locale: String? = null,
    val description: String? = null,
)

@Serializable
internal data class TagDto(
    val id: String,
    val type: String = "tag",
    val attributes: TagAttributesDto = TagAttributesDto(),
)

@Serializable
internal data class TagAttributesDto(
    val name: Map<String, String> = emptyMap(),
    val description: Map<String, String> = emptyMap(),
    val group: String = "",
)

@Serializable
internal data class TagListResponseDto(
    val result: String = "",
    val response: String = "collection",
    val data: List<TagDto> = emptyList(),
)

@Serializable
internal data class ChapterListResponseDto(
    val result: String = "",
    val response: String = "collection",
    val data: List<ChapterDto> = emptyList(),
    val limit: Int = 0,
    val offset: Int = 0,
    val total: Int = 0,
)

@Serializable
internal data class ChapterDto(
    val id: String,
    val type: String = "chapter",
    val attributes: ChapterAttributesDto = ChapterAttributesDto(),
    val relationships: List<RelationshipDto> = emptyList(),
)

@Serializable
internal data class ChapterAttributesDto(
    val title: String? = null,
    val volume: String? = null,
    val chapter: String? = null,
    @SerialName("translatedLanguage") val translatedLanguage: String = "zh",
    @SerialName("externalUrl") val externalUrl: String? = null,
    @SerialName("publishAt") val publishAt: String? = null,
    @SerialName("readableAt") val readableAt: String? = null,
    val pages: Int = 0,
    val version: Int = 1,
)

@Serializable
internal data class AtHomeResponseDto(
    val result: String = "",
    val baseUrl: String = "",
    val chapter: AtHomeChapterDto = AtHomeChapterDto(),
)

@Serializable
internal data class AtHomeChapterDto(
    val hash: String = "",
    val data: List<String> = emptyList(),
    val dataSaver: List<String> = emptyList(),
)
