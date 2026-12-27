package com.baimiao.reader.data.source

import android.content.Context
import coil3.Uri
import coil3.fetch.Fetcher
import okhttp3.OkHttpClient

internal object EhentaiProviderFactory {
    @Suppress("UNUSED_PARAMETER")
    fun create(
        context: Context,
        baseClient: OkHttpClient,
    ): EhentaiProvider = ReleaseEhentaiProvider
}

/**
 * Release variant has no E-Hentai source or `ehimg://` fetcher. Stale `ehimg://` URLs in persisted
 * history/library data are left unresolved by Coil instead of falling through to another fetcher.
 */
private object ReleaseEhentaiProvider : EhentaiProvider {
    override val source: ComicSource? = null

    override val imageFetcherFactory: Fetcher.Factory<Uri>? = null
}
