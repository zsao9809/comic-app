package com.baimiao.reader.data.source

import android.content.Context
import coil3.Uri
import coil3.fetch.Fetcher
import com.baimiao.reader.data.source.ehentai.EhImageDownloader
import com.baimiao.reader.data.source.ehentai.EhImageFetcher
import com.baimiao.reader.data.source.ehentai.EhRuntimeState
import com.baimiao.reader.data.source.ehentai.EhSiteClient
import com.baimiao.reader.data.source.ehentai.EhSource
import java.util.concurrent.TimeUnit
import okhttp3.CookieJar
import okhttp3.OkHttpClient

internal object EhentaiProviderFactory {
    fun create(
        context: Context,
        baseClient: OkHttpClient,
    ): EhentaiProvider = DebugEhentaiProvider(context.applicationContext, baseClient)
}

private class DebugEhentaiProvider(
    @Suppress("UNUSED_PARAMETER") appContext: Context,
    baseClient: OkHttpClient,
) : EhentaiProvider {

    /**
     * E-Hentai uses separate site (HTML) and image (CDN) HTTP clients so their timeouts and
     * redirects stay independent. Neither client uses cookies; the base client's default UA
     * interceptor only fills in a User-Agent when the request has none, and every E-Hentai request
     * sets its own desktop User-Agent.
     */
    private val siteHttpClient: OkHttpClient = baseClient.newBuilder()
        .connectTimeout(SITE_CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .readTimeout(SITE_READ_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .writeTimeout(SITE_WRITE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .callTimeout(SITE_CALL_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .cookieJar(CookieJar.NO_COOKIES)
        .build()

    private val imageHttpClient: OkHttpClient = baseClient.newBuilder()
        .connectTimeout(IMAGE_CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .readTimeout(IMAGE_READ_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .writeTimeout(IMAGE_WRITE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .callTimeout(IMAGE_CALL_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .cookieJar(CookieJar.NO_COOKIES)
        .build()

    private val siteClient: EhSiteClient = EhSiteClient(client = siteHttpClient)

    private val runtime: EhRuntimeState = EhRuntimeState()

    override val source: ComicSource = EhSource(siteClient = siteClient, runtime = runtime)

    override val imageFetcherFactory: Fetcher.Factory<Uri> by lazy {
        EhImageFetcher(
            downloader = EhImageDownloader(
                siteClient = siteClient,
                imageClient = imageHttpClient,
                runtime = runtime,
            ),
        )
    }

    private companion object {
        const val SITE_CONNECT_TIMEOUT_MS = 10_000L
        const val SITE_READ_TIMEOUT_MS = 20_000L
        const val SITE_WRITE_TIMEOUT_MS = 15_000L
        const val SITE_CALL_TIMEOUT_MS = 25_000L
        const val IMAGE_CONNECT_TIMEOUT_MS = 10_000L
        const val IMAGE_READ_TIMEOUT_MS = 20_000L
        const val IMAGE_WRITE_TIMEOUT_MS = 15_000L
        const val IMAGE_CALL_TIMEOUT_MS = 30_000L
    }
}
