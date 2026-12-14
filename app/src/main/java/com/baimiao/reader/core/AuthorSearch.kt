package com.baimiao.reader.core

/**
 * Normalises the author credit shown on the details screen for use as a search query.
 *
 * Product requirement: the complete author string is searched as-is. Multi-author credits are
 * spelled with provider-specific separators ("A / B", "A, B", "A、B", "A;B", ...), and those
 * separators must be preserved. Do not split the string or keep only the first name.
 */
object AuthorSearch {
    /** Returns [author] trimmed, or `null` when it is null/blank. The full string is kept. */
    fun query(author: String?): String? =
        author?.trim()?.takeIf { it.isNotBlank() }
}
