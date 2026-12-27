package com.baimiao.reader.data.source

import coil3.Uri
import coil3.fetch.Fetcher

/**
 * Variant boundary for the debug-only E-Hentai source.
 *
 * `EhentaiProviderFactory` is supplied by `src/debug` (live E-Hentai source, HTTP clients and
 * `ehimg://` image fetcher) or `src/release` (no-op provider), so release APKs link no E-Hentai
 * implementation classes, HTTP clients or image fetcher.
 */
internal interface EhentaiProvider {
    /** Source registered in this build variant, or null when the variant excludes E-Hentai. */
    val source: ComicSource?

    /** Coil fetcher for `ehimg://` URLs, or null when the variant excludes E-Hentai. */
    val imageFetcherFactory: Fetcher.Factory<Uri>?
}
