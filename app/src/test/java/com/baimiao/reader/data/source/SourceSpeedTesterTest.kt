package com.baimiao.reader.data.source

import com.baimiao.reader.core.model.EndpointProbeState
import com.baimiao.reader.core.model.SourceEndpointKind
import com.baimiao.reader.core.model.SourceEndpointProbe
import java.net.ServerSocket
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SourceSpeedTesterTest {
    private lateinit var server: MockWebServer
    private lateinit var tester: SourceSpeedTester

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val client = OkHttpClient.Builder()
            .callTimeout(5, TimeUnit.SECONDS)
            .build()
        tester = SourceSpeedTester(client)
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun endpoint(
        url: String = server.url("/probe").toString(),
        headers: Map<String, String> = emptyMap(),
    ): SourceEndpointProbe = SourceEndpointProbe(
        id = "test-endpoint",
        name = "测试端点",
        url = url,
        kind = SourceEndpointKind.API,
        headers = headers,
    )

    @Test
    fun `200 response is reachable with measured latency and applied headers`() = runBlocking {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeadersDelay(40, TimeUnit.MILLISECONDS)
                .setBody("ok"),
        )

        val state = tester.probe(endpoint(headers = mapOf("X-Probe" to "abc")))

        assertTrue("expected reachable, was $state", state is EndpointProbeState.Reachable)
        state as EndpointProbeState.Reachable
        assertEquals(200, state.statusCode)
        assertTrue("latency should include header delay, was ${state.latencyMs}", state.latencyMs >= 20L)

        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertEquals("abc", request.getHeader("X-Probe"))
        assertEquals("no-cache", request.getHeader("Cache-Control"))
    }

    @Test
    fun `403 response is still reachable with its status code`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(403).setBody("forbidden"))

        val state = tester.probe(endpoint())

        assertTrue("expected reachable, was $state", state is EndpointProbeState.Reachable)
        state as EndpointProbeState.Reachable
        assertEquals(403, state.statusCode)
        assertTrue(state.latencyMs >= 0L)
    }

    @Test
    fun `500 response is reachable rather than failed`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(500).setBody("boom"))

        val state = tester.probe(endpoint())

        assertTrue("expected reachable, was $state", state is EndpointProbeState.Reachable)
        state as EndpointProbeState.Reachable
        assertEquals(500, state.statusCode)
    }

    @Test
    fun `probe returns after headers without waiting for the body`() = runBlocking {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBodyDelay(2, TimeUnit.SECONDS)
                .setBody("slow body"),
        )

        val state = withTimeout(1_000) { tester.probe(endpoint()) }

        assertTrue("expected reachable, was $state", state is EndpointProbeState.Reachable)
        assertEquals(200, (state as EndpointProbeState.Reachable).statusCode)
    }

    @Test
    fun `timeout maps to concise Chinese reason`() = runBlocking {
        val shortClient = OkHttpClient.Builder()
            .readTimeout(150, TimeUnit.MILLISECONDS)
            .callTimeout(2, TimeUnit.SECONDS)
            .build()
        val shortTester = SourceSpeedTester(shortClient)
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))

        val state = shortTester.probe(endpoint())

        assertEquals(EndpointProbeState.Failed("超时"), state)
    }

    @Test
    fun `connection refused maps to connection failure`() = runBlocking {
        val unusedPort = ServerSocket(0).use { it.localPort }
        val client = OkHttpClient.Builder()
            .connectTimeout(1, TimeUnit.SECONDS)
            .callTimeout(2, TimeUnit.SECONDS)
            .build()
        val localTester = SourceSpeedTester(client)

        val state = localTester.probe(endpoint(url = "http://127.0.0.1:$unusedPort/"))

        assertEquals(EndpointProbeState.Failed("连接失败"), state)
    }

    @Test
    fun `malformed url maps to generic probe failure`() = runBlocking {
        val state = tester.probe(endpoint(url = "not a valid url"))

        assertEquals(EndpointProbeState.Failed("探测失败"), state)
    }

    @Test
    fun `cancellation cancels in-flight probe promptly`() = runBlocking {
        val client = OkHttpClient.Builder()
            .readTimeout(10, TimeUnit.SECONDS)
            .callTimeout(10, TimeUnit.SECONDS)
            .build()
        val slowTester = SourceSpeedTester(client)
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))

        var caughtCancellation = false
        val job = launch(Dispatchers.Default) {
            try {
                slowTester.probe(endpoint())
            } catch (cancelled: CancellationException) {
                caughtCancellation = true
                throw cancelled
            }
        }

        withTimeout(5_000) {
            server.takeRequest(5, TimeUnit.SECONDS) ?: error("probe never reached the server")
        }
        withTimeout(2_000) { job.cancelAndJoin() }

        assertTrue(job.isCancelled)
        assertTrue(caughtCancellation)
    }
}
