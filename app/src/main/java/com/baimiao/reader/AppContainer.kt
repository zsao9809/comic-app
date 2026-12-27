package com.baimiao.reader

import android.content.Context
import androidx.work.WorkManager
import coil3.ImageLoader
import coil3.disk.DiskCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import com.baimiao.reader.core.TimeProvider
import com.baimiao.reader.core.model.SourceSpeedProber
import com.baimiao.reader.data.download.DownloadConcurrencyLimiter
import com.baimiao.reader.data.download.DownloadStore
import com.baimiao.reader.data.local.BaimiaoDatabase
import com.baimiao.reader.data.network.NetworkMonitor
import com.baimiao.reader.data.preferences.SettingsRepository
import com.baimiao.reader.data.repository.CatalogRepository
import com.baimiao.reader.data.repository.DownloadRepository
import com.baimiao.reader.data.repository.LibraryRepository
import com.baimiao.reader.data.repository.ReadingRepository
import com.baimiao.reader.data.repository.SearchHistoryRepository
import com.baimiao.reader.data.source.EhentaiProvider
import com.baimiao.reader.data.source.EhentaiProviderFactory
import com.baimiao.reader.data.source.EndpointPreferenceStore
import com.baimiao.reader.data.source.JmComicProvider
import com.baimiao.reader.data.source.JmComicProviderFactory
import com.baimiao.reader.data.source.NoOpEndpointPreferenceStore
import com.baimiao.reader.data.source.SharedPreferencesEndpointStore
import com.baimiao.reader.data.source.SourceRegistry
import com.baimiao.reader.data.source.SourceSpeedTester
import com.baimiao.reader.data.source.mangadex.ApiRateLimiter
import com.baimiao.reader.data.source.mangadex.MangaDexApiFactory
import com.baimiao.reader.data.source.mangadex.MangaDexSource
import com.baimiao.reader.data.source.copymanga.CopyMangaSource
import com.baimiao.reader.data.source.dongman.DongmanSource
import com.baimiao.reader.data.source.manhuashe.ManhuasheSource
import com.baimiao.reader.data.source.zaimanhua.ZaimanhuaSource
import com.baimiao.reader.data.sync.SyncCoordinator
import com.baimiao.reader.data.sync.SyncDocumentStore
import com.baimiao.reader.data.sync.SyncManager
import com.baimiao.reader.data.sync.SyncRecoveryStore
import com.baimiao.reader.data.sync.SyncRepository
import com.baimiao.reader.data.sync.WebDavClient
import com.baimiao.reader.data.sync.WebDavConfigStore
import com.baimiao.reader.demo.DemoSeeder
import com.baimiao.reader.demo.DemoSource
import com.baimiao.reader.ui.screens.reader.CoilReaderImagePrefetcher
import com.baimiao.reader.ui.screens.reader.ReaderImagePrefetcher
import com.baimiao.reader.ui.screens.reader.ReaderProgressWriter
import com.baimiao.reader.ui.screens.settings.AdultContentGate
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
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

    /** Dedicated WebDAV sync client: protocol timeouts, never follows redirects. */
    private val syncOkHttpClient: OkHttpClient = baseOkHttpClient.newBuilder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .callTimeout(0, TimeUnit.MILLISECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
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

    /** Kept for app-level background work (for example the active-source age gate below). */
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * Debug builds supply the live JMComic source, API clients and `jmimg://` fetcher from
     * `src/debug`; release builds compile a no-op provider with no JM implementation or secrets.
     */
    private val jmComicProvider: JmComicProvider =
        JmComicProviderFactory.create(appContext, baseOkHttpClient)

    /**
     * Debug builds supply the live E站 (E-Hentai) source and `ehimg://` fetcher from `src/debug`;
     * release builds compile a no-op provider with no E-Hentai implementation.
     */
    private val ehentaiProvider: EhentaiProvider =
        EhentaiProviderFactory.create(appContext, baseOkHttpClient)

    val database: BaimiaoDatabase = BaimiaoDatabase.build(appContext)
    val networkMonitor: NetworkMonitor = NetworkMonitor(appContext)

    private val mangaDexSource = MangaDexSource(
        api = MangaDexApiFactory.create(apiOkHttpClient),
    )

    private val dongmanSource = DongmanSource(client = sourceOkHttpClient)
    private val sourceEndpointStore: EndpointPreferenceStore = if (BuildConfig.DEBUG) {
        SharedPreferencesEndpointStore(
            appContext.getSharedPreferences("source_endpoints", Context.MODE_PRIVATE),
        )
    } else {
        NoOpEndpointPreferenceStore
    }
    private val manhuasheSource: ManhuasheSource? = if (BuildConfig.DEBUG) {
        ManhuasheSource(client = sourceOkHttpClient, endpointStore = sourceEndpointStore)
    } else {
        null
    }
    private val zaimanhuaSource: ZaimanhuaSource? = if (BuildConfig.DEBUG) {
        ZaimanhuaSource(client = sourceOkHttpClient, endpointStore = sourceEndpointStore)
    } else {
        null
    }
    private val copyMangaSource: CopyMangaSource? = if (BuildConfig.DEBUG) {
        CopyMangaSource(client = sourceOkHttpClient, endpointStore = sourceEndpointStore)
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
            jmComicProvider.source?.let(::add)
            ehentaiProvider.source?.let(::add)
            demoSource?.let(::add)
        },
    )

    val demoSeeder: DemoSeeder = DemoSeeder(this)

    val catalogRepository: CatalogRepository = CatalogRepository(sourceRegistry)
    val settingsRepository: SettingsRepository = SettingsRepository.create(appContext)

    init {
        appScope.launch {
            val activeId = settingsRepository.current().activeSourceId
            val active = runCatching { sourceRegistry.get(activeId) }.getOrNull()
            if (active == null) {
                // Persisted debug-only/removed source id: fall back to the default official source.
                settingsRepository.setActiveSource(SourceRegistry.DEFAULT_SOURCE_ID)
            } else if (active.isAdultContent && !AdultContentGate.isConfirmed(activeId)) {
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
    val readerProgressWriter: ReaderProgressWriter = ReaderProgressWriter(
        scope = appScope,
        readingRepository = readingRepository,
    )
    val searchHistoryRepository: SearchHistoryRepository = SearchHistoryRepository(
        dao = database.searchHistoryDao(),
        time = time,
    )
    val downloadStore: DownloadStore = DownloadStore(appContext)
    val downloadLimiter = DownloadConcurrencyLimiter()
    val downloadRepository: DownloadRepository by lazy {
        DownloadRepository(
            context = appContext,
            dao = database.downloadDao(),
            store = downloadStore,
            settingsRepository = settingsRepository,
            workManager = WorkManager.getInstance(appContext),
            time = time,
            concurrencyLimiter = downloadLimiter,
        )
    }

    val syncManager: SyncCoordinator = SyncManager(
        localStore = SyncRepository(database = database, time = time),
        webDav = WebDavClient(syncOkHttpClient),
        configStore = WebDavConfigStore(appContext),
        documents = SyncDocumentStore(appContext),
        recoveryStore = SyncRecoveryStore(File(appContext.filesDir, "recovery")),
        time = time,
    )

    val imageLoader: ImageLoader by lazy {
        ImageLoader.Builder(appContext)
            .components {
                jmComicProvider.imageFetcherFactory?.let { factory -> add(factory) }
                ehentaiProvider.imageFetcherFactory?.let { factory -> add(factory) }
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
