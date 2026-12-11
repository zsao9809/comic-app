package com.baimiao.reader.data.source.dongman

import kotlinx.serialization.Serializable

@Serializable
internal data class DongmanSearchResponse(
    val total: Int = 0,
    val titleList: List<DongmanTitleDto> = emptyList(),
)

@Serializable
internal data class DongmanTitleDto(
    val titleNo: Int = 0,
    val title: String = "",
    val writingAuthorName: String? = null,
    val pictureAuthorName: String? = null,
    val thumbnailMobile: String? = null,
    val synopsis: String? = null,
    val shortSynopsis: String? = null,
    val serviceStatus: String? = null,
    val totalServiceEpisodeCount: Int = 0,
    val lastEpisodeRegisterYmdt: Long? = null,
    val genreNew: DongmanGenreDto? = null,
)

@Serializable
internal data class DongmanGenreDto(
    val gnName: String? = null,
    val gnTitle: String? = null,
)
