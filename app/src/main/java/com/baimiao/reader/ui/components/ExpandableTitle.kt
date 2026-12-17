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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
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
import kotlin.math.roundToInt

// The expanded card sits one shade above the details hero (#263A57) so it reads as a
// separate, floating surface in both app themes.
private val CardBackground = Color(0xFF2E4363)
private val CardBorder = Color(0xFFF4F1E8).copy(alpha = 0.35f)
private val CardShape = RoundedCornerShape(6.dp)
private val CardPadding = 12.dp

// Transparent room around the card inside the Popup window for the in-window selection
// toolbar (above) and handles (below and beside the text). The start margin is generous; the
// end margin is kept small so the window still fits inside the screen while the card stays
// pixel-aligned with the original title (the title block ends 20dp from the screen edge, and
// card padding + shadow gutter + end margin = 12 + 6 + 2 = 20dp).
private val OverlayHorizontalStart = 14.dp
private val OverlayHorizontalEnd = 2.dp
private val OverlayTop = 56.dp
private val OverlayBottom = 40.dp

// Room reserved around the card for its elevation shadow inside the overlay margins. The card
// is placed inside the popup window after these gutters, so the card's text origin still lines
// up with the original title to the pixel.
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
 * it can be copied, searched or adjusted with the custom selection handles and toolbar.
 * Long-pressing an untruncated title selects the title inline. Long-pressing text inside the
 * card selects the full title too. Searching from the card closes it and clears the selection
 * before invoking [onSearchText].
 */
@Composable
fun ExpandableTitleText(
    text: String,
    style: TextStyle,
    color: Color,
    maxLines: Int = 2,
    collapseSignal: Boolean,
    modifier: Modifier = Modifier,
    onSearchText: ((String) -> Unit)? = null,
) {
    var expanded by remember { mutableStateOf(false) }
    var selectOnOpen by remember { mutableStateOf(false) }
    var hasVisualOverflow by remember(text) { mutableStateOf(false) }
    var anchorBounds by remember { mutableStateOf(IntRect(0, 0, 0, 0)) }
    val inlineSelection = LocalSelectionController.current
    val currentOnSearchText by rememberUpdatedState(onSearchText)

    LaunchedEffect(text) {
        expanded = false
        selectOnOpen = false
    }
    LaunchedEffect(collapseSignal) {
        if (collapseSignal) {
            expanded = false
            selectOnOpen = false
        }
    }
    LaunchedEffect(expanded) {
        if (!expanded) {
            selectOnOpen = false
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
    val overlayStartPx = with(density) { OverlayHorizontalStart.roundToPx() }
    val overlayTopPx = with(density) { OverlayTop.roundToPx() }
    val overlayBottomPx = with(density) { OverlayBottom.roundToPx() }
    val screenHeightPx = with(density) { configuration.screenHeightDp.dp.roundToPx() }

    // Reuse one position provider across recompositions; it reads the latest title bounds
    // through the lambda instead of capturing a stale IntRect.
    val positionProvider = remember(
        cardPaddingPx,
        shadowGutterPx,
        windowMarginPx,
        overlayStartPx,
        overlayTopPx,
        overlayBottomPx,
    ) {
        ExpandableTitlePositionProvider(
            titleBoundsProvider = { anchorBounds },
            cardPaddingPx = cardPaddingPx,
            shadowGutterPx = shadowGutterPx,
            windowMarginPx = windowMarginPx,
            overlayStartPx = overlayStartPx,
            overlayTopPx = overlayTopPx,
            overlayBottomPx = overlayBottomPx,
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
                    inlineSelection.clear()
                    selectOnOpen = false
                    expanded = !expanded
                }
            } else {
                null
            },
            onLongClick = if (hasVisualOverflow) {
                {
                    inlineSelection.clear()
                    selectOnOpen = true
                    expanded = true
                }
            } else {
                null
            },
            selectionColors = titleSelectionColors,
        )

        if (expanded && hasVisualOverflow && anchorBounds.width > 0) {
            val chromePx = overlayTopPx + overlayBottomPx + 2 * shadowGutterPx
            val maxCardHeightPx = minOf(
                (screenHeightPx * MaxHeightFraction).toInt(),
                (screenHeightPx - chromePx - 2 * windowMarginPx).coerceAtLeast(0),
            )
            Popup(
                popupPositionProvider = positionProvider,
                onDismissRequest = {
                    expanded = false
                    selectOnOpen = false
                },
                properties = PopupProperties(
                    focusable = true,
                    dismissOnBackPress = true,
                    dismissOnClickOutside = true,
                ),
            ) {
                val popupSelection = rememberSelectionController()
                val scrollState = rememberScrollState()
                val cardBounds = remember { arrayOf(Rect.Zero) }
                SelectionOverlayHost(
                    controller = popupSelection,
                    protectedContentBounds = { cardBounds[0] },
                    onOutsidePress = {
                        expanded = false
                        selectOnOpen = false
                    },
                    onSearchSelected = currentOnSearchText?.let { searchCallback ->
                        { raw ->
                            expanded = false
                            selectOnOpen = false
                            popupSelection.clear()
                            searchCallback(raw)
                        }
                    },
                ) {
                    Box(
                        modifier = Modifier.padding(
                            start = OverlayHorizontalStart,
                            end = OverlayHorizontalEnd,
                            top = OverlayTop,
                            bottom = OverlayBottom,
                        ),
                    ) {
                        // The inner shadow gutter keeps the elevation shadow inside the popup
                        // window while the card below stays aligned with the original title.
                        Box(modifier = Modifier.padding(ShadowGutter)) {
                            Column(
                                modifier = Modifier
                                    .width(
                                        with(density) {
                                            (anchorBounds.width + cardPaddingPx * 2).toDp()
                                        },
                                    )
                                    .heightIn(max = with(density) { maxCardHeightPx.toDp() })
                                    .onGloballyPositioned { coordinates ->
                                        if (coordinates.isAttached) {
                                            val origin = coordinates.localToRoot(Offset.Zero)
                                            cardBounds[0] = Rect(
                                                left = origin.x,
                                                top = origin.y,
                                                right = origin.x + coordinates.size.width,
                                                bottom = origin.y + coordinates.size.height,
                                            )
                                        }
                                    }
                                    .shadow(
                                        elevation = ShadowElevationDp.dp,
                                        shape = CardShape,
                                        clip = false,
                                    )
                                    .clip(CardShape)
                                    .background(CardBackground)
                                    .border(1.dp, CardBorder, CardShape)
                                    .verticalScroll(scrollState)
                                    .padding(CardPadding),
                            ) {
                                SelectableCopyText(
                                    text = text,
                                    style = style,
                                    color = color,
                                    controller = popupSelection,
                                    startSelected = selectOnOpen,
                                    selectionColors = titleSelectionColors,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Pins the popup window so that the card's text origin (after the overlay margins, shadow
 * gutter and card padding) starts exactly at the original title's top-left. The window is
 * clamped into the visible area; when the card would overflow the bottom of a short window, it
 * flips above the title instead.
 */
private class ExpandableTitlePositionProvider(
    private val titleBoundsProvider: () -> IntRect,
    private val cardPaddingPx: Int,
    private val shadowGutterPx: Int,
    private val windowMarginPx: Int,
    private val overlayStartPx: Int,
    private val overlayTopPx: Int,
    private val overlayBottomPx: Int,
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
        val insetLeft = overlayStartPx + shadowGutterPx + cardPaddingPx
        val insetTop = overlayTopPx + shadowGutterPx + cardPaddingPx
        val maxLeft = (windowSize.width - popupContentSize.width).coerceAtLeast(0)
        val maxTop = (windowSize.height - popupContentSize.height).coerceAtLeast(0)

        val desiredLeft = titleBounds.left - insetLeft
        var top = titleBounds.top - insetTop
        if (top + popupContentSize.height > windowSize.height - windowMarginPx) {
            // Account for the window's asymmetric overlay margins so the card (not the window
            // edge) sits just above the title.
            val aboveTitle = titleBounds.top - cardPaddingPx + overlayBottomPx -
                popupContentSize.height
            if (aboveTitle >= windowMarginPx) top = aboveTitle
        }

        val left = desiredLeft.coerceIn(0, maxLeft)
        top = top.coerceIn(0, maxTop)
        return IntOffset(left, top)
    }
}
