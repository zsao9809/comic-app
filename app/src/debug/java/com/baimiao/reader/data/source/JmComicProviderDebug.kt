package com.baimiao.reader.data.source

import android.content.Context
import coil3.Uri
import coil3.fetch.Fetcher
import com.baimiao.reader.data.source.jmcomic.JmApi
import com.baimiao.reader.data.source.jmcomic.JmConstants
import com.baimiao.reader.data.source.jmcomic.JmCookieJar
import com.baimiao.reader.data.source.jmcomic.JmDomainManager
import com.baimiao.reader.data.source.jmcomic.JmImageDownloader
import com.baimiao.reader.data.source.jmcomic.JmImageFetcher
import com.baimiao.reader.data.source.jmcomic.JmcomicSource
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.Interceptor
import okhttp3.OkHttpClient

internal object JmComicProviderFactory {
    fun create(
        context: Context,
        baseClient: OkHttpClient,
    ): JmComicProvider = DebugJmComicProvider(context.applicationContext, baseClient)
}

private class DebugJmComicProvider(
    private val appContext: Context,
    baseClient: OkHttpClient,
) : JmComicProvider {
    private val jmCookieJar = JmCookieJar()

    private val jmScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * JMComic uses separate API and image HTTP clients so API cookies never leak into image CDN
     * requests, and each channel has its own timeouts; rate limiting is suspending and per-channel
     * inside JmApi / JmImageDownloader.
     */
    private val jmHeadersInterceptor = Interceptor { chain ->
        val original = chain.request()
        val request = original.newBuilder()
            .header("user-agent", JmConstants.USER_AGENT)
            .apply {
                if (original.url.encodedPath.startsWith("/media/")) {
                    header("x-requested-with", JmConstants.X_REQUESTED_WITH)
                    header("referer", JmConstants.DEFAULT_REFERER)
                }
            }
            .build()
        chain.proceed(request)
    }

    private val jmApiClient: OkHttpClient = baseClient.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .cookieJar(jmCookieJar)
        .connectTimeout(JmConstants.API_CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .readTimeout(JmConstants.API_READ_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .writeTimeout(JmConstants.API_WRITE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .callTimeout(JmConstants.API_CALL_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .addInterceptor(jmHeadersInterceptor)
        .build()

    private val jmImageClient: OkHttpClient = baseClient.newBuilder()
        .connectTimeout(JmConstants.IMAGE_CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .readTimeout(JmConstants.IMAGE_READ_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .writeTimeout(JmConstants.IMAGE_WRITE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .callTimeout(JmConstants.IMAGE_CALL_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .addInterceptor(jmHeadersInterceptor)
        .build()

    private val jmDomains: JmDomainManager by lazy {
        JmDomainManager(
            client = jmApiClient,
            prefs = appContext.getSharedPreferences(JmConstants.PREF_NAME, Context.MODE_PRIVATE),
        )
    }

    private val jmApi: JmApi by lazy {
        JmApi(client = jmApiClient, domains = jmDomains, backgroundScope = jmScope)
    }

    private val jmImageDownloader: JmImageDownloader by lazy {
        JmImageDownloader(client = jmImageClient, domains = jmDomains)
    }

    override val source: ComicSource = JmcomicSource(api = jmApi, domains = jmDomains)

    override val imageFetcherFactory: Fetcher.Factory<Uri> by lazy {
        JmImageFetcher(downloader = jmImageDownloader)
    }
}
