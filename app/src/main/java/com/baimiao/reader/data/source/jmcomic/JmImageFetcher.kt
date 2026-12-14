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
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.Buffer
import okio.FileSystem
import okio.buffer

/**
 * Coil fetcher for `jmimg://` page URLs.
 *
 * It downloads the scrambled page, restores the strip order and hands Coil a ready `Image`, so the
 * rest of the app (reader, memory/disk cache bookkeeping) does not need to know about JM at all.
 * Raw page bytes are stored in Coil's shared disk cache to avoid re-downloading across launches.
 */
internal class JmImageFetcher(
    private val client: OkHttpClient,
    private val domains: JmDomainManager,
) : Fetcher.Factory<Uri> {

    override fun create(data: Uri, options: Options, imageLoader: ImageLoader): Fetcher? {
        val target = JmImageUrl.parse(data.toString()) ?: return null
        return object : Fetcher {
            override suspend fun fetch(): FetchResult? = withContext(Dispatchers.IO) {
                val cacheKey = data.toString()
                val cache = imageLoader.diskCache
                val bytes = readCache(cache, cacheKey)
                    ?: fetchNetwork(target)?.also { writeCache(cache, cacheKey, it) }
                    ?: return@withContext null

                if (target.isGif) {
                    return@withContext SourceFetchResult(
                        source = ImageSource(Buffer().write(bytes), FileSystem.SYSTEM),
                        mimeType = "image/gif",
                        dataSource = DataSource.NETWORK,
                    )
                }

                val bitmap = JmImageCodec.decode(bytes, target.stripCount) ?: return@withContext null
                ImageFetchResult(
                    image = bitmap.asImage(),
                    isSampled = false,
                    dataSource = DataSource.NETWORK,
                )
            }
        }
    }

    private fun fetchNetwork(target: JmImageRequest): ByteArray? {
        // Try the host baked into the URL first, then rotate through the healthiest hosts. Both
        // success and failure are reported back so a blocked host gets demoted for later pages.
        for (host in domains.imageHostsFor(target.realUrl)) {
            val url = rewriteHost(target.realUrl, host)
            val request = Request.Builder()
                .url(url)
                .header("user-agent", JmConstants.USER_AGENT)
                .header("x-requested-with", JmConstants.X_REQUESTED_WITH)
                .header("referer", JmConstants.DEFAULT_REFERER)
                .header("accept", "image/avif,image/webp,image/apng,image/*,*/*;q=0.8")
                .build()
            val bytes = runCatching {
                client.newCall(request).execute().use { response ->
                    if (response.isSuccessful) response.body?.bytes() else null
                }
            }.getOrNull()
            if (bytes != null && bytes.isNotEmpty()) {
                domains.markSuccess(host)
                return bytes
            }
            domains.markFailure(host)
        }
        return null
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

    private fun rewriteHost(url: String, host: String): String {
        val schemeEnd = url.indexOf("://")
        if (schemeEnd < 0) return url
        val hostStart = schemeEnd + 3
        val pathStart = url.indexOf('/', hostStart)
        if (pathStart < 0) return url
        return url.substring(0, hostStart) + host + url.substring(pathStart)
    }
}
