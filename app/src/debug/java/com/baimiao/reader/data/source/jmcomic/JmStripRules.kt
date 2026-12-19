package com.baimiao.reader.data.source.jmcomic

import java.security.MessageDigest

/** One horizontal strip of a scrambled page, expressed in source/target coordinates. */
internal data class JmStripSegment(
    val sourceTop: Int,
    val targetTop: Int,
    val height: Int,
)

/**
 * Pure (Android-free) strip math so it can be unit tested on the JVM.
 *
 * Mirrors the official client: the strip count depends on the chapter id and the file name, and the
 * image is stored with its strips in reverse vertical order.
 */
internal object JmStripRules {

    fun stripCount(scrambleId: Long, photoId: Long, fileNameWithoutSuffix: String): Int {
        if (photoId < scrambleId) return 0
        if (photoId < JmConstants.SCRAMBLE_268850) return 10
        val factor = if (photoId < JmConstants.SCRAMBLE_421926) 10 else 8
        val digest = MessageDigest.getInstance("MD5")
            .digest("$photoId$fileNameWithoutSuffix".toByteArray(Charsets.UTF_8))
        val lastHexDigit = (digest.last().toInt() and 0xFF).toString(16).padStart(2, '0').last()
        return (lastHexDigit.code % factor) * 2 + 2
    }

    fun layout(height: Int, stripCount: Int): List<JmStripSegment> {
        require(height > 0) { "height must be positive" }
        require(stripCount > 0) { "strip count must be positive" }
        if (stripCount == 1) return listOf(JmStripSegment(sourceTop = 0, targetTop = 0, height = height))
        val stripe = height / stripCount
        val remainder = height % stripCount
        return (0 until stripCount).map { index ->
            JmStripSegment(
                sourceTop = height - stripe * (index + 1) - remainder,
                targetTop = stripe * index + if (index == 0) 0 else remainder,
                height = if (index == 0) stripe + remainder else stripe,
            )
        }
    }
}
