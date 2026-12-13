package com.baimiao.reader

import android.content.Context
import androidx.work.WorkManager
import coil3.ImageLoader
import coil3.disk.DiskCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import com.baimiao.reader.core.TimeProvider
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
import com.baimiao.reader.data.source.mangadex.ApiRateLimiter
import com.baimiao.reader.data.source.mangadex.MangaDexApiFactory
import com.baimiao.reader.data.source.mangadex.MangaDexSource
import com.baimiao.reader.data.source.copymanga.CopyMangaSource
import com.baimiao.reader.data.source.dongman.DongmanSource
import com.baimiao.reader.data.source.jmcomic.JmApi
import com.baimiao.reader.data.source.jmcomic.JmConstants
import com.baimiao.reader.data.source.jmcomic.JmCookieJar
import com.baimiao.reader.data.source.jmcomic.JmDomainManager
import com.baimiao.reader.data.source.jmcomic.JmImageFetcher
import com.baimiao.reader.data.source.jmcomic.JmcomicSource
import com.baimiao.reader.data.source.manhuashe.ManhuasheSource
import com.baimiao.reader.data.source.zaimanhua.ZaimanhuaSource
import com.baimiao.reader.demo.DemoSeeder
import com.baimiao.reader.demo.DemoSource
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.sync.Semaphore
import okhttp3.OkHttpClient
import okio.Path.Companion.toOkioPath

class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    val time: TimeProvider = TimeProvider.System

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

    private val apiOkHttpClient: OkHttpClient = baseOkHttpClient.newBuilder()
        .addInterceptor(ApiRateLimiter())
        .build()

    private val jmCookieJar = JmCookieJar()

    /**
     * JMComic uses its own HTTP client so the cookies, image headers and the lower request rate do
     * not leak into the other sources.
     */
    private val jmOkHttpClient: OkHttpClient = baseOkHttpClient.newBuilder()
        .cookieJar(jmCookieJar)
        .addInterceptor(ApiRateLimiter(maxRequestsPerWindow = 2))
        .addInterceptor { chain ->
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
        .build()

    private val jmDomains: JmDomainManager by lazy {
        JmDomainManager(
            client = jmOkHttpClient,
            prefs = appContext.getSharedPreferences(JmConstants.PREF_NAME, Context.MODE_PRIVATE),
        )
    }

    private val jmApi: JmApi by lazy { JmApi(client = jmOkHttpClient, domains = jmDomains) }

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

    private val dongmanSource = DongmanSource(client = baseOkHttpClient)
    private val manhuasheSource: ManhuasheSource? = if (BuildConfig.DEBUG) {
        ManhuasheSource(client = baseOkHttpClient)
    } else {
        null
    }
    private val zaimanhuaSource: ZaimanhuaSource? = if (BuildConfig.DEBUG) {
        ZaimanhuaSource(client = baseOkHttpClient)
    } else {
        null
    }
    private val copyMangaSource: CopyMangaSource? = if (BuildConfig.DEBUG) {
        CopyMangaSource(client = baseOkHttpClient)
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
            jmcomicSource?.let(::add)
            manhuasheSource?.let(::add)
            zaimanhuaSource?.let(::add)
            copyMangaSource?.let(::add)
            add(dongmanSource)
            add(mangaDexSource)
            demoSource?.let(::add)
        },
    )

    val demoSeeder: DemoSeeder = DemoSeeder(this)

    val catalogRepository: CatalogRepository = CatalogRepository(sourceRegistry)
    val settingsRepository: SettingsRepository = SettingsRepository.create(appContext)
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
                add(JmImageFetcher(client = jmOkHttpClient, domains = jmDomains))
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
}
