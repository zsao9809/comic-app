package com.baimiao.reader.data.source.mangadex

import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query

internal interface MangaDexApi {
    @GET("manga")
    suspend fun mangaList(
        @Query("limit") limit: Int,
        @Query("offset") offset: Int,
        @Query("title") title: String? = null,
        @Query("includedTags[]") includedTags: List<String> = emptyList(),
        @Query("includedTagsMode") includedTagsMode: String = "AND",
        @Query("status[]") statuses: List<String> = emptyList(),
        @Query("availableTranslatedLanguage[]") languages: List<String> = DEFAULT_LIST_LANGUAGES,
        @Query("contentRating[]") contentRatings: List<String> = CONTENT_RATINGS,
        @Query("includes[]") includes: List<String> = DEFAULT_INCLUDES,
        @Query("order[followedCount]") orderFollowedCount: String? = null,
        @Query("order[latestUploadedChapter]") orderLatestChapter: String? = null,
        @Query("order[relevance]") orderRelevance: String? = null,
        @Query("order[title]") orderTitle: String? = null,
        @Query("order[year]") orderYear: String? = null,
        @Query("hasAvailableChapters") hasAvailableChapters: Boolean = true,
    ): MangaListResponseDto

    @GET("manga/{mangaId}")
    suspend fun manga(
        @Path("mangaId") mangaId: String,
        @Query("includes[]") includes: List<String> = DEFAULT_INCLUDES,
    ): MangaResponseDto

    @GET("manga/{mangaId}/feed")
    suspend fun chapterFeed(
        @Path("mangaId") mangaId: String,
        @Query("limit") limit: Int,
        @Query("offset") offset: Int,
        @Query("translatedLanguage[]") languages: List<String> = CHAPTER_LANGUAGES,
        @Query("contentRating[]") contentRatings: List<String> = CONTENT_RATINGS,
        @Query("includes[]") includes: List<String> = listOf("scanlation_group"),
        @Query("order[volume]") orderVolume: String = "desc",
        @Query("order[chapter]") orderChapter: String = "desc",
        @Query("includeExternalUrl") includeExternalUrl: Int = 0,
        @Query("includeEmptyPages") includeEmptyPages: Int = 0,
        @Query("includeFutureUpdates") includeFutureUpdates: Int = 0,
        @Query("includeUnavailable") includeUnavailable: Int = 0,
    ): ChapterListResponseDto

    @GET("at-home/server/{chapterId}")
    suspend fun atHome(
        @Path("chapterId") chapterId: String,
    ): AtHomeResponseDto

    @GET("manga/tag")
    suspend fun tags(): TagListResponseDto

    companion object {
        val DEFAULT_LIST_LANGUAGES = listOf("zh", "zh-hk")
        val CHAPTER_LANGUAGES = listOf("zh", "zh-hk", "en")
        val CONTENT_RATINGS = listOf("safe")
        val DEFAULT_INCLUDES = listOf("cover_art", "author", "artist")
        const val BASE_URL = "https://api.mangadex.org/"
    }
}
