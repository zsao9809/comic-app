package com.baimiao.reader.testutil

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.baimiao.reader.core.TimeProvider
import com.baimiao.reader.data.local.BaimiaoDatabase
import com.baimiao.reader.data.preferences.SettingsRepository
import com.baimiao.reader.data.repository.CatalogRepository
import com.baimiao.reader.data.repository.LibraryRepository
import com.baimiao.reader.data.repository.ReadingRepository
import com.baimiao.reader.data.repository.SearchHistoryRepository
import com.baimiao.reader.data.source.SourceRegistry
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking

class TestGraph(
    val time: TimeProvider = TimeProvider { 1_766_000_000_000L },
) {
    val source = FakeComicSource()
    val database: BaimiaoDatabase = Room.inMemoryDatabaseBuilder(
        ApplicationProvider.getApplicationContext<Context>(),
        BaimiaoDatabase::class.java,
    ).allowMainThreadQueries().build()
    val settingsRepository = SettingsRepository(FakePreferencesStore())
    val catalogRepository = CatalogRepository(SourceRegistry(listOf(source)))
    val libraryRepository = LibraryRepository(
        libraryDao = database.libraryDao(),
        progressDao = database.chapterProgressDao(),
        time = time,
    )
    val readingRepository = ReadingRepository(
        database = database,
        time = time,
        zoneId = java.time.ZoneId.of("Asia/Shanghai"),
    )
    val searchHistoryRepository = SearchHistoryRepository(
        dao = database.searchHistoryDao(),
        time = time,
    )
    private val viewModels = mutableListOf<ViewModel>()

    fun <T : ViewModel> track(viewModel: T): T {
        viewModels += viewModel
        return viewModel
    }

    fun close() = runBlocking {
        viewModels.forEach { viewModel ->
            val scope = viewModel.viewModelScope
            val job = scope.coroutineContext[Job]
            scope.cancel()
            job?.join()
        }
        viewModels.clear()
        database.close()
    }
}
