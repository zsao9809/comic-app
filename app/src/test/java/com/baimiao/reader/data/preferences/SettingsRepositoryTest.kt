package com.baimiao.reader.data.preferences

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import com.baimiao.reader.core.model.ImageFit
import com.baimiao.reader.core.model.ReaderBackground
import com.baimiao.reader.core.model.ReaderMode
import com.baimiao.reader.core.model.ReadingDirection
import com.baimiao.reader.core.model.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsRepositoryTest {
    private class FakePreferencesStore(
        initial: Preferences = emptyPreferences(),
    ) : DataStore<Preferences> {
        private val state = MutableStateFlow(initial)
        override val data: Flow<Preferences> = state

        override suspend fun updateData(
            transform: suspend (t: Preferences) -> Preferences,
        ): Preferences {
            val updated = transform(state.value)
            state.value = updated
            return updated
        }
    }

    private val repository = SettingsRepository(FakePreferencesStore())

    @Test
    fun `defaults favor a calm vertical reading experience`() = runTest {
        val settings = repository.settings.first()

        assertEquals(ThemeMode.SYSTEM, settings.themeMode)
        assertEquals(ReaderMode.VERTICAL, settings.reader.mode)
        assertEquals(ReadingDirection.LEFT_TO_RIGHT, settings.reader.direction)
        assertEquals(ReaderBackground.NIGHT, settings.reader.background)
        assertEquals(ImageFit.WIDTH, settings.reader.imageFit)
        assertTrue(settings.reader.keepScreenOn)
        assertFalse(settings.reader.dataSaver)
        assertEquals(2, settings.reader.preloadPages)
        assertEquals(7, settings.chapterPageSize)
        assertTrue(settings.downloads.wifiOnly)
        assertFalse(settings.onboardingComplete)
    }

    @Test
    fun `setting changes persist and are observable`() = runTest {
        repository.setThemeMode(ThemeMode.DARK)
        repository.setReaderMode(ReaderMode.PAGED)
        repository.setReadingDirection(ReadingDirection.RIGHT_TO_LEFT)
        repository.setReaderBackground(ReaderBackground.PAPER)
        repository.setImageFit(ImageFit.HEIGHT)
        repository.setPageGap(16)
        repository.setKeepScreenOn(false)
        repository.setDataSaver(true)
        repository.setShowPageNumber(false)
        repository.setPreloadPages(3)
        repository.setWifiOnly(false)
        repository.setMaxConcurrentDownloads(4)
        repository.setOnboardingComplete(true)
        repository.setActiveSource("demo")
        repository.setChapterPageSize(12)

        val settings = repository.settings.first()
        assertEquals(ThemeMode.DARK, settings.themeMode)
        assertEquals(ReaderMode.PAGED, settings.reader.mode)
        assertEquals(ReadingDirection.RIGHT_TO_LEFT, settings.reader.direction)
        assertEquals(ReaderBackground.PAPER, settings.reader.background)
        assertEquals(ImageFit.HEIGHT, settings.reader.imageFit)
        assertEquals(16, settings.reader.pageGap)
        assertFalse(settings.reader.keepScreenOn)
        assertTrue(settings.reader.dataSaver)
        assertFalse(settings.reader.showPageNumber)
        assertEquals(3, settings.reader.preloadPages)
        assertFalse(settings.downloads.wifiOnly)
        assertEquals(4, settings.downloads.maxConcurrentChapters)
        assertTrue(settings.onboardingComplete)
        assertEquals("demo", settings.activeSourceId)
        assertEquals(12, settings.chapterPageSize)
    }

    @Test
    fun `page gap and concurrency are clamped`() = runTest {
        repository.setPageGap(99)
        repository.setMaxConcurrentDownloads(99)
        repository.setPreloadPages(99)
        repository.setChapterPageSize(99)

        val settings = repository.settings.first()
        assertEquals(24, settings.reader.pageGap)
        assertEquals(4, settings.downloads.maxConcurrentChapters)
        assertEquals(4, settings.reader.preloadPages)
        assertEquals(20, settings.chapterPageSize)

        repository.setChapterPageSize(1)
        assertEquals(5, repository.settings.first().chapterPageSize)
    }

    @Test
    fun `last update check uses a long timestamp`() = runTest {
        repository.setLastUpdateCheck(1_766_000_000_000L)
        assertEquals(1_766_000_000_000L, repository.settings.first().lastUpdateCheck)
    }

    @Test
    fun `reader brightness defaults to system and persists clamped values`() = runTest {
        assertEquals(-1f, repository.settings.first().reader.brightness, 0.0001f)

        repository.setBrightness(0.4f)
        assertEquals(0.4f, repository.settings.first().reader.brightness, 0.0001f)

        repository.setBrightness(2f)
        assertEquals(1f, repository.settings.first().reader.brightness, 0.0001f)

        repository.setBrightness(-0.5f)
        assertEquals(-1f, repository.settings.first().reader.brightness, 0.0001f)

        repository.setReaderSettings(
            com.baimiao.reader.core.model.ReaderSettings(brightness = 0.65f),
        )
        assertEquals(0.65f, repository.settings.first().reader.brightness, 0.0001f)
    }
}
