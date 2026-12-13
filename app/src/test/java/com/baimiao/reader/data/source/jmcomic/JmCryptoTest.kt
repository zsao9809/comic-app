package com.baimiao.reader.data.source.jmcomic

import org.junit.Assert.assertEquals
import org.junit.Test

class JmCryptoTest {

    @Test
    fun `md5Hex matches known digest`() {
        assertEquals("5d41402abc4b2a76b9719d911017c592", JmCrypto.md5Hex("hello"))
    }

    @Test
    fun `token matches the official signature format`() {
        val (token, tokenParam) = JmCrypto.token(1_700_000_000L)
        assertEquals("880c64833265ad47a928afcf1b1220f5", token)
        assertEquals("1700000000,2.1.15", tokenParam)
    }

    @Test
    fun `decryptApiData restores the encrypted payload`() {
        val encoded = "scuxrwOTe1inTfFbATJGQMEw+l7IkKX0lit6earcnrg="
        assertEquals("""{"msg":"ok","n":1}""", JmCrypto.decryptApiData(encoded, 1_700_000_000L))
    }

    @Test
    fun `decryptDomainList uses the domain secret`() {
        val encoded = "yhCVFmPBC060KXi2AcLHYeJqmNqory5pVWAl70vLK6vQW5RvYzsEugLFpEFRYUX+"
        assertEquals(
            """{"Server":["a.example.com","b.example.com"]}""",
            JmCrypto.decryptDomainList(encoded),
        )
    }
}
