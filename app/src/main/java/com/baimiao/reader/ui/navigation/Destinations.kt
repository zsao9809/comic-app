package com.baimiao.reader.ui.navigation

import android.net.Uri

object Destinations {
    const val HOME = "home"
    const val EXPLORE = "explore"
    const val LIBRARY = "library"
    const val PROFILE = "profile"

    const val DETAILS = "manga/{sourceId}/{mangaId}"
    const val READER = "reader/{sourceId}/{mangaId}/{chapterId}"
    const val DOWNLOADS = "downloads"
    const val HISTORY = "history"
    const val SETTINGS = "settings"
    const val READER_SETTINGS = "settings/reader"
    const val SOURCE_INFO = "settings/source"
    const val ABOUT = "settings/about"
    const val PRIVACY = "settings/privacy"

    const val ARG_SOURCE_ID = "sourceId"
    const val ARG_MANGA_ID = "mangaId"
    const val ARG_CHAPTER_ID = "chapterId"
    const val ARG_AUTHOR_QUERY = "author_query"

    val topLevel = setOf(HOME, EXPLORE, LIBRARY, PROFILE)

    fun details(sourceId: String, mangaId: String): String =
        "manga/${Uri.encode(sourceId)}/${Uri.encode(mangaId)}"

    fun reader(sourceId: String, mangaId: String, chapterId: String): String =
        "reader/${Uri.encode(sourceId)}/${Uri.encode(mangaId)}/${Uri.encode(chapterId)}"
}
