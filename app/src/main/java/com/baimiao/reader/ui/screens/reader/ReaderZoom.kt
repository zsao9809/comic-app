package com.baimiao.reader.ui.screens.reader

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal const val READER_ZOOM_THRESHOLD = 1.01f
internal const val READER_ZOOM_MIN = 1f
internal const val READER_ZOOM_MAX = 5f
internal const val READER_ZOOM_DOUBLE_TAP_SCALE = 2.5f
internal const val READER_ZOOM_IN_DURATION_MS = 250
internal const val READER_ZOOM_RESET_DURATION_MS = 200

internal data class ReaderZoomTransform(
    val scale: Float,
    val offset: Offset,
)

internal data class ReaderZoomTarget(
    val scale: Float,
    val offset: Offset,
    val durationMillis: Int,
)

internal fun clampReaderZoomOffset(
    candidate: Offset,
    scale: Float,
    containerSize: IntSize,
): Offset {
    if (scale <= READER_ZOOM_THRESHOLD) return Offset.Zero
    val maxX = (containerSize.width * (scale - 1f) / 2f).coerceAtLeast(0f)
    val maxY = (containerSize.height * (scale - 1f) / 2f).coerceAtLeast(0f)
    return Offset(
        x = candidate.x.coerceIn(-maxX, maxX),
        y = candidate.y.coerceIn(-maxY, maxY),
    )
}

internal fun readerDoubleTapTarget(
    currentScale: Float,
    tapPosition: Offset,
    containerSize: IntSize,
): ReaderZoomTarget {
    if (currentScale > READER_ZOOM_THRESHOLD) {
        return ReaderZoomTarget(
            scale = READER_ZOOM_MIN,
            offset = Offset.Zero,
            durationMillis = READER_ZOOM_RESET_DURATION_MS,
        )
    }
    val targetScale = READER_ZOOM_DOUBLE_TAP_SCALE
    val focus = Offset(
        x = (containerSize.width / 2f - tapPosition.x) * (targetScale - 1f),
        y = (containerSize.height / 2f - tapPosition.y) * (targetScale - 1f),
    )
    return ReaderZoomTarget(
        scale = targetScale,
        offset = clampReaderZoomOffset(focus, targetScale, containerSize),
        durationMillis = READER_ZOOM_IN_DURATION_MS,
    )
}

internal fun interpolateReaderZoom(
    startScale: Float,
    startOffset: Offset,
    targetScale: Float,
    targetOffset: Offset,
    progress: Float,
): ReaderZoomTransform {
    val fraction = progress.coerceIn(0f, 1f)
    return ReaderZoomTransform(
        scale = startScale + (targetScale - startScale) * fraction,
        offset = Offset(
            x = startOffset.x + (targetOffset.x - startOffset.x) * fraction,
            y = startOffset.y + (targetOffset.y - startOffset.y) * fraction,
        ),
    )
}

/**
 * Owns the single double-tap zoom animation coroutine.
 *
 * Starting a new animation cancels the previous one and bumps a generation token, so a cancelled
 * coroutine can never write a stale frame over a newer animation or a gesture. The final frame is
 * applied explicitly from the exact target values.
 */
internal class ReaderZoomAnimator(
    private val scope: CoroutineScope,
    private val applyTransform: (ReaderZoomTransform) -> Unit,
) {
    private var job: Job? = null
    private var generation = 0L

    fun animateTo(
        fromScale: Float,
        fromOffset: Offset,
        target: ReaderZoomTarget,
    ) {
        cancel()
        val token = generation
        job = scope.launch {
            animate(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = target.durationMillis,
                    easing = FastOutSlowInEasing,
                ),
            ) { progress, _ ->
                if (generation == token) {
                    applyTransform(
                        interpolateReaderZoom(
                            startScale = fromScale,
                            startOffset = fromOffset,
                            targetScale = target.scale,
                            targetOffset = target.offset,
                            progress = progress,
                        ),
                    )
                }
            }
            if (generation == token) {
                applyTransform(ReaderZoomTransform(scale = target.scale, offset = target.offset))
                job = null
            }
        }
    }

    fun cancel() {
        generation++
        job?.cancel()
        job = null
    }
}
