package com.baimiao.reader.ui.screens.settings

import com.baimiao.reader.data.preferences.SettingsRepository
import com.baimiao.reader.data.source.ComicSource
import com.baimiao.reader.data.source.SourceRegistry
import com.baimiao.reader.testutil.FakeComicSource
import com.baimiao.reader.testutil.FakePreferencesStore
import com.baimiao.reader.testutil.MainDispatcherRule
import com.baimiao.reader.testutil.TestGraph
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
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
class SourceViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @get:Rule
    val timeout: Timeout = Timeout.seconds(30)

    private val graph = TestGraph()
    private val registry = SourceRegistry(listOf(graph.source))
    private val settings = SettingsRepository(FakePreferencesStore())

    @Before
    fun setUp() {
        AdultContentGate.resetForTest()
    }

    @After
    fun tearDown() {
        AdultContentGate.resetForTest()
        graph.close()
    }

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

    @Test
    fun `registry orders official sources first and jmcomic last`() {
        val ordered = SourceRegistry(
            listOf(
                TestSource(id = "jmcomic", name = "JMComic"),
                TestSource(id = "manhuashe", name = "漫画社"),
                TestSource(id = "mangadex", name = "MangaDex"),
                TestSource(id = "dongman", name = "咚漫"),
                TestSource(id = "demo", name = "演示书库"),
            ),
        )

        assertEquals(
            listOf("dongman", "mangadex", "manhuashe", "jmcomic", "demo"),
            ordered.all.map { it.id },
        )
        assertEquals(listOf("dongman", "mangadex"), ordered.official.map { it.id })
    }

    @Test
    fun `reset network state targets the requested source, not the active source`() = runBlocking {
        val active = TestSource(id = "dongman", name = "咚漫")
        val jmcomic = TestSource(id = "jmcomic", name = "JMComic")
        val viewModel = graph.track(
            SourceViewModel(SourceRegistry(listOf(active, jmcomic)), settings),
        )
        withTimeout(5_000) {
            viewModel.state.first { it.sources.isNotEmpty() && it.activeSourceId == "dongman" }
        }

        viewModel.resetNetworkState("jmcomic")

        val state = withTimeout(5_000) {
            viewModel.state.first { it.message != null }
        }
        assertEquals(0, active.resetCalls)
        assertEquals(1, jmcomic.resetCalls)
        assertTrue(state.message.orEmpty().contains("已重置「JMComic」"))
    }

    @Test
    fun `reset network state reports failure instead of success`() = runBlocking {
        val jmcomic = TestSource(
            id = "jmcomic",
            name = "JMComic",
            resetFailure = IllegalStateException("boom"),
        )
        val viewModel = graph.track(
            SourceViewModel(SourceRegistry(listOf(jmcomic)), settings),
        )
        withTimeout(5_000) {
            viewModel.state.first { it.sources.isNotEmpty() }
        }

        viewModel.resetNetworkState("jmcomic")

        val state = withTimeout(5_000) {
            viewModel.state.first { it.message != null }
        }
        val message = state.message.orEmpty()
        assertTrue(message.contains("失败"))
        assertTrue(message.contains("boom"))
        assertTrue(!message.contains("已重置"))
    }

    @Test
    fun `adult source requires age confirmation before it becomes active`() = runBlocking {
        val dongman = TestSource(id = "dongman", name = "咚漫")
        val jmcomic = TestSource(id = "jmcomic", name = "JMComic")
        val viewModel = graph.track(
            SourceViewModel(SourceRegistry(listOf(dongman, jmcomic)), settings),
        )
        withTimeout(5_000) {
            viewModel.state.first { it.sources.isNotEmpty() && it.activeSourceId == "dongman" }
        }

        viewModel.selectSource("jmcomic")

        val pending = withTimeout(5_000) {
            viewModel.state.first { it.pendingAdultSource != null }
        }
        assertEquals("jmcomic", pending.pendingAdultSource?.id)
        assertEquals("dongman", settings.settings.first().activeSourceId)

        viewModel.confirmAdultSource()

        val selected = withTimeout(5_000) {
            viewModel.state.first { it.activeSourceId == "jmcomic" && it.pendingAdultSource == null }
        }
        assertTrue("jmcomic" in selected.confirmedAdultSourceIds)
        assertEquals("jmcomic", settings.settings.first().activeSourceId)
    }
}

private class TestSource(
    override val id: String,
    override val name: String,
    override val description: String = "test",
    override val websiteUrl: String = "",
    private val resetFailure: Exception? = null,
) : ComicSource by FakeComicSource() {
    override val isOfficial: Boolean
        get() = id == ComicSource.SOURCE_ID_DONGMAN || id == ComicSource.SOURCE_ID_MANGADEX
    override val isAdultContent: Boolean
        get() = id == ComicSource.SOURCE_ID_JMCOMIC
    override val supportsNetworkReset: Boolean = true

    var resetCalls: Int = 0
        private set

    override suspend fun resetNetworkState() {
        resetCalls++
        resetFailure?.let { throw it }
    }
}
