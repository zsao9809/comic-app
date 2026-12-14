package com.baimiao.reader.data.source.jmcomic

import com.baimiao.reader.core.model.SourceException
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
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
 */
internal class JmApi(
    private val client: OkHttpClient,
    private val domains: JmDomainManager,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val warmUpMutex = Mutex()

    @Volatile
    private var warmedUp = false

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
        val raw = execute(path, JmConstants.SCRAMBLE_TOKEN_SECRET)
        return SCRAMBLE_REGEX.find(raw.text)?.groupValues?.getOrNull(1)?.toLongOrNull()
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

    /** Fetches `/setting` once so cookies and the current image host are available. */
    private suspend fun ensureWarm() {
        if (warmedUp) return
        warmUpMutex.withLock {
            if (warmedUp) return
            runCatching {
                domains.ensureFresh()
                requestObject("/setting", alreadyWarm = true)?.let { setting ->
                    domains.registerApiDomain(setting.jmText("base_url"))
                    domains.registerImageDomain(setting.jmText("img_host"))
                }
            }
            warmedUp = true
        }
    }

    private suspend fun requestObject(path: String, alreadyWarm: Boolean): JsonObject? {
        if (!alreadyWarm) ensureWarm()
        val raw = execute(path, JmConstants.TOKEN_SECRET)
        val envelope = parseObject(raw.text)
        val code = envelope.jmInt("code") ?: 200
        if (code != 200) {
            throw SourceException.Http(code, envelope.jmText("errorMsg")?.take(200))
        }
        return when (val data = envelope["data"]) {
            null, is JsonArray -> null
            is JsonObject -> data
            is JsonPrimitive -> parseObject(JmCrypto.decryptApiData(data.content, raw.ts))
            else -> null
        }
    }

    private fun parseObject(text: String): JsonObject =
        runCatching { json.parseToJsonElement(text) }.getOrNull() as? JsonObject
            ?: throw SourceException.Parse()

    private data class RawText(val text: String, val ts: Long)

    private suspend fun execute(path: String, secret: String): RawText = withContext(Dispatchers.IO) {
        var lastError: Throwable? = null
        repeat(JmConstants.MAX_DOMAIN_ATTEMPTS) {
            val domain = domains.nextApiDomain()
            val ts = nowSeconds()
            val (token, tokenParam) = JmCrypto.token(ts, secret)
            val request = Request.Builder()
                .url("https://$domain$path")
                .header("user-agent", JmConstants.USER_AGENT)
                .header("token", token)
                .header("tokenparam", tokenParam)
                .header("accept", "*/*")
                .build()
            try {
                val startedAt = System.currentTimeMillis()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw httpError(response.code, response.body?.string())
                    }
                    val body = response.body?.string().orEmpty()
                    if (body.isBlank()) throw SourceException.Parse()
                    domains.recordLatency(domain, System.currentTimeMillis() - startedAt)
                    domains.markSuccess(domain)
                    return@withContext RawText(body, ts)
                }
            } catch (error: Throwable) {
                domains.markFailure(domain)
                lastError = error
                if (error is SourceException && !shouldRetry(error)) throw error
            }
        }
        throw asSourceError(lastError)
    }

    private fun shouldRetry(error: SourceException): Boolean = when (error) {
        is SourceException.Network,
        is SourceException.Timeout,
        is SourceException.RateLimited,
        -> true
        is SourceException.Http -> {
            error.code == 403 || error.code == 408 || error.code == 429 || error.code >= 500
        }
        else -> false
    }

    private fun httpError(code: Int, body: String?): SourceException = when (code) {
        404 -> SourceException.NotFound()
        429 -> SourceException.RateLimited(null)
        else -> SourceException.Http(code, body?.take(256))
    }

    private fun asSourceError(error: Throwable?): Throwable = when (error) {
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
