package com.baimiao.reader.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.baimiao.reader.core.model.AppSettings
import com.baimiao.reader.core.model.DownloadPreferences
import com.baimiao.reader.core.model.ImageFit
import com.baimiao.reader.core.model.ReaderBackground
import com.baimiao.reader.core.model.ReaderMode
import com.baimiao.reader.core.model.ReaderSettings
import com.baimiao.reader.core.model.ReadingDirection
import com.baimiao.reader.core.model.ThemeMode
import com.baimiao.reader.core.model.normalizeReaderBrightness
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.baimiaoDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "baimiao_settings",
)

class SettingsRepository(
    private val dataStore: DataStore<Preferences>,
) {
    val settings: Flow<AppSettings> = dataStore.data
        .catch { error ->
            if (error is IOException) emit(androidx.datastore.preferences.core.emptyPreferences())
            else throw error
        }
        .map(::toSettings)
        .distinctUntilChanged()

    suspend fun current(): AppSettings = settings.first()

    suspend fun setOnboardingComplete(complete: Boolean) = edit {
        it[Keys.ONBOARDING_COMPLETE] = complete
    }

    suspend fun setThemeMode(mode: ThemeMode) = edit {
        it[Keys.THEME_MODE] = mode.name
    }

    suspend fun setReaderMode(mode: ReaderMode) = edit {
        it[Keys.READER_MODE] = mode.name
    }

    suspend fun setReaderSettings(settings: ReaderSettings) = edit {
        it[Keys.READER_MODE] = settings.mode.name
        it[Keys.READING_DIRECTION] = settings.direction.name
        it[Keys.READER_BACKGROUND] = settings.background.name
        it[Keys.IMAGE_FIT] = settings.imageFit.name
        it[Keys.PAGE_GAP] = settings.pageGap.coerceIn(0, 24)
        it[Keys.KEEP_SCREEN_ON] = settings.keepScreenOn
        it[Keys.DATA_SAVER] = settings.dataSaver
        it[Keys.SHOW_PAGE_NUMBER] = settings.showPageNumber
        it[Keys.PRELOAD_PAGES] = settings.preloadPages.coerceIn(0, 4)
        it[Keys.READER_BRIGHTNESS] = normalizeReaderBrightness(settings.brightness)
    }

    suspend fun setReadingDirection(direction: ReadingDirection) = edit {
        it[Keys.READING_DIRECTION] = direction.name
    }

    suspend fun setReaderBackground(background: ReaderBackground) = edit {
        it[Keys.READER_BACKGROUND] = background.name
    }

    suspend fun setImageFit(fit: ImageFit) = edit {
        it[Keys.IMAGE_FIT] = fit.name
    }

    suspend fun setPageGap(gap: Int) = edit {
        it[Keys.PAGE_GAP] = gap.coerceIn(0, 24)
    }

    suspend fun setKeepScreenOn(enabled: Boolean) = edit {
        it[Keys.KEEP_SCREEN_ON] = enabled
    }

    suspend fun setDataSaver(enabled: Boolean) = edit {
        it[Keys.DATA_SAVER] = enabled
    }

    suspend fun setShowPageNumber(enabled: Boolean) = edit {
        it[Keys.SHOW_PAGE_NUMBER] = enabled
    }

    suspend fun setPreloadPages(count: Int) = edit {
        it[Keys.PRELOAD_PAGES] = count.coerceIn(0, 4)
    }

    suspend fun setBrightness(brightness: Float) = edit {
        it[Keys.READER_BRIGHTNESS] = normalizeReaderBrightness(brightness)
    }

    suspend fun setWifiOnly(enabled: Boolean) = edit {
        it[Keys.WIFI_ONLY] = enabled
    }

    suspend fun setMaxConcurrentDownloads(count: Int) = edit {
        it[Keys.MAX_CONCURRENT_DOWNLOADS] = count.coerceIn(1, 4)
    }

    suspend fun setActiveSource(sourceId: String) = edit {
        it[Keys.ACTIVE_SOURCE] = sourceId
    }

    suspend fun setChapterPageSize(count: Int) = edit {
        it[Keys.CHAPTER_PAGE_SIZE] = count.coerceIn(5, 20)
    }

    suspend fun setLastUpdateCheck(millis: Long) = edit {
        it[Keys.LAST_UPDATE_CHECK] = millis
    }

    private suspend fun edit(block: suspend (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        dataStore.edit(block)
    }

    private fun toSettings(preferences: Preferences): AppSettings {
        val reader = ReaderSettings(
            mode = preferences[Keys.READER_MODE].enumOrDefault(ReaderMode.VERTICAL),
            direction = preferences[Keys.READING_DIRECTION].enumOrDefault(ReadingDirection.LEFT_TO_RIGHT),
            background = preferences[Keys.READER_BACKGROUND].enumOrDefault(ReaderBackground.NIGHT),
            imageFit = preferences[Keys.IMAGE_FIT].enumOrDefault(ImageFit.WIDTH),
            pageGap = (preferences[Keys.PAGE_GAP] ?: 0).coerceIn(0, 24),
            keepScreenOn = preferences[Keys.KEEP_SCREEN_ON] ?: true,
            dataSaver = preferences[Keys.DATA_SAVER] ?: false,
            showPageNumber = preferences[Keys.SHOW_PAGE_NUMBER] ?: true,
            preloadPages = (preferences[Keys.PRELOAD_PAGES] ?: 2).coerceIn(0, 4),
            brightness = normalizeReaderBrightness(preferences[Keys.READER_BRIGHTNESS] ?: -1f),
        )
        return AppSettings(
            themeMode = preferences[Keys.THEME_MODE].enumOrDefault(ThemeMode.SYSTEM),
            reader = reader,
            downloads = DownloadPreferences(
                wifiOnly = preferences[Keys.WIFI_ONLY] ?: true,
                maxConcurrentChapters = (preferences[Keys.MAX_CONCURRENT_DOWNLOADS] ?: 2)
                    .coerceIn(1, 4),
            ),
            onboardingComplete = preferences[Keys.ONBOARDING_COMPLETE] ?: false,
            activeSourceId = preferences[Keys.ACTIVE_SOURCE] ?: "dongman",
            chapterPageSize = (preferences[Keys.CHAPTER_PAGE_SIZE] ?: 7).coerceIn(5, 20),
            lastUpdateCheck = preferences[Keys.LAST_UPDATE_CHECK] ?: 0L,
        )
    }

    private inline fun <reified T : Enum<T>> String?.enumOrDefault(default: T): T =
        this?.let { raw -> enumValues<T>().firstOrNull { it.name == raw } } ?: default

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val READER_MODE = stringPreferencesKey("reader_mode")
        val READING_DIRECTION = stringPreferencesKey("reading_direction")
        val READER_BACKGROUND = stringPreferencesKey("reader_background")
        val IMAGE_FIT = stringPreferencesKey("image_fit")
        val PAGE_GAP = intPreferencesKey("page_gap")
        val KEEP_SCREEN_ON = booleanPreferencesKey("keep_screen_on")
        val DATA_SAVER = booleanPreferencesKey("data_saver")
        val SHOW_PAGE_NUMBER = booleanPreferencesKey("show_page_number")
        val PRELOAD_PAGES = intPreferencesKey("preload_pages")
        val READER_BRIGHTNESS = floatPreferencesKey("reader_brightness")
        val WIFI_ONLY = booleanPreferencesKey("wifi_only")
        val MAX_CONCURRENT_DOWNLOADS = intPreferencesKey("max_concurrent_downloads")
        val ONBOARDING_COMPLETE = booleanPreferencesKey("onboarding_complete")
        val ACTIVE_SOURCE = stringPreferencesKey("active_source")
        val CHAPTER_PAGE_SIZE = intPreferencesKey("chapter_page_size")
        val LAST_UPDATE_CHECK = longPreferencesKey("last_update_check")
    }

    companion object {
        fun create(context: Context): SettingsRepository =
            SettingsRepository(context.applicationContext.baimiaoDataStore)
    }
}
