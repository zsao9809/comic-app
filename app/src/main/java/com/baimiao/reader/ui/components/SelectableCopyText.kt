package com.baimiao.reader.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import com.baimiao.reader.ui.theme.BaimiaoTheme
import kotlinx.coroutines.delay

/**
 * Tracks which readable text blocks on a screen currently have an active selection so the
 * host screen can clear selections on scroll or intercept system back once.
 */
@Stable
class TextSelectionCoordinator {
    private var owners by mutableStateOf<Set<Any>>(emptySet())
    var clearSignal by mutableIntStateOf(0)
        private set

    val hasActiveSelection: Boolean
        get() = owners.isNotEmpty()

    fun activate(owner: Any) {
        owners = owners + owner
    }

    fun deactivate(owner: Any) {
        if (owner in owners) {
            owners = owners - owner
        }
    }

    fun clearAll() {
        clearSignal += 1
        owners = emptySet()
    }

    fun clearOthers(owner: Any) {
        if (owners.any { it !== owner }) {
            clearSignal += 1
            owners = owners.filter { it === owner }.toSet()
        }
    }
}

@Composable
fun rememberTextSelectionCoordinator(): TextSelectionCoordinator =
    remember { TextSelectionCoordinator() }

/**
 * Displays [text] as plain selectable-looking text until a long press is recognized. In
 * selection mode a read-only [BasicTextField] is used so the platform draws the selection
 * highlight, draggable handles and copy toolbar while the whole block starts selected.
 *
 * - When [onClick] is provided, the caller handles taps (used for the expandable title).
 * - When [onLongClick] is provided, the caller handles long presses (used to expand truncated
 *   blocks before selecting). Otherwise a long press enters selection mode with all text selected.
 * - [startSelected] selects the whole text when the composable first enters composition.
 * - [selectionRequest] with a non-zero value asks the composable to enter selection mode for the
 *   whole text whenever the token changes (used after expanding a collapsed description).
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
    selectionCoordinator: TextSelectionCoordinator? = null,
    onSelectionActiveChanged: ((Boolean) -> Unit)? = null,
    onSelectionInteraction: (() -> Unit)? = null,
    onCopied: (() -> Unit)? = null,
) {
    val textToolbar = LocalTextToolbar.current
    val clipboardManager = LocalClipboardManager.current
    val focusRequester = remember(text) { FocusRequester() }
    val interactionSource = remember { MutableInteractionSource() }
    val owner = remember { Any() }

    var active by remember(text) { mutableStateOf(startSelected) }
    var value by remember(text) {
        mutableStateOf(
            TextFieldValue(
                text = text,
                selection = TextRange(0, text.length),
            ),
        )
    }
    var toolbarRequest by remember(text) { mutableIntStateOf(0) }
    var fieldBounds by remember(text) { mutableStateOf(Rect.Zero) }
    var textLayout by remember(text) { mutableStateOf<TextLayoutResult?>(null) }
    var handledSelectionRequest by remember(text) { mutableIntStateOf(0) }
    var activeAtClearSignal by remember(text) {
        mutableIntStateOf(if (startSelected) selectionCoordinator?.clearSignal ?: 0 else 0)
    }

    val exitSelection: () -> Unit = {
        textToolbar.hide()
        textLayout = null
        active = false
    }
    val enterSelection: () -> Unit = {
        selectionCoordinator?.clearOthers(owner)
        activeAtClearSignal = selectionCoordinator?.clearSignal ?: 0
        value = TextFieldValue(
            text = text,
            selection = TextRange(0, text.length),
        )
        active = true
        toolbarRequest += 1
    }
    val copySelection: () -> Unit = {
        val selection = value.selection
        val start = minOf(selection.start, selection.end).coerceIn(0, text.length)
        val end = maxOf(selection.start, selection.end).coerceIn(0, text.length)
        if (end > start) {
            clipboardManager.setText(AnnotatedString(text.substring(start, end)))
        }
        onCopied?.invoke()
        exitSelection()
    }

    LaunchedEffect(selectionRequest, text) {
        if (selectionRequest != 0 && selectionRequest != handledSelectionRequest) {
            handledSelectionRequest = selectionRequest
            enterSelection()
        }
    }

    LaunchedEffect(active, selectionCoordinator?.clearSignal) {
        if (!active) return@LaunchedEffect
        val signal = selectionCoordinator?.clearSignal ?: 0
        if (signal != activeAtClearSignal) {
            exitSelection()
        }
    }

    DisposableEffect(active) {
        if (active) {
            selectionCoordinator?.activate(owner)
            onSelectionActiveChanged?.invoke(true)
            onDispose {
                selectionCoordinator?.deactivate(owner)
                textToolbar.hide()
                onSelectionActiveChanged?.invoke(false)
            }
        } else {
            onDispose {}
        }
    }

    LaunchedEffect(active, text) {
        if (!active) return@LaunchedEffect
        withFrameNanos { }
        runCatching { focusRequester.requestFocus() }
        delay(40L)
        if (active) {
            runCatching { focusRequester.requestFocus() }
        }
    }

    LaunchedEffect(active, text, toolbarRequest) {
        if (!active) return@LaunchedEffect
        // Coalesce the rapid selection updates produced while dragging a handle.
        delay(if (toolbarRequest == 0) 140L else 90L)
        if (!active) return@LaunchedEffect
        val selection = value.selection
        val start = minOf(selection.start, selection.end).coerceIn(0, text.length)
        val end = maxOf(selection.start, selection.end).coerceIn(0, text.length)
        if (start >= end) {
            textToolbar.hide()
            return@LaunchedEffect
        }
        var attempts = 0
        while ((fieldBounds.width <= 0f || textLayout == null) && attempts < 8) {
            withFrameNanos { }
            attempts += 1
        }
        if (!active) return@LaunchedEffect
        val selectionLocal = textLayout?.selectionBounds(start, end)
        val selectionInRoot = selectionLocal?.let { local ->
            Rect(
                left = local.left + fieldBounds.left,
                top = local.top + fieldBounds.top,
                right = local.right + fieldBounds.left,
                bottom = local.bottom + fieldBounds.top,
            )
        }?.takeIf { it.width > 0f && it.height > 0f }
        val rect = selectionInRoot ?: fieldBounds
        if (rect.width > 0f && rect.height > 0f) {
            textToolbar.showMenu(
                rect = rect,
                onCopyRequested = { copySelection() },
                onPasteRequested = null,
                onCutRequested = null,
                onSelectAllRequested = {
                    onSelectionInteraction?.invoke()
                    value = TextFieldValue(
                        text = text,
                        selection = TextRange(0, text.length),
                    )
                    toolbarRequest += 1
                },
            )
        }
    }

    val defaultSelectionColors = TextSelectionColors(
        handleColor = BaimiaoTheme.colors.indigo,
        backgroundColor = BaimiaoTheme.colors.indigo.copy(alpha = 0.28f),
    )
    val effectiveSelectionColors = selectionColors ?: defaultSelectionColors

    CompositionLocalProvider(LocalTextSelectionColors provides effectiveSelectionColors) {
        if (active) {
            BasicTextField(
                value = value,
                onValueChange = { updated ->
                    onSelectionInteraction?.invoke()
                    val selection = updated.selection
                    val start = selection.start.coerceIn(0, text.length)
                    val end = selection.end.coerceIn(0, text.length)
                    val wasRangeSelected = value.selection.start != value.selection.end
                    value = TextFieldValue(
                        text = text,
                        selection = TextRange(start, end),
                    )
                    if (wasRangeSelected && start == end) {
                        // A tap elsewhere (or platform copy) collapsed the range: leave selection mode.
                        exitSelection()
                    } else {
                        toolbarRequest += 1
                    }
                },
                modifier = modifier
                    .focusRequester(focusRequester)
                    .onGloballyPositioned { coordinates ->
                        val position = coordinates.positionInRoot()
                        val width = coordinates.size.width.toFloat()
                        val height = coordinates.size.height.toFloat()
                        val rect = Rect(
                            position.x,
                            position.y,
                            position.x + width,
                            position.y + height,
                        )
                        if (rect != fieldBounds) {
                            fieldBounds = rect
                        }
                    },
                readOnly = true,
                textStyle = style.copy(color = color),
                maxLines = Int.MAX_VALUE,
                onTextLayout = { result -> textLayout = result },
                cursorBrush = SolidColor(color),
                decorationBox = { innerTextField -> innerTextField() },
            )
        } else {
            val idleModifier = modifier.combinedClickable(
                interactionSource = interactionSource,
                indication = null,
                role = if (onClick != null) Role.Button else null,
                onLongClickLabel = "选择并复制",
                onLongClick = {
                    if (onLongClick != null) {
                        onLongClick()
                    } else {
                        enterSelection()
                    }
                },
                onClick = { onClick?.invoke() },
            )
            Text(
                text = text,
                modifier = idleModifier,
                color = color,
                maxLines = maxLines,
                overflow = overflow,
                style = style,
                onTextLayout = { layout -> onTextLayout?.invoke(layout) },
            )
        }
    }
}

/**
 * Computes the bounding rect of the selected range [start, end) in the text layout's local
 * coordinates. Returns null when the range is empty or cannot be measured so callers can fall
 * back to the whole field bounds.
 */
@OptIn(ExperimentalTextApi::class)
private fun TextLayoutResult.selectionBounds(start: Int, end: Int): Rect? {
    val length = layoutInput.text.length
    if (length <= 0) return null
    val from = start.coerceIn(0, length)
    val to = end.coerceIn(0, length)
    if (from >= to) return null
    return runCatching {
        val lastIndex = (to - 1).coerceIn(0, length - 1)
        val startLine = getLineForOffset(from)
        val endLine = getLineForOffset(lastIndex)
        val startCursor = getCursorRect(from)
        val lastCursor = getCursorRect(lastIndex)
        val endCursor = getCursorRect(to)
        if (startLine == endLine) {
            val lineTop = getLineTop(startLine)
            val lineBottom = getLineBottom(startLine)
            // When [to) lands at the start of the next line, getCursorRect(to) is on that next
            // line; keep the rect on the selected line instead of expanding one line too low.
            val endOnStartLine = endCursor.top >= lineTop - 0.5f &&
                endCursor.bottom <= lineBottom + 0.5f
            var left = minOf(startCursor.left, lastCursor.left)
            var right = maxOf(startCursor.left, lastCursor.left)
            if (endOnStartLine) {
                left = minOf(left, endCursor.left)
                right = maxOf(right, endCursor.left)
            } else {
                right = maxOf(right, getLineRight(startLine))
            }
            Rect(
                left = left,
                top = lineTop,
                right = right,
                bottom = lineBottom,
            )
        } else {
            val left = minOf(
                getLineLeft(startLine),
                getLineLeft(endLine),
                startCursor.left,
            )
            val right = maxOf(
                getLineRight(startLine),
                getLineRight(endLine),
            )
            Rect(
                left = left,
                top = getLineTop(startLine),
                right = right,
                bottom = getLineBottom(endLine),
            )
        }
    }.getOrNull()?.takeIf { it.width > 0f && it.height > 0f }
}
