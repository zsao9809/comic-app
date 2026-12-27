package com.baimiao.reader.data.source.ehentai

internal object EhConstants {
    const val SOURCE_ID = "ehentai"
    const val SOURCE_NAME = "E站"
    const val SOURCE_DESCRIPTION = "E-Hentai 公开画廊 · 仅 Debug 个人预览"
    const val SITE_BASE_URL = "https://e-hentai.org"
    const val EXHENTAI_BASE_URL = "https://exhentai.org"
    const val THUMB_BASE_URL = "https://ehgt.org"
    const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    const val ACCEPT_HTML = "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
    const val ACCEPT_IMAGE = "image/avif,image/webp,image/apng,image/*,*/*;q=0.8"
    const val ACCEPT_LANGUAGE = "en-US,en;q=0.9,zh-CN;q=0.8"
    const val LIST_PAGE_SIZE = 25
    const val GALLERY_BATCH_SIZE = 20
    const val SITE_INTERVAL_MS = 800L
    const val SEARCH_INTERVAL_MS = 3_000L
    const val SITE_MAX_ATTEMPTS = 3
    const val IMAGE_CONCURRENT_REQUESTS = 4
    const val IMAGE_TOTAL_TIMEOUT_MS = 30_000L
    const val RESOLVED_URL_TTL_MS = 5L * 60L * 1000L
    const val MAX_GALLERY_BATCHES = 600
}

internal data class EhListItem(
    val gid: String,
    val token: String,
    val title: String,
    val coverUrl: String?,
    val uploader: String?,
    val tags: List<String>,
    val pageCount: Int?,
    val category: String?,
) {
    val id: String get() = "$gid-$token"
}

internal data class EhListPage(
    val items: List<EhListItem>,
    val nextUrl: String?,
)

internal data class EhPageRef(
    val gid: String,
    val pageNumber: Int,
    val pToken: String,
) {
    val viewerPath: String get() = "/s/$pToken/$gid-$pageNumber"
}

internal data class EhGallery(
    val gid: String,
    val token: String,
    val title: String,
    val japaneseTitle: String?,
    val coverUrl: String?,
    val category: String?,
    val uploader: String?,
    val pageCount: Int,
    val postedAt: Long?,
    val rating: Double?,
    val tags: List<String>,
    val languageCode: String?,
    val firstBatch: List<EhPageRef>,
) {
    val id: String get() = "$gid-$token"
}

internal data class EhGalleryBatch(
    val refs: List<EhPageRef>,
    val totalPages: Int?,
    val showingStart: Int?,
    val showingEnd: Int?,
)

internal data class EhResolvedImage(
    val imageUrl: String,
    val reloadKey: String?,
    val width: Int?,
    val height: Int?,
    val resolvedAtMs: Long,
)

/**
 * Small in-memory cache for resolved image URLs. Entries are keyed by the viewer path
 * (`/s/<pToken>/<gid>-<page>`) and expire [ttlMs] after their own `resolvedAtMs`.
 * Access order is tracked so the least recently used entry is evicted beyond [maxEntries].
 */
internal class EhRuntimeState(
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val ttlMs: Long = EhConstants.RESOLVED_URL_TTL_MS,
    private val maxEntries: Int = 64,
) {
    private val lock = Any()

    private val resolved = object : LinkedHashMap<String, EhResolvedImage>(16, 0.75f, true) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<String, EhResolvedImage>?,
        ): Boolean = size > maxEntries
    }

    fun getResolved(viewerPath: String): EhResolvedImage? = synchronized(lock) {
        if (ttlMs <= 0L) return@synchronized null
        val image = resolved[viewerPath] ?: return@synchronized null
        val age = clock() - image.resolvedAtMs
        if (age in 0L..ttlMs) {
            image
        } else {
            resolved.remove(viewerPath)
            null
        }
    }

    fun putResolved(viewerPath: String, image: EhResolvedImage) {
        synchronized(lock) {
            if (maxEntries <= 0) {
                resolved.clear()
                return
            }
            resolved[viewerPath] = image
        }
    }

    fun invalidateResolved(viewerPath: String) {
        synchronized(lock) {
            resolved.remove(viewerPath)
        }
    }

    fun clearResolved() {
        synchronized(lock) {
            resolved.clear()
        }
    }
}
