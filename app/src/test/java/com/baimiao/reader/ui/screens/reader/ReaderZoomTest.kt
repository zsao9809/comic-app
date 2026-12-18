package com.baimiao.reader.ui.screens.reader

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderZoomTest {
    private val container = IntSize(width = 1000, height = 2000)

    @Test
    fun `double tap from unzoomed targets 2_5x with clamped focal offset`() {
        val tap = Offset(250f, 500f)
        val zoomIn = readerDoubleTapTarget(
            currentScale = 1f,
            tapPosition = tap,
            containerSize = container,
        )

        assertEquals(2.5f, zoomIn.scale, 0.0001f)
        assertEquals(250, zoomIn.durationMillis)
        assertEquals(READER_ZOOM_IN_DURATION_MS, zoomIn.durationMillis)
        // (center - tap) * (2.5 - 1); center is (500, 1000).
        assertEquals(375f, zoomIn.offset.x, 0.0001f)
        assertEquals(750f, zoomIn.offset.y, 0.0001f)

        val outsideTap = readerDoubleTapTarget(
            currentScale = 1f,
            tapPosition = Offset(-100f, 2500f),
            containerSize = container,
        )
        assertEquals(2.5f, outsideTap.scale, 0.0001f)
        assertEquals(750f, outsideTap.offset.x, 0.0001f)
        assertEquals(-1500f, outsideTap.offset.y, 0.0001f)
    }

    @Test
    fun `double tap above threshold resets to identity in 200ms`() {
        val reset = readerDoubleTapTarget(
            currentScale = 2.5f,
            tapPosition = Offset(100f, 200f),
            containerSize = container,
        )
        assertEquals(1f, reset.scale, 0f)
        assertEquals(Offset.Zero, reset.offset)
        assertEquals(200, reset.durationMillis)
        assertEquals(READER_ZOOM_RESET_DURATION_MS, reset.durationMillis)

        val pinchZoomed = readerDoubleTapTarget(
            currentScale = 1.0101f,
            tapPosition = Offset(100f, 200f),
            containerSize = container,
        )
        assertEquals(1f, pinchZoomed.scale, 0f)
        assertEquals(Offset.Zero, pinchZoomed.offset)
        assertEquals(200, pinchZoomed.durationMillis)

        val atThreshold = readerDoubleTapTarget(
            currentScale = READER_ZOOM_THRESHOLD,
            tapPosition = Offset(500f, 1000f),
            containerSize = container,
        )
        assertEquals(2.5f, atThreshold.scale, 0.0001f)
        assertEquals(250, atThreshold.durationMillis)
    }

    @Test
    fun `shared progress interpolation keeps focal point and stays within bounds`() {
        val tap = Offset(250f, 500f)
        val target = readerDoubleTapTarget(1f, tap, container)
        val center = Offset(container.width / 2f, container.height / 2f)

        val start = interpolateReaderZoom(
            startScale = 1f,
            startOffset = Offset.Zero,
            targetScale = target.scale,
            targetOffset = target.offset,
            progress = 0f,
        )
        assertEquals(1f, start.scale, 0f)
        assertEquals(Offset.Zero, start.offset)

        val end = interpolateReaderZoom(
            startScale = 1f,
            startOffset = Offset.Zero,
            targetScale = target.scale,
            targetOffset = target.offset,
            progress = 1f,
        )
        assertEquals(target.scale, end.scale, 0f)
        assertEquals(target.offset, end.offset)

        listOf(0f, 0.1f, 0.25f, 0.5f, 0.75f, 0.9f, 1f).forEach { progress ->
            val frame = interpolateReaderZoom(
                startScale = 1f,
                startOffset = Offset.Zero,
                targetScale = target.scale,
                targetOffset = target.offset,
                progress = progress,
            )
            assertEquals(1f + (target.scale - 1f) * progress, frame.scale, 0.0001f)
            assertEquals(target.offset.x * progress, frame.offset.x, 0.0001f)
            assertEquals(target.offset.y * progress, frame.offset.y, 0.0001f)
            assertZoomInBounds(frame)

            // The content point under the tapped position stays under the finger.
            val tappedPointOnScreen = center + frame.offset + (tap - center) * frame.scale
            assertEquals(tap.x, tappedPointOnScreen.x, 0.001f)
            assertEquals(tap.y, tappedPointOnScreen.y, 0.001f)
        }
    }

    @Test
    fun `reset interpolation stays within bounds from arbitrary panned zoom`() {
        val startScale = 3.5f
        val startOffset = Offset(400f, -750f)
        assertZoomInBounds(ReaderZoomTransform(startScale, startOffset))

        listOf(0f, 0.2f, 0.5f, 0.8f, 1f).forEach { progress ->
            val frame = interpolateReaderZoom(
                startScale = startScale,
                startOffset = startOffset,
                targetScale = 1f,
                targetOffset = Offset.Zero,
                progress = progress,
            )
            assertEquals(1f + (startScale - 1f) * (1f - progress), frame.scale, 0.0001f)
            assertZoomInBounds(frame)
        }

        val done = interpolateReaderZoom(
            startScale = startScale,
            startOffset = startOffset,
            targetScale = 1f,
            targetOffset = Offset.Zero,
            progress = 1f,
        )
        assertEquals(1f, done.scale, 0f)
        assertEquals(Offset.Zero, done.offset)
    }

    @Test
    fun `interpolation clamps progress and offset clamp matches threshold`() {
        val beforeStart = interpolateReaderZoom(
            startScale = 1f,
            startOffset = Offset.Zero,
            targetScale = 2.5f,
            targetOffset = Offset(10f, 20f),
            progress = -0.5f,
        )
        assertEquals(1f, beforeStart.scale, 0f)
        assertEquals(Offset.Zero, beforeStart.offset)

        val pastEnd = interpolateReaderZoom(
            startScale = 1f,
            startOffset = Offset.Zero,
            targetScale = 2.5f,
            targetOffset = Offset(10f, 20f),
            progress = 1.5f,
        )
        assertEquals(2.5f, pastEnd.scale, 0f)
        assertEquals(Offset(10f, 20f), pastEnd.offset)

        assertEquals(
            Offset.Zero,
            clampReaderZoomOffset(Offset(10f, 10f), READER_ZOOM_THRESHOLD, container),
        )
        val clamped = clampReaderZoomOffset(Offset(9999f, -9999f), 2f, container)
        assertEquals(500f, clamped.x, 0f)
        assertEquals(-1000f, clamped.y, 0f)
    }

    private fun assertZoomInBounds(transform: ReaderZoomTransform) {
        if (transform.scale <= READER_ZOOM_THRESHOLD) {
            assertEquals(Offset.Zero, transform.offset)
            return
        }
        val maxX = container.width * (transform.scale - 1f) / 2f
        val maxY = container.height * (transform.scale - 1f) / 2f
        assertTrue(
            "offset.x=${transform.offset.x} exceeds $maxX",
            abs(transform.offset.x) <= maxX + 0.001f,
        )
        assertTrue(
            "offset.y=${transform.offset.y} exceeds $maxY",
            abs(transform.offset.y) <= maxY + 0.001f,
        )
    }
}
