package com.baimiao.reader.core.model

sealed class SourceException(
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause) {

    class Network(cause: Throwable? = null) :
        SourceException("Network unavailable", cause)

    class Timeout(cause: Throwable? = null) :
        SourceException("Request timed out", cause)

    class RateLimited(val retryAfterSeconds: Long? = null) :
        SourceException("Rate limited")

    data class Http(val code: Int, val body: String? = null) :
        SourceException("HTTP $code")

    class NotFound :
        SourceException("Content not found")

    class Parse(cause: Throwable? = null) :
        SourceException("Could not read source response", cause)

    class Cancelled :
        SourceException("Request cancelled")

    class Unknown(cause: Throwable? = null) :
        SourceException("Unexpected source error", cause)

    val isRetryable: Boolean
        get() = this is Network || this is Timeout || this is RateLimited ||
            (this is Http && (code == 408 || code in 500..599))
}
