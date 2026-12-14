package com.baimiao.reader.data.source.jmcomic

import android.net.Uri

/** Everything the image fetcher needs to download and descramble one page. */
internal data class JmImageRequest(
    val realUrl: String,
    val photoId: Long,
    val stripCount: Int,
    val fileName: String,
) {
    val isGif: Boolean get() = fileName.endsWith(".gif", ignoreCase = true)
}

/**
 * Custom URL scheme used to smuggle the descrambling parameters through Coil.
 *
 * Coil only receives a single `model` object (the page URL), so the strip count and the real CDN
 * URL are encoded into a `jmimg://` URL. The custom [coil3.fetch.Fetcher] claims that scheme, while
 * every other source keeps using the regular OkHttp network fetcher.
 */
internal object JmImageUrl {
    const val SCHEME = "jmimg"

    fun build(photoId: Long, stripCount: Int, fileName: String, realUrl: String): String =
        "$SCHEME://img/$photoId/$stripCount/${Uri.encode(fileName)}?url=${Uri.encode(realUrl)}"

    /**
     * Covers use the same scheme so they share host failover and the disk cache, but they are
     * plain images and need no strip descrambling (`stripCount = 0`).
     */
    fun buildCover(albumId: String, imageDomain: String): String {
        val fileName = "${albumId}_3x4.jpg"
        return build(
            photoId = albumId.toLongOrNull() ?: 0L,
            stripCount = 0,
            fileName = fileName,
            realUrl = "https://$imageDomain/media/albums/$fileName",
        )
    }

    fun parse(raw: String): JmImageRequest? {
        val uri = runCatching { Uri.parse(raw) }.getOrNull() ?: return null
        if (!SCHEME.equals(uri.scheme, ignoreCase = true)) return null
        val segments = uri.pathSegments
        if (segments.size < 3) return null
        val photoId = segments[0].toLongOrNull() ?: return null
        val stripCount = segments[1].toIntOrNull() ?: return null
        val fileName = segments[2]
        val realUrl = uri.getQueryParameter("url") ?: return null
        return JmImageRequest(realUrl = realUrl, photoId = photoId, stripCount = stripCount, fileName = fileName)
    }
}
