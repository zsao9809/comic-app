package com.baimiao.reader.data.source.jmcomic

import com.baimiao.reader.core.model.SourceException
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.URLEncoder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Thin client for the JM mobile API.
 *
 * Every request is signed with `token` / `tokenparam`, responses are base64 + AES encrypted, and
 * hosts are rotated on failure. Only read endpoints used by browsing/reading are implemented.
 *
 * Requests are cancellable and bounded by a per-operation timeout and attempt budget. Transport
 * failures, retryable HTTP statuses and unparseable 2xx bodies cool the host down and fail over to
 * the next healthy candidate; 404s, other non-retryable statuses and business error envelopes
 * surface immediately without blaming the host.
 */
internal class JmApi(
    private val client: OkHttpClient,
    private val domains: JmDomainManager,
    private val backgroundScope: CoroutineScope? = null,
    private val apiLimiter: JmRateLimiter = JmRateLimiter(JmConstants.API_PERMITS_PER_WINDOW),
    private val apiConcurrency: Semaphore = Semaphore(JmConstants.API_CONCURRENT_REQUESTS),
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val urlFor: (host: String, path: String) -> String = { host, path -> "https://$host$path" },
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val warmUpMutex = Mutex()

    @Volatile
    private var warmedUp = false

    private var lastWarmAttemptAt = 0L
    private var probeJob: Job? = null

    suspend fun album(albumId: String): JsonObject? {
        ensureWarm()
        return requestObject("/album?id=$albumId", alreadyWarm = true)
    }

    suspend fun chapter(chapterId: String): JsonObject? {
        ensureWarm()
        return requestObject("/chapter?id=$chapterId", alreadyWarm = true)
    }

    suspend fun scrambleId(chapterId: String): Long? {
        ensureWarm()
        val version = nowSeconds()
        val path = "/chapter_view_template?id=$chapterId&mode=vertical&page=0&app_img_shunt=1" +
            "&express=off&v=$version"
        return execute(path, JmConstants.SCRAMBLE_TOKEN_SECRET) { raw ->
            SCRAMBLE_REGEX.find(raw.text)?.groupValues?.getOrNull(1)?.toLongOrNull()
        }
    }

    suspend fun search(query: String, page: Int, order: String): JsonObject? {
        ensureWarm()
        val encoded = URLEncoder.encode(query, "UTF-8")
        return requestObject(
            "/search?search_query=$encoded&page=$page&main_tag=0&o=$order&t=${JmConstants.TIME_ALL}",
            alreadyWarm = true,
        )
    }

    suspend fun categories(category: String, page: Int, order: String): JsonObject? {
        ensureWarm()
        return requestObject(
            "/categories/filter?page=$page&order=&c=$category&o=$order",
            alreadyWarm = true,
        )
    }

    /**
     * Best-effort per-process warm-up.
     *
     * Domain discovery runs in the background when a scope is available. `/setting` is attempted
     * once within a short budget and never reports host health (a short timeout does not mean the
     * host is unhealthy). After warm-up, a single background probe refreshes API host latencies
     * when due.
     */
    private suspend fun ensureWarm() {
        if (warmedUp) return
        warmUpMutex.withLock {
            if (warmedUp) return
            backgroundScope?.let { scope -> domains.ensureFreshAsync(scope) }

            val now = clock()
            if (lastWarmAttemptAt == 0L || now - lastWarmAttemptAt >= JmConstants.WARM_RETRY_COOLDOWN_MS) {
                lastWarmAttemptAt = now
                try {
                    requestObject(
                        path = "/setting",
                        alreadyWarm = true,
                        totalTimeoutMs = JmConstants.SETTING_TOTAL_TIMEOUT_MS,
                        maxAttempts = 1,
                        reportHealth = false,
                    )?.let { setting ->
                        domains.registerApiDomain(setting.jmText("base_url"))
                        domains.registerImageDomain(setting.jmText("img_host"))
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Throwable) {
                    // `/setting` is best effort: a failure must not block later requests.
                }
            }
            warmedUp = true

            val scope = backgroundScope
            if (scope != null && domains.apiProbeDue(now) && probeJob?.isActive != true) {
                probeJob = scope.launch {
                    try {
                        probeApiHosts()
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Throwable) {
                        // Background probing is best effort.
                    }
                }
            }
        }
    }

    private suspend fun requestObject(
        path: String,
        alreadyWarm: Boolean,
        totalTimeoutMs: Long = JmConstants.API_TOTAL_TIMEOUT_MS,
        maxAttempts: Int = JmConstants.API_MAX_ATTEMPTS,
        reportHealth: Boolean = true,
    ): JsonObject? {
        if (!alreadyWarm) ensureWarm()
        return execute(path, JmConstants.TOKEN_SECRET, totalTimeoutMs, maxAttempts, reportHealth) { raw ->
            val envelope = parseObject(raw.text)
            val code = envelope.jmInt("code") ?: 200
            if (code != 200) {
                throw SourceException.Http(code, envelope.jmText("errorMsg")?.take(200))
            }
            when (val data = envelope["data"]) {
                null, is JsonArray -> null
                is JsonObject -> data
                is JsonPrimitive -> parseObject(JmCrypto.decryptApiData(data.content, raw.ts))
                else -> null
            }
        }
    }

    /**
     * Runs a signed request against healthy API hosts with bounded attempts and a total time
     * budget. The parser runs inside the retry loop so a hijacked/invalid 2xx body fails over to
     * the next host, while a business error (`SourceException.Http`) is surfaced immediately.
     */
    internal suspend fun <T> execute(
        path: String,
        secret: String,
        totalTimeoutMs: Long = JmConstants.API_TOTAL_TIMEOUT_MS,
        maxAttempts: Int = JmConstants.API_MAX_ATTEMPTS,
        reportHealth: Boolean = true,
        parser: (RawText) -> T,
    ): T {
        var lastError: Throwable? = null
        val outcome = withTimeoutOrNull(totalTimeoutMs) {
            val tried = HashSet<String>()
            var attempts = 0
            while (attempts < maxAttempts) {
                val host = domains.nextApiDomain(exclude = tried) ?: break
                tried += host
                attempts++

                val outcomePair: ApiOutcome? = try {
                    apiConcurrency.withPermit {
                        apiLimiter.acquire()
                        val ts = nowSeconds()
                        val (token, tokenParam) = JmCrypto.token(ts, secret)
                        val request = Request.Builder()
                            .url(urlFor(host, path))
                            .header("user-agent", JmConstants.USER_AGENT)
                            .header("token", token)
                            .header("tokenparam", tokenParam)
                            .header("accept", "*/*")
                            .build()
                        val startedAt = clock()
                        val response = client.newCall(request).awaitText()
                        ApiOutcome(
                            response = response,
                            elapsedMs = (clock() - startedAt).coerceAtLeast(0L),
                            ts = ts,
                        )
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: IOException) {
                    lastError = asSourceError(error)
                    if (reportHealth) domains.markApiFailure(host)
                    null
                } catch (error: IllegalArgumentException) {
                    lastError = SourceException.Parse(error)
                    if (reportHealth) domains.markApiFailure(host)
                    null
                }
                if (outcomePair == null) continue

                val response = outcomePair.response
                val elapsedMs = outcomePair.elapsedMs
                val ts = outcomePair.ts
                when {
                    response.code in 200..299 -> {
                        val parsed = try {
                            parser(RawText(response.body, ts))
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (http: SourceException.Http) {
                            // The host answered with a business error envelope; it is reachable.
                            throw http
                        } catch (error: Throwable) {
                            // Empty body, invalid JSON, failed decryption or a hijacked HTML page.
                            lastError = asSourceError(error)
                            if (reportHealth) domains.markApiFailure(host)
                            continue
                        }
                        if (reportHealth) domains.markApiSuccess(host, elapsedMs)
                        return@withTimeoutOrNull Outcome(parsed)
                    }
                    response.code == 404 -> throw SourceException.NotFound()
                    response.code == 403 ||
                        response.code == 408 ||
                        response.code == 429 ||
                        response.code in 500..599 -> {
                        lastError = httpError(response.code, response.body)
                        if (reportHealth) {
                            domains.markApiFailure(host, retryAfterMs = response.retryAfterMs ?: 0L)
                        }
                        continue
                    }
                    else -> throw SourceException.Http(response.code, response.body.take(256))
                }
            }
            null
        }
        if (outcome != null) return outcome.value
        throw (lastError?.let { asSourceError(it) } ?: SourceException.Timeout())
    }

    /**
     * Probes every API candidate host with a signed `/setting` request in the background so a
     * healthy-but-slow sticky host is eventually replaced by a faster one. Probe responses are not
     * used to register domains; only health and latency are updated.
     */
    internal suspend fun probeApiHosts() {
        val hosts = domains.apiCandidates()
        coroutineScope {
            val gate = Semaphore(JmConstants.API_PROBE_CONCURRENCY)
            hosts.map { host ->
                async {
                    gate.withPermit {
                        if (domains.isCoolingApi(host)) return@withPermit
                        val startedAt = clock()
                        val ok = try {
                            val ts = nowSeconds()
                            val (token, tokenParam) = JmCrypto.token(ts, JmConstants.TOKEN_SECRET)
                            val request = Request.Builder()
                                .url(urlFor(host, "/setting"))
                                .header("user-agent", JmConstants.USER_AGENT)
                                .header("token", token)
                                .header("tokenparam", tokenParam)
                                .header("accept", "*/*")
                                .build()
                            val response = withTimeoutOrNull(JmConstants.API_PROBE_TIMEOUT_MS) {
                                client.newCall(request).awaitText()
                            }
                            response != null && response.code in 200..299 && response.body.isNotBlank()
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Throwable) {
                            false
                        }
                        if (ok) {
                            domains.markApiSuccess(host, (clock() - startedAt).coerceAtLeast(0L))
                        } else {
                            domains.markApiFailure(host)
                        }
                    }
                }
            }.awaitAll()
        }
        // Only retire the probe window after every host has been attempted; a cancelled probe
        // must stay due so the next call can retry it.
        domains.markApiProbed(clock())
    }

    private fun parseObject(text: String): JsonObject =
        runCatching { json.parseToJsonElement(text) }.getOrNull() as? JsonObject
            ?: throw SourceException.Parse()

    internal data class RawText(val text: String, val ts: Long)

    private data class ApiOutcome(
        val response: JmTextResponse,
        val elapsedMs: Long,
        val ts: Long,
    )

    private class Outcome<T>(val value: T)

    private fun httpError(code: Int, body: String): SourceException = when (code) {
        404 -> SourceException.NotFound()
        429 -> SourceException.RateLimited(null)
        else -> SourceException.Http(code, body.take(256))
    }

    private fun asSourceError(error: Throwable?): SourceException = when (error) {
        null -> SourceException.Unknown()
        is SourceException -> error
        is SocketTimeoutException -> SourceException.Timeout(error)
        is IOException -> SourceException.Network(error)
        else -> SourceException.Unknown(error)
    }

    private fun nowSeconds(): Long = System.currentTimeMillis() / 1_000L

    private companion object {
        val SCRAMBLE_REGEX = Regex("""var\s+scramble_id\s*=\s*(\d+)""")
    }
}
