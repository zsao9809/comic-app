package com.baimiao.reader.data.sync

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.ProviderException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** AES-GCM encrypted secret; ciphertext and IV are stored as separate Base64 strings. */
data class EncryptedSecret(
    val ciphertextBase64: String,
    val ivBase64: String,
)

interface SecretCipher {
    fun encrypt(plaintext: String): EncryptedSecret
    fun decrypt(ciphertextBase64: String, ivBase64: String): String
}

/** Android Keystore AES/GCM/NoPadding cipher with a non-exportable per-install key. */
class AndroidKeyStoreSecretCipher(
    private val keyAlias: String = DEFAULT_KEY_ALIAS,
) : SecretCipher {
    override fun encrypt(plaintext: String): EncryptedSecret {
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
            val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
            EncryptedSecret(
                ciphertextBase64 = Base64.encodeToString(ciphertext, Base64.NO_WRAP),
                ivBase64 = Base64.encodeToString(cipher.iv, Base64.NO_WRAP),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: SyncException) {
            throw e
        } catch (e: GeneralSecurityException) {
            throw SyncException("无法安全保存 WebDAV 密码，请重试", e)
        } catch (e: IOException) {
            throw SyncException("无法安全保存 WebDAV 密码，请重试", e)
        } catch (e: ProviderException) {
            throw SyncException("无法安全保存 WebDAV 密码，请重试", e)
        } catch (e: IllegalStateException) {
            throw SyncException("无法安全保存 WebDAV 密码，请重试", e)
        } catch (e: IllegalArgumentException) {
            throw SyncException("无法安全保存 WebDAV 密码，请重试", e)
        }
    }

    override fun decrypt(ciphertextBase64: String, ivBase64: String): String {
        return try {
            val ciphertext = Base64.decode(ciphertextBase64, Base64.NO_WRAP)
            val iv = Base64.decode(ivBase64, Base64.NO_WRAP)
            val key = loadKey() ?: throw SyncException("已保存的 WebDAV 密码无法解密，请重新输入密码并保存配置")
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            val plaintext = cipher.doFinal(ciphertext)
            val decoder = Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            decoder.decode(ByteBuffer.wrap(plaintext)).toString()
        } catch (e: CancellationException) {
            throw e
        } catch (e: SyncException) {
            throw e
        } catch (e: GeneralSecurityException) {
            throw SyncException("已保存的 WebDAV 密码无法解密，请重新输入密码并保存配置", e)
        } catch (e: IOException) {
            throw SyncException("已保存的 WebDAV 密码无法解密，请重新输入密码并保存配置", e)
        } catch (e: IllegalArgumentException) {
            throw SyncException("已保存的 WebDAV 密码数据损坏，请重新输入密码并保存配置", e)
        } catch (e: ProviderException) {
            throw SyncException("已保存的 WebDAV 密码无法解密，请重新输入密码并保存配置", e)
        }
    }

    private fun getOrCreateKey(): SecretKey = synchronized(KEY_LOCK) {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(keyAlias, null) as? SecretKey
        if (existing != null) return@synchronized existing
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            keyAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        generator.generateKey()
    }

    private fun loadKey(): SecretKey? = synchronized(KEY_LOCK) {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        keyStore.getKey(keyAlias, null) as? SecretKey
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val DEFAULT_KEY_ALIAS = "baimiao_webdav_password_key_v1"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val GCM_TAG_BITS = 128
        val KEY_LOCK = Any()
    }
}

interface WebDavConfigRepository {
    suspend fun load(): WebDavConfig?
    suspend fun save(config: WebDavConfig): WebDavConfig
}

/**
 * Persists WebDAV settings in a dedicated private SharedPreferences file; the password is stored
 * only as AES-GCM ciphertext + IV (never in sync packages, DataStore, exports, logs or errors).
 */
class WebDavConfigStore(
    context: Context,
    private val cipher: SecretCipher = AndroidKeyStoreSecretCipher(),
) : WebDavConfigRepository {
    private val prefs = (context.applicationContext ?: context)
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val mutex = Mutex()

    override suspend fun load(): WebDavConfig? = withContext(Dispatchers.IO) {
        mutex.withLock { loadLocked() }
    }

    override suspend fun save(config: WebDavConfig): WebDavConfig = withContext(Dispatchers.IO) {
        mutex.withLock { saveLocked(config) }
    }

    private fun loadLocked(): WebDavConfig? {
        val serverUrl = storedString(KEY_SERVER_URL) ?: return null
        val username = storedString(KEY_USERNAME)
            ?: throw SyncException("已保存的 WebDAV 配置不完整，请重新填写并保存")
        val remoteDir = storedString(KEY_REMOTE_DIR) ?: "Baimiao"
        val fileName = storedString(KEY_FILE_NAME) ?: "baimiao-sync.json"
        val ciphertext = storedString(KEY_PASSWORD_CIPHERTEXT)
        val iv = storedString(KEY_PASSWORD_IV)
        if (ciphertext == null || iv == null) {
            throw SyncException("已保存的 WebDAV 密码数据损坏，请重新输入密码并保存配置")
        }
        val password = decryptPassword(ciphertext, iv)
        if (password.isEmpty()) {
            throw SyncException("已保存的 WebDAV 密码数据损坏，请重新输入密码并保存配置")
        }
        return WebDavConfigValidator.validateAndNormalize(
            WebDavConfig(
                serverUrl = serverUrl,
                username = username,
                password = password,
                remoteDir = remoteDir,
                fileName = fileName,
            ),
        )
    }

    private fun saveLocked(config: WebDavConfig): WebDavConfig {
        val normalized: WebDavConfig
        val newSecret: EncryptedSecret?
        if (config.password.isNotEmpty()) {
            // A fresh password is provided: validate and encrypt it. Do not read any old
            // (possibly corrupt or wrong-typed) password entries before overwriting them.
            normalized = WebDavConfigValidator.validateAndNormalize(config)
            newSecret = encryptPassword(normalized.password)
        } else {
            // Preserve the saved password before requiring a non-empty password.
            val existingCiphertext = storedString(KEY_PASSWORD_CIPHERTEXT)
            val existingIv = storedString(KEY_PASSWORD_IV)
            if (existingCiphertext == null && existingIv == null) {
                throw SyncException("请填写 WebDAV 密码")
            }
            if (existingCiphertext == null || existingIv == null) {
                throw SyncException("已保存的 WebDAV 密码数据损坏，请重新输入密码并保存配置")
            }
            val existingPassword = decryptPassword(existingCiphertext, existingIv)
            if (existingPassword.isEmpty()) {
                throw SyncException("已保存的 WebDAV 密码数据损坏，请重新输入密码并保存配置")
            }
            normalized = WebDavConfigValidator.validateAndNormalize(
                config.copy(password = existingPassword),
            )
            newSecret = null
        }
        val editor = prefs.edit()
            .putString(KEY_SERVER_URL, normalized.serverUrl)
            .putString(KEY_USERNAME, normalized.username)
            .putString(KEY_REMOTE_DIR, normalized.remoteDir)
            .putString(KEY_FILE_NAME, normalized.fileName)
        if (newSecret != null) {
            editor.putString(KEY_PASSWORD_CIPHERTEXT, newSecret.ciphertextBase64)
            editor.putString(KEY_PASSWORD_IV, newSecret.ivBase64)
        }
        val committed = try {
            editor.commit()
        } catch (e: Exception) {
            throw SyncException("保存 WebDAV 配置失败，请重试", e)
        }
        if (!committed) {
            throw SyncException("保存 WebDAV 配置失败，请重试")
        }
        return normalized
    }

    private fun encryptPassword(password: String): EncryptedSecret = try {
        cipher.encrypt(password)
    } catch (e: CancellationException) {
        throw e
    } catch (e: SyncException) {
        throw e
    } catch (e: Exception) {
        throw SyncException("无法安全保存 WebDAV 密码，请重试", e)
    }

    internal fun clear() {
        synchronized(this) {
            prefs.edit().clear().commit()
        }
    }

    private fun storedString(key: String): String? = try {
        prefs.getString(key, null)
    } catch (e: Exception) {
        throw SyncException("已保存的 WebDAV 配置损坏，请重新填写并保存", e)
    }

    private fun decryptPassword(ciphertext: String, iv: String): String {
        return try {
            cipher.decrypt(ciphertext, iv)
        } catch (e: CancellationException) {
            throw e
        } catch (e: SyncException) {
            throw e
        } catch (e: Exception) {
            throw SyncException("已保存的 WebDAV 密码无法解密，请重新输入密码并保存配置", e)
        }
    }

    internal companion object {
        const val PREFS_NAME = "baimiao_webdav_config"
        const val KEY_SERVER_URL = "server_url"
        const val KEY_USERNAME = "username"
        const val KEY_PASSWORD_CIPHERTEXT = "password_ciphertext"
        const val KEY_PASSWORD_IV = "password_iv"
        const val KEY_REMOTE_DIR = "remote_dir"
        const val KEY_FILE_NAME = "file_name"
    }
}
