package com.baimiao.reader.data.source.ehentai

import java.net.URLDecoder
import java.net.URLEncoder

internal enum class EhImageKind { PAGE, COVER }

internal data class EhImageRequest(
    val kind: EhImageKind,
    val gid: String,
    val galleryToken: String,
    val pageNumber: Int = 0,
    val pToken: String = "",
    val coverUrl: String = "",
) {
    val viewerPath: String get() = "/s/$pToken/$gid-$pageNumber"
}

/**
 * Host-independent custom URL scheme used to carry the parameters needed to resolve a page or
 * cover image through Coil:
 *
 * - `ehimg://page/<gid>/<pageNumber>/<pToken>?token=<galleryToken>`
 * - `ehimg://cover/<gid>/<galleryToken>?url=<URL-encoded cover URL>`
 *
 * Pure JVM (no `android.net.Uri`) so it can be unit-tested without Robolectric.
 */
internal object EhImageUrl {
    const val SCHEME = "ehimg"

    private const val PREFIX = "$SCHEME://"
    private const val UTF_8 = "UTF-8"
    private val PAGE_NUMBER = Regex("""[1-9][0-9]*""")

    fun buildPage(gid: String, galleryToken: String, pageNumber: Int, pToken: String): String {
        require(isDigits(gid)) { "Invalid gallery id" }
        require(isToken(galleryToken)) { "Invalid gallery token" }
        require(pageNumber > 0) { "Invalid page number" }
        require(isToken(pToken)) { "Invalid page token" }
        return "$PREFIX" + "page/$gid/$pageNumber/$pToken?token=$galleryToken"
    }

    /** Returns null when [coverUrl] is null or blank. */
    fun buildCover(gid: String, galleryToken: String, coverUrl: String?): String? {
        val url = coverUrl?.trim().orEmpty()
        if (url.isEmpty()) return null
        val encoded = URLEncoder.encode(url, UTF_8)
        return "$PREFIX" + "cover/$gid/$galleryToken?url=$encoded"
    }

    fun parse(raw: String): EhImageRequest? {
        val input = raw.trim()
        if (!input.startsWith(PREFIX, ignoreCase = true)) return null
        val rest = input.substring(PREFIX.length)
        if (rest.isEmpty() || rest.contains('#')) return null
        val queryIndex = rest.indexOf('?')
        val pathPart = if (queryIndex >= 0) rest.substring(0, queryIndex) else rest
        val queryPart = if (queryIndex >= 0) rest.substring(queryIndex + 1) else ""
        val segments = pathPart.split('/')
        val query = parseQuery(queryPart) ?: return null
        return when {
            segments.size == 4 && segments[0] == "page" -> parsePage(segments, query)
            segments.size == 3 && segments[0] == "cover" -> parseCover(segments, query)
            else -> null
        }
    }

    /**
     * Host-independent cache key (Coil disk cache key). Returns null for invalid input or
     * cache keys themselves.
     */
    fun cacheKey(raw: String): String? {
        val request = parse(raw) ?: return null
        return when (request.kind) {
            EhImageKind.PAGE ->
                "$PREFIX" + "cache/page/${request.gid}/${request.pageNumber}/${request.pToken}"
            EhImageKind.COVER ->
                "$PREFIX" + "cache/cover/${request.gid}/${request.galleryToken}"
        }
    }

    private fun parsePage(segments: List<String>, query: Map<String, String>): EhImageRequest? {
        val gid = segments[1]
        if (!isDigits(gid)) return null
        val pageText = segments[2]
        if (!PAGE_NUMBER.matches(pageText)) return null
        val pageNumber = pageText.toIntOrNull() ?: return null
        if (pageNumber <= 0) return null
        val pToken = segments[3]
        if (!isToken(pToken)) return null
        val galleryToken = query["token"]?.takeIf(::isToken) ?: return null
        return EhImageRequest(
            kind = EhImageKind.PAGE,
            gid = gid,
            galleryToken = galleryToken,
            pageNumber = pageNumber,
            pToken = pToken,
        )
    }

    private fun parseCover(segments: List<String>, query: Map<String, String>): EhImageRequest? {
        val gid = segments[1]
        if (!isDigits(gid)) return null
        val galleryToken = segments[2]
        if (!isToken(galleryToken)) return null
        val coverUrl = query["url"]
        if (coverUrl.isNullOrBlank()) return null
        if (!isHttpUrl(coverUrl)) return null
        return EhImageRequest(
            kind = EhImageKind.COVER,
            gid = gid,
            galleryToken = galleryToken,
            coverUrl = coverUrl,
        )
    }

    private fun isDigits(value: String): Boolean =
        value.isNotEmpty() && value.all { it in '0'..'9' }

    private fun isToken(value: String?): Boolean =
        !value.isNullOrEmpty() && value.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' }

    private fun isHttpUrl(value: String): Boolean {
        val lower = value.lowercase()
        val rest = when {
            lower.startsWith("https://") -> value.substring(8)
            lower.startsWith("http://") -> value.substring(7)
            else -> return false
        }
        if (rest.isBlank() || rest.startsWith("/")) return false
        val authority = rest
            .substringBefore('/')
            .substringBefore('?')
            .substringBefore('#')
        if (authority.isEmpty()) return false
        if (authority.any { it.isWhitespace() || it.isISOControl() }) return false
        val hostPart = authority.substringAfterLast('@')
        if (hostPart.isEmpty() || hostPart.startsWith(":")) return false
        return true
    }

    private fun parseQuery(query: String): Map<String, String>? {
        if (query.isEmpty()) return emptyMap()
        val values = LinkedHashMap<String, String>()
        for (part in query.split('&')) {
            if (part.isEmpty()) continue
            val separator = part.indexOf('=')
            if (separator <= 0) return null
            val key = decode(part.substring(0, separator)) ?: return null
            val value = decode(part.substring(separator + 1)) ?: return null
            if (values.containsKey(key)) return null
            values[key] = value
        }
        return values
    }

    private fun decode(value: String): String? =
        runCatching { URLDecoder.decode(value, UTF_8) }.getOrNull()
}
