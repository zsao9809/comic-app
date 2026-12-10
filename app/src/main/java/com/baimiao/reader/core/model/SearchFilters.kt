package com.baimiao.reader.core.model

import androidx.compose.runtime.Immutable

@Immutable
data class SearchFilters(
    val query: String = "",
    val tagIds: Set<String> = emptySet(),
    val statuses: Set<PublicationStatus> = emptySet(),
    val sort: MangaSort = MangaSort.RELEVANCE,
    val translatedLanguage: String = "zh",
) {
    val hasActiveFilters: Boolean
        get() = tagIds.isNotEmpty() || statuses.isNotEmpty()
}
