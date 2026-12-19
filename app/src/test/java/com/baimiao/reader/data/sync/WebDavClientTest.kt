package com.baimiao.reader.data.sync

import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class WebDavClientTest {
    private lateinit var server: MockWebServer
    private lateinit var httpClient: OkHttpClient
    private lateinit var client: WebDavClient
    private val username = "测试用户"
    private val password = "p@ss:word-秘密"

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        httpClient = OkHttpClient.Builder()
            .connectTimeout(2, TimeUnit.SECONDS)
            .readTimeout(2, TimeUnit.SECONDS)
            .writeTimeout(2, TimeUnit.SECONDS)
            .build()
        client = WebDavClient(httpClient)
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun endpoint(
        remoteDir: String = "我的 目录/子目录",
        fileName: String = "同步 文件.json",
    ): WebDavEndpoint = WebDavEndpoint.forTest(
        baseUrl = server.url("/dav/"),
        username = username,
        password = password,
        remoteDir = remoteDir,
        fileName = fileName,
    )

    private fun expectedAuth(): String =
        "Basic " + Base64.getEncoder().encodeToString("$username:$password".toByteArray(Charsets.UTF_8))

    private suspend fun expectSyncFailure(block: suspend () -> Unit): SyncException {
        try {
            block()
        } catch (e: SyncException) {
            return e
        }
        throw AssertionError("Expected SyncException")
    }

    private fun assertNoSecrets(message: String) {
        assertFalse(message.contains(password))
        assertFalse(message.contains(username))
        assertFalse(message.contains("Basic "))
    }

    @Test
    fun `test connection sends authenticated OPTIONS to normalized base url`(): Unit = runBlocking {
        server.enqueue(MockResponse().setResponseCode(200))

        client.testConnectionTo(endpoint())

        val request = server.takeRequest(1, TimeUnit.SECONDS)
        assertNotNull(request)
        assertEquals("OPTIONS", request!!.method)
        assertEquals("/dav/", request.path)
        assertEquals(expectedAuth(), request.getHeader("Authorization"))
        assertEquals("application/json", request.getHeader("Accept"))
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `test connection falls back to PROPFIND depth zero on 405 and 501`(): Unit = runBlocking {
        server.enqueue(MockResponse().setResponseCode(405))
        server.enqueue(MockResponse().setResponseCode(207))
        client.testConnectionTo(endpoint())

        server.enqueue(MockResponse().setResponseCode(501))
        server.enqueue(MockResponse().setResponseCode(200))
        client.testConnectionTo(endpoint())

        val first = server.takeRequest(1, TimeUnit.SECONDS)!!
        val second = server.takeRequest(1, TimeUnit.SECONDS)!!
        val third = server.takeRequest(1, TimeUnit.SECONDS)!!
        val fourth = server.takeRequest(1, TimeUnit.SECONDS)!!
        assertEquals("OPTIONS", first.method)
        assertEquals("PROPFIND", second.method)
        assertEquals("/dav/", second.path)
        assertEquals("0", second.getHeader("Depth"))
        assertEquals(expectedAuth(), second.getHeader("Authorization"))
        assertEquals("application/json", second.getHeader("Accept"))
        assertEquals("OPTIONS", third.method)
        assertEquals("PROPFIND", fourth.method)
        assertEquals("0", fourth.getHeader("Depth"))
        assertEquals(4, server.requestCount)
    }

    @Test
    fun `test connection maps auth, permission, redirect and server errors without MKCOL`(): Unit = runBlocking {
        val cases = listOf(
            401 to "认证",
            403 to "权限",
            500 to "服务器",
            302 to "重定向",
        )
        for ((code, expected) in cases) {
            val response = MockResponse().setResponseCode(code)
            if (code == 302) response.setHeader("Location", "https://evil.example.com/")
            server.enqueue(response)
            val error = expectSyncFailure { client.testConnectionTo(endpoint()) }
            assertTrue("code $code message=${error.message}", error.message.orEmpty().contains(expected))
            assertNoSecrets(error.message.orEmpty())
        }
        assertEquals(4, server.requestCount)
        repeat(4) {
            val request = server.takeRequest(1, TimeUnit.SECONDS)!!
            assertEquals("OPTIONS", request.method)
        }
    }

    @Test
    fun `public methods validate HTTPS before making any network call`(): Unit = runBlocking {
        val httpConfig = WebDavConfig(
            serverUrl = "http://127.0.0.1:${server.port}/dav/",
            username = username,
            password = password,
        )
        val testError = expectSyncFailure { client.testConnection(httpConfig) }
        assertTrue(testError.message.orEmpty().contains("HTTPS"))
        val getError = expectSyncFailure { client.get(httpConfig) }
        assertTrue(getError.message.orEmpty().contains("HTTPS"))
        val putError = expectSyncFailure { client.put(httpConfig, "{}".toByteArray()) }
        assertTrue(putError.message.orEmpty().contains("HTTPS"))
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `public methods reject unsafe urls and blank credentials before network`(): Unit = runBlocking {
        val invalidConfigs = listOf(
            WebDavConfig("http://127.0.0.1:${server.port}/dav/", username, password),
            WebDavConfig("https://dav.example.com/da\u0001ta/", username, password),
            WebDavConfig("https://dav.example.com/da\nta/", username, password),
            WebDavConfig("https://dav.example.com/da\tta/", username, password),
            WebDavConfig("https://dav.example.com\\dav/", username, password),
            WebDavConfig("https://dav.example.com/dav/", "   ", password),
            WebDavConfig("https://dav.example.com/dav/", username, ""),
        )
        for (config in invalidConfigs) {
            val testError = expectSyncFailure { client.testConnection(config) }
            assertTrue(testError.message.orEmpty().isNotBlank())
            assertNoSecrets(testError.message.orEmpty())
            val getError = expectSyncFailure { client.get(config) }
            assertTrue(getError.message.orEmpty().isNotBlank())
            val putError = expectSyncFailure { client.put(config, "{}".toByteArray()) }
            assertTrue(putError.message.orEmpty().isNotBlank())
        }
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `GET percent-encodes remote dir and file name and returns bytes`(): Unit = runBlocking {
        val body = """{"hello":"同步"}""".toByteArray(Charsets.UTF_8)
        server.enqueue(MockResponse().setResponseCode(200).setBody(String(body, Charsets.UTF_8)))

        val result = client.getFrom(endpoint())

        assertTrue(body.contentEquals(result))
        val request = server.takeRequest(1, TimeUnit.SECONDS)!!
        assertEquals("GET", request.method)
        assertEquals(
            "/dav/%E6%88%91%E7%9A%84%20%E7%9B%AE%E5%BD%95/%E5%AD%90%E7%9B%AE%E5%BD%95/%E5%90%8C%E6%AD%A5%20%E6%96%87%E4%BB%B6.json",
            request.path,
        )
        assertEquals(expectedAuth(), request.getHeader("Authorization"))
        assertEquals("application/json", request.getHeader("Accept"))
    }

    @Test
    fun `existing encoded server path prefix is preserved without double encoding`(): Unit = runBlocking {
        server.enqueue(MockResponse().setResponseCode(200).setBody("{}"))
        val encodedEndpoint = WebDavEndpoint.forTest(
            baseUrl = server.url("/remote.php/dav/files/user%20name/"),
            username = username,
            password = password,
            remoteDir = "同步 目录",
            fileName = "sync.json",
        )

        client.getFrom(encodedEndpoint)

        val request = server.takeRequest(1, TimeUnit.SECONDS)!!
        assertEquals(
            "/remote.php/dav/files/user%20name/%E5%90%8C%E6%AD%A5%20%E7%9B%AE%E5%BD%95/sync.json",
            request.path,
        )
    }

    @Test
    fun `GET returns null on 404 and maps other failures`(): Unit = runBlocking {
        server.enqueue(MockResponse().setResponseCode(404))
        assertNull(client.getFrom(endpoint()))

        val cases = listOf(
            401 to "认证",
            403 to "权限",
            500 to "服务器",
            418 to "请求失败",
        )
        for ((code, expected) in cases) {
            server.enqueue(MockResponse().setResponseCode(code).setBody("error body"))
            val error = expectSyncFailure { client.getFrom(endpoint()) }
            assertTrue("code $code message=${error.message}", error.message.orEmpty().contains(expected))
            assertNoSecrets(error.message.orEmpty())
            assertFalse(error.message.orEmpty().contains("error body"))
        }
    }

    @Test
    fun `GET redirect is rejected without following or forwarding credentials`(): Unit = runBlocking {
        server.enqueue(
            MockResponse()
                .setResponseCode(302)
                .setHeader("Location", "https://evil.example.com/steal"),
        )
        val error = expectSyncFailure { client.getFrom(endpoint()) }
        assertTrue(error.message.orEmpty().contains("重定向"))
        assertTrue(error.message.orEmpty().contains("地址"))
        assertNoSecrets(error.message.orEmpty())
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `GET rejects oversize content-length and chunked bodies`(): Unit = runBlocking {
        val tinyClient = WebDavClient(httpClient, maxBytes = 5)
        server.enqueue(MockResponse().setResponseCode(200).setBody("123456"))
        val lengthError = expectSyncFailure { tinyClient.getFrom(endpoint()) }
        assertTrue(lengthError.message.orEmpty().contains("过大"))
        assertTrue(lengthError.message.orEmpty().contains("32 MiB"))

        server.enqueue(MockResponse().setResponseCode(200).setChunkedBody("123456789", 3))
        val chunkedError = expectSyncFailure { tinyClient.getFrom(endpoint()) }
        assertTrue(chunkedError.message.orEmpty().contains("过大"))
    }

    @Test
    fun `PUT creates remote dir recursively and sends protocol headers and body`(): Unit = runBlocking {
        server.enqueue(MockResponse().setResponseCode(201))
        server.enqueue(MockResponse().setResponseCode(405))
        server.enqueue(MockResponse().setResponseCode(201))
        val payload = """{"format":"baimiao-sync"}""".toByteArray(Charsets.UTF_8)

        client.putTo(endpoint(remoteDir = "Baimiao/Sub", fileName = "baimiao-sync.json"), payload)

        val first = server.takeRequest(1, TimeUnit.SECONDS)!!
        val second = server.takeRequest(1, TimeUnit.SECONDS)!!
        val third = server.takeRequest(1, TimeUnit.SECONDS)!!
        assertEquals("MKCOL", first.method)
        assertEquals("/dav/Baimiao", first.path)
        assertEquals(expectedAuth(), first.getHeader("Authorization"))
        assertEquals("MKCOL", second.method)
        assertEquals("/dav/Baimiao/Sub", second.path)
        assertEquals("PUT", third.method)
        assertEquals("/dav/Baimiao/Sub/baimiao-sync.json", third.path)
        assertEquals("application/json; charset=utf-8", third.getHeader("Content-Type"))
        assertEquals("application/json", third.getHeader("Accept"))
        assertEquals(expectedAuth(), third.getHeader("Authorization"))
        assertEquals(String(payload, Charsets.UTF_8), third.body.readUtf8())
        assertNull(third.getHeader("If-Match"))
        assertNull(third.getHeader("If-None-Match"))
        assertNull(third.getHeader("ETag"))
        assertNull(third.getHeader("If-Modified-Since"))
        assertEquals(3, server.requestCount)
    }

    @Test
    fun `PUT accepts 200, 201 and 204 and skips MKCOL for root remote dir`(): Unit = runBlocking {
        for (code in listOf(200, 201, 204)) {
            server.enqueue(MockResponse().setResponseCode(code))
            client.putTo(endpoint(remoteDir = "", fileName = "sync.json"), "{}".toByteArray())
            val request = server.takeRequest(1, TimeUnit.SECONDS)!!
            assertEquals("PUT", request.method)
            assertEquals("/dav/sync.json", request.path)
        }
        assertEquals(3, server.requestCount)
    }

    @Test
    fun `MKCOL 409 recursively creates missing parent and retries current level`(): Unit = runBlocking {
        server.enqueue(MockResponse().setResponseCode(201)) // MKCOL /dav/A
        server.enqueue(MockResponse().setResponseCode(409)) // MKCOL /dav/A/B -> parent missing
        server.enqueue(MockResponse().setResponseCode(405)) // recursive MKCOL /dav/A (exists)
        server.enqueue(MockResponse().setResponseCode(201)) // retry MKCOL /dav/A/B
        server.enqueue(MockResponse().setResponseCode(200)) // PUT

        client.putTo(endpoint(remoteDir = "A/B", fileName = "sync.json"), "{}".toByteArray())

        val requests = (0 until 5).map { server.takeRequest(1, TimeUnit.SECONDS)!! }
        assertEquals(
            listOf("MKCOL", "MKCOL", "MKCOL", "MKCOL", "PUT"),
            requests.map { it.method },
        )
        assertEquals(
            listOf(
                "/dav/A",
                "/dav/A/B",
                "/dav/A",
                "/dav/A/B",
                "/dav/A/B/sync.json",
            ),
            requests.map { it.path },
        )
    }

    @Test
    fun `MKCOL 401 and 403 and PUT failures map to readable errors`(): Unit = runBlocking {
        server.enqueue(MockResponse().setResponseCode(401))
        val authError = expectSyncFailure {
            client.putTo(endpoint(remoteDir = "Baimiao", fileName = "sync.json"), "{}".toByteArray())
        }
        assertTrue(authError.message.orEmpty().contains("认证"))
        assertNoSecrets(authError.message.orEmpty())

        server.enqueue(MockResponse().setResponseCode(403))
        val permissionError = expectSyncFailure {
            client.putTo(endpoint(remoteDir = "Baimiao", fileName = "sync.json"), "{}".toByteArray())
        }
        assertTrue(permissionError.message.orEmpty().contains("权限"))

        server.enqueue(MockResponse().setResponseCode(500))
        val putError = expectSyncFailure {
            client.putTo(endpoint(remoteDir = "", fileName = "sync.json"), "{}".toByteArray())
        }
        assertTrue(putError.message.orEmpty().contains("服务器"))
        assertEquals(3, server.requestCount)
    }

    @Test
    fun `MKCOL redirect is rejected without PUT`(): Unit = runBlocking {
        server.enqueue(
            MockResponse()
                .setResponseCode(302)
                .setHeader("Location", "https://evil.example.com/"),
        )
        val error = expectSyncFailure {
            client.putTo(endpoint(remoteDir = "Baimiao", fileName = "sync.json"), "{}".toByteArray())
        }
        assertTrue(error.message.orEmpty().contains("重定向"))
        assertEquals(1, server.requestCount)
        assertEquals("MKCOL", server.takeRequest(1, TimeUnit.SECONDS)!!.method)
    }

    @Test
    fun `PUT rejects oversize payload before network`(): Unit = runBlocking {
        val tinyClient = WebDavClient(httpClient, maxBytes = 5)
        val error = expectSyncFailure {
            tinyClient.putTo(endpoint(remoteDir = "", fileName = "sync.json"), "123456".toByteArray())
        }
        assertTrue(error.message.orEmpty().contains("过大"))
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `read timeout maps to readable timeout error`(): Unit = runBlocking {
        val slowClient = WebDavClient(
            OkHttpClient.Builder()
                .connectTimeout(500, TimeUnit.MILLISECONDS)
                .readTimeout(200, TimeUnit.MILLISECONDS)
                .writeTimeout(500, TimeUnit.MILLISECONDS)
                .build(),
        )
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        val error = expectSyncFailure {
            slowClient.getFrom(endpoint(remoteDir = "", fileName = "sync.json"))
        }
        assertTrue(error.message.orEmpty().contains("超时"))
    }

    @Test
    fun `cancelling coroutine cancels the in-flight OkHttp call`(): Unit = runBlocking {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        val job = launch(Dispatchers.IO) {
            runCatching { client.getFrom(endpoint(remoteDir = "", fileName = "sync.json")) }
        }
        assertNotNull(server.takeRequest(2, TimeUnit.SECONDS))
        assertTrue(job.isActive)
        job.cancelAndJoin()
        assertFalse(job.isActive)
    }

    @Test
    fun `cancellation during throttled GET body read closes call promptly`(): Unit = runBlocking {
        val slowClient = WebDavClient(
            OkHttpClient.Builder()
                .connectTimeout(2, TimeUnit.SECONDS)
                .readTimeout(5, TimeUnit.SECONDS)
                .writeTimeout(2, TimeUnit.SECONDS)
                .build(),
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("0123456789abcdefghij")
                .throttleBody(1, 1, TimeUnit.SECONDS),
        )
        val job = launch(Dispatchers.IO) {
            runCatching { slowClient.getFrom(endpoint(remoteDir = "", fileName = "slow.json")) }
        }
        assertNotNull(server.takeRequest(2, TimeUnit.SECONDS))
        // Let response headers arrive so the coroutine is blocked reading the throttled body.
        delay(400)
        assertTrue(job.isActive)
        val startedAt = System.nanoTime()
        job.cancelAndJoin()
        val elapsedMillis = (System.nanoTime() - startedAt) / 1_000_000
        assertFalse(job.isActive)
        assertTrue(
            "Cancellation should abort stalled body read, took ${elapsedMillis}ms",
            elapsedMillis < 1_500,
        )
    }
}
