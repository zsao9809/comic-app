package com.baimiao.reader.data.source.jmcomic

import android.net.Uri

/** Everything the image fetcher needs to download and descramble one page. */
internal data class JmImageRequest(
    val path: String,
    val photoId: Long,
    val stripCount: Int,
    val fileName: String,
) {
    val isGif: Boolean get() = fileName.endsWith(".gif", ignoreCase = true)
}

/**
 * Custom URL scheme used to smuggle descrambling parameters through Coil.
 *
 * The image host is NOT baked into the URL: it is chosen at download time from the current host
 * health ranking. Only the host-independent path is carried, which also keeps Coil's disk cache
 * key stable when the active image CDN changes.
 */
internal object JmImageUrl {
    const val SCHEME = "jmimg"

    fun build(photoId: Long, stripCount: Int, fileName: String, path: String): String =
        "$SCHEME://img/$photoId/$stripCount/${Uri.encode(fileName)}?path=${Uri.encode(path)}"

    /** Covers share host failover and the disk cache but need no strip descrambling. */
    fun buildCover(albumId: String): String = build(
        photoId = albumId.toLongOrNull() ?: 0L,
        stripCount = 0,
        fileName = "${albumId}_3x4.jpg",
        path = "/media/albums/${albumId}_3x4.jpg",
    )

    /** Coil disk cache key, independent of the image host. */
    fun cacheKey(request: JmImageRequest): String =
        "$SCHEME://cache/${request.photoId}/${request.stripCount}/${Uri.encode(request.fileName)}"

    fun parse(raw: String): JmImageRequest? {
        val uri = runCatching { Uri.parse(raw) }.getOrNull() ?: return null
        if (!SCHEME.equals(uri.scheme, ignoreCase = true)) return null
        val segments = uri.pathSegments
        if (segments.size < 3) return null
        val photoId = segments[0].toLongOrNull() ?: return null
        val stripCount = segments[1].toIntOrNull() ?: return null
        val fileName = segments[2]
        val path = uri.getQueryParameter("path")
            ?: uri.getQueryParameter("url")?.let { legacy ->
                // Backwards compatibility with the old `?url=https://host/path` format.
                runCatching { Uri.parse(legacy).encodedPath }.getOrNull()
            }
            ?: return null
        if (!path.startsWith("/")) return null
        return JmImageRequest(
            path = path,
            photoId = photoId,
            stripCount = stripCount,
            fileName = fileName,
        )
    }
}
