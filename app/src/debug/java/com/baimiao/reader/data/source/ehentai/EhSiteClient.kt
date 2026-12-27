package com.baimiao.reader.data.source.ehentai

import com.baimiao.reader.core.model.SourceException
import com.baimiao.reader.data.source.awaitSourceText
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.URI
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * HTTP client for HTML pages on the configured E-Hentai / ExHentai site host.
 *
 * Every request carries desktop browser headers, is paced by a [EhRequestGate] (general browsing
 * vs. search), and is retried on transient failures. Cursor URLs parsed from a page (absolute
 * `https://e-hentai.org/...` links or relative paths) are always rebased onto [baseUrl] so tests
 * and mirrors can point the source at another host.
 */
internal class EhSiteClient(
    private val client: OkHttpClient,
    val baseUrl: String = EhConstants.SITE_BASE_URL,
    private val generalGate: EhRequestGate = EhRequestGate(EhConstants.SITE_INTERVAL_MS),
    private val searchGate: EhRequestGate = EhRequestGate(EhConstants.SEARCH_INTERVAL_MS),
    private val maxAttempts: Int = EhConstants.SITE_MAX_ATTEMPTS,
    private val retryDelay: suspend (Long) -> Unit = { delay(it) },
) {
    private val normalizedBase: String = baseUrl.trim().trimEnd('/')

    suspend fun getPage(pathOrUrl: String): String = fetch(pathOrUrl, generalGate)

    suspend fun getSearchPage(pathOrUrl: String): String = fetch(pathOrUrl, searchGate)

    suspend fun getViewer(pathOrUrl: String): String = fetch(pathOrUrl, generalGate)

    fun reset() {
        generalGate.reset()
        searchGate.reset()
    }

    private suspend fun fetch(pathOrUrl: String, gate: EhRequestGate): String {
        val url = resolveUrl(pathOrUrl)
        val attempts = maxAttempts.coerceAtLeast(1)
        var attempt = 1
        var sleptMs = 0L
        while (true) {
            gate.acquire()
            try {
                val request = Request.Builder()
                    .url(url)
                    .header("User-Agent", EhConstants.USER_AGENT)
                    .header("Accept", EhConstants.ACCEPT_HTML)
                    .header("Accept-Language", EhConstants.ACCEPT_LANGUAGE)
                    .header("Referer", "$normalizedBase/")
                    .build()
                return client.awaitSourceText(request)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                if (error is SourceException.Http && error.code == HTTP_EXHENTAI_SAD_PANDA) {
                    throw SourceException.RateLimited(SAD_PANDA_RETRY_AFTER_SECONDS)
                }
                if (!isRetryable(error) || attempt >= attempts) throw error
                val backoffMs = minOf(
                    MAX_RETRY_DELAY_MS,
                    BASE_RETRY_DELAY_MS shl (attempt - 1).coerceAtMost(MAX_BACKOFF_SHIFT),
                )
                val delayMs = if (error is SourceException.RateLimited) {
                    val retryAfterMs = error.retryAfterSeconds
                        ?.coerceAtLeast(0L)
                        ?.let { if (it > Long.MAX_VALUE / 1000L) Long.MAX_VALUE else it * 1000L }
                    if (retryAfterMs != null) maxOf(retryAfterMs, backoffMs) else backoffMs
                } else {
                    backoffMs
                }
                if (delayMs > MAX_TOTAL_RETRY_DELAY_MS - sleptMs) {
                    // The server is asking us to back off longer than our retry budget: surface
                    // the rate limit instead of sleeping for minutes/hours under a source lock.
                    throw error
                }
                retryDelay(delayMs)
                sleptMs += delayMs
                attempt++
            }
        }
    }

    private fun isRetryable(error: Exception): Boolean = when (error) {
        is SocketTimeoutException -> true
        is IOException -> true
        is SourceException.Timeout -> true
        is SourceException.Network -> true
        is SourceException.RateLimited -> true
        is SourceException.Http ->
            error.code == 408 || error.code == 429 ||
                (error.code in 500..599 && error.code != HTTP_EXHENTAI_SAD_PANDA)
        else -> false
    }

    /**
     * Rebase [pathOrUrl] onto [normalizedBase]. Absolute URLs (from `nexturl` / viewer redirects)
     * keep only their encoded path and query; relative paths get a leading slash.
     */
    private fun resolveUrl(pathOrUrl: String): String {
        val raw = pathOrUrl.trim()
        if (raw.isEmpty()) return "$normalizedBase/"
        val baseUri = URI(normalizedBase)
        val origin = "${baseUri.scheme}://${baseUri.rawAuthority}"
        val basePath = baseUri.rawPath?.trimEnd('/').orEmpty()
        val parsed = try {
            URI(raw)
        } catch (_: Exception) {
            null
        }
        if (parsed == null) {
            if (raw.startsWith("http://", ignoreCase = true) || raw.startsWith("https://", ignoreCase = true)) {
                val afterScheme = raw.substringAfter("://")
                val slash = afterScheme.indexOf('/')
                val pathAndQuery = if (slash >= 0) afterScheme.substring(slash) else "/"
                return rebase(origin, basePath, pathAndQuery)
            }
            return rebase(origin, basePath, raw)
        }
        if (parsed.scheme == null && raw.startsWith("//")) {
            val protocolRelative = try {
                URI("https:$raw")
            } catch (_: Exception) {
                null
            }
            if (protocolRelative != null) {
                return rebase(origin, basePath, pathAndQuery(protocolRelative))
            }
        }
        if (parsed.scheme == null) {
            return rebase(origin, basePath, raw)
        }
        return rebase(origin, basePath, pathAndQuery(parsed))
    }

    private fun pathAndQuery(uri: URI): String {
        val path = uri.rawPath.orEmpty().ifEmpty { "/" }
        val query = uri.rawQuery
        return if (query != null) "$path?$query" else path
    }

    private fun rebase(origin: String, basePath: String, pathAndQuery: String): String {
        val normalized = when {
            pathAndQuery.isEmpty() -> "/"
            pathAndQuery.startsWith("?") -> "/$pathAndQuery"
            pathAndQuery.startsWith("/") -> pathAndQuery
            else -> "/$pathAndQuery"
        }
        val withBase = if (basePath.isEmpty()) {
            normalized
        } else {
            val queryIndex = normalized.indexOf('?')
            val path = if (queryIndex >= 0) normalized.substring(0, queryIndex) else normalized
            val query = if (queryIndex >= 0) normalized.substring(queryIndex) else ""
            if (path == basePath || path.startsWith("$basePath/")) {
                normalized
            } else {
                basePath + path + query
            }
        }
        return origin + withBase
    }

    private companion object {
        const val HTTP_EXHENTAI_SAD_PANDA = 509
        const val SAD_PANDA_RETRY_AFTER_SECONDS = 60L
        const val BASE_RETRY_DELAY_MS = 1_000L
        const val MAX_RETRY_DELAY_MS = 10_000L
        const val MAX_TOTAL_RETRY_DELAY_MS = 60_000L
        const val MAX_BACKOFF_SHIFT = 10
    }
}
