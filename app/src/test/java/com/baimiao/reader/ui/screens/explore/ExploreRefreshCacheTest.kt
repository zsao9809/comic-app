package com.baimiao.reader.ui.screens.explore

import androidx.lifecycle.SavedStateHandle
import com.baimiao.reader.data.repository.CatalogRepository
import com.baimiao.reader.data.source.SourceRegistry
import com.baimiao.reader.data.source.dongman.DongmanSource
import com.baimiao.reader.testutil.MainDispatcherRule
import com.baimiao.reader.testutil.TestGraph
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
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
class ExploreRefreshCacheTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @get:Rule
    val timeout: Timeout = Timeout.seconds(60)

    private lateinit var graph: TestGraph
    private lateinit var server: MockWebServer
    private val title = AtomicReference("旧作")
    private val rankingRequests = AtomicInteger(0)

    @Before
    fun setUp() = runBlocking {
        graph = TestGraph()
        graph.settingsRepository.setActiveSource("dongman")
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return when {
                    request.path.orEmpty().startsWith("/ranking") -> {
                        rankingRequests.incrementAndGet()
                        htmlResponse(cardsHtml(title.get(), "42"))
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
        graph.close()
    }

    private fun htmlResponse(body: String): MockResponse = MockResponse()
        .setResponseCode(200)
        .setHeader("Content-Type", "text/html; charset=utf-8")
        .setBody(body)

    private fun cardsHtml(name: String, id: String): String = """
        <ul>
          <li data-title-no="$id">
            <a href="//m.dongmanmanhua.cn/FANTASY/x/list?title_no=$id">
              <img src="https://cdn.dongmanmanhua.cn/a.jpg">
              <p class="subj"><span class="ellipsis">$name</span></p>
            </a>
          </li>
        </ul>
    """.trimIndent()

    @Test
    fun `explore manual refresh clears dongman cache and resets refreshing flag`() = runBlocking {
        val dongman = DongmanSource(
            client = OkHttpClient.Builder().callTimeout(5, TimeUnit.SECONDS).build(),
            baseUrl = server.url("/").toString().trimEnd('/'),
        )
        val catalog = CatalogRepository(SourceRegistry(listOf(dongman)))
        val viewModel = graph.track(
            ExploreViewModel(
                catalogRepository = catalog,
                settingsRepository = graph.settingsRepository,
                searchHistoryRepository = graph.searchHistoryRepository,
                savedStateHandle = SavedStateHandle(),
            ),
        )

        val initial = withTimeout(5_000) {
            viewModel.state.first { !it.isInitialLoading && it.popular.isNotEmpty() }
        }
        assertEquals("旧作", initial.popular.single().title)
        assertEquals(1, rankingRequests.get())

        title.set("新作")
        viewModel.refresh()
        val refreshed = withTimeout(5_000) {
            viewModel.state.first {
                !it.isRefreshing && !it.isInitialLoading && it.popular.singleOrNull()?.title == "新作"
            }
        }

        assertTrue(rankingRequests.get() >= 2)
        assertEquals(false, refreshed.isRefreshing)
    }
}
