package com.baimiao.reader.data.source

import android.content.Context
import coil3.Uri
import coil3.fetch.Fetcher
import okhttp3.OkHttpClient

internal object JmComicProviderFactory {
    @Suppress("UNUSED_PARAMETER")
    fun create(
        context: Context,
        baseClient: OkHttpClient,
    ): JmComicProvider = ReleaseJmComicProvider
}

/**
 * Release variant has no JMComic source, secrets or `jmimg://` fetcher. Stale `jmimg://` URLs in
 * persisted history/library data are left unresolved by Coil instead of falling through to another
 * fetcher.
 */
private object ReleaseJmComicProvider : JmComicProvider {
    override val source: ComicSource? = null

    override val imageFetcherFactory: Fetcher.Factory<Uri>? = null
}
