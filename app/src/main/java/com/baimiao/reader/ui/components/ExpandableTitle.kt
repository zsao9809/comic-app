package com.baimiao.reader.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

// The expanded card sits one shade above the details hero (#263A57) so it reads as a
// separate, floating surface in both app themes.
private val CardBackground = Color(0xFF2E4363)
private val CardBorder = Color(0xFFF4F1E8).copy(alpha = 0.35f)
private val CardShape = RoundedCornerShape(6.dp)
private val CardPadding = 12.dp

// Room reserved around the card for its elevation shadow. The card is placed inside the
// popup window after this gutter, so the card's text origin still lines up with the
// original title to the pixel. 6.dp keeps the window origin >= 0 for the details layout
// (page padding 20.dp - 12.dp card padding = 8.dp of horizontal slack).
private val ShadowGutter = 6.dp
private val WindowMargin = 8.dp
private const val MaxHeightFraction = 0.45f
private const val ShadowElevationDp = 6

/**
 * A title that keeps its original [maxLines]/ellipsis presentation until the text is actually
 * truncated. Tapping a truncated title opens an in-place card over the text, anchored so the
 * first lines match the original title word for word. Tapping outside, pressing back, scrolling
 * the host list ([collapseSignal] becomes true) or changing [text] closes the card again.
 *
 * Long-pressing a truncated title opens the full-title card with the complete title selected so
 * it can be copied or adjusted with the system selection handles. Long-pressing an untruncated
 * title selects the title inline. Long-pressing text inside the card selects the full title too.
 */
@Composable
fun ExpandableTitleText(
    text: String,
    style: TextStyle,
    color: Color,
    maxLines: Int = 2,
    collapseSignal: Boolean,
    modifier: Modifier = Modifier,
    selectionCoordinator: TextSelectionCoordinator? = null,
) {
    var expanded by remember { mutableStateOf(false) }
    var selectOnOpen by remember { mutableStateOf(false) }
    var popupSelectionActive by remember { mutableStateOf(false) }
    var pendingDismissJob by remember { mutableStateOf<Job?>(null) }
    var hasVisualOverflow by remember(text) { mutableStateOf(false) }
    var anchorBounds by remember { mutableStateOf(IntRect(0, 0, 0, 0)) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(text) {
        pendingDismissJob?.cancel()
        pendingDismissJob = null
        expanded = false
        selectOnOpen = false
        popupSelectionActive = false
    }
    LaunchedEffect(collapseSignal) {
        if (collapseSignal) {
            pendingDismissJob?.cancel()
            pendingDismissJob = null
            expanded = false
            selectOnOpen = false
            popupSelectionActive = false
        }
    }
    LaunchedEffect(expanded) {
        if (!expanded) {
            pendingDismissJob?.cancel()
            pendingDismissJob = null
            selectOnOpen = false
            popupSelectionActive = false
        }
    }

    val titleSelectionColors = remember(color) {
        TextSelectionColors(
            handleColor = color,
            backgroundColor = color.copy(alpha = 0.30f),
        )
    }

    val density = LocalDensity.current
    val configuration = LocalConfiguration.current
    val cardPaddingPx = with(density) { CardPadding.roundToPx() }
    val shadowGutterPx = with(density) { ShadowGutter.roundToPx() }
    val windowMarginPx = with(density) { WindowMargin.roundToPx() }
    val screenHeightPx = with(density) { configuration.screenHeightDp.dp.roundToPx() }

    // Reuse one position provider across recompositions; it reads the latest title bounds
    // through the lambda instead of capturing a stale IntRect.
    val positionProvider = remember(cardPaddingPx, shadowGutterPx, windowMarginPx) {
        ExpandableTitlePositionProvider(
            titleBoundsProvider = { anchorBounds },
            cardPaddingPx = cardPaddingPx,
            shadowGutterPx = shadowGutterPx,
            windowMarginPx = windowMarginPx,
        )
    }

    Box(
        modifier = modifier.onGloballyPositioned { coordinates ->
            val bounds = coordinates.boundsInWindow()
            anchorBounds = IntRect(
                left = bounds.left.roundToInt(),
                top = bounds.top.roundToInt(),
                right = bounds.right.roundToInt(),
                bottom = bounds.bottom.roundToInt(),
            )
        },
    ) {
        SelectableCopyText(
            text = text,
            style = style,
            color = color,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { layoutResult -> hasVisualOverflow = layoutResult.hasVisualOverflow },
            onClick = if (hasVisualOverflow) {
                {
                    if (!expanded) {
                        selectionCoordinator?.clearAll()
                    } else {
                        pendingDismissJob?.cancel()
                        pendingDismissJob = null
                    }
                    selectOnOpen = false
                    expanded = !expanded
                }
            } else {
                null
            },
            onLongClick = if (hasVisualOverflow) {
                {
                    pendingDismissJob?.cancel()
                    pendingDismissJob = null
                    selectionCoordinator?.clearAll()
                    selectOnOpen = true
                    expanded = true
                }
            } else {
                null
            },
            selectionColors = titleSelectionColors,
            selectionCoordinator = selectionCoordinator,
        )

        if (expanded && hasVisualOverflow && anchorBounds.width > 0) {
            val maxCardHeightPx = minOf(
                (screenHeightPx * MaxHeightFraction).toInt(),
                (screenHeightPx - 2 * (shadowGutterPx + windowMarginPx)).coerceAtLeast(0),
            )
            Popup(
                popupPositionProvider = positionProvider,
                onDismissRequest = {
                    if (popupSelectionActive) {
                        // Tapping the platform selection toolbar or dragging a handle can arrive
                        // as an outside-touch event before the interaction reaches the text field;
                        // defer dismissal briefly so that interaction/copy can cancel it. Keep an
                        // already pending dismissal so repeated taps/back presses cannot postpone
                        // closing indefinitely.
                        if (pendingDismissJob?.isActive != true) {
                            pendingDismissJob = scope.launch {
                                delay(220L)
                                expanded = false
                                selectOnOpen = false
                                popupSelectionActive = false
                                pendingDismissJob = null
                            }
                        }
                    } else {
                        pendingDismissJob?.cancel()
                        pendingDismissJob = null
                        expanded = false
                        selectOnOpen = false
                        popupSelectionActive = false
                    }
                },
                properties = PopupProperties(
                    focusable = true,
                    dismissOnBackPress = true,
                    dismissOnClickOutside = true,
                ),
            ) {
                // The outer padding is the shadow gutter. It keeps the shadow inside the
                // popup window while the card below stays aligned with the original title.
                Box(modifier = Modifier.padding(ShadowGutter)) {
                    Column(
                        modifier = Modifier
                            .width(with(density) { (anchorBounds.width + cardPaddingPx * 2).toDp() })
                            .heightIn(max = with(density) { maxCardHeightPx.toDp() })
                            .shadow(
                                elevation = ShadowElevationDp.dp,
                                shape = CardShape,
                                clip = false,
                            )
                            .clip(CardShape)
                            .background(CardBackground)
                            .border(1.dp, CardBorder, CardShape)
                            .verticalScroll(rememberScrollState())
                            .padding(CardPadding),
                    ) {
                        SelectableCopyText(
                            text = text,
                            style = style,
                            color = color,
                            startSelected = selectOnOpen,
                            selectionColors = titleSelectionColors,
                            selectionCoordinator = selectionCoordinator,
                            onSelectionActiveChanged = { active ->
                                popupSelectionActive = active
                            },
                            onSelectionInteraction = {
                                pendingDismissJob?.cancel()
                                pendingDismissJob = null
                            },
                            onCopied = {
                                pendingDismissJob?.cancel()
                                pendingDismissJob = null
                            },
                        )
                    }
                }
            }
        }
    }
}

/**
 * Pins the popup window so the card (inside the window's shadow gutter) starts exactly
 * 12dp above/left of the title. The window is clamped into the visible area; when the card
 * would overflow the bottom of a short window, it flips above the title instead.
 */
private class ExpandableTitlePositionProvider(
    private val titleBoundsProvider: () -> IntRect,
    private val cardPaddingPx: Int,
    private val shadowGutterPx: Int,
    private val windowMarginPx: Int,
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val titleBounds = titleBoundsProvider()
            .takeIf { it.width > 0 && it.height > 0 }
            ?: anchorBounds
        val inset = cardPaddingPx + shadowGutterPx
        val maxLeft = (windowSize.width - popupContentSize.width).coerceAtLeast(0)
        val maxTop = (windowSize.height - popupContentSize.height).coerceAtLeast(0)

        val desiredLeft = titleBounds.left - inset
        var top = titleBounds.top - inset
        if (top + popupContentSize.height > windowSize.height - windowMarginPx) {
            val aboveTitle = titleBounds.top - inset - popupContentSize.height
            if (aboveTitle >= windowMarginPx) top = aboveTitle
        }

        val left = desiredLeft.coerceIn(0, maxLeft)
        top = top.coerceIn(0, maxTop)
        return IntOffset(left, top)
    }
}
