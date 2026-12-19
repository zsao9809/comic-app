package com.baimiao.reader.data.source

import coil3.Uri
import coil3.fetch.Fetcher

/**
 * Variant boundary for the debug-only JMComic source.
 *
 * `JmComicProviderFactory` is supplied by `src/debug` (live JMComic source, API clients and
 * `jmimg://` image fetcher) or `src/release` (no-op provider), so release APKs link no JM
 * implementation classes, request secrets, HTTP clients or image fetcher.
 */
internal interface JmComicProvider {
    /** Source registered in this build variant, or null when the variant excludes JMComic. */
    val source: ComicSource?

    /** Coil fetcher for `jmimg://` URLs, or null when the variant excludes JMComic. */
    val imageFetcherFactory: Fetcher.Factory<Uri>?
}
