package com.baimiao.reader.data.source.ehentai

import coil3.ImageLoader
import coil3.Uri
import coil3.asImage
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.disk.DiskCache
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.ImageFetchResult
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okio.Buffer
import okio.FileSystem
import okio.buffer

/**
 * Coil fetcher for `ehimg://` page and cover URLs.
 *
 * Viewer-page resolution, reload-key retries and direct image downloads live in
 * [EhImageDownloader]. This class only adapts Coil: it reads and writes the shared disk cache under
 * a host-independent key, decodes off the main thread and returns a ready `Image` (or a streaming
 * source for GIFs).
 *
 * Raw bytes are stored in Coil's disk cache only after a full decode succeeds (bitmap for regular
 * pages, frame decode for GIFs), and cached bytes are re-validated before use, so corrupt,
 * truncated or placeholder responses cannot poison the cache.
 */
internal class EhImageFetcher(
    private val downloader: EhImageDownloader,
) : Fetcher.Factory<Uri> {

    override fun create(data: Uri, options: Options, imageLoader: ImageLoader): Fetcher? {
        val raw = data.toString()
        val target = EhImageUrl.parse(raw) ?: return null
        val key = EhImageUrl.cacheKey(raw) ?: return null
        return object : Fetcher {
            override suspend fun fetch(): FetchResult? {
                val cache = imageLoader.diskCache
                val cachedBytes = withContext(Dispatchers.IO) { readCache(cache, key) }
                if (cachedBytes != null) {
                    decodeResult(cachedBytes, fromCache = true)?.let { return it }
                    // Corrupt or placeholder cached bytes: ignore and fetch fresh data below.
                }
                val bytes = downloader.download(target) ?: return null
                val result = decodeResult(bytes, fromCache = false) ?: return null
                withContext(Dispatchers.IO) { writeCache(cache, key, bytes) }
                return result
            }
        }
    }

    private suspend fun decodeResult(bytes: ByteArray, fromCache: Boolean): FetchResult? {
        if (EhImageCodec.isGif(bytes)) {
            val valid = withContext(Dispatchers.Default) { EhImageCodec.decode(bytes) != null }
            if (!valid) return null
            return SourceFetchResult(
                source = ImageSource(Buffer().write(bytes), FileSystem.SYSTEM),
                mimeType = "image/gif",
                dataSource = if (fromCache) DataSource.DISK else DataSource.NETWORK,
            )
        }
        val bitmap = withContext(Dispatchers.Default) {
            EhImageCodec.decode(bytes)
        } ?: return null
        return ImageFetchResult(
            image = bitmap.asImage(),
            isSampled = false,
            dataSource = if (fromCache) DataSource.DISK else DataSource.NETWORK,
        )
    }

    private fun readCache(cache: DiskCache?, key: String): ByteArray? {
        if (cache == null) return null
        return runCatching {
            cache.openSnapshot(key)?.use { snapshot ->
                cache.fileSystem.source(snapshot.data).buffer().use { it.readByteArray() }
            }
        }.getOrNull()
    }

    private fun writeCache(cache: DiskCache?, key: String, bytes: ByteArray) {
        if (cache == null) return
        runCatching {
            val editor = cache.openEditor(key) ?: return
            try {
                cache.fileSystem.sink(editor.data).buffer().use { sink -> sink.write(bytes) }
                cache.fileSystem.sink(editor.metadata).buffer().use { }
                editor.commit()
            } catch (error: Throwable) {
                runCatching { editor.abort() }
                throw error
            }
        }
    }
}
