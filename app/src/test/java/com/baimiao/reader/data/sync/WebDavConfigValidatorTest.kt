package com.baimiao.reader.data.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class WebDavConfigValidatorTest {
    private fun base(serverUrl: String = "https://dav.example.com/dav/") = WebDavConfig(
        serverUrl = serverUrl,
        username = "alice",
        password = "s3cret-password",
    )

    @Test
    fun `normalizes https server url and preserves path prefix`() {
        val normalized = WebDavConfigValidator.validateAndNormalize(
            base("  https://dav.example.com/remote.php/dav/files/alice  "),
        )
        assertEquals("https://dav.example.com/remote.php/dav/files/alice/", normalized.serverUrl)
        assertEquals("alice", normalized.username)
        assertEquals("s3cret-password", normalized.password)
        assertEquals("Baimiao", normalized.remoteDir)
        assertEquals("baimiao-sync.json", normalized.fileName)

        assertEquals(
            "https://dav.example.com/dav/",
            WebDavConfigValidator.validateAndNormalize(base("https://dav.example.com/dav/")).serverUrl,
        )
        assertEquals(
            "https://dav.example.com/",
            WebDavConfigValidator.validateAndNormalize(base("https://dav.example.com")).serverUrl,
        )
        assertEquals(
            "https://dav.example.com:8443/a%20b/c/",
            WebDavConfigValidator.validateAndNormalize(base("https://dav.example.com:8443/a%20b/c")).serverUrl,
        )
    }

    @Test
    fun `rejects non-https urls, query, fragment and userinfo without leaking credentials`() {
        val badUrls = listOf(
            "",
            "   ",
            "http://dav.example.com/dav/",
            "HTTP://dav.example.com/dav/",
            "ftp://dav.example.com/dav/",
            "dav.example.com/dav/",
            "https://",
            "https:///dav/",
            "https://dav.example.com/dav?token=1",
            "https://dav.example.com/dav?",
            "https://dav.example.com/dav#frag",
            "https://dav.example.com/dav#",
            "https://alice:TOP_SECRET@dav.example.com/dav/",
            "https://alice@dav.example.com/dav/",
            "https://@dav.example.com/dav/",
            "not a url",
        )
        badUrls.forEach { url ->
            val error = assertThrows(SyncException::class.java) {
                WebDavConfigValidator.validateAndNormalize(base(url))
            }
            val message = error.message.orEmpty()
            assertTrue("blank message for $url", message.isNotBlank())
            assertFalse("leaked secret for $url", message.contains("TOP_SECRET"))
            assertFalse("leaked username for $url", message.contains("alice"))
        }
    }

    @Test
    fun `rejects ISO control characters and backslashes anywhere in server url`() {
        val badUrls = listOf(
            "https://host/da\u0001ta/",
            "https://host/da\nta/",
            "https://host/da\tta/",
            "https://host/da\rta/",
            "https://host/da\u007fta/",
            "https://host/da\u0085ta/",
            "\nhttps://host/dav/",
            "https://host/dav/\t",
            "https://host\\dav/",
            "https://host/da\\ta/",
            "https://host\\@evil.example/dav/",
        )
        badUrls.forEach { url ->
            val error = assertThrows(SyncException::class.java) {
                WebDavConfigValidator.validateAndNormalize(base(url))
            }
            assertTrue("blank message for ${url.replace("\u0001", "\\u0001")}", error.message.orEmpty().isNotBlank())
            assertFalse(error.message.orEmpty().contains("s3cret-password"))
            assertFalse(error.message.orEmpty().contains("alice"))
        }
        // Ordinary space padding is not an ISO control character and is still trimmed.
        assertEquals(
            "https://host/dav/",
            WebDavConfigValidator.validateAndNormalize(base("  https://host/dav/  ")).serverUrl,
        )
    }

    @Test
    fun `trims username and requires non-empty credentials without trimming password`() {
        val normalized = WebDavConfigValidator.validateAndNormalize(
            base().copy(username = "  alice  ", password = "  spaced password  "),
        )
        assertEquals("alice", normalized.username)
        assertEquals("  spaced password  ", normalized.password)

        val spacesOnlyPassword = WebDavConfigValidator.validateAndNormalize(
            base().copy(password = "   "),
        )
        assertEquals("   ", spacesOnlyPassword.password)

        for (badUsername in listOf("", "   ", "\t", "\n")) {
            val error = assertThrows(SyncException::class.java) {
                WebDavConfigValidator.validateAndNormalize(base().copy(username = badUsername))
            }
            assertTrue(error.message.orEmpty().isNotBlank())
            assertFalse(error.message.orEmpty().contains("s3cret-password"))
        }

        val emptyPasswordError = assertThrows(SyncException::class.java) {
            WebDavConfigValidator.validateAndNormalize(base().copy(password = ""))
        }
        assertEquals("请填写 WebDAV 密码", emptyPasswordError.message)
    }

    @Test
    fun `normalizes remoteDir and rejects illegal segments`() {
        fun remoteDir(value: String) =
            WebDavConfigValidator.validateAndNormalize(base().copy(remoteDir = value)).remoteDir

        assertEquals("Baimiao", remoteDir(" Baimiao "))
        assertEquals("Baimiao", remoteDir("/Baimiao/"))
        assertEquals("同步/子目录", remoteDir(" /同步/子目录/ "))
        assertEquals("dir with space", remoteDir("dir with space"))
        assertEquals("", remoteDir(""))
        assertEquals("", remoteDir("   "))
        assertEquals("", remoteDir("/"))
        assertEquals("", remoteDir("///"))

        val badDirs = listOf(
            "a//b",
            ".",
            "..",
            "./a",
            "a/./b",
            "a/../b",
            "a/..",
            "a\\b",
            "bad\u0001dir",
            "bad\u007fdir",
            "bad\ndir",
            "\tBaimiao",
            "Baimiao\t",
            "Baimiao\r",
        )
        badDirs.forEach { dir ->
            assertThrows(SyncException::class.java) {
                WebDavConfigValidator.validateAndNormalize(base().copy(remoteDir = dir))
            }
        }
        // Outer slashes are stripped, so "a/" is simply "a".
        assertEquals("a", remoteDir("a/"))
        assertEquals("a", remoteDir("/a"))
    }

    @Test
    fun `file name validation rejects empty, dots, separators and control characters`() {
        fun fileName(value: String) =
            WebDavConfigValidator.validateAndNormalize(base().copy(fileName = value)).fileName

        assertEquals("baimiao-sync.json", fileName("baimiao-sync.json"))
        assertEquals("同步 文件.json", fileName("同步 文件.json"))
        assertEquals("my.backup.v1.json", fileName("my.backup.v1.json"))

        val badNames = listOf(
            "",
            "   ",
            ".",
            "..",
            "a..b",
            "..hidden",
            "dir/file.json",
            "dir\\file.json",
            "bad\u0000name.json",
            "bad\nname.json",
            "bad\u007fname.json",
        )
        badNames.forEach { name ->
            val error = assertThrows(SyncException::class.java) {
                WebDavConfigValidator.validateAndNormalize(base().copy(fileName = name))
            }
            assertTrue(error.message.orEmpty().isNotBlank())
        }
    }
}
