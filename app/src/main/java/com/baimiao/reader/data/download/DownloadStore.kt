package com.baimiao.reader.data.download

import android.content.Context
import android.net.Uri
import com.baimiao.reader.data.local.DownloadEntity
import java.io.File
import java.security.MessageDigest

class DownloadStore(context: Context) {
    private val root = File(context.filesDir, "downloads").also { it.mkdirs() }

    fun chapterDirectory(sourceId: String, mangaId: String, chapterId: String): File {
        val directory = File(
            root,
            listOf(safeSegment(sourceId), safeSegment(mangaId), safeSegment(chapterId))
                .joinToString(File.separator),
        )
        val canonicalRoot = root.canonicalFile
        val canonicalTarget = directory.canonicalFile
        require(
            canonicalTarget.path == canonicalRoot.path ||
                canonicalTarget.path.startsWith(canonicalRoot.path + File.separator),
        ) { "Invalid download path" }
        return canonicalTarget
    }

    fun pageFile(
        sourceId: String,
        mangaId: String,
        chapterId: String,
        fileName: String,
    ): File {
        val directory = chapterDirectory(sourceId, mangaId, chapterId)
        val file = File(directory, fileName).canonicalFile
        require(file.toPath().startsWith(directory.toPath())) { "Invalid page path" }
        return file
    }

    fun pageFileName(index: Int, extension: String): String =
        "page_${(index + 1).toString().padStart(4, '0')}.$extension"

    fun localPageFiles(entity: DownloadEntity): List<File> = entity.pageFiles.mapNotNull { name ->
        val file = pageFile(entity.sourceId, entity.mangaId, entity.chapterId, name)
        file.takeIf { it.isFile && it.length() > 0L }
    }

    fun localPageUris(entity: DownloadEntity): List<Uri> =
        localPageFiles(entity).map(Uri::fromFile)

    fun clearChapter(sourceId: String, mangaId: String, chapterId: String) {
        chapterDirectory(sourceId, mangaId, chapterId).deleteRecursively()
    }

    fun clearAll() {
        root.deleteRecursively()
        root.mkdirs()
    }

    fun cachedBytes(): Long = root.walkTopDown()
        .filter { it.isFile }
        .sumOf { it.length() }

    fun extensionFor(contentType: String?, url: String): String {
        val mime = contentType?.substringBefore(';')?.trim()?.lowercase()
        return when (mime) {
            "image/png" -> "png"
            "image/webp" -> "webp"
            "image/gif" -> "gif"
            "image/avif" -> "avif"
            "image/jpeg" -> "jpg"
            else -> when (url.substringBefore('?').substringBefore('#').substringAfterLast('.', "").lowercase()) {
                "png" -> "png"
                "webp" -> "webp"
                "gif" -> "gif"
                "avif" -> "avif"
                "jpg", "jpeg" -> "jpg"
                else -> "jpg"
            }
        }
    }

    private fun safeSegment(raw: String): String {
        val readable = raw.replace(Regex("[^A-Za-z0-9_-]"), "_").take(64)
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(raw.toByteArray())
            .take(4)
            .joinToString("") { byte -> "%02x".format(byte) }
        return "${readable.ifBlank { "item" }}_$digest"
    }
}
