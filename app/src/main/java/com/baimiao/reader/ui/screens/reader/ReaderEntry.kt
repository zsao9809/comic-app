package com.baimiao.reader.ui.screens.reader

import com.baimiao.reader.core.model.Chapter
import com.baimiao.reader.core.model.ComicPage

data class LoadedChapter(
    val chapter: Chapter,
    val pages: List<ComicPage>,
    val isLocal: Boolean,
)

sealed interface ReaderEntry {
    val key: String
    val chapter: Chapter

    data class Divider(override val chapter: Chapter) : ReaderEntry {
        override val key: String = "divider:${chapter.id}"
    }

    data class Page(
        override val chapter: Chapter,
        val page: ComicPage,
        val pageIndex: Int,
    ) : ReaderEntry {
        override val key: String = "page:${chapter.id}:$pageIndex"
    }
}
