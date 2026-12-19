package com.baimiao.reader.data.source.jmcomic

import com.baimiao.reader.core.model.SourceEndpointKind
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class JmcomicSourceEndpointsTest {

    private fun sourceWithBlockedNetwork(): Pair<JmcomicSource, JmDomainManager> {
        val client = OkHttpClient.Builder()
            .addInterceptor { throw AssertionError("speedTestEndpoints must not touch the network") }
            .build()
        val domains = JmDomainManager(client = client)
        domains.registerApiDomain("api-primary.example")
        domains.registerImageDomain("img-primary.example")
        val source = JmcomicSource(
            api = JmApi(client = client, domains = domains, backgroundScope = null),
            domains = domains,
        )
        return source to domains
    }

    @Test
    fun `endpoints expose api backup domain and image hosts without network`() {
        val (source, domains) = sourceWithBlockedNetwork()

        val endpoints = source.speedTestEndpoints()

        assertEquals(endpoints.size, endpoints.map { it.id }.toSet().size)
        assertTrue(endpoints.all { it.id.isNotBlank() })

        val apiCandidates = domains.apiCandidates()
        val apiEndpoints = endpoints.filter {
            it.kind == SourceEndpointKind.API || it.kind == SourceEndpointKind.BACKUP
        }
        assertEquals(apiCandidates.size, apiEndpoints.size)
        assertEquals(SourceEndpointKind.API, apiEndpoints.first().kind)
        assertEquals("https://api-primary.example/setting", apiEndpoints.first().url)
        assertTrue(apiEndpoints.drop(1).all { it.kind == SourceEndpointKind.BACKUP })
        assertEquals(
            apiCandidates.drop(1).map { "https://$it/setting" },
            apiEndpoints.drop(1).map { it.url },
        )
        apiEndpoints.forEach { endpoint ->
            val headers = endpoint.headers
            assertEquals(JmConstants.USER_AGENT, headers["user-agent"])
            assertEquals("*/*", headers["accept"])
            val token = headers.getValue("token")
            val tokenParam = headers.getValue("tokenparam")
            val timestamp = tokenParam.substringBefore(',')
            assertTrue(timestamp.toLongOrNull() != null)
            assertEquals("$timestamp,${JmConstants.APP_VERSION}", tokenParam)
            assertEquals(JmCrypto.md5Hex(timestamp + JmConstants.TOKEN_SECRET), token)
        }

        val domainEndpoints = endpoints.filter { it.kind == SourceEndpointKind.DOMAIN }
        assertEquals(JmConstants.DOMAIN_SERVER_URLS, domainEndpoints.map { it.url })

        val imageEndpoints = endpoints.filter { it.kind == SourceEndpointKind.IMAGE }
        assertEquals(
            domains.imageCandidates().map { "https://$it/" },
            imageEndpoints.map { it.url },
        )
        assertEquals("https://img-primary.example/", imageEndpoints.first().url)
        imageEndpoints.forEach { endpoint ->
            val headers = endpoint.headers
            assertEquals(JmConstants.USER_AGENT, headers["user-agent"])
            assertEquals(JmConstants.X_REQUESTED_WITH, headers["x-requested-with"])
            assertEquals(JmConstants.DEFAULT_REFERER, headers["referer"])
            assertEquals("image/*,*/*;q=0.8", headers["accept"])
        }
    }
}
