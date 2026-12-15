package com.baimiao.reader.ui.screens.settings

import com.baimiao.reader.data.source.SourceRegistry
import com.baimiao.reader.testutil.FakePreferencesStore
import com.baimiao.reader.testutil.MainDispatcherRule
import com.baimiao.reader.data.preferences.SettingsRepository
import com.baimiao.reader.testutil.TestGraph
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.rules.Timeout
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SourceViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @get:Rule
    val timeout: Timeout = Timeout.seconds(30)

    private val graph = TestGraph()
    private val registry = SourceRegistry(listOf(graph.source))
    private val settings = SettingsRepository(FakePreferencesStore())

    @After
    fun tearDown() = graph.close()

    @Test
    fun `lists sources and persists selection`() = runBlocking {
        val viewModel = graph.track(SourceViewModel(registry, settings))
        withTimeout(5_000) {
            viewModel.state.first { it.sources.isNotEmpty() && it.activeSourceId.isNotEmpty() }
        }

        viewModel.selectSource("fake")

        val state = withTimeout(5_000) {
            viewModel.state.first { it.activeSourceId == "fake" }
        }
        assertEquals(listOf("fake"), state.sources.map { it.id })
        assertEquals("fake", settings.settings.first().activeSourceId)
    }
}
