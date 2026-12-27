package com.baimiao.reader.data.source.ehentai

import java.io.IOException
import java.net.URLEncoder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Downloads raw E-Hentai page or cover bytes.
 *
 * Pages are resolved through the viewer page via [EhSiteClient] (which owns rate limiting, browser
 * headers and error mapping) and cached briefly in [EhRuntimeState] as `viewerPath -> imageUrl`.
 * Direct image URLs are time-limited: a 403 invalidates the cached resolution and triggers one
 * re-resolution, preferring the viewer's `?nl=<reloadKey>` endpoint when present. Quota/rate
 * responses (509/429) are never retried. Nothing here caches bytes; Coil's fetcher only writes
 * validated image data to its disk cache.
 */
internal class EhImageDownloader(
    private val siteClient: EhSiteClient,
    private val imageClient: OkHttpClient,
    private val runtime: EhRuntimeState,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val concurrency: Semaphore = Semaphore(EhConstants.IMAGE_CONCURRENT_REQUESTS),
    private val totalTimeoutMs: Long = EhConstants.IMAGE_TOTAL_TIMEOUT_MS,
) {

    suspend fun download(request: EhImageRequest): ByteArray? =
        withTimeoutOrNull(totalTimeoutMs) {
            concurrency.withPermit {
                try {
                    when (request.kind) {
                        EhImageKind.COVER -> downloadCover(request)
                        EhImageKind.PAGE -> downloadPage(request)
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    null
                }
            }
        }

    private suspend fun downloadCover(request: EhImageRequest): ByteArray? {
        val url = request.coverUrl.toHttpUrlOrNull() ?: return null
        val httpRequest = Request.Builder()
            .url(url)
            .header("User-Agent", EhConstants.USER_AGENT)
            .header("Accept", EhConstants.ACCEPT_IMAGE)
            .header("Accept-Language", EhConstants.ACCEPT_LANGUAGE)
            .header("Referer", siteRoot())
            .build()
        val response = fetchDirect(httpRequest) ?: return null
        val bytes = response.bytes
        return if (response.code in 200..299 && bytes.isNotEmpty() && EhImageCodec.looksLikeImage(bytes)) {
            bytes
        } else {
            null
        }
    }

    private suspend fun downloadPage(request: EhImageRequest): ByteArray? {
        val viewerPath = request.viewerPath
        val viewerUrl = siteBase() + viewerPath

        var resolved: EhResolvedImage =
            runtime.getResolved(viewerPath) ?: resolveViewer(viewerPath, viewerPath) ?: return null

        var transientRetries = 0
        var reloaded = false
        while (true) {
            val response = fetchDirectImage(resolved.imageUrl, referer = viewerUrl)
            if (response == null) {
                if (transientRetries < MAX_TRANSIENT_RETRIES) {
                    transientRetries++
                    delay(RETRY_DELAY_MS)
                    continue
                }
                return null
            }

            val code = response.code
            when {
                code in 200..299 -> {
                    val bytes = response.bytes
                    if (bytes.isNotEmpty() && EhImageCodec.looksLikeImage(bytes)) {
                        return bytes
                    }
                    // Empty body or HTML/error page served with HTTP 200: never return or cache it.
                    if (transientRetries < MAX_TRANSIENT_RETRIES) {
                        transientRetries++
                        delay(RETRY_DELAY_MS)
                        continue
                    }
                    return null
                }
                code == 403 -> {
                    // Direct image URL expired or host blocked us: re-resolve the viewer page once.
                    runtime.invalidateResolved(viewerPath)
                    if (reloaded) return null
                    reloaded = true
                    val reloadPath = reloadViewerPath(viewerPath, resolved.reloadKey)
                    resolved = resolveViewer(viewerPath, reloadPath) ?: return null
                    transientRetries = 0
                }
                code == 509 || code == 429 -> return null
                code == 408 || code in 500..599 -> {
                    if (transientRetries < MAX_TRANSIENT_RETRIES) {
                        transientRetries++
                        delay(RETRY_DELAY_MS)
                        continue
                    }
                    return null
                }
                else -> return null
            }
        }
    }

    /**
     * Resolves a viewer page to its direct image URL and caches it under [viewerPath].
     * Any non-cancellation failure (site error, quota page, parse failure, timeout) returns null.
     */
    private suspend fun resolveViewer(viewerPath: String, pathOrUrl: String): EhResolvedImage? {
        val html = try {
            siteClient.getViewer(pathOrUrl)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            runtime.invalidateResolved(viewerPath)
            return null
        }
        val page = try {
            EhHtmlParser.parseViewer(html)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            runtime.invalidateResolved(viewerPath)
            return null
        }
        if (page.imageUrl.toHttpUrlOrNull() == null) {
            runtime.invalidateResolved(viewerPath)
            return null
        }
        val resolved = EhResolvedImage(
            imageUrl = page.imageUrl,
            reloadKey = page.reloadKey,
            width = page.width,
            height = page.height,
            resolvedAtMs = clock(),
        )
        runtime.putResolved(viewerPath, resolved)
        return resolved
    }

    private suspend fun fetchDirectImage(imageUrl: String, referer: String): EhBinaryResponse? {
        val url = imageUrl.toHttpUrlOrNull() ?: return null
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", EhConstants.USER_AGENT)
            .header("Accept", EhConstants.ACCEPT_IMAGE)
            .header("Accept-Language", EhConstants.ACCEPT_LANGUAGE)
            .header("Referer", referer)
            .build()
        return fetchDirect(request)
    }

    private suspend fun fetchDirect(request: Request): EhBinaryResponse? =
        try {
            imageClient.fetchBytes(request)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: IOException) {
            null
        }

    private fun reloadViewerPath(viewerPath: String, reloadKey: String?): String {
        if (reloadKey.isNullOrBlank()) return viewerPath
        return "$viewerPath?nl=${URLEncoder.encode(reloadKey, "UTF-8")}"
    }

    private fun siteBase(): String = siteClient.baseUrl.trimEnd('/')

    private fun siteRoot(): String = siteBase() + "/"

    private companion object {
        const val MAX_TRANSIENT_RETRIES = 1
        const val RETRY_DELAY_MS = 200L
    }
}
