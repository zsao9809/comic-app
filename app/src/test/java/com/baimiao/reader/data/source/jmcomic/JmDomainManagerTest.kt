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

    @Test
    fun `image candidates are ordered by failure count`() {
        val manager = manager()
        val first = manager.imageCandidatesByHealth().first()
        manager.markFailure(first)
        val ordered = manager.imageCandidatesByHealth()
        assertEquals(JmConstants.IMAGE_DOMAINS.size, ordered.size)
        assertEquals(JmConstants.IMAGE_DOMAINS[1], ordered.first())
        assertEquals(first, ordered.last())

        manager.markSuccess(first)
        assertEquals(first, manager.imageCandidatesByHealth().first())
    }

    @Test
    fun `image attempts start with the url host and stay unique`() {
        val manager = manager()
        val original = JmConstants.IMAGE_DOMAINS.last()
        val hosts = manager.imageHostsFor("https://$original/media/photos/350234/00001.webp")
        assertEquals(original, hosts.first())
        assertEquals(JmConstants.MAX_IMAGE_ATTEMPTS, hosts.size)
        assertEquals(hosts.distinct().size, hosts.size)
    }

    @Test
    fun `slow hosts fall behind unmeasured ones`() {
        val manager = manager()
        val first = JmConstants.IMAGE_DOMAINS.first()
        manager.recordLatency(first, 2_000L)
        val ordered = manager.imageCandidatesByHealth()
        assertEquals(JmConstants.IMAGE_DOMAINS[1], ordered.first())
        assertTrue(ordered.indexOf(first) > 0)
    }

    @Test
    fun `failures expire after the window`() {
        var now = 1_000_000L
        val manager = JmDomainManager(client = OkHttpClient(), clock = { now })
        val first = JmConstants.IMAGE_DOMAINS.first()
        manager.markFailure(first)
        assertEquals(JmConstants.IMAGE_DOMAINS[1], manager.imageCandidatesByHealth().first())
        now += JmConstants.FAILURE_WINDOW_MS + 1
        assertEquals(first, manager.imageCandidatesByHealth().first())
    }

    @Test
    fun `reset restores the built-in image hosts`() {
        val manager = manager()
        manager.registerImageDomain("https://img.example.com/")
        assertEquals("img.example.com", manager.nextImageDomain())
        manager.resetImageHealth()
        assertEquals(JmConstants.IMAGE_DOMAINS.first(), manager.nextImageDomain())
    }
}
