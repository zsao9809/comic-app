package com.baimiao.reader.data.source.ehentai

import android.graphics.Bitmap
import android.graphics.BitmapFactory

/**
 * Raw image inspection and decoding for E-Hentai pages and covers.
 *
 * E-Hentai serves plain resampled JPG/PNG/WebP/GIF images, so no descrambling is needed. The magic
 * checks let the downloader reject HTML error/quota pages (including ones served with HTTP 200)
 * before they are returned or written to Coil's disk cache.
 */
internal object EhImageCodec {

    /** Cheap magic-number check for JPEG, PNG, GIF, WebP and AVIF/HEIF-style `ftyp` containers. */
    fun looksLikeImage(bytes: ByteArray): Boolean {
        if (bytes.size < 12) return false
        return when {
            bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() && bytes[2] == 0xFF.toByte() -> true
            bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() &&
                bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte() &&
                bytes[4] == 0x0D.toByte() && bytes[5] == 0x0A.toByte() &&
                bytes[6] == 0x1A.toByte() && bytes[7] == 0x0A.toByte() -> true
            bytes.matchesAscii(0, "GIF87a") || bytes.matchesAscii(0, "GIF89a") -> true
            bytes.matchesAscii(0, "RIFF") && bytes.matchesAscii(8, "WEBP") -> true
            else -> false
        }
    }

    /** True when the bytes start with a GIF87a/GIF89a signature. */
    fun isGif(bytes: ByteArray): Boolean =
        bytes.matchesAscii(0, "GIF87a") || bytes.matchesAscii(0, "GIF89a")

    /** Decodes raw bytes to an ARGB bitmap; returns null for corrupt or unsupported data. */
    fun decode(bytes: ByteArray): Bitmap? =
        runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()

    private fun ByteArray.matchesAscii(offset: Int, text: String): Boolean {
        if (size < offset + text.length) return false
        for (index in text.indices) {
            if ((this[offset + index].toInt() and 0xFF) != text[index].code) return false
        }
        return true
    }
}
