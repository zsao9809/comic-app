package com.baimiao.reader.data.source.jmcomic

import java.security.MessageDigest
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/**
 * Signing/decryption helpers for the JM mobile API.
 *
 * Request: `token = md5(ts + secret)`, `tokenparam = "<ts>,<app version>"`.
 * Response: `data` is base64(AES-ECB(key = md5(ts + secret), no padding)) followed by a padding
 * block whose length is the value of the last byte.
 */
internal object JmCrypto {

    fun md5Hex(value: String): String = MessageDigest.getInstance("MD5")
        .digest(value.toByteArray(Charsets.UTF_8))
        .joinToString(separator = "") { byte -> (byte.toInt() and 0xFF).toString(16).padStart(2, '0') }

    fun token(
        ts: Long,
        secret: String = JmConstants.TOKEN_SECRET,
        version: String = JmConstants.APP_VERSION,
    ): Pair<String, String> = md5Hex("$ts$secret") to "$ts,$version"

    fun decryptApiData(
        encoded: String,
        ts: Long,
        secret: String = JmConstants.TOKEN_SECRET,
    ): String = decrypt(encoded, md5Hex("$ts$secret"))

    /** Domain-server payloads are encrypted with a dedicated secret and an empty timestamp. */
    fun decryptDomainList(encoded: String): String = decrypt(encoded, md5Hex(JmConstants.DOMAIN_SECRET))

    private fun decrypt(encoded: String, key: String): String {
        val cipherText = Base64.getMimeDecoder().decode(encoded.filterNot(Char::isWhitespace))
        val cipher = Cipher.getInstance("AES/ECB/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key.toByteArray(Charsets.UTF_8), "AES"))
        val plain = cipher.doFinal(cipherText)
        if (plain.isEmpty()) return ""
        val padding = plain[plain.lastIndex].toInt() and 0xFF
        val end = if (padding in 1..plain.size) plain.size - padding else plain.size
        return String(plain, 0, end, Charsets.UTF_8)
    }
}
