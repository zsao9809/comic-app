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
        val dongman = TestSource(id = "dongman", name = "咚漫")
        val mangadex = TestSource(id = "mangadex", name = "MangaDex")
        val viewModel = graph.track(
            SourceViewModel(SourceRegistry(listOf(dongman, mangadex)), settings),
        )
        withTimeout(5_000) {
            viewModel.state.first { it.sources.isNotEmpty() && it.activeSourceId == "dongman" }
        }

        viewModel.selectSource("mangadex")

        val state = withTimeout(5_000) {
            viewModel.state.first { it.activeSourceId == "mangadex" && it.message != null }
        }
        assertEquals(listOf("dongman", "mangadex"), state.sources.map { it.id })
        assertEquals("mangadex", settings.settings.first().activeSourceId)
        assertEquals("已切换到「MangaDex」", state.message)
    }

    @Test
    fun `selecting the current source confirms it without rewriting`() = runBlocking {
        val dongman = TestSource(id = "dongman", name = "咚漫")
        val viewModel = graph.track(
            SourceViewModel(SourceRegistry(listOf(dongman)), settings),
        )
        withTimeout(5_000) {
            viewModel.state.first { it.sources.isNotEmpty() && it.activeSourceId == "dongman" }
        }

        viewModel.selectSource("dongman")

        val state = withTimeout(5_000) {
            viewModel.state.first { it.message != null }
        }
        assertEquals("当前已是「咚漫」", state.message)
    }

    @Test
    fun `registry orders official sources first and adult sources before demo`() {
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
    fun `registry orders ehentai alongside jmcomic before demo`() {
        val ordered = SourceRegistry(
            listOf(
                TestSource(id = "jmcomic", name = "JMComic"),
                TestSource(id = "demo", name = "演示书库"),
                TestSource(id = "ehentai", name = "E站"),
                TestSource(id = "manhuashe", name = "漫画社"),
                TestSource(id = "mangadex", name = "MangaDex"),
                TestSource(id = "dongman", name = "咚漫"),
            ),
        )

        // Both adult sources share rank 3, so production registration order (JMComic then E站)
        // is preserved; the fictional demo catalog stays last.
        assertEquals(
            listOf("dongman", "mangadex", "manhuashe", "jmcomic", "ehentai", "demo"),
            ordered.all.map { it.id },
        )
        assertEquals(listOf("dongman", "mangadex"), ordered.official.map { it.id })
    }

    @Test
    fun `reset network state targets the requested source, not the active source`() = runBlocking {
        val active = TestSource(id = "dongman", name = "咚漫")
        val jmcomic = TestSource(id = "jmcomic", name = "JMComic", networkResetLabel = "图床")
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
        assertTrue(state.message.orEmpty().contains("已重置「JMComic」的图床候选与健康度"))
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
            viewModel.state.first {
                it.activeSourceId == "jmcomic" &&
                    it.pendingAdultSource == null &&
                    it.message != null
            }
        }
        assertTrue("jmcomic" in selected.confirmedAdultSourceIds)
        assertEquals("jmcomic", settings.settings.first().activeSourceId)
        assertTrue(selected.message.orEmpty().contains("已切换到「JMComic」"))
        assertTrue(selected.message.orEmpty().contains("已确认成人内容"))
    }

    @Test
    fun `ehentai adult source requires age confirmation before it becomes active`() = runBlocking {
        val dongman = TestSource(id = "dongman", name = "咚漫")
        val ehentai = TestSource(id = "ehentai", name = "E站")
        val viewModel = graph.track(
            SourceViewModel(SourceRegistry(listOf(dongman, ehentai)), settings),
        )
        withTimeout(5_000) {
            viewModel.state.first { it.sources.isNotEmpty() && it.activeSourceId == "dongman" }
        }

        viewModel.selectSource("ehentai")

        val pending = withTimeout(5_000) {
            viewModel.state.first { it.pendingAdultSource != null }
        }
        assertEquals("ehentai", pending.pendingAdultSource?.id)
        assertEquals("dongman", settings.settings.first().activeSourceId)

        viewModel.confirmAdultSource()

        val selected = withTimeout(5_000) {
            viewModel.state.first {
                it.activeSourceId == "ehentai" &&
                    it.pendingAdultSource == null &&
                    it.message != null
            }
        }
        assertTrue("ehentai" in selected.confirmedAdultSourceIds)
        assertEquals("ehentai", settings.settings.first().activeSourceId)
        assertTrue(selected.message.orEmpty().contains("已切换到「E站」"))
        assertTrue(selected.message.orEmpty().contains("已确认成人内容"))
    }

    @Test
    fun `opening a website failure reports a nearby source-specific message`() = runBlocking {
        val dongman = TestSource(id = "dongman", name = "咚漫", websiteUrl = "https://example.invalid")
        val viewModel = graph.track(
            SourceViewModel(SourceRegistry(listOf(dongman)), settings),
        )
        withTimeout(5_000) {
            viewModel.state.first { it.sources.isNotEmpty() }
        }

        viewModel.reportOpenWebsiteFailed("dongman")

        val state = withTimeout(5_000) {
            viewModel.state.first { it.message != null }
        }
        assertEquals("无法打开「咚漫」的网站链接", state.message)
    }
}

private class TestSource(
    override val id: String,
    override val name: String,
    override val description: String = "test",
    override val websiteUrl: String = "",
    override val networkResetLabel: String = "线路",
    private val resetFailure: Exception? = null,
) : ComicSource by FakeComicSource() {
    override val isOfficial: Boolean
        get() = id == ComicSource.SOURCE_ID_DONGMAN || id == ComicSource.SOURCE_ID_MANGADEX
    override val isAdultContent: Boolean
        get() = id == ComicSource.SOURCE_ID_JMCOMIC || id == ComicSource.SOURCE_ID_EHENTAI
    override val supportsNetworkReset: Boolean = true

    var resetCalls: Int = 0
        private set

    override suspend fun resetNetworkState() {
        resetCalls++
        resetFailure?.let { throw it }
    }
}
