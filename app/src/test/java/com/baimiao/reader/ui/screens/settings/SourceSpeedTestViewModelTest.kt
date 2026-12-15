package com.baimiao.reader.ui.screens.settings

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.baimiao.reader.core.model.EndpointProbeState
import com.baimiao.reader.core.model.SourceEndpointKind
import com.baimiao.reader.core.model.SourceEndpointProbe
import com.baimiao.reader.core.model.SourceSpeedProber
import com.baimiao.reader.data.preferences.SettingsRepository
import com.baimiao.reader.data.source.ComicSource
import com.baimiao.reader.data.source.SourceRegistry
import com.baimiao.reader.testutil.FakeComicSource
import com.baimiao.reader.testutil.FakePreferencesStore
import com.baimiao.reader.testutil.MainDispatcherRule
import com.baimiao.reader.ui.navigation.Destinations
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SourceSpeedTestViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @get:Rule
    val timeout: Timeout = Timeout.seconds(30)

    private val settings = SettingsRepository(FakePreferencesStore())
    private val viewModels = mutableListOf<SourceSpeedTestViewModel>()

    @After
    fun tearDown() = runBlocking {
        viewModels.forEach { viewModel ->
            val scope = viewModel.viewModelScope
            val job = scope.coroutineContext[Job]
            scope.cancel()
            job?.join()
        }
        viewModels.clear()
    }

    private fun createViewModel(
        sourceId: String,
        sources: List<ComicSource>,
        prober: SourceSpeedProber,
    ): SourceSpeedTestViewModel = SourceSpeedTestViewModel(
        savedStateHandle = SavedStateHandle(mapOf(Destinations.ARG_SOURCE_ID to sourceId)),
        registry = SourceRegistry(sources),
        settingsRepository = settings,
        prober = prober,
    ).also { viewModels += it }

    @Test
    fun `loads source metadata endpoints and active state`() = runBlocking {
        settings.setActiveSource("dongman")
        val source = SpeedTestSource(
            id = "dongman",
            name = "咚漫",
            description = "官网公开条漫",
            websiteUrl = "https://www.dongmanmanhua.cn",
            endpoints = listOf(
                endpoint("api", SourceEndpointKind.API, name = "核心 API"),
                endpoint("img", SourceEndpointKind.IMAGE, name = "图片 CDN"),
            ),
        )
        val viewModel = createViewModel(
            sourceId = "dongman",
            sources = listOf(source),
            prober = FakeProber { EndpointProbeState.Idle },
        )

        val state = withTimeout(5_000) {
            viewModel.state.first { it.isActiveSource }
        }
        assertEquals("dongman", state.sourceId)
        assertEquals("咚漫", state.sourceName)
        assertEquals("官网公开条漫", state.sourceDescription)
        assertEquals("https://www.dongmanmanhua.cn", state.websiteUrl)
        assertEquals(2, state.endpointCount)
        assertEquals(listOf("api", "img"), state.rows.map { it.endpoint.id })
        assertTrue(state.rows.all { it.state == EndpointProbeState.Idle })
        assertFalse(state.hasRun)
        assertFalse(state.isRunning)
        assertNull(state.message)
        assertFalse(state.isSourceMissing)
    }

    @Test
    fun `runTest updates rows and allows rerun after completion`() = runBlocking {
        var round = 0
        val source = SpeedTestSource(
            id = "test-source",
            name = "测试源",
            endpoints = listOf(
                endpoint("api", SourceEndpointKind.API),
                endpoint("backup", SourceEndpointKind.BACKUP),
                endpoint("image", SourceEndpointKind.IMAGE),
            ),
        )
        val prober = FakeProber { endpoint ->
            if (round == 0) {
                when (endpoint.id) {
                    "api" -> EndpointProbeState.Reachable(latencyMs = 180, statusCode = 200)
                    "backup" -> EndpointProbeState.Reachable(latencyMs = 260, statusCode = 403)
                    else -> EndpointProbeState.Failed("连接超时")
                }
            } else {
                EndpointProbeState.Reachable(latencyMs = 90, statusCode = 204)
            }
        }
        val viewModel = createViewModel("test-source", listOf(source), prober)

        viewModel.runTest()
        val first = withTimeout(5_000) {
            viewModel.state.first { it.hasRun && !it.isRunning && it.completedCount == 3 }
        }
        assertEquals(3, prober.requested.size)
        assertEquals(2, first.reachableCount)
        assertEquals(1, first.failedCount)
        assertEquals(EndpointProbeState.Reachable(180, 200), first.rows[0].state)
        assertEquals(EndpointProbeState.Reachable(260, 403), first.rows[1].state)
        assertEquals(EndpointProbeState.Failed("连接超时"), first.rows[2].state)
        assertNull(first.message)

        round = 1
        viewModel.runTest()
        val second = withTimeout(5_000) {
            viewModel.state.first {
                it.hasRun && !it.isRunning && it.completedCount == 3 &&
                    it.rows[0].state == EndpointProbeState.Reachable(90, 204)
            }
        }
        assertEquals(6, prober.requested.size)
        assertEquals(3, second.reachableCount)
        assertEquals(0, second.failedCount)
        assertTrue(second.rows.all { it.state == EndpointProbeState.Reachable(90, 204) })
    }

    @Test
    fun `unknown source id reports missing source without resolving default`() = runBlocking {
        val dongman = SpeedTestSource(
            id = "dongman",
            name = "咚漫",
            endpoints = listOf(endpoint("api")),
        )
        val viewModel = createViewModel(
            sourceId = "missing",
            sources = listOf(dongman),
            prober = FakeProber { EndpointProbeState.Reachable(10, 200) },
        )

        val state = viewModel.state.value
        assertEquals("missing", state.sourceId)
        assertEquals("未找到该内容源", state.message)
        assertTrue(state.isSourceMissing)
        assertTrue(state.rows.isEmpty())
        assertEquals(0, state.endpointCount)

        viewModel.runTest()
        assertEquals(0, state.endpointCount)
        assertFalse(viewModel.state.value.hasRun)

        viewModel.dismissMessage()
        assertNull(viewModel.state.value.message)
        assertTrue(viewModel.state.value.isSourceMissing)
    }

    @Test
    fun `probe exception marks individual row failed and continues others`() = runBlocking {
        val source = SpeedTestSource(
            id = "partial-source",
            name = "测试源",
            endpoints = listOf(
                endpoint("api", SourceEndpointKind.API),
                endpoint("domain", SourceEndpointKind.DOMAIN),
            ),
        )
        val prober = FakeProber { endpoint ->
            if (endpoint.id == "api") throw IllegalStateException("boom")
            EndpointProbeState.Reachable(latencyMs = 120, statusCode = 200)
        }
        val viewModel = createViewModel("partial-source", listOf(source), prober)

        viewModel.runTest()
        val state = withTimeout(5_000) {
            viewModel.state.first { it.hasRun && !it.isRunning && it.completedCount == 2 }
        }
        assertEquals(EndpointProbeState.Failed("测速失败"), state.rows[0].state)
        assertEquals(EndpointProbeState.Reachable(120, 200), state.rows[1].state)
        assertEquals(1, state.reachableCount)
        assertEquals(1, state.failedCount)
    }

    @Test
    fun `runTest limits concurrent probes to three and ignores duplicate run calls`() = runBlocking {
        val source = SpeedTestSource(
            id = "many-endpoints",
            name = "测试源",
            endpoints = (1..5).map { index -> endpoint("ep$index", SourceEndpointKind.DOMAIN) },
        )
        val started = AtomicInteger(0)
        val active = AtomicInteger(0)
        val maxActive = AtomicInteger(0)
        val release = CompletableDeferred<Unit>()
        val prober = FakeProber {
            val now = active.incrementAndGet()
            maxActive.updateAndGet { maxOf(it, now) }
            started.incrementAndGet()
            release.await()
            active.decrementAndGet()
            EndpointProbeState.Reachable(latencyMs = 50, statusCode = 200)
        }
        val viewModel = createViewModel("many-endpoints", listOf(source), prober)

        viewModel.runTest()
        assertEquals(3, started.get())
        assertEquals(3, maxActive.get())
        assertTrue(viewModel.state.value.isRunning)
        assertTrue(viewModel.state.value.rows.all { it.state == EndpointProbeState.Testing })

        viewModel.runTest()
        assertEquals(3, started.get())

        release.complete(Unit)
        val state = withTimeout(5_000) {
            viewModel.state.first { it.hasRun && !it.isRunning && it.completedCount == 5 }
        }
        assertEquals(3, maxActive.get())
        assertEquals(5, state.reachableCount)
        assertEquals(0, state.failedCount)
    }

    @Test
    fun `destination builder encodes source id`() {
        assertEquals(
            "settings/source/speed/a%20b",
            Destinations.sourceSpeedTest("a b"),
        )
        assertEquals(
            "settings/source/speed/{sourceId}",
            Destinations.SOURCE_SPEED_TEST,
        )
    }
}

private fun endpoint(
    id: String,
    kind: SourceEndpointKind = SourceEndpointKind.API,
    name: String = "端点 $id",
): SourceEndpointProbe = SourceEndpointProbe(
    id = id,
    name = name,
    url = "https://example.invalid/$id",
    kind = kind,
)

private class SpeedTestSource(
    override val id: String,
    override val name: String,
    override val description: String = "测试内容源",
    override val websiteUrl: String = "https://example.invalid",
    private val endpoints: List<SourceEndpointProbe> = emptyList(),
) : ComicSource by FakeComicSource() {
    override fun speedTestEndpoints(): List<SourceEndpointProbe> = endpoints
}

private class FakeProber(
    private val handler: suspend (SourceEndpointProbe) -> EndpointProbeState,
) : SourceSpeedProber {
    val requested = mutableListOf<String>()

    override suspend fun probe(endpoint: SourceEndpointProbe): EndpointProbeState {
        requested += endpoint.id
        return handler(endpoint)
    }
}
