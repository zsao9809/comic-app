package com.baimiao.reader.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.baimiao.reader.ui.theme.BaimiaoTheme
import kotlin.math.roundToInt

private val HandleTouchSize = 40.dp
private val HandleVisualSize = 20.dp
private val ToolbarGap = 8.dp
private val ToolbarBelowHandleClearance = 26.dp

/**
 * State for one selectable text block. It is created per text value by [SelectableCopyText] and
 * referenced by [SelectionController.active] while the block is selected.
 */
@Stable
class SelectionSession internal constructor(
    val text: String,
    initialColors: TextSelectionColors,
) {
    var layout by mutableStateOf<TextLayoutResult?>(null)
    var originInRoot by mutableStateOf(Offset.Zero)
    var textBoundsInRoot by mutableStateOf(Rect.Zero)
    var handleAOffset by mutableStateOf(0)
    var handleBOffset by mutableStateOf(text.length)
    val selection: TextRange
        get() = TextRange(
            minOf(handleAOffset, handleBOffset),
            maxOf(handleAOffset, handleBOffset),
        )
    var colors by mutableStateOf(initialColors)
    var dragging by mutableStateOf(false)

    internal var onCopied: (() -> Unit)? = null
    internal var expectedMaxLines: Int = Int.MAX_VALUE
    internal var expectedOverflow: TextOverflow = TextOverflow.Clip
    internal var startHandleHitRect: Rect = Rect.Zero
    internal var endHandleHitRect: Rect = Rect.Zero
    internal var toolbarHitRect: Rect = Rect.Zero

    internal fun resetHitRects() {
        startHandleHitRect = Rect.Zero
        endHandleHitRect = Rect.Zero
        toolbarHitRect = Rect.Zero
    }
}

/**
 * Single source of truth for the active text selection within a [SelectionOverlayHost].
 * Selecting a session automatically replaces any previous selection.
 */
@Stable
class SelectionController {
    var active by mutableStateOf<SelectionSession?>(null)
        private set

    var hostOriginInRoot by mutableStateOf(Offset.Zero)
        internal set

    var hostSize by mutableStateOf(IntSize.Zero)
        internal set

    var safeTopInsetPx by mutableStateOf(0)
        internal set

    var safeBottomInsetPx by mutableStateOf(0)
        internal set

    val hasActive: Boolean
        get() = active != null

    fun selectAll(session: SelectionSession) {
        if (session.text.isEmpty()) {
            clear()
            return
        }
        session.handleAOffset = 0
        session.handleBOffset = session.text.length
        session.dragging = false
        if (active !== session) {
            active?.let { previous ->
                if (previous !== session) {
                    previous.dragging = false
                    previous.resetHitRects()
                }
            }
        }
        active = session
    }

    /**
     * Moves one physical handle to [rawOffset] (0..text.length). Either handle may move freely
     * past the other one; the selection is always normalized between the two physical offsets,
     * so the handle roles (start/end) swap automatically after crossing. Dragging a handle onto
     * the exact offset currently occupied by the other handle is ignored, which keeps a minimum
     * one-character selection without swapping positions.
     */
    fun moveHandle(session: SelectionSession, handleA: Boolean, rawOffset: Int) {
        if (active !== session) return
        val length = session.text.length
        if (length == 0) {
            clear()
            return
        }
        val offset = rawOffset.coerceIn(0, length)
        if (handleA) {
            if (offset == session.handleBOffset) return
            session.handleAOffset = offset
        } else {
            if (offset == session.handleAOffset) return
            session.handleBOffset = offset
        }
    }

    fun clear() {
        active?.let { previous ->
            previous.dragging = false
            previous.resetHitRects()
        }
        active = null
    }
}

/**
 * Normalizes text selected in a text block into a search query: trims surrounding whitespace,
 * collapses every whitespace run (including newlines, tabs and full-width spaces) to a single
 * ASCII space, trims again, and caps the result to [maxLength] UTF-16 units without splitting a
 * surrogate pair. Returns an empty string for blank selections.
 */
internal fun normalizeSelectedSearchQuery(raw: String, maxLength: Int = 60): String {
    val builder = StringBuilder(raw.length)
    var pendingSpace = false
    for (ch in raw) {
        if (ch.isWhitespace()) {
            if (builder.length > 0) pendingSpace = true
        } else {
            if (pendingSpace) {
                builder.append(' ')
                pendingSpace = false
            }
            builder.append(ch)
        }
    }
    if (builder.length == 0) return ""
    val limit = maxLength.coerceAtLeast(0)
    if (limit == 0) return ""
    if (builder.length <= limit) return builder.toString()
    var cutoff = limit
    if (Character.isHighSurrogate(builder[cutoff - 1])) {
        cutoff -= 1
    }
    return builder.substring(0, cutoff)
}

@Composable
fun rememberSelectionController(): SelectionController = remember { SelectionController() }

val LocalSelectionController = staticCompositionLocalOf<SelectionController> {
    error("SelectionOverlayHost is missing above SelectableCopyText")
}

/**
 * Hosts all selectable text blocks in one window and draws the active selection highlight
 * (inside [SelectableCopyText]), handles and Copy / Search toolbar as ordinary children of
 * the same window. No nested Popup windows or platform ActionMode are used, so selection works
 * identically inline and inside the full-title Popup.
 *
 * [onSearchSelected] receives the normalized selected text when the Search toolbar action is
 * tapped; the Search action is only shown when a callback is supplied.
 *
 * [protectedContentBounds] optionally marks content (for example the popup card) that is not
 * text but should still swallow presses without invoking [onOutsidePress]. Any press outside the
 * active text, its handles, its toolbar and protected content clears the selection and then calls
 * [onOutsidePress]. Presses are observed on [PointerEventPass.Initial] and never consumed, so
 * the underlying controls and scrolling still receive them.
 */
@Composable
fun SelectionOverlayHost(
    controller: SelectionController,
    modifier: Modifier = Modifier,
    protectedContentBounds: () -> Rect = { Rect.Zero },
    onOutsidePress: (() -> Unit)? = null,
    onSearchSelected: ((String) -> Unit)? = null,
    safeTopInsetPx: Int = 0,
    safeBottomInsetPx: Int = 0,
    content: @Composable () -> Unit,
) {
    val onOutsidePressState = rememberUpdatedState(onOutsidePress)
    val protectedBoundsState = rememberUpdatedState(protectedContentBounds)
    val onSearchSelectedState = rememberUpdatedState(onSearchSelected)
    SideEffect {
        if (controller.safeTopInsetPx != safeTopInsetPx) {
            controller.safeTopInsetPx = safeTopInsetPx
        }
        if (controller.safeBottomInsetPx != safeBottomInsetPx) {
            controller.safeBottomInsetPx = safeBottomInsetPx
        }
    }
    CompositionLocalProvider(LocalSelectionController provides controller) {
        Box(
            modifier = modifier
                .onGloballyPositioned { coordinates ->
                    if (!coordinates.isAttached) return@onGloballyPositioned
                    val origin = coordinates.localToRoot(Offset.Zero)
                    if (controller.hostOriginInRoot != origin) {
                        controller.hostOriginInRoot = origin
                    }
                    if (controller.hostSize != coordinates.size) {
                        controller.hostSize = coordinates.size
                    }
                }
                .pointerInput(controller) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            if (event.type != PointerEventType.Press) continue
                            val change = event.changes.firstOrNull {
                                it.changedToDownIgnoreConsumed()
                            } ?: continue
                            val session = controller.active
                            val rootPosition = controller.hostOriginInRoot + change.position
                            if (session != null) {
                                val inInteractive = session.textBoundsInRoot.contains(rootPosition) ||
                                    session.startHandleHitRect.contains(rootPosition) ||
                                    session.endHandleHitRect.contains(rootPosition) ||
                                    session.toolbarHitRect.contains(rootPosition)
                                if (inInteractive) continue
                                controller.clear()
                            }
                            val protected = protectedBoundsState.value.invoke()
                            val insideProtected = protected.width > 0f &&
                                protected.height > 0f &&
                                protected.contains(rootPosition)
                            if (!insideProtected) {
                                onOutsidePressState.value?.invoke()
                            }
                        }
                    }
                },
        ) {
            content()
            val activeSession = controller.active
            if (activeSession != null) {
                // matchParentSize keeps the overlay children out of the host's size
                // calculation, so the Popup window stays sized to the card.
                Box(modifier = Modifier.matchParentSize()) {
                    SelectionOverlay(
                        controller = controller,
                        session = activeSession,
                        onSearchSelected = onSearchSelectedState.value,
                    )
                }
            }
        }
    }
}

/**
 * Displays [text] as plain text until a long press starts selection, then draws a custom
 * highlight over the selected range. Selection handles and the Copy / Search toolbar are
 * drawn by the surrounding [SelectionOverlayHost], in the same window.
 *
 * - When [onClick] is provided, taps while unselected call it (used for the expandable title).
 * - When [onLongClick] is provided, long presses are delegated (used to expand truncated text or
 *   open the full-title popup). Otherwise long press selects the entire block.
 * - [startSelected] selects all text once the initial layout is ready.
 * - [selectionRequest] with a changing non-zero value selects all text once a matching layout
 *   is ready (used after expanding a collapsed description).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SelectableCopyText(
    text: String,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    startSelected: Boolean = false,
    selectionRequest: Int = 0,
    selectionColors: TextSelectionColors? = null,
    controller: SelectionController = LocalSelectionController.current,
    onSelectionActiveChanged: ((Boolean) -> Unit)? = null,
    onCopied: (() -> Unit)? = null,
) {
    val haptics = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val defaultSelectionColors = TextSelectionColors(
        handleColor = BaimiaoTheme.colors.indigo,
        backgroundColor = BaimiaoTheme.colors.indigo.copy(alpha = 0.28f),
    )
    val effectiveSelectionColors = selectionColors ?: defaultSelectionColors
    val session = remember(text) {
        SelectionSession(text = text, initialColors = effectiveSelectionColors)
    }
    session.expectedMaxLines = maxLines
    session.expectedOverflow = overflow
    var handledSelectionRequest by remember(session) { mutableIntStateOf(0) }
    var longPressSelectRequest by remember(session) { mutableIntStateOf(0) }
    val isSelected = controller.active === session

    // Keep the session's snapshot state in sync with selection and callbacks.
    val currentOnSelectionActiveChanged by rememberUpdatedState(onSelectionActiveChanged)
    LaunchedEffect(isSelected) {
        currentOnSelectionActiveChanged?.invoke(isSelected)
    }

    SideEffect {
        if (session.colors != effectiveSelectionColors) {
            session.colors = effectiveSelectionColors
        }
        session.onCopied = onCopied
    }

    DisposableEffect(controller, session) {
        onDispose {
            if (controller.active === session) {
                controller.clear()
            }
        }
    }

    // Enter selection when requested, but only after the layout reflects the current text,
    // maxLines and overflow (never select against a stale ellipsized layout).
    LaunchedEffect(selectionRequest, startSelected, session, controller) {
        val isNewRequest = selectionRequest != 0 && selectionRequest != handledSelectionRequest
        if (isNewRequest) {
            handledSelectionRequest = selectionRequest
        }
        if (!startSelected && !isNewRequest) return@LaunchedEffect
        if (awaitMatchingLayout(session, text, maxLines, overflow)) {
            controller.selectAll(session)
        }
    }

    LaunchedEffect(longPressSelectRequest, session, controller) {
        if (longPressSelectRequest == 0) return@LaunchedEffect
        if (awaitMatchingLayout(session, text, maxLines, overflow)) {
            controller.selectAll(session)
        }
    }

    val selectAllForLongPress: () -> Unit = {
        val layout = session.layout
        if (layout != null && layoutMatches(layout, text, maxLines, overflow)) {
            controller.selectAll(session)
        } else {
            longPressSelectRequest += 1
        }
    }

    Box(modifier = modifier.fillMaxWidth()) {
        BasicText(
            text = text,
            modifier = Modifier
                .fillMaxWidth()
                .onGloballyPositioned { coordinates ->
                    if (!coordinates.isAttached) return@onGloballyPositioned
                    val origin = coordinates.localToRoot(Offset.Zero)
                    val bounds = Rect(
                        left = origin.x,
                        top = origin.y,
                        right = origin.x + coordinates.size.width,
                        bottom = origin.y + coordinates.size.height,
                    )
                    if (session.originInRoot != origin) {
                        session.originInRoot = origin
                    }
                    if (session.textBoundsInRoot != bounds) {
                        session.textBoundsInRoot = bounds
                    }
                }
                .drawBehind {
                    if (controller.active !== session) return@drawBehind
                    val layoutResult = session.layout ?: return@drawBehind
                    if (!layoutMatches(layoutResult, text, maxLines, overflow)) return@drawBehind
                    val range = session.selection
                    val start = range.min.coerceIn(0, text.length)
                    val end = range.max.coerceIn(0, text.length)
                    if (end > start) {
                        drawPath(
                            path = layoutResult.getPathForRange(start, end),
                            color = session.colors.backgroundColor,
                        )
                    }
                }
                .combinedClickable(
                    interactionSource = interactionSource,
                    indication = null,
                    role = if (onClick != null) Role.Button else null,
                    onLongClickLabel = "选择并复制",
                    onLongClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        if (onLongClick != null) {
                            onLongClick()
                        } else {
                            selectAllForLongPress()
                        }
                    },
                    onClick = {
                        if (controller.active === session) {
                            controller.clear()
                        } else {
                            onClick?.invoke()
                        }
                    },
                ),
            style = style.copy(color = color),
            onTextLayout = { layoutResult ->
                if (session.layout !== layoutResult) {
                    session.layout = layoutResult
                }
                onTextLayout?.invoke(layoutResult)
            },
            overflow = overflow,
            maxLines = maxLines,
        )
    }
}

@Composable
private fun SelectionOverlay(
    controller: SelectionController,
    session: SelectionSession,
    onSearchSelected: ((String) -> Unit)?,
) {
    DisposableEffect(session) {
        onDispose {
            session.toolbarHitRect = Rect.Zero
        }
    }
    val layout = session.layout
    val length = session.text.length
    if (layout == null ||
        length == 0 ||
        !layoutMatches(layout, session.text, session.expectedMaxLines, session.expectedOverflow) ||
        layout.layoutInput.text.length != length
    ) {
        LaunchedEffect(controller, session) {
            if (controller.active === session) {
                controller.clear()
            }
        }
        return
    }
    val selection = session.selection
    val start = selection.min.coerceIn(0, length)
    val end = selection.max.coerceIn(0, length)
    if (end <= start) {
        LaunchedEffect(controller, session) {
            if (controller.active === session) {
                controller.clear()
            }
        }
        return
    }

    val clipboardManager = LocalClipboardManager.current
    val density = LocalDensity.current
    var toolbarSize by remember(session) { mutableStateOf(IntSize.Zero) }

    val hostOrigin = controller.hostOriginInRoot
    val textOriginInHost = session.originInRoot - hostOrigin
    val aOffset = session.handleAOffset.coerceIn(0, length)
    val bOffset = session.handleBOffset.coerceIn(0, length)
    val aIsStartRole = aOffset <= bOffset
    val anchorAText = selectionHandleAnchor(layout, aOffset, isStart = aIsStartRole)
    val anchorBText = selectionHandleAnchor(layout, bOffset, isStart = !aIsStartRole)
    if (!anchorAText.isSpecified || !anchorBText.isSpecified) {
        LaunchedEffect(controller, session) {
            if (controller.active === session) {
                controller.clear()
            }
        }
        return
    }

    val leftA = handlePointsLeft(layout, aOffset, isStartRole = aIsStartRole, length = length)
    val leftB = handlePointsLeft(layout, bOffset, isStartRole = !aIsStartRole, length = length)
    val anchorA = textOriginInHost + anchorAText
    val anchorB = textOriginInHost + anchorBText

    SelectionHandle(
        controller = controller,
        session = session,
        handleIsA = true,
        isLeft = leftA,
        anchorInHost = anchorA,
    )
    SelectionHandle(
        controller = controller,
        session = session,
        handleIsA = false,
        isLeft = leftB,
        anchorInHost = anchorB,
    )

    if (!session.dragging) {
        val firstCharOffset = start.coerceIn(0, length - 1)
        val lastCharOffset = (end - 1).coerceIn(0, length - 1)
        val startLine = layout.getLineForOffset(firstCharOffset)
        val endLine = layout.getLineForOffset(lastCharOffset)
        val selectionTop = textOriginInHost.y + layout.getLineTop(startLine)
        val selectionBottom = textOriginInHost.y + layout.getLineBottom(endLine)

        val firstLineEnd = layout.getLineEnd(startLine, true)
        val firstLineSelectionEnd = minOf(end, firstLineEnd)
        val lastCharOnFirstLine = (firstLineSelectionEnd - 1).coerceIn(firstCharOffset, length - 1)
        val firstBox = layout.getBoundingBox(firstCharOffset)
        val lastBox = layout.getBoundingBox(lastCharOnFirstLine)
        val segmentWidth = maxOf(firstBox.right, lastBox.right) - minOf(firstBox.left, lastBox.left)
        val segmentCenterX = if (segmentWidth > 0.5f) {
            (minOf(firstBox.left, lastBox.left) + maxOf(firstBox.right, lastBox.right)) / 2f
        } else {
            (layout.getLineLeft(startLine) + layout.getLineRight(startLine)) / 2f
        }
        val selectionCenterX = textOriginInHost.x + segmentCenterX

        val toolbarWidth = toolbarSize.width
        val toolbarHeight = toolbarSize.height
        val hostWidth = controller.hostSize.width.toFloat()
        val hostHeight = controller.hostSize.height.toFloat()
        val gapPx = with(density) { ToolbarGap.toPx() }
        val handleClearancePx = with(density) { ToolbarBelowHandleClearance.toPx() }

        val maxLeft = (hostWidth - toolbarWidth).coerceAtLeast(0f)
        val toolbarLeft = (selectionCenterX - toolbarWidth / 2f).coerceIn(0f, maxLeft)
        val marginPx = with(density) { 8.dp.toPx() }
        val minTop = controller.safeTopInsetPx + marginPx
        val maxTop = (hostHeight - controller.safeBottomInsetPx - toolbarHeight - marginPx)
            .coerceAtLeast(minTop)
        val aboveTop = selectionTop - gapPx - toolbarHeight
        val belowTop = selectionBottom + handleClearancePx
        val toolbarTop = when {
            aboveTop >= minTop -> aboveTop
            belowTop + toolbarHeight <=
                hostHeight - controller.safeBottomInsetPx - marginPx -> belowTop
            else -> minTop
        }.coerceIn(minTop, maxTop)
        val toolbarOffset = IntOffset(
            toolbarLeft.roundToInt(),
            toolbarTop.roundToInt(),
        )

        SelectionToolbar(
            onCopy = {
                val currentText = session.text
                val current = session.selection
                val copyStart = current.min.coerceIn(0, currentText.length)
                val copyEnd = current.max.coerceIn(0, currentText.length)
                if (copyEnd > copyStart) {
                    clipboardManager.setText(
                        AnnotatedString(currentText.substring(copyStart, copyEnd)),
                    )
                }
                session.onCopied?.invoke()
                controller.clear()
            },
            onSearch = onSearchSelected?.let { searchCallback ->
                {
                    val currentText = session.text
                    val current = session.selection
                    val searchStart = current.min.coerceIn(0, currentText.length)
                    val searchEnd = current.max.coerceIn(0, currentText.length)
                    val query = if (searchEnd > searchStart) {
                        normalizeSelectedSearchQuery(currentText.substring(searchStart, searchEnd))
                    } else {
                        ""
                    }
                    if (query.isNotEmpty()) {
                        controller.clear()
                        searchCallback(query)
                    }
                }
            },
            modifier = Modifier
                .offset { toolbarOffset }
                .alpha(if (toolbarSize.width > 0) 1f else 0f)
                .onSizeChanged { size ->
                    if (toolbarSize != size) {
                        toolbarSize = size
                    }
                }
                .onGloballyPositioned { coordinates ->
                    if (coordinates.isAttached) {
                        val origin = coordinates.localToRoot(Offset.Zero)
                        session.toolbarHitRect = Rect(
                            left = origin.x,
                            top = origin.y,
                            right = origin.x + coordinates.size.width,
                            bottom = origin.y + coordinates.size.height,
                        )
                    }
                },
        )
    }
}

@Composable
private fun SelectionHandle(
    controller: SelectionController,
    session: SelectionSession,
    handleIsA: Boolean,
    isLeft: Boolean,
    anchorInHost: Offset,
) {
    val density = LocalDensity.current
    val touchSizePx = with(density) { HandleTouchSize.roundToPx() }
    val handleCoordinates = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val boxOffset = IntOffset(
        x = (anchorInHost.x - touchSizePx / 2f).roundToInt(),
        y = anchorInHost.y.roundToInt(),
    )

    DisposableEffect(session, handleIsA) {
        onDispose {
            if (handleIsA) {
                session.startHandleHitRect = Rect.Zero
            } else {
                session.endHandleHitRect = Rect.Zero
            }
        }
    }

    Box(
        modifier = Modifier
            .offset { boxOffset }
            .size(HandleTouchSize)
            .testTag(if (handleIsA) "selection_handle_start" else "selection_handle_end")
            .onGloballyPositioned { coordinates ->
                handleCoordinates[0] = coordinates
                if (coordinates.isAttached) {
                    val origin = coordinates.localToRoot(Offset.Zero)
                    val rect = Rect(
                        left = origin.x,
                        top = origin.y,
                        right = origin.x + coordinates.size.width,
                        bottom = origin.y + coordinates.size.height,
                    )
                    if (handleIsA) {
                        session.startHandleHitRect = rect
                    } else {
                        session.endHandleHitRect = rect
                    }
                }
            }
            .pointerInput(controller, session, handleIsA) {
                detectDragGestures(
                    onDragStart = { startOffset ->
                        session.dragging = true
                        session.toolbarHitRect = Rect.Zero
                        val coordinates = handleCoordinates[0]
                        if (coordinates != null && coordinates.isAttached) {
                            updateSelectionFromRoot(
                                controller = controller,
                                session = session,
                                handleIsA = handleIsA,
                                rootPosition = coordinates.localToRoot(startOffset),
                            )
                        }
                    },
                    onDrag = { change, _ ->
                        change.consume()
                        val coordinates = handleCoordinates[0]
                        if (coordinates != null && coordinates.isAttached) {
                            updateSelectionFromRoot(
                                controller = controller,
                                session = session,
                                handleIsA = handleIsA,
                                rootPosition = coordinates.localToRoot(change.position),
                            )
                        }
                    },
                    onDragEnd = { session.dragging = false },
                    onDragCancel = { session.dragging = false },
                )
            }
            .drawBehind {
                drawSelectionTeardrop(
                    color = session.colors.handleColor,
                    isLeft = isLeft,
                    visualSizePx = HandleVisualSize.toPx(),
                )
            },
    )
}

@Composable
private fun SelectionToolbar(
    onCopy: () -> Unit,
    onSearch: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(6.dp)
    Row(
        modifier = modifier
            .testTag("selection_toolbar")
            .shadow(elevation = 6.dp, shape = shape, clip = false)
            .clip(shape)
            .background(BaimiaoTheme.colors.paperRaised)
            .border(0.6.dp, BaimiaoTheme.colors.rule, shape)
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SelectionToolbarAction(
            label = "复制",
            onClick = onCopy,
            modifier = Modifier.testTag("selection_copy"),
        )
        if (onSearch != null) {
            Box(
                modifier = Modifier
                    .padding(vertical = 10.dp)
                    .width(0.6.dp)
                    .height(20.dp)
                    .background(BaimiaoTheme.colors.rule),
            )
            SelectionToolbarAction(
                label = "搜索",
                onClick = onSearch,
                modifier = Modifier.testTag("selection_search"),
            )
        }
    }
}

@Composable
private fun SelectionToolbarAction(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = BaimiaoTheme.colors.indigo,
            maxLines = 1,
        )
    }
}

private fun DrawScope.drawSelectionTeardrop(
    color: Color,
    isLeft: Boolean,
    visualSizePx: Float,
) {
    val radius = visualSizePx / 2f
    val anchorX = size.width / 2f
    val top = 0f
    val path = Path()
    if (isLeft) {
        path.addRect(Rect(anchorX - radius, top, anchorX, top + radius))
        path.addOval(Rect(anchorX - 2f * radius, top, anchorX, top + 2f * radius))
    } else {
        path.addRect(Rect(anchorX, top, anchorX + radius, top + radius))
        path.addOval(Rect(anchorX, top, anchorX + 2f * radius, top + 2f * radius))
    }
    drawPath(path = path, color = color)
}

private fun updateSelectionFromRoot(
    controller: SelectionController,
    session: SelectionSession,
    handleIsA: Boolean,
    rootPosition: Offset,
) {
    if (controller.active !== session) return
    val layout = session.layout ?: return
    if (!layoutMatches(layout, session.text, session.expectedMaxLines, session.expectedOverflow)) {
        return
    }
    val textLength = session.text.length
    if (textLength == 0) return
    val width = layout.size.width.toFloat()
    val height = layout.size.height.toFloat()
    if (width <= 0f || height <= 0f) return
    val localPosition = rootPosition - session.originInRoot
    val clampedPosition = Offset(
        x = localPosition.x.coerceIn(0f, width),
        y = localPosition.y.coerceIn(0f, height),
    )
    val offset = layout.getOffsetForPosition(clampedPosition).coerceIn(0, textLength)
    controller.moveHandle(session, handleA = handleIsA, rawOffset = offset)
}

private fun handlePointsLeft(
    layout: TextLayoutResult,
    offset: Int,
    isStartRole: Boolean,
    length: Int,
): Boolean {
    val directionOffset = if (isStartRole) offset else offset - 1
    val safeOffset = directionOffset.coerceIn(0, (length - 1).coerceAtLeast(0))
    val direction = layout.getBidiRunDirection(safeOffset)
    return if (isStartRole) {
        direction == ResolvedTextDirection.Ltr
    } else {
        direction == ResolvedTextDirection.Rtl
    }
}

private fun selectionHandleAnchor(
    layout: TextLayoutResult,
    offset: Int,
    isStart: Boolean,
): Offset {
    val length = layout.layoutInput.text.length
    if (length <= 0) return Offset.Unspecified
    val safeOffset = offset.coerceIn(0, length)
    val line = layout.getLineForOffset(safeOffset)
    if (line !in 0 until layout.lineCount) return Offset.Unspecified
    val directionOffset = if (isStart) {
        safeOffset
    } else {
        (safeOffset - 1).coerceAtLeast(0)
    }.coerceIn(0, length - 1)
    val primaryDirection =
        layout.getBidiRunDirection(directionOffset) == layout.getParagraphDirection(directionOffset)
    val x = layout.getHorizontalPosition(safeOffset, primaryDirection)
        .coerceIn(0f, layout.size.width.toFloat())
    val y = layout.getLineBottom(line)
        .coerceIn(0f, layout.size.height.toFloat())
    return Offset(x, y)
}

private fun layoutMatches(
    layout: TextLayoutResult,
    text: String,
    maxLines: Int,
    overflow: TextOverflow,
): Boolean {
    val input = layout.layoutInput
    return input.text.text == text &&
        input.maxLines == maxLines &&
        input.overflow == overflow &&
        !layout.hasVisualOverflow
}

private suspend fun awaitMatchingLayout(
    session: SelectionSession,
    text: String,
    maxLines: Int,
    overflow: TextOverflow,
    maxFrames: Int = 30,
): Boolean {
    var frames = 0
    while (frames <= maxFrames) {
        val layout = session.layout
        if (layout != null && layoutMatches(layout, text, maxLines, overflow)) {
            return true
        }
        withFrameNanos { }
        frames++
    }
    return false
}
