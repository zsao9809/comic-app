package com.baimiao.reader.data.sync

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal fun syncFileTooLarge(): SyncException =
    SyncException("同步文件过大，超过 32 MiB 上限，已拒绝处理")

/**
 * Bounded stream helpers shared by [SyncDocumentStore] and [WebDavClient]. Pure JVM so they can
 * be tested without Android framework streams.
 */
internal object SyncDocumentStreams {
    fun readBounded(input: InputStream, maxBytes: Long = MAX_SYNC_BYTES): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var total = 0L
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            if (read == 0) continue
            total += read
            if (total > maxBytes) throw syncFileTooLarge()
            output.write(buffer, 0, read)
        }
        return output.toByteArray()
    }

    suspend fun read(
        open: () -> InputStream?,
        maxBytes: Long = MAX_SYNC_BYTES,
    ): ByteArray = withContext(Dispatchers.IO) {
        val input = try {
            open()
        } catch (e: CancellationException) {
            throw e
        } catch (e: SyncException) {
            throw e
        } catch (e: Exception) {
            throw SyncException("无法读取所选文件，请重新选择", e)
        } ?: throw SyncException("无法读取所选文件，请重新选择")
        try {
            input.use { readBounded(it, maxBytes) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: SyncException) {
            throw e
        } catch (e: IOException) {
            throw SyncException("读取同步文件失败，请检查文件是否可访问", e)
        } catch (e: SecurityException) {
            throw SyncException("没有权限读取所选文件，请重新选择", e)
        }
    }

    suspend fun write(
        open: () -> OutputStream?,
        bytes: ByteArray,
        maxBytes: Long = MAX_SYNC_BYTES,
    ): Unit = withContext(Dispatchers.IO) {
        if (bytes.size.toLong() > maxBytes) throw syncFileTooLarge()
        val output = try {
            open()
        } catch (e: CancellationException) {
            throw e
        } catch (e: SyncException) {
            throw e
        } catch (e: Exception) {
            throw SyncException("无法写入所选文件，请重新选择保存位置", e)
        } ?: throw SyncException("无法写入所选文件，请重新选择保存位置")
        try {
            output.use { stream ->
                stream.write(bytes)
                stream.flush()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: SyncException) {
            throw e
        } catch (e: IOException) {
            throw SyncException("写入导出文件失败，请检查存储空间或保存位置", e)
        } catch (e: SecurityException) {
            throw SyncException("没有权限写入所选文件，请重新选择保存位置", e)
        }
    }
}
