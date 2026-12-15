package com.baimiao.reader.ui.screens.home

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
class HomeRefreshCacheTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @get:Rule
    val timeout: Timeout = Timeout.seconds(60)

    private lateinit var graph: TestGraph
    private lateinit var server: MockWebServer
    private val title = AtomicReference("旧作")
    private val rankingRequests = AtomicInteger(0)
    private val latestRequests = AtomicInteger(0)

    @Before
    fun setUp() = runBlocking {
        graph = TestGraph()
        graph.settingsRepository.setActiveSource("dongman")
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path.startsWith("/ranking") -> {
                        rankingRequests.incrementAndGet()
                        htmlResponse(cardsHtml(title.get(), "42"))
                    }
                    path.startsWith("/dailySchedule") -> {
                        latestRequests.incrementAndGet()
                        htmlResponse(cardsHtml(title.get(), "43"))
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
    fun `manual refresh clears dongman cache and reloads fresh data`() = runBlocking {
        val dongman = DongmanSource(
            client = OkHttpClient.Builder().callTimeout(5, TimeUnit.SECONDS).build(),
            baseUrl = server.url("/").toString().trimEnd('/'),
        )
        val catalog = CatalogRepository(SourceRegistry(listOf(dongman)))
        val viewModel = graph.track(
            HomeViewModel(
                catalogRepository = catalog,
                libraryRepository = graph.libraryRepository,
                readingRepository = graph.readingRepository,
                settingsRepository = graph.settingsRepository,
            ),
        )

        val initial = withTimeout(5_000) {
            viewModel.state.first { !it.isLoading && it.featured != null }
        }
        assertEquals("旧作", initial.featured?.title)
        assertEquals(1, rankingRequests.get())
        assertEquals(1, latestRequests.get())

        title.set("新作")
        viewModel.refresh()
        val refreshed = withTimeout(5_000) {
            viewModel.state.first {
                !it.isRefreshing && it.error == null && it.featured?.title == "新作"
            }
        }

        assertTrue(rankingRequests.get() >= 2)
        assertTrue(latestRequests.get() >= 2)
        assertTrue(refreshed.sections.any { section -> section.items.any { it.title == "新作" } })
    }
}
