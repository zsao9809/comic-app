package com.baimiao.reader.data.source

import com.baimiao.reader.core.model.EndpointProbeState
import com.baimiao.reader.core.model.SourceEndpointProbe
import com.baimiao.reader.core.model.SourceSpeedProber
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.CacheControl
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/**
 * Probes a single [SourceEndpointProbe] over HTTP and reports whether the host answered.
 *
 * The probe measures the time until response headers arrive, closes the body immediately without
 * downloading it, and treats every HTTP status (including 4xx/5xx) as reachable; explaining what
 * a status means is the caller's job. Cancellation cancels the underlying OkHttp call.
 */
class SourceSpeedTester(private val client: OkHttpClient) : SourceSpeedProber {
    override suspend fun probe(endpoint: SourceEndpointProbe): EndpointProbeState {
        val request = try {
            Request.Builder()
                .url(endpoint.url)
                .cacheControl(CacheControl.FORCE_NETWORK)
                .apply {
                    endpoint.headers.forEach { (name, value) -> header(name, value) }
                }
                .get()
                .build()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return EndpointProbeState.Failed("探测失败")
        }

        return suspendCancellableCoroutine { continuation ->
            val call = try {
                client.newCall(request)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                continuation.resumeOnce(EndpointProbeState.Failed(failureReason(error)))
                return@suspendCancellableCoroutine
            }
            if (!continuation.isActive) {
                runCatching { call.cancel() }
                return@suspendCancellableCoroutine
            }
            continuation.invokeOnCancellation { runCatching { call.cancel() } }

            val startedAtNanos = System.nanoTime()
            try {
                call.enqueue(object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        continuation.resumeOnce(EndpointProbeState.Failed(failureReason(e)))
                    }

                    override fun onResponse(call: Call, response: Response) {
                        val latencyMs = ((System.nanoTime() - startedAtNanos) / 1_000_000L)
                            .coerceAtLeast(0L)
                        val statusCode = response.code
                        runCatching { response.close() }
                        continuation.resumeOnce(
                            EndpointProbeState.Reachable(latencyMs, statusCode),
                        )
                    }
                })
            } catch (cancelled: CancellationException) {
                runCatching { call.cancel() }
                throw cancelled
            } catch (error: Exception) {
                runCatching { call.cancel() }
                continuation.resumeOnce(EndpointProbeState.Failed(failureReason(error)))
            }
        }
    }

    private fun CancellableContinuation<EndpointProbeState>.resumeOnce(state: EndpointProbeState) {
        val token = tryResume(state) ?: return
        completeResume(token)
    }

    private fun failureReason(error: Throwable): String = when (error) {
        is SocketTimeoutException, is InterruptedIOException -> "超时"
        is UnknownHostException -> "域名解析失败"
        is ConnectException -> "连接失败"
        is SSLException -> "HTTPS/证书错误"
        is IOException -> "网络错误"
        else -> "探测失败"
    }
}
