package com.baimiao.reader.data.source.jmcomic

import kotlinx.serialization.json.JsonObject

/**
 * Normalises search-box input for the JM mobile API.
 *
 * Plain album ids and `JM`-prefixed ids are resolved by the server itself: the search endpoint
 * answers with `{"total":1,"content":[],"redirect_aid":"<albumId>"}` instead of a result list.
 * Pasted links are not understood by the server, so those are extracted client-side.
 */
internal object JmQuery {

    private val LINK_PATTERNS = listOf(
        Regex("""/album/(\d+)""", RegexOption.IGNORE_CASE),
        Regex("""/photo/(\d+)""", RegexOption.IGNORE_CASE),
        Regex("""[?&]id=(\d+)""", RegexOption.IGNORE_CASE),
    )

    /** Returns an album/photo id when [raw] is a site/app link, otherwise null. */
    fun parseLinkedAlbumId(raw: String): String? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        val isLink = text.startsWith("http://", ignoreCase = true) ||
            text.startsWith("https://", ignoreCase = true)
        if (!isLink) return null
        return LINK_PATTERNS.firstNotNullOfOrNull { pattern ->
            pattern.find(text)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
        }
    }

    /** The album id the server redirects an id-like query to, if any. */
    fun redirectAlbumId(data: JsonObject): String? =
        data.jmText("redirect_aid")?.takeIf { it.isNotBlank() && it != "0" }
}
