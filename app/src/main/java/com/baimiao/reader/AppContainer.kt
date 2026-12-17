package com.baimiao.reader

import android.content.Context
import androidx.work.WorkManager
import coil3.ImageLoader
import coil3.disk.DiskCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import com.baimiao.reader.core.TimeProvider
import com.baimiao.reader.core.model.SourceSpeedProber
import com.baimiao.reader.data.download.DownloadStore
import com.baimiao.reader.data.local.BaimiaoDatabase
import com.baimiao.reader.data.network.NetworkMonitor
import com.baimiao.reader.data.preferences.SettingsRepository
import com.baimiao.reader.data.repository.CatalogRepository
import com.baimiao.reader.data.repository.DownloadRepository
import com.baimiao.reader.data.repository.LibraryRepository
import com.baimiao.reader.data.repository.ReadingRepository
import com.baimiao.reader.data.repository.SearchHistoryRepository
import com.baimiao.reader.data.source.SourceRegistry
import com.baimiao.reader.data.source.SourceSpeedTester
import com.baimiao.reader.data.source.mangadex.ApiRateLimiter
import com.baimiao.reader.data.source.mangadex.MangaDexApiFactory
import com.baimiao.reader.data.source.mangadex.MangaDexSource
import com.baimiao.reader.data.source.copymanga.CopyMangaSource
import com.baimiao.reader.data.source.dongman.DongmanSource
import com.baimiao.reader.data.source.jmcomic.JmApi
import com.baimiao.reader.data.source.jmcomic.JmConstants
import com.baimiao.reader.data.source.jmcomic.JmCookieJar
import com.baimiao.reader.data.source.jmcomic.JmDomainManager
import com.baimiao.reader.data.source.jmcomic.JmImageDownloader
import com.baimiao.reader.data.source.jmcomic.JmImageFetcher
import com.baimiao.reader.data.source.jmcomic.JmcomicSource
import com.baimiao.reader.data.source.manhuashe.ManhuasheSource
import com.baimiao.reader.data.source.zaimanhua.ZaimanhuaSource
import com.baimiao.reader.demo.DemoSeeder
import com.baimiao.reader.demo.DemoSource
import com.baimiao.reader.ui.screens.reader.CoilReaderImagePrefetcher
import com.baimiao.reader.ui.screens.reader.ReaderImagePrefetcher
import com.baimiao.reader.ui.screens.settings.AdultContentGate
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okio.Path.Companion.toOkioPath

class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    val time: TimeProvider = TimeProvider.System

    init {
        AdultContentGate.init(appContext)
    }

    private val baseOkHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .callTimeout(45, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .addInterceptor { chain ->
            val original = chain.request()
            val request = original.newBuilder()
                .apply {
                    if (original.header("User-Agent").isNullOrBlank()) {
                        header(
                            "User-Agent",
                            "Baimiao/${BuildConfig.VERSION_NAME} (Android; +https://github.com/zsao9809/comic-app)",
                        )
                    }
                    if (original.url.host.endsWith("5um.net")) {
                        header("Referer", "https://www.311s.com/")
                    }
                }
                .build()
            chain.proceed(request)
        }
        .build()

    val okHttpClient: OkHttpClient = baseOkHttpClient

    /** Metadata/search clients use a shorter total deadline; image downloads keep 45s. */
    private val sourceOkHttpClient: OkHttpClient = baseOkHttpClient.newBuilder()
        .callTimeout(20, TimeUnit.SECONDS)
        .build()

    val sourceSpeedTester: SourceSpeedProber = SourceSpeedTester(
        okHttpClient.newBuilder()
            .callTimeout(8, TimeUnit.SECONDS)
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .writeTimeout(8, TimeUnit.SECONDS)
            .build(),
    )

    private val apiOkHttpClient: OkHttpClient = sourceOkHttpClient.newBuilder()
        .addInterceptor(ApiRateLimiter())
        .build()

    private val jmCookieJar = JmCookieJar()

    private val jmScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * JMComic uses separate API and image HTTP clients so API cookies never leak into image CDN
     * requests, and each channel has its own timeouts; rate limiting is suspending and per-channel
     * inside [JmApi] / [JmImageDownloader].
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

    private val jmApiClient: OkHttpClient = baseOkHttpClient.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .cookieJar(jmCookieJar)
        .connectTimeout(JmConstants.API_CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .readTimeout(JmConstants.API_READ_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .writeTimeout(JmConstants.API_WRITE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .callTimeout(JmConstants.API_CALL_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .addInterceptor(jmHeadersInterceptor)
        .build()

    private val jmImageClient: OkHttpClient = baseOkHttpClient.newBuilder()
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

    private val jmcomicSource: JmcomicSource? = if (BuildConfig.DEBUG) {
        JmcomicSource(api = jmApi, domains = jmDomains)
    } else {
        null
    }

    val database: BaimiaoDatabase = BaimiaoDatabase.build(appContext)
    val networkMonitor: NetworkMonitor = NetworkMonitor(appContext)

    private val mangaDexSource = MangaDexSource(
        api = MangaDexApiFactory.create(apiOkHttpClient),
    )

    private val dongmanSource = DongmanSource(client = sourceOkHttpClient)
    private val manhuasheSource: ManhuasheSource? = if (BuildConfig.DEBUG) {
        ManhuasheSource(client = sourceOkHttpClient)
    } else {
        null
    }
    private val zaimanhuaSource: ZaimanhuaSource? = if (BuildConfig.DEBUG) {
        ZaimanhuaSource(client = sourceOkHttpClient)
    } else {
        null
    }
    private val copyMangaSource: CopyMangaSource? = if (BuildConfig.DEBUG) {
        CopyMangaSource(client = sourceOkHttpClient)
    } else {
        null
    }

    private val demoSource: DemoSource? = if (BuildConfig.DEBUG) {
        DemoSource(appContext) { time.nowMillis() }
    } else {
        null
    }

    val sourceRegistry: SourceRegistry = SourceRegistry(
        buildList {
            // Official sources first: Dongman is the default, MangaDex is optional.
            add(dongmanSource)
            add(mangaDexSource)
            // Debug-only personal/aggregator sources come after official sources.
            manhuasheSource?.let(::add)
            zaimanhuaSource?.let(::add)
            copyMangaSource?.let(::add)
            jmcomicSource?.let(::add)
            demoSource?.let(::add)
        },
    )

    val demoSeeder: DemoSeeder = DemoSeeder(this)

    val catalogRepository: CatalogRepository = CatalogRepository(sourceRegistry)
    val settingsRepository: SettingsRepository = SettingsRepository.create(appContext)

    init {
        jmScope.launch {
            val activeId = settingsRepository.current().activeSourceId
            val active = runCatching { sourceRegistry.get(activeId) }.getOrNull()
            if (active?.isAdultContent == true && !AdultContentGate.isConfirmed(activeId)) {
                settingsRepository.setActiveSource(SourceRegistry.DEFAULT_SOURCE_ID)
            }
        }
    }
    val libraryRepository: LibraryRepository = LibraryRepository(
        libraryDao = database.libraryDao(),
        progressDao = database.chapterProgressDao(),
        time = time,
    )
    val readingRepository: ReadingRepository = ReadingRepository(
        database = database,
        time = time,
    )
    val searchHistoryRepository: SearchHistoryRepository = SearchHistoryRepository(
        dao = database.searchHistoryDao(),
        time = time,
    )
    val downloadStore: DownloadStore = DownloadStore(appContext)
    val downloadSemaphore = Semaphore(permits = 2)
    val downloadRepository: DownloadRepository by lazy {
        DownloadRepository(
            context = appContext,
            dao = database.downloadDao(),
            store = downloadStore,
            settingsRepository = settingsRepository,
            workManager = WorkManager.getInstance(appContext),
            time = time,
        )
    }

    val imageLoader: ImageLoader by lazy {
        ImageLoader.Builder(appContext)
            .components {
                add(JmImageFetcher(downloader = jmImageDownloader))
                add(OkHttpNetworkFetcherFactory(callFactory = { okHttpClient }))
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(appContext.cacheDir.resolve("baimiao_images").toOkioPath())
                    .maxSizeBytes(256L * 1024L * 1024L)
                    .build()
            }
            .crossfade(150)
            .build()
    }

    val readerImagePrefetcher: ReaderImagePrefetcher by lazy {
        CoilReaderImagePrefetcher(appContext, imageLoader)
    }
}
