package com.baimiao.reader.data.source.jmcomic

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class JmQueryTest {

    @Test
    fun `extracts ids from pasted album and photo links`() {
        assertEquals("350234", JmQuery.parseLinkedAlbumId("https://18comic.vip/album/350234/"))
        assertEquals("412038", JmQuery.parseLinkedAlbumId("https://18comic.vip/photo/412038?foo=bar"))
        assertEquals("412038", JmQuery.parseLinkedAlbumId("https://example.com/album/?id=412038"))
    }

    @Test
    fun `plain text and bare ids are not treated as links`() {
        assertNull(JmQuery.parseLinkedAlbumId("350234"))
        assertNull(JmQuery.parseLinkedAlbumId("JM350234"))
        assertNull(JmQuery.parseLinkedAlbumId("中文"))
        assertNull(JmQuery.parseLinkedAlbumId(""))
    }

    @Test
    fun `reads redirect aid from search responses`() {
        val json = Json.parseToJsonElement(
            """{"total":1,"redirect_aid":"350234","content":[]}""",
        ).jsonObject
        assertEquals("350234", JmQuery.redirectAlbumId(json))
    }

    @Test
    fun `blank redirect aid is ignored`() {
        val json = Json.parseToJsonElement(
            """{"total":0,"redirect_aid":"","content":[]}""",
        ).jsonObject
        assertNull(JmQuery.redirectAlbumId(json))
    }
}
