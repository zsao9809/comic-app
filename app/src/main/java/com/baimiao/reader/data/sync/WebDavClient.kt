package com.baimiao.reader.data.sync

import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.SSLException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

/** WebDAV operations needed by [SyncManager]; implemented by [WebDavClient]. */
interface WebDavTransport {
    suspend fun testConnection(config: WebDavConfig)
    /** Returns the file bytes, or `null` when the remote file does not exist (HTTP 404). */
    suspend fun get(config: WebDavConfig): ByteArray?
    suspend fun put(config: WebDavConfig, bytes: ByteArray)
}

/**
 * Validated target used by [WebDavClient]. Production code always builds it through
 * [WebDavEndpoint.fromConfig] (hard HTTPS validation); unit tests may use [forTest] to point an
 * HTTP MockWebServer at the client without weakening production validation.
 */
internal data class WebDavEndpoint(
    val baseUrl: HttpUrl,
    val username: String,
    val password: String,
    val remoteDir: String,
    val fileName: String,
) {
    val remoteDirSegments: List<String>
        get() = if (remoteDir.isEmpty()) emptyList() else remoteDir.split('/')

    val fileUrl: HttpUrl
        get() = urlFor(remoteDirSegments + fileName)

    fun urlFor(segments: List<String>): HttpUrl {
        val builder = baseUrl.newBuilder()
        for (segment in segments) builder.addPathSegment(segment)
        return builder.build()
    }

    companion object {
        fun fromConfig(config: WebDavConfig): WebDavEndpoint {
            val normalized = WebDavConfigValidator.validateAndNormalize(config)
            val baseUrl = normalized.serverUrl.toHttpUrlOrNull()
                ?: throw SyncException("WebDAV 地址格式不正确")
            return WebDavEndpoint(
                baseUrl = baseUrl,
                username = normalized.username,
                password = normalized.password,
                remoteDir = normalized.remoteDir,
                fileName = normalized.fileName,
            )
        }

        /** Test-only endpoint factory; bypasses HTTPS validation for MockWebServer. */
        fun forTest(
            baseUrl: HttpUrl,
            username: String = "user",
            password: String = "pass",
            remoteDir: String = "Baimiao",
            fileName: String = "baimiao-sync.json",
        ): WebDavEndpoint {
            val normalizedBase = if (baseUrl.encodedPath.endsWith("/")) {
                baseUrl
            } else {
                baseUrl.newBuilder().encodedPath(baseUrl.encodedPath + "/").build()
            }
            return WebDavEndpoint(
                baseUrl = normalizedBase,
                username = username,
                password = password,
                remoteDir = remoteDir.trim('/'),
                fileName = fileName,
            )
        }
    }
}

/**
 * OkHttp WebDAV client implementing protocol §5:
 * HTTPS-only validated config, HTTP Basic auth on every request, never follows redirects,
 * bounded GET, recursive MKCOL before PUT, no DELETE and no ETag/If-Match headers.
 */
class WebDavClient(
    httpClient: OkHttpClient,
    private val maxBytes: Long = MAX_SYNC_BYTES,
) : WebDavTransport {
    private val client: OkHttpClient = httpClient.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    override suspend fun testConnection(config: WebDavConfig) {
        testConnectionTo(WebDavEndpoint.fromConfig(config))
    }

    override suspend fun get(config: WebDavConfig): ByteArray? =
        getFrom(WebDavEndpoint.fromConfig(config))

    override suspend fun put(config: WebDavConfig, bytes: ByteArray) {
        putTo(WebDavEndpoint.fromConfig(config), bytes)
    }

    internal suspend fun testConnectionTo(endpoint: WebDavEndpoint) {
        val optionsRequest = Request.Builder()
            .url(endpoint.baseUrl)
            .method("OPTIONS", null)
            .authAndAccept(endpoint)
            .build()
        val optionsCode = statusOf(optionsRequest)
        when {
            optionsCode in 200..299 -> return
            optionsCode == 405 || optionsCode == 501 -> {
                val propfindRequest = Request.Builder()
                    .url(endpoint.baseUrl)
                    .method("PROPFIND", null)
                    .header("Depth", "0")
                    .authAndAccept(endpoint)
                    .build()
                val propfindCode = statusOf(propfindRequest)
                if (propfindCode in 200..299) return
                throw httpError("测试连接", propfindCode)
            }
            else -> throw httpError("测试连接", optionsCode)
        }
    }

    /** Returns the remote bytes, or `null` on HTTP 404 (no file yet). */
    internal suspend fun getFrom(endpoint: WebDavEndpoint): ByteArray? {
        val request = Request.Builder()
            .url(endpoint.fileUrl)
            .get()
            .authAndAccept(endpoint)
            .build()
        return execute(request) { resp ->
            when (resp.code) {
                200 -> {
                    val body = resp.body
                        ?: throw SyncException("云端响应格式错误：响应内容为空")
                    val declaredLength = body.contentLength()
                    if (declaredLength > maxBytes) throw syncFileTooLarge()
                    SyncDocumentStreams.readBounded(body.byteStream(), maxBytes)
                }
                404 -> null
                else -> throw httpError("下载同步文件", resp.code)
            }
        }
    }

    internal suspend fun putTo(endpoint: WebDavEndpoint, bytes: ByteArray) {
        if (bytes.size.toLong() > maxBytes) throw syncFileTooLarge()
        ensureRemoteDirectory(endpoint)
        val request = Request.Builder()
            .url(endpoint.fileUrl)
            .put(bytes.toRequestBody(JSON_MEDIA_TYPE))
            .header("Accept", "application/json")
            .authAndAccept(endpoint)
            .build()
        execute(request) { resp ->
            if (resp.code !in PUT_SUCCESS_CODES) throw httpError("上传同步文件", resp.code)
        }
    }

    internal suspend fun ensureRemoteDirectory(endpoint: WebDavEndpoint) {
        val segments = endpoint.remoteDirSegments
        if (segments.isEmpty()) return
        for (index in segments.indices) {
            ensureDirectoryLevel(endpoint, segments, index, depth = 0)
        }
    }

    private suspend fun ensureDirectoryLevel(
        endpoint: WebDavEndpoint,
        segments: List<String>,
        index: Int,
        depth: Int,
    ) {
        if (depth > MAX_MKCOL_RETRIES) {
            throw SyncException("创建云端目录失败：重试次数过多，请检查远程目录设置")
        }
        val url = endpoint.urlFor(segments.subList(0, index + 1))
        val code = mkcol(endpoint, url)
        when (code) {
            201, 405 -> return
            409 -> {
                // Parent missing: recursively ensure the parent, then retry this level.
                if (index > 0) ensureDirectoryLevel(endpoint, segments, index - 1, depth + 1)
                val retryCode = mkcol(endpoint, url)
                when (retryCode) {
                    201, 405 -> return
                    409 -> {
                        if (index > 0 && depth < MAX_MKCOL_RETRIES) {
                            ensureDirectoryLevel(endpoint, segments, index - 1, depth + 1)
                            val finalCode = mkcol(endpoint, url)
                            if (finalCode == 201 || finalCode == 405) return
                            throw httpError("创建云端目录", finalCode)
                        }
                        throw SyncException("无法创建云端目录：父目录不存在或路径冲突（HTTP 409）")
                    }
                    else -> throw httpError("创建云端目录", retryCode)
                }
            }
            else -> throw httpError("创建云端目录", code)
        }
    }

    private suspend fun mkcol(endpoint: WebDavEndpoint, url: HttpUrl): Int {
        val request = Request.Builder()
            .url(url)
            .method("MKCOL", null)
            .authAndAccept(endpoint)
            .build()
        return execute(request) { it.code }
    }

    private suspend fun statusOf(request: Request): Int = execute(request) { it.code }

    private fun Request.Builder.authAndAccept(endpoint: WebDavEndpoint): Request.Builder = apply {
        // Header is attached per request; redirects are disabled so it is never forwarded.
        header("Authorization", Credentials.basic(endpoint.username, endpoint.password, Charsets.UTF_8))
        header("Accept", "application/json")
    }

    /**
     * Runs one OkHttp call and its response handling (including body reads) while remaining
     * cancellable for the whole duration. Coroutine cancellation cancels the call and closes any
     * active response/body stream so stalled GET bodies abort promptly.
     */
    private suspend fun <T> execute(request: Request, handle: (Response) -> T): T =
        suspendCancellableCoroutine { cont ->
            val call = client.newCall(request)
            val activeResponse = AtomicReference<Response?>(null)
            cont.invokeOnCancellation {
                runCatching { call.cancel() }
                runCatching { activeResponse.get()?.close() }
            }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) cont.resumeWithException(mapNetworkError(e))
                }

                override fun onResponse(call: Call, response: Response) {
                    activeResponse.set(response)
                    if (!cont.isActive) {
                        runCatching { response.close() }
                        activeResponse.compareAndSet(response, null)
                        return
                    }
                    val result: Result<T> = try {
                        response.use { resp -> Result.success(handle(resp)) }
                    } catch (e: CancellationException) {
                        Result.failure(e)
                    } catch (e: SyncException) {
                        Result.failure(e)
                    } catch (e: IOException) {
                        Result.failure(mapNetworkError(e))
                    } catch (e: Exception) {
                        Result.failure(SyncException("处理 WebDAV 响应失败，请稍后重试", e))
                    } finally {
                        activeResponse.compareAndSet(response, null)
                    }
                    if (!cont.isActive) return
                    result.fold(
                        onSuccess = { value -> cont.resume(value) },
                        onFailure = { error -> cont.resumeWithException(error) },
                    )
                }
            })
        }

    private fun httpError(action: String, code: Int): SyncException = when {
        code == 401 -> SyncException("认证失败：WebDAV 用户名或密码（应用专用密码）错误，请检查配置后重试")
        code == 403 -> SyncException("权限不足：当前 WebDAV 账号没有执行“$action”的权限")
        code == 404 -> SyncException("找不到 WebDAV 路径（HTTP 404），请检查服务器地址、远程目录和文件名")
        code in 300..399 -> SyncException(
            "WebDAV 服务器返回重定向（HTTP $code），请检查并修正服务器地址（不能使用会跳转的地址）",
        )
        code in 500..599 -> SyncException("WebDAV 服务器错误（HTTP $code），请稍后重试")
        else -> SyncException("WebDAV 请求失败（$action，HTTP $code）")
    }

    private fun mapNetworkError(e: IOException): SyncException = when (e) {
        is SocketTimeoutException, is InterruptedIOException ->
            SyncException("网络请求超时，请检查网络连接或稍后重试", e)
        is UnknownHostException ->
            SyncException("无法解析服务器地址，请检查网络连接和 WebDAV 地址", e)
        is ConnectException ->
            SyncException("无法连接 WebDAV 服务器，请检查网络和地址设置", e)
        is SSLException ->
            SyncException("HTTPS 安全连接失败，请检查服务器证书和地址", e)
        else -> SyncException("网络请求失败，请检查网络连接后重试", e)
    }

    private companion object {
        val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        val PUT_SUCCESS_CODES = setOf(200, 201, 204)
        const val MAX_MKCOL_RETRIES = 8
    }
}
