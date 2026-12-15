package com.baimiao.reader.core.model

import java.net.SocketTimeoutException

/**
 * One context-free, user-facing explanation for every source failure.
 *
 * The text never exposes raw HTTP status codes, parser/network terminology, or provider details;
 * call sites that need more context should keep their own surrounding title/actions instead of
 * replacing this message.
 */
fun SourceException.toUserMessage(): String = when (this) {
    is SourceException.Network -> "网络连接失败，请检查网络后再试。"
    is SourceException.Timeout -> "加载超时，请稍后重试。"
    is SourceException.RateLimited -> "请求太频繁了，休息一会儿再试。"
    is SourceException.Http -> when (code) {
        404 -> "内容不存在或已经下架。"
        429 -> "请求太频繁了，休息一会儿再试。"
        408 -> "加载超时，请稍后重试。"
        in 500..599 -> "内容源暂时不可用，请稍后重试。"
        else -> "加载失败，请稍后重试。"
    }
    is SourceException.NotFound -> "没有找到这本作品。"
    is SourceException.Parse -> "内容暂时无法读取，请稍后重试。"
    is SourceException.Cancelled -> "请求已取消。"
    is SourceException.Unknown -> "出现了意外问题，请稍后重试。"
}

/** Maps provider exceptions and common network failures into the shared [SourceException] model. */
internal fun Throwable.asSourceException(): SourceException = when (this) {
    is SourceException -> this
    is SocketTimeoutException -> SourceException.Timeout(this)
    is java.io.IOException -> SourceException.Network(this)
    else -> SourceException.Unknown(this)
}
