package com.baimiao.reader.data.sync

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * WebDAV configuration validation and normalization (protocol §5.2, B1–B4).
 *
 * Failures are [SyncException]s with readable Chinese messages and never echo credentials.
 */
object WebDavConfigValidator {
    fun validateAndNormalize(config: WebDavConfig): WebDavConfig {
        val serverUrl = normalizeServerUrl(config.serverUrl)
        val username = normalizeUsername(config.username)
        if (config.password.isEmpty()) throw SyncException("请填写 WebDAV 密码")
        val remoteDir = normalizeRemoteDir(config.remoteDir)
        val fileName = validateFileName(config.fileName)
        return config.copy(
            serverUrl = serverUrl,
            username = username,
            remoteDir = remoteDir,
            fileName = fileName,
        )
    }

    private fun normalizeUsername(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) throw SyncException("请填写 WebDAV 用户名")
        return trimmed
    }

    private fun normalizeServerUrl(raw: String): String {
        // Reject control characters and backslashes before trimming/parsing: URLs with tabs,
        // newlines, NUL/C0/C1 controls or '\' can otherwise be rewritten by URL parsers.
        if (raw.any { it.isISOControl() }) {
            throw SyncException("WebDAV 地址不能包含控制字符")
        }
        if ('\\' in raw) {
            throw SyncException("WebDAV 地址不能包含反斜杠")
        }
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) throw SyncException("WebDAV 地址不能为空")
        val lower = trimmed.lowercase()
        if (lower.startsWith("http://")) {
            throw SyncException("WebDAV 地址必须使用 HTTPS（不支持 http://）")
        }
        if (!lower.startsWith("https://")) {
            throw SyncException("WebDAV 地址必须以 https:// 开头")
        }
        if ('?' in trimmed || '#' in trimmed) {
            throw SyncException("WebDAV 地址不能包含查询参数（?）或片段（#）")
        }
        // Reject userinfo even when the URL parser would accept empty usernames such as
        // "https://@host/". Only the authority portion can carry userinfo.
        val afterScheme = trimmed.substring("https://".length)
        val authorityEnd = afterScheme.indexOf('/').let { if (it < 0) afterScheme.length else it }
        val authority = afterScheme.substring(0, authorityEnd)
        if (authority.isEmpty()) throw SyncException("WebDAV 地址缺少主机名")
        if ('@' in authority) {
            throw SyncException("WebDAV 地址不能包含用户名或密码")
        }
        val parsed = trimmed.toHttpUrlOrNull() ?: throw SyncException("WebDAV 地址格式不正确")
        if (parsed.scheme != "https") throw SyncException("WebDAV 地址必须使用 HTTPS")
        if (parsed.host.isBlank()) throw SyncException("WebDAV 地址缺少主机名")
        if (parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) {
            throw SyncException("WebDAV 地址不能包含用户名或密码")
        }
        if (parsed.query != null || parsed.fragment != null) {
            throw SyncException("WebDAV 地址不能包含查询参数或片段")
        }
        // Preserve the user's path prefix as written, only appending the trailing slash.
        return if (trimmed.endsWith("/")) trimmed else "$trimmed/"
    }

    private fun normalizeRemoteDir(raw: String): String {
        // Reject control characters before trimming so leading/trailing controls cannot be
        // silently stripped instead of rejected (protocol §5.2/B2).
        if (raw.any { it.isISOControl() }) throw SyncException("远程目录不能包含控制字符")
        val trimmed = raw.trim().trim('/')
        if (trimmed.isEmpty()) return ""
        val segments = trimmed.split('/')
        for (segment in segments) {
            if (segment.isEmpty()) throw SyncException("远程目录不能包含空路径段")
            if (segment == "." || segment == "..") {
                throw SyncException("远程目录不能包含 . 或 .. 路径段")
            }
            if ('\\' in segment) throw SyncException("远程目录不能包含反斜杠")
            if (segment.any { it.isISOControl() }) throw SyncException("远程目录不能包含控制字符")
        }
        return segments.joinToString("/")
    }

    private fun validateFileName(raw: String): String {
        if (raw.isBlank()) throw SyncException("同步文件名不能为空")
        if (raw == "." || raw == "..") throw SyncException("同步文件名不能为 . 或 ..")
        if (".." in raw) throw SyncException("同步文件名不能包含 ..")
        if ('/' in raw || '\\' in raw) throw SyncException("同步文件名不能包含路径分隔符")
        if (raw.any { it.isISOControl() }) throw SyncException("同步文件名不能包含控制字符")
        return raw
    }
}
