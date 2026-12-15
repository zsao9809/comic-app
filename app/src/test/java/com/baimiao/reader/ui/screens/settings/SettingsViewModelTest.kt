package com.baimiao.reader.ui.screens.settings

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import com.baimiao.reader.data.source.SourceRegistry
import com.baimiao.reader.testutil.MainDispatcherRule
import com.baimiao.reader.testutil.TestGraph
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SettingsViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @get:Rule
    val timeout: Timeout = Timeout.seconds(30)

    private lateinit var graph: TestGraph
    private lateinit var imageLoader: ImageLoader

    @Before
    fun setUp() {
        graph = TestGraph()
        val context = ApplicationProvider.getApplicationContext<Context>()
        imageLoader = ImageLoader.Builder(context).build()
    }

    @After
    fun tearDown() {
        graph.close()
    }

    private fun newViewModel() = graph.track(
        SettingsViewModel(
            settingsRepository = graph.settingsRepository,
            imageLoader = imageLoader,
            searchHistoryRepository = graph.searchHistoryRepository,
            readingRepository = graph.readingRepository,
            sources = SourceRegistry(listOf(graph.source)),
        ),
    )

    @Test
    fun `clearing search history reports visible confirmation`() = runBlocking {
        graph.searchHistoryRepository.record("山月")
        val viewModel = newViewModel()

        viewModel.clearSearchHistory()

        val state = withTimeout(5_000) {
            viewModel.state.first { it.message != null }
        }
        assertEquals("搜索记录已清除", state.message)
        assertTrue(graph.searchHistoryRepository.observeRecent().first().isEmpty())
    }

    @Test
    fun `clearing reading history reports confirmation and wifi preference persists`() = runBlocking {
        val viewModel = newViewModel()

        viewModel.setWifiOnly(false)
        withTimeout(5_000) {
            graph.settingsRepository.settings.first { !it.downloads.wifiOnly }
        }
        assertFalse(graph.settingsRepository.settings.first().downloads.wifiOnly)

        viewModel.clearReadingHistory()

        val state = withTimeout(5_000) {
            viewModel.state.first { it.message != null }
        }
        assertEquals("阅读记录已清除", state.message)
    }
}
