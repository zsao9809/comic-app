package com.baimiao.reader.ui.screens.reader

import android.os.Build
import android.view.HapticFeedbackConstants
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import kotlin.math.roundToInt

/**
 * Issues tokens for overlapping seek animations so a canceled older seek cannot clear
 * the active target owned by a newer one.
 */
internal class ReaderSeekGeneration {
    private var latestToken = 0

    fun begin(): Int {
        latestToken += 1
        return latestToken
    }

    fun isCurrent(token: Int): Boolean = token == latestToken
}

/**
 * Stable seek destination that survives preload prepends and section trims. The raw entry list
 * index is resolved from this identity whenever entries change during an in-flight seek.
 */
internal data class ReaderSeekDestination(
    val chapterId: String,
    val pageIndex: Int,
)

internal data class ReaderSeekRequest(
    val token: Int,
    val destination: ReaderSeekDestination,
    val windowVersion: Int,
)

internal fun readerSeekDestinationIndex(
    entries: List<ReaderEntry>,
    destination: ReaderSeekDestination,
): Int = entries.indexOfFirst { entry ->
    entry is ReaderEntry.Page &&
        entry.chapter.id == destination.chapterId &&
        entry.pageIndex == destination.pageIndex
}

/**
 * Local seek preview that stays independent from [ReaderControls.currentPage] until release.
 * Page indexes are zero-based inside the current chapter.
 */
internal data class ReaderSeekBarDraft(
    val dragTarget: Int? = null,
    val pendingTarget: Int? = null,
) {
    val isDragging: Boolean get() = dragTarget != null
}

internal data class ReaderSeekBarDragUpdate(
    val draft: ReaderSeekBarDraft,
    val targetPageIndex: Int,
    val startedDragging: Boolean,
    val pageChanged: Boolean,
)

internal data class ReaderSeekBarFinishResult(
    val draft: ReaderSeekBarDraft,
    val targetPageIndex: Int,
    val stoppedDragging: Boolean,
)

internal fun readerSeekBarSteps(totalPages: Int): Int = (totalPages - 2).coerceAtLeast(0)

internal fun readerSeekBarSnapTarget(value: Float, totalPages: Int): Int {
    val lastIndex = (totalPages - 1).coerceAtLeast(0)
    return value.roundToInt().coerceIn(0, lastIndex)
}

internal fun readerSeekBarSettledPageIndex(
    currentPage: Int,
    totalPages: Int,
    atEndPage: Boolean,
): Int {
    val total = totalPages.coerceAtLeast(1)
    return if (atEndPage) total - 1 else currentPage.coerceIn(0, total - 1)
}

internal fun readerSeekBarShouldClearActiveSeekTarget(
    activeSeekTarget: Int?,
    currentPage: Int,
    totalPages: Int,
    atEndPage: Boolean,
): Boolean {
    val target = activeSeekTarget ?: return false
    val total = totalPages.coerceAtLeast(1)
    return target !in 0 until total ||
        target == readerSeekBarSettledPageIndex(currentPage, totalPages, atEndPage)
}

internal fun readerSeekBarPreviewPageIndex(
    draft: ReaderSeekBarDraft,
    currentPage: Int,
    totalPages: Int,
    atEndPage: Boolean,
    activeSeekTarget: Int?,
): Int? {
    val total = totalPages.coerceAtLeast(1)
    draft.dragTarget?.let { return it.coerceIn(0, total - 1) }
    val pending = draft.pendingTarget ?: return null
    if (pending != activeSeekTarget || pending !in 0 until total) return null
    return pending.takeIf { it != readerSeekBarSettledPageIndex(currentPage, totalPages, atEndPage) }
}

internal fun readerSeekBarValue(
    draft: ReaderSeekBarDraft,
    currentPage: Int,
    totalPages: Int,
    atEndPage: Boolean,
    activeSeekTarget: Int?,
): Float =
    (readerSeekBarPreviewPageIndex(draft, currentPage, totalPages, atEndPage, activeSeekTarget)
        ?: readerSeekBarSettledPageIndex(currentPage, totalPages, atEndPage)).toFloat()

internal fun normalizeReaderSeekBarDraft(
    draft: ReaderSeekBarDraft,
    currentPage: Int,
    totalPages: Int,
    atEndPage: Boolean,
    activeSeekTarget: Int?,
): ReaderSeekBarDraft {
    val pending = draft.pendingTarget ?: return draft
    val total = totalPages.coerceAtLeast(1)
    val settled = readerSeekBarSettledPageIndex(currentPage, totalPages, atEndPage)
    return if (
        pending == activeSeekTarget &&
        pending in 0 until total &&
        pending != settled
    ) {
        draft
    } else {
        draft.copy(pendingTarget = null)
    }
}

internal fun readerSeekBarDrag(
    draft: ReaderSeekBarDraft,
    value: Float,
    currentPage: Int,
    totalPages: Int,
    atEndPage: Boolean,
    activeSeekTarget: Int?,
): ReaderSeekBarDragUpdate {
    val total = totalPages.coerceAtLeast(1)
    val target = readerSeekBarSnapTarget(value, total)
    val wasDragging = draft.isDragging
    val previousPage = if (wasDragging) {
        draft.dragTarget!!.coerceIn(0, total - 1)
    } else {
        readerSeekBarPreviewPageIndex(draft, currentPage, totalPages, atEndPage, activeSeekTarget)
            ?: readerSeekBarSettledPageIndex(currentPage, totalPages, atEndPage)
    }
    return ReaderSeekBarDragUpdate(
        draft = ReaderSeekBarDraft(dragTarget = target),
        targetPageIndex = target,
        startedDragging = !wasDragging,
        pageChanged = target != previousPage,
    )
}

internal fun readerSeekBarFinish(
    draft: ReaderSeekBarDraft,
    currentPage: Int,
    totalPages: Int,
    atEndPage: Boolean,
    activeSeekTarget: Int?,
): ReaderSeekBarFinishResult {
    val normalized = normalizeReaderSeekBarDraft(
        draft = draft,
        currentPage = currentPage,
        totalPages = totalPages,
        atEndPage = atEndPage,
        activeSeekTarget = activeSeekTarget,
    )
    val target = readerSeekBarPreviewPageIndex(
        draft = normalized,
        currentPage = currentPage,
        totalPages = totalPages,
        atEndPage = atEndPage,
        activeSeekTarget = activeSeekTarget,
    ) ?: readerSeekBarSettledPageIndex(currentPage, totalPages, atEndPage)
    val settled = readerSeekBarSettledPageIndex(currentPage, totalPages, atEndPage)
    return ReaderSeekBarFinishResult(
        draft = ReaderSeekBarDraft(
            pendingTarget = target.takeIf { it != settled },
        ),
        targetPageIndex = target,
        stoppedDragging = normalized.isDragging,
    )
}

internal fun readerSeekBarPageLabel(
    showPageNumber: Boolean,
    previewPageIndex: Int?,
    currentPage: Int,
    totalPages: Int,
    atEndPage: Boolean,
): String? {
    if (!showPageNumber) return null
    val total = totalPages.coerceAtLeast(1)
    if (previewPageIndex == null && atEndPage) return "本话完"
    val pageIndex = previewPageIndex
        ?: readerSeekBarSettledPageIndex(currentPage, totalPages, atEndPage)
    return "第 ${pageIndex.coerceIn(0, total - 1) + 1} 页 / 共 $total 页"
}

internal fun readerSeekBarStateDescription(
    previewPageIndex: Int?,
    currentPage: Int,
    totalPages: Int,
    atEndPage: Boolean,
): String {
    val total = totalPages.coerceAtLeast(1)
    val pageIndex = previewPageIndex
        ?: readerSeekBarSettledPageIndex(currentPage, totalPages, atEndPage)
    return "第 ${pageIndex.coerceIn(0, total - 1) + 1} 页，共 $total 页"
}

@Composable
internal fun rememberReaderSeekBarTick(): () -> Unit {
    val view = LocalView.current
    return remember(view) {
        {
            val feedback = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                HapticFeedbackConstants.TEXT_HANDLE_MOVE
            } else {
                HapticFeedbackConstants.CLOCK_TICK
            }
            view.performHapticFeedback(feedback)
        }
    }
}

@Composable
internal fun ReaderSeekBarSlider(
    value: Float,
    totalPages: Int,
    foreground: Color,
    stateDescriptionText: String,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val steps = remember(totalPages) { readerSeekBarSteps(totalPages) }
    val colors = SliderDefaults.colors(
        thumbColor = foreground,
        activeTrackColor = foreground,
        inactiveTrackColor = foreground.copy(alpha = 0.24f),
    )
    Slider(
        value = value,
        onValueChange = onValueChange,
        onValueChangeFinished = onValueChangeFinished,
        modifier = modifier.semantics {
            contentDescription = "阅读进度"
            stateDescription = stateDescriptionText
        },
        valueRange = 0f..(totalPages - 1).coerceAtLeast(1).toFloat(),
        steps = steps,
        colors = colors,
        track = { sliderState ->
            SliderDefaults.Track(
                sliderState = sliderState,
                colors = colors,
                enabled = true,
                drawTick = { _, _ -> },
            )
        },
    )
}
