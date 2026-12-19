package com.baimiao.reader.ui.navigation

import android.net.Uri

object Destinations {
    const val HOME = "home"
    const val EXPLORE = "explore"
    const val LIBRARY = "library"
    const val PROFILE = "profile"

    const val DETAILS = "manga/{sourceId}/{mangaId}"
    const val SEARCH_RESULTS = "search/{query}/{sourceId}"
    const val READER = "reader/{sourceId}/{mangaId}/{chapterId}"
    const val DOWNLOADS = "downloads"
    const val HISTORY = "history"
    const val SETTINGS = "settings"
    const val SYNC = "profile/sync"
    const val SYNC_CONFIG = "profile/sync/config"
    const val READER_SETTINGS = "settings/reader"
    const val SOURCE_INFO = "settings/source"
    const val SOURCE_SPEED_TEST = "settings/source/speed/{sourceId}"
    const val ABOUT = "settings/about"
    const val PRIVACY = "settings/privacy"

    const val ARG_SOURCE_ID = "sourceId"
    const val ARG_QUERY = "query"
    const val ARG_MANGA_ID = "mangaId"
    const val ARG_CHAPTER_ID = "chapterId"
    const val ARG_AUTHOR_QUERY = "author_query"

    /** One-shot search hand-off written by navigation and consumed by the Explore screen. */
    const val ARG_SEARCH_QUERY = "search_query"

    /** Source the handed-off author/tag search must run against. */
    const val ARG_SEARCH_SOURCE_ID = "search_source_id"

    /** Legacy/compatibility key for an author search hand-off source. */
    const val ARG_AUTHOR_SOURCE_ID = "author_source_id"

    /** One-shot request to clear the previous Explore search and focus the search field. */
    const val ARG_FOCUS_SEARCH = "focus_search"

    val topLevel = setOf(HOME, EXPLORE, LIBRARY, PROFILE)

    fun details(sourceId: String, mangaId: String): String =
        "manga/${Uri.encode(sourceId)}/${Uri.encode(mangaId)}"

    fun searchResults(query: String, sourceId: String): String =
        "search/${Uri.encode(query)}/${Uri.encode(sourceId)}"

    fun reader(sourceId: String, mangaId: String, chapterId: String): String =
        "reader/${Uri.encode(sourceId)}/${Uri.encode(mangaId)}/${Uri.encode(chapterId)}"

    fun sourceSpeedTest(sourceId: String): String =
        "settings/source/speed/${Uri.encode(sourceId)}"
}
