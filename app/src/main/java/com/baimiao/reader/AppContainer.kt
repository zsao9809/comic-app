package com.baimiao.reader

import android.content.Context
import coil3.ImageLoader
import coil3.disk.DiskCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import com.baimiao.reader.core.TimeProvider
import com.baimiao.reader.data.local.BaimiaoDatabase
import com.baimiao.reader.data.preferences.SettingsRepository
import com.baimiao.reader.data.repository.CatalogRepository
import com.baimiao.reader.data.repository.LibraryRepository
import com.baimiao.reader.data.repository.ReadingRepository
import com.baimiao.reader.data.source.SourceRegistry
import com.baimiao.reader.data.source.mangadex.MangaDexApiFactory
import com.baimiao.reader.data.source.mangadex.MangaDexSource
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor

class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    val time: TimeProvider = TimeProvider.System

    val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .callTimeout(45, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .addInterceptor { chain ->
            val request = chain.request().newBuilder()
                .header(
                    "User-Agent",
                    "Baimiao/${BuildConfig.VERSION_NAME} (Android; +https://github.com/zsao9809/comic-app)",
                )
                .build()
            chain.proceed(request)
        }
        .apply {
            if (BuildConfig.DEBUG) {
                addInterceptor(
                    HttpLoggingInterceptor().apply {
                        level = HttpLoggingInterceptor.Level.BASIC
                    },
                )
            }
        }
        .build()

    val database: BaimiaoDatabase = BaimiaoDatabase.build(appContext)

    private val mangaDexSource = MangaDexSource(
        api = MangaDexApiFactory.create(okHttpClient),
    )

    val sourceRegistry: SourceRegistry = SourceRegistry(listOf(mangaDexSource))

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

    val imageLoader: ImageLoader by lazy {
        ImageLoader.Builder(appContext)
            .components {
                add(OkHttpNetworkFetcherFactory(callFactory = { okHttpClient }))
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(appContext.cacheDir.resolve("baimiao_images"))
                    .maxSizeBytes(256L * 1024L * 1024L)
                    .build()
            }
            .crossfade(150)
            .build()
    }
}
