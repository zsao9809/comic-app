package com.baimiao.reader.data.source.jmcomic

import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Downloads raw JM image bytes with dynamic image-host selection.
 *
 * Candidate hosts come from [JmDomainManager]'s current health ranking; each failed attempt cools
 * that host and tries the next best one, within a bounded attempt count and total time budget.
 * Successful downloads report their latency back so healthy hosts stay sticky.
 */
internal class JmImageDownloader(
    private val client: OkHttpClient,
    private val domains: JmDomainManager,
    private val limiter: JmRateLimiter = JmRateLimiter(JmConstants.IMAGE_PERMITS_PER_WINDOW),
    private val concurrency: Semaphore = Semaphore(JmConstants.IMAGE_CONCURRENT_REQUESTS),
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val urlFor: (host: String, path: String) -> String = { host, path -> "https://$host$path" },
) {
    suspend fun download(target: JmImageRequest): ByteArray? =
        withTimeoutOrNull(JmConstants.IMAGE_TOTAL_TIMEOUT_MS) {
            val tried = HashSet<String>()
            var attempt = 0
            while (attempt < JmConstants.IMAGE_MAX_ATTEMPTS) {
                attempt++
                val host = domains.nextImageHost(exclude = tried) ?: return@withTimeoutOrNull null
                tried += host

                val request = Request.Builder()
                    .url(urlFor(host, target.path))
                    .header("user-agent", JmConstants.USER_AGENT)
                    .header("x-requested-with", JmConstants.X_REQUESTED_WITH)
                    .header("referer", JmConstants.DEFAULT_REFERER)
                    .header("accept", IMAGE_ACCEPT)
                    .build()

                val outcome: Pair<JmBytesResponse, Long>? = try {
                    concurrency.withPermit {
                        limiter.acquire()
                        val call = client.newCall(request)
                        val started = clock()
                        val response = call.awaitBytes()
                        response to (clock() - started)
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: IOException) {
                    domains.markImageFailure(host)
                    null
                }
                if (outcome == null) continue

                val (response, elapsed) = outcome
                val code = response.code
                when {
                    code in 200..299 -> {
                        val bytes = response.bytes
                        if (bytes.isNotEmpty() && JmImageCodec.looksLikeImage(bytes)) {
                            domains.markImageSuccess(host, elapsed)
                            return@withTimeoutOrNull bytes
                        }
                        // Empty body or a blocking/error page served with HTTP 200.
                        domains.markImageFailure(host)
                    }
                    code == 404 -> return@withTimeoutOrNull null
                    code == 403 || code == 408 || code == 429 || code in 500..599 -> {
                        domains.markImageFailure(host, retryAfterMs = response.retryAfterMs ?: 0L)
                    }
                    else -> return@withTimeoutOrNull null
                }
            }
            null
        }

    private companion object {
        const val IMAGE_ACCEPT = "image/avif,image/webp,image/apng,image/*,*/*;q=0.8"
    }
}
