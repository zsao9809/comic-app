package com.baimiao.reader.data.source.jmcomic

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Response

internal data class JmTextResponse(
    val code: Int,
    val body: String,
    val retryAfterMs: Long?,
)

internal data class JmBytesResponse(
    val code: Int,
    val contentType: String?,
    val bytes: ByteArray,
    val retryAfterMs: Long?,
)

/**
 * Executes this call with OkHttp's async dispatcher and suspends until the response body has been
 * fully read. Cancelling the coroutine cancels the underlying call, including while the body is
 * still being read on OkHttp's callback thread.
 */
internal suspend fun Call.awaitText(): JmTextResponse = suspendCancellableCoroutine { continuation ->
    continuation.invokeOnCancellation { runCatching { cancel() } }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            if (!continuation.isCancelled) {
                continuation.resumeWithException(e)
            }
        }

        override fun onResponse(call: Call, response: Response) {
            val result = runCatching {
                response.use {
                    JmTextResponse(
                        code = it.code,
                        body = it.body?.string().orEmpty(),
                        retryAfterMs = it.retryAfterMsOrNull(),
                    )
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

/** Bytes variant of [awaitText] used by the image downloader. */
internal suspend fun Call.awaitBytes(): JmBytesResponse = suspendCancellableCoroutine { continuation ->
    continuation.invokeOnCancellation { runCatching { cancel() } }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            if (!continuation.isCancelled) {
                continuation.resumeWithException(e)
            }
        }

        override fun onResponse(call: Call, response: Response) {
            val result = runCatching {
                response.use {
                    JmBytesResponse(
                        code = it.code,
                        contentType = it.header("Content-Type"),
                        bytes = it.body?.bytes() ?: ByteArray(0),
                        retryAfterMs = it.retryAfterMsOrNull(),
                    )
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

/** Parses an integer-seconds `Retry-After` header; HTTP-date values are ignored. */
internal fun Response.retryAfterMsOrNull(): Long? {
    val raw = header("Retry-After")?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val seconds = raw.toLongOrNull() ?: return null
    if (seconds <= 0L) return null
    val millis = TimeUnit.SECONDS.toMillis(seconds)
    return millis.coerceAtMost(JmConstants.RETRY_AFTER_MAX_MS)
}
