package com.baimiao.reader.data.source.jmcomic

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import java.io.ByteArrayOutputStream

/**
 * Descrambles JM page images.
 *
 * The CDN stores a page as N horizontal strips in reverse order; [JmStripRules] decides how many
 * strips there are and where each strip belongs.
 */
internal object JmImageCodec {

    /** Decodes the raw bytes and restores the original strip order. Returns null for broken data. */
    fun decode(bytes: ByteArray, stripCount: Int): Bitmap? {
        val source = runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull() ?: return null
        if (stripCount <= 1) return source
        if (source.height < stripCount) {
            source.recycle()
            return null
        }
        return try {
            reassemble(source, stripCount).also { source.recycle() }
        } catch (_: Throwable) {
            source.recycle()
            null
        }
    }

    fun encodeJpeg(bitmap: Bitmap, quality: Int = 95): ByteArray {
        val output = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, quality, output)
        return output.toByteArray()
    }

    private fun reassemble(source: Bitmap, stripCount: Int): Bitmap {
        val width = source.width
        val height = source.height
        val target = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(target)
            val paint = Paint(Paint.FILTER_BITMAP_FLAG)
            JmStripRules.layout(height, stripCount).forEach { segment ->
                canvas.drawBitmap(
                    source,
                    Rect(0, segment.sourceTop, width, segment.sourceTop + segment.height),
                    Rect(0, segment.targetTop, width, segment.targetTop + segment.height),
                    paint,
                )
            }
            return target
        } catch (error: Throwable) {
            target.recycle()
            throw error
        }
    }
}
