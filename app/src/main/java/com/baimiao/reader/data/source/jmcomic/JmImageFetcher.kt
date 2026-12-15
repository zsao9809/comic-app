package com.baimiao.reader.data.source.jmcomic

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
 * Coil fetcher for `jmimg://` page URLs.
 *
 * Downloading and host failover live in [JmImageDownloader]. This class only adapts Coil: it reads
 * and writes the shared disk cache under a host-independent key, decodes off the main thread and
 * returns a ready `Image` so the rest of the app (reader, memory/disk cache bookkeeping) does not
 * need to know about JM at all.
 *
 * Raw bytes are stored in Coil's disk cache only after they are known to be usable: immediately for
 * GIFs, and after a successful decode for regular pages, so corrupt responses cannot poison the
 * cache.
 */
internal class JmImageFetcher(
    private val downloader: JmImageDownloader,
) : Fetcher.Factory<Uri> {

    override fun create(data: Uri, options: Options, imageLoader: ImageLoader): Fetcher? {
        val target = JmImageUrl.parse(data.toString()) ?: return null
        return object : Fetcher {
            override suspend fun fetch(): FetchResult? {
                val cache = imageLoader.diskCache
                val key = JmImageUrl.cacheKey(target)
                val cachedBytes = withContext(Dispatchers.IO) { readCache(cache, key) }
                val fromCache = cachedBytes != null
                val bytes = cachedBytes ?: downloader.download(target) ?: return null

                if (target.isGif) {
                    if (!fromCache) {
                        withContext(Dispatchers.IO) { writeCache(cache, key, bytes) }
                    }
                    return SourceFetchResult(
                        source = ImageSource(Buffer().write(bytes), FileSystem.SYSTEM),
                        mimeType = "image/gif",
                        dataSource = if (fromCache) DataSource.DISK else DataSource.NETWORK,
                    )
                }

                val bitmap = withContext(Dispatchers.Default) {
                    JmImageCodec.decode(bytes, target.stripCount)
                } ?: return null
                if (!fromCache) {
                    withContext(Dispatchers.IO) { writeCache(cache, key, bytes) }
                }
                return ImageFetchResult(
                    image = bitmap.asImage(),
                    isSampled = false,
                    dataSource = if (fromCache) DataSource.DISK else DataSource.NETWORK,
                )
            }
        }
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
