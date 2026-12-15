package com.baimiao.reader.data.source

import com.baimiao.reader.core.model.SourceException
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/**
 * Enqueues [request] on OkHttp's async dispatcher and suspends until the response body has been
 * read on the dispatcher thread. Coroutine cancellation cancels the underlying call, including
 * while the body is still being written.
 *
 * Response handling matches the previous blocking `execute()` behavior: non-2xx responses map to
 * [SourceException.NotFound], [SourceException.RateLimited] or [SourceException.Http], and an
 * empty body maps to [SourceException.Parse].
 */
internal suspend fun OkHttpClient.awaitSourceText(request: Request): String =
    suspendCancellableCoroutine { continuation ->
        val call = newCall(request)
        if (continuation.isCancelled) {
            runCatching { call.cancel() }
            return@suspendCancellableCoroutine
        }
        continuation.invokeOnCancellation { runCatching { call.cancel() } }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (!continuation.isCancelled) {
                    continuation.resumeWithException(e)
                }
            }

            override fun onResponse(call: Call, response: Response) {
                if (continuation.isCancelled) {
                    response.close()
                    return
                }
                val result = runCatching {
                    response.use { res ->
                        if (!res.isSuccessful) {
                            when (res.code) {
                                404 -> throw SourceException.NotFound()
                                429 -> throw SourceException.RateLimited(
                                    res.header("Retry-After")?.toLongOrNull(),
                                )
                                else -> throw SourceException.Http(res.code)
                            }
                        }
                        res.body?.string()?.takeIf { it.isNotBlank() }
                            ?: throw SourceException.Parse()
                    }
                }
                if (continuation.isCancelled) return
                result.fold(
                    onSuccess = { continuation.resume(it) },
                    onFailure = { continuation.resumeWithException(it) },
                )
            }
        })
    }
