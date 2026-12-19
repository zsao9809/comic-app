package com.baimiao.reader.data.sync

import android.content.Context
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.util.Base64
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WebDavConfigStoreTest {
    private class FakeSecretCipher : SecretCipher {
        var failEncrypt = false
        var failDecrypt = false
        var encryptCalls = 0
        var decryptCalls = 0

        override fun encrypt(plaintext: String): EncryptedSecret {
            encryptCalls++
            if (failEncrypt) throw IllegalStateException("keystore unavailable")
            val bytes = plaintext.toByteArray(Charsets.UTF_8)
            val transformed = ByteArray(bytes.size) { index -> (bytes[index].toInt() xor 0x5A).toByte() }
            return EncryptedSecret(
                ciphertextBase64 = Base64.getEncoder().encodeToString(transformed),
                ivBase64 = Base64.getEncoder().encodeToString("iv-0123456789".toByteArray()),
            )
        }

        override fun decrypt(ciphertextBase64: String, ivBase64: String): String {
            decryptCalls++
            if (failDecrypt) throw IllegalStateException("keystore unavailable")
            val transformed = Base64.getDecoder().decode(ciphertextBase64)
            val bytes = ByteArray(transformed.size) { index -> (transformed[index].toInt() xor 0x5A).toByte() }
            return String(bytes, Charsets.UTF_8)
        }
    }

    private lateinit var context: Context
    private lateinit var prefs: SharedPreferences
    private lateinit var cipher: FakeSecretCipher
    private lateinit var store: WebDavConfigStore
    private val password = "s3cr3t-密码!"

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        prefs = context.getSharedPreferences(WebDavConfigStore.PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        cipher = FakeSecretCipher()
        store = WebDavConfigStore(context, cipher)
    }

    @Test
    fun `load returns null before any config is saved`(): Unit = runBlocking {
        assertNull(store.load())
    }

    @Test
    fun `save normalizes config and encrypts password in dedicated prefs`(): Unit = runBlocking {
        val input = WebDavConfig(
            serverUrl = "  https://dav.example.com/remote.php/dav/files/alice  ",
            username = "alice",
            password = password,
            remoteDir = " /Sync/Backup/ ",
            fileName = "my-sync.json",
        )
        val expected = WebDavConfig(
            serverUrl = "https://dav.example.com/remote.php/dav/files/alice/",
            username = "alice",
            password = password,
            remoteDir = "Sync/Backup",
            fileName = "my-sync.json",
        )

        val saved = store.save(input)

        assertEquals(expected, saved)
        assertEquals(expected, store.load())
        assertEquals(1, cipher.encryptCalls)
        val values = prefs.all
        assertEquals(expected.serverUrl, values[WebDavConfigStore.KEY_SERVER_URL])
        assertEquals("alice", values[WebDavConfigStore.KEY_USERNAME])
        assertEquals("Sync/Backup", values[WebDavConfigStore.KEY_REMOTE_DIR])
        assertEquals("my-sync.json", values[WebDavConfigStore.KEY_FILE_NAME])
        val ciphertext = values[WebDavConfigStore.KEY_PASSWORD_CIPHERTEXT] as String
        val iv = values[WebDavConfigStore.KEY_PASSWORD_IV] as String
        assertTrue(ciphertext.isNotBlank())
        assertTrue(iv.isNotBlank())
        assertNotEquals(password, ciphertext)
        assertFalse(ciphertext.contains("s3cr3t"))
        assertFalse(ciphertext.contains("密码"))
        assertFalse(values.values.any { it.toString().contains("s3cr3t") })

        val prefsFile = File(
            context.applicationInfo.dataDir,
            "shared_prefs/${WebDavConfigStore.PREFS_NAME}.xml",
        )
        if (prefsFile.exists()) {
            assertFalse(prefsFile.readText(Charsets.UTF_8).contains("s3cr3t"))
        }
    }

    @Test
    fun `save applies defaults for remote dir and file name`(): Unit = runBlocking {
        val saved = store.save(
            WebDavConfig(
                serverUrl = "https://dav.example.com",
                username = "bob",
                password = "pw",
            ),
        )
        assertEquals("https://dav.example.com/", saved.serverUrl)
        assertEquals("Baimiao", saved.remoteDir)
        assertEquals("baimiao-sync.json", saved.fileName)
        assertEquals(saved, store.load())
    }

    @Test
    fun `save updates password when provided and keeps stored password when omitted`(): Unit = runBlocking {
        val base = WebDavConfig(
            serverUrl = "https://dav.example.com/dav/",
            username = "alice",
            password = "first-password",
        )
        store.save(base)
        val firstCiphertext = prefs.getString(WebDavConfigStore.KEY_PASSWORD_CIPHERTEXT, null)

        val edited = store.save(base.copy(password = "", remoteDir = "Other"))
        assertEquals("first-password", edited.password)
        assertEquals("Other", edited.remoteDir)
        assertEquals(edited, store.load())
        assertEquals(1, cipher.encryptCalls)
        assertEquals(firstCiphertext, prefs.getString(WebDavConfigStore.KEY_PASSWORD_CIPHERTEXT, null))

        val updated = store.save(base.copy(password = "second-password"))
        assertEquals("second-password", updated.password)
        assertEquals("second-password", store.load()!!.password)
        assertEquals(2, cipher.encryptCalls)
        assertNotEquals(firstCiphertext, prefs.getString(WebDavConfigStore.KEY_PASSWORD_CIPHERTEXT, null))
    }

    @Test
    fun `invalid config is rejected without persisting or encrypting`(): Unit = runBlocking {
        val httpError = assertThrows(SyncException::class.java) {
            runBlocking {
                store.save(
                    WebDavConfig(
                        serverUrl = "http://dav.example.com/dav/",
                        username = "alice",
                        password = password,
                    ),
                )
            }
        }
        assertTrue(httpError.message.orEmpty().contains("HTTPS"))
        assertFalse(httpError.message.orEmpty().contains(password))
        assertTrue(prefs.all.isEmpty())
        assertEquals(0, cipher.encryptCalls)

        assertThrows(SyncException::class.java) {
            runBlocking {
                store.save(
                    WebDavConfig(
                        serverUrl = "https://dav.example.com/",
                        username = "alice",
                        password = password,
                        remoteDir = "../escape",
                    ),
                )
            }
        }
        assertTrue(prefs.all.isEmpty())
        assertEquals(0, cipher.encryptCalls)
    }

    @Test
    fun `encrypt failure aborts save and does not persist password`(): Unit = runBlocking {
        cipher.failEncrypt = true
        val error = assertThrows(SyncException::class.java) {
            runBlocking {
                store.save(
                    WebDavConfig(
                        serverUrl = "https://dav.example.com/",
                        username = "alice",
                        password = password,
                    ),
                )
            }
        }
        assertTrue(error.message.orEmpty().isNotBlank())
        assertFalse(error.message.orEmpty().contains(password))
        assertTrue(prefs.all.isEmpty())
    }

    @Test
    fun `corrupt or undecryptable password raises readable error without leaking password`(): Unit = runBlocking {
        val config = WebDavConfig(
            serverUrl = "https://dav.example.com/dav/",
            username = "alice",
            password = password,
        )
        store.save(config)

        cipher.failDecrypt = true
        val decryptError = assertThrows(SyncException::class.java) {
            runBlocking { store.load() }
        }
        assertTrue(decryptError.message.orEmpty().isNotBlank())
        assertFalse(decryptError.message.orEmpty().contains(password))
        assertFalse(decryptError.message.orEmpty().contains("Authorization"))
        cipher.failDecrypt = false

        prefs.edit()
            .putString(WebDavConfigStore.KEY_PASSWORD_CIPHERTEXT, "!!!not-base64!!!")
            .commit()
        val base64Error = assertThrows(SyncException::class.java) {
            runBlocking { store.load() }
        }
        assertFalse(base64Error.message.orEmpty().contains(password))

        // Saving with empty password while stored password is corrupt also fails readably.
        val keepError = assertThrows(SyncException::class.java) {
            runBlocking { store.save(config.copy(password = "")) }
        }
        assertFalse(keepError.message.orEmpty().contains(password))
        // Providing a fresh password recovers.
        store.save(config.copy(password = "fresh-password"))
        assertEquals("fresh-password", store.load()!!.password)

        // Missing IV or ciphertext is treated as corrupt saved credentials.
        prefs.edit().remove(WebDavConfigStore.KEY_PASSWORD_IV).commit()
        val missingIv = assertThrows(SyncException::class.java) {
            runBlocking { store.load() }
        }
        assertTrue(missingIv.message.orEmpty().isNotBlank())
        assertFalse(missingIv.message.orEmpty().contains(password))

        prefs.edit().remove(WebDavConfigStore.KEY_PASSWORD_CIPHERTEXT).commit()
        assertThrows(SyncException::class.java) {
            runBlocking { store.load() }
        }
    }

    @Test
    fun `save requires a password when none stored and normalizes username without trimming password`(): Unit = runBlocking {
        val missingPassword = assertThrows(SyncException::class.java) {
            runBlocking {
                store.save(
                    WebDavConfig(
                        serverUrl = "https://dav.example.com/dav/",
                        username = "alice",
                        password = "",
                    ),
                )
            }
        }
        assertEquals("请填写 WebDAV 密码", missingPassword.message)
        assertTrue(prefs.all.isEmpty())
        assertEquals(0, cipher.encryptCalls)

        val blankUsername = assertThrows(SyncException::class.java) {
            runBlocking {
                store.save(
                    WebDavConfig(
                        serverUrl = "https://dav.example.com/dav/",
                        username = "   ",
                        password = password,
                    ),
                )
            }
        }
        assertTrue(blankUsername.message.orEmpty().contains("用户名"))
        assertTrue(prefs.all.isEmpty())
        assertEquals(0, cipher.encryptCalls)

        val saved = store.save(
            WebDavConfig(
                serverUrl = " https://dav.example.com/dav ",
                username = "  alice  ",
                password = "  spaced password  ",
                remoteDir = " /Sync/ ",
            ),
        )
        assertEquals("https://dav.example.com/dav/", saved.serverUrl)
        assertEquals("alice", saved.username)
        assertEquals("  spaced password  ", saved.password)
        assertEquals("Sync", saved.remoteDir)
        assertEquals(saved, store.load())
    }

    @Test
    fun `fresh password save overwrites wrong-typed corrupt prefs while load reports readable error`(): Unit = runBlocking {
        prefs.edit()
            .putInt(WebDavConfigStore.KEY_SERVER_URL, 42)
            .putInt(WebDavConfigStore.KEY_USERNAME, 43)
            .putInt(WebDavConfigStore.KEY_REMOTE_DIR, 44)
            .putInt(WebDavConfigStore.KEY_FILE_NAME, 45)
            .putInt(WebDavConfigStore.KEY_PASSWORD_CIPHERTEXT, 46)
            .putInt(WebDavConfigStore.KEY_PASSWORD_IV, 47)
            .commit()

        val loadError = assertThrows(SyncException::class.java) {
            runBlocking { store.load() }
        }
        assertTrue(loadError.message.orEmpty().isNotBlank())

        val saved = store.save(
            WebDavConfig(
                serverUrl = "https://dav.example.com/dav",
                username = "  bob  ",
                password = "fresh-secret",
            ),
        )
        assertEquals("https://dav.example.com/dav/", saved.serverUrl)
        assertEquals("bob", saved.username)
        assertEquals("fresh-secret", saved.password)
        assertEquals(saved, store.load())
        assertTrue(prefs.all[WebDavConfigStore.KEY_SERVER_URL] is String)
        assertTrue(prefs.all[WebDavConfigStore.KEY_USERNAME] is String)
        assertTrue(prefs.all[WebDavConfigStore.KEY_PASSWORD_CIPHERTEXT] is String)
        assertTrue(prefs.all[WebDavConfigStore.KEY_PASSWORD_IV] is String)
    }

    @Test
    fun `load rejects blank stored password but accepts non-empty spaces-only password`(): Unit = runBlocking {
        val emptySecret = cipher.encrypt("")
        prefs.edit()
            .putString(WebDavConfigStore.KEY_SERVER_URL, "https://dav.example.com/dav/")
            .putString(WebDavConfigStore.KEY_USERNAME, "alice")
            .putString(WebDavConfigStore.KEY_REMOTE_DIR, "Baimiao")
            .putString(WebDavConfigStore.KEY_FILE_NAME, "baimiao-sync.json")
            .putString(WebDavConfigStore.KEY_PASSWORD_CIPHERTEXT, emptySecret.ciphertextBase64)
            .putString(WebDavConfigStore.KEY_PASSWORD_IV, emptySecret.ivBase64)
            .commit()
        val emptyPasswordError = assertThrows(SyncException::class.java) {
            runBlocking { store.load() }
        }
        assertTrue(emptyPasswordError.message.orEmpty().isNotBlank())

        val spacesSecret = cipher.encrypt("   ")
        prefs.edit()
            .putString(WebDavConfigStore.KEY_PASSWORD_CIPHERTEXT, spacesSecret.ciphertextBase64)
            .putString(WebDavConfigStore.KEY_PASSWORD_IV, spacesSecret.ivBase64)
            .commit()
        assertEquals("   ", store.load()!!.password)

        prefs.edit().putString(WebDavConfigStore.KEY_USERNAME, "   ").commit()
        val blankUserError = assertThrows(SyncException::class.java) {
            runBlocking { store.load() }
        }
        assertTrue(blankUserError.message.orEmpty().contains("用户名"))
    }

    @Test
    fun `corrupt stored url raises readable error and clear removes config`(): Unit = runBlocking {
        store.save(
            WebDavConfig(
                serverUrl = "https://dav.example.com/dav/",
                username = "alice",
                password = password,
            ),
        )
        prefs.edit().putString(WebDavConfigStore.KEY_SERVER_URL, "http://insecure.example.com/").commit()
        val error = assertThrows(SyncException::class.java) {
            runBlocking { store.load() }
        }
        assertTrue(error.message.orEmpty().contains("HTTPS"))
        assertFalse(error.message.orEmpty().contains(password))

        store.clear()
        assertNull(store.load())
        assertTrue(prefs.all.isEmpty())
    }
}
