package com.baimiao.reader.data.source.jmcomic

import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class JmDomainManagerTest {

    private fun manager() = JmDomainManager(client = OkHttpClient())

    @Test
    fun `seeded hosts are returned first`() {
        assertEquals(JmConstants.API_DOMAINS.first(), manager().nextApiDomain())
        assertEquals(JmConstants.IMAGE_DOMAINS.first(), manager().nextImageDomain())
    }

    @Test
    fun `failed hosts move behind healthy ones`() {
        val manager = manager()
        val first = manager.nextApiDomain()
        manager.markFailure(first)
        assertEquals(JmConstants.API_DOMAINS[1], manager.nextApiDomain())
        manager.markSuccess(first)
        assertEquals(first, manager.nextApiDomain())
    }

    @Test
    fun `discovered hosts are reused and normalised`() {
        val manager = manager()
        manager.registerApiDomain("https://new.example.com/album/1")
        assertEquals("new.example.com", manager.nextApiDomain())
        assertTrue(manager.apiCandidates().contains("new.example.com"))

        manager.registerImageDomain("https://img.example.com/")
        assertEquals("img.example.com", manager.nextImageDomain())
        assertTrue(manager.imageCandidates().contains("img.example.com"))
    }
}
