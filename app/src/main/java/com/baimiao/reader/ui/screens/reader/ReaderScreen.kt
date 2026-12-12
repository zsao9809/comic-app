package com.baimiao.reader.ui.screens.reader

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.baimiao.reader.core.model.Chapter
import com.baimiao.reader.core.model.ReaderBackground
import com.baimiao.reader.core.model.ReaderMode
import com.baimiao.reader.core.model.ReadingDirection
import com.baimiao.reader.core.model.SourceException
import com.baimiao.reader.ui.theme.BaimiaoSerif
import com.baimiao.reader.ui.theme.BaimiaoTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

// Reader position is reported by entry identity so preloading cannot shift the page.
private enum class ReaderSheet {
    CHAPTERS,
    SETTINGS,
}

@Composable
fun ReaderScreen(
    viewModel: ReaderViewModel,
    onBack: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val view = LocalView.current
    val activity = view.context as? Activity
    val palette = readerPalette(state.readerSettings.background)
    val background = palette.canvas
    val foreground = palette.ink
    val isAppDark = BaimiaoTheme.colors.isDark
    val controls = remember { ReaderControls() }

    var chromeVisible by rememberSaveable { mutableStateOf(true) }
    var activeSheet by remember { mutableStateOf<ReaderSheet?>(null) }
    val atEndPage = state.pages.isNotEmpty() &&
        state.currentPage >= state.pages.lastIndex &&
        !state.hasNextChapter

    BackHandler(enabled = activeSheet == null) { onBack() }

    DisposableEffect(Unit) {
        val window = activity?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        controller?.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            controller?.show(WindowInsetsCompat.Type.systemBars())
            controller?.isAppearanceLightStatusBars = !isAppDark
            controller?.isAppearanceLightNavigationBars = !isAppDark
        }
    }

    androidx.compose.runtime.SideEffect {
        val controller = activity?.window?.let { WindowCompat.getInsetsController(it, view) }
        val lightIcons = state.readerSettings.background == ReaderBackground.PAPER
        controller?.isAppearanceLightStatusBars = lightIcons
        controller?.isAppearanceLightNavigationBars = lightIcons
    }

    DisposableEffect(state.readerSettings.keepScreenOn) {
        view.keepScreenOn = state.readerSettings.keepScreenOn
        onDispose { view.keepScreenOn = false }
    }

    LaunchedEffect(chromeVisible, activeSheet) {
        if (chromeVisible && activeSheet == null) {
            delay(3200)
            chromeVisible = false
        }
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(background)
            .testTag("reader_screen"),
    ) {
        when {
            state.isLoading -> ReaderLoading(
                background = background,
                foreground = foreground,
                onBack = onBack,
            )
            state.entries.isEmpty() && state.error != null -> ReaderFailure(
                message = readerErrorMessage(state.error!!),
                background = background,
                foreground = foreground,
                onRetry = viewModel::retry,
                onBack = onBack,
            )
            state.entries.isEmpty() -> ReaderLoading(
                background = background,
                foreground = foreground,
                onBack = onBack,
            )
            else -> {
                key(
                    state.readerSettings.mode,
                    state.readerSettings.direction,
                ) {
                    if (state.readerSettings.mode == ReaderMode.PAGED) {
                        PagedReader(
                            state = state,
                            background = background,
                            foreground = foreground,
                            controls = controls,
                            initialPage = state.currentItemIndex,
                            onEntryChanged = viewModel::onEntryChanged,
                            onPreloadNextChapter = viewModel::preloadNextChapter,
                            onPreloadPreviousChapter = viewModel::preloadPreviousChapter,
                            onToggleChrome = { chromeVisible = !chromeVisible },
                            onNextChapter = viewModel::nextChapter,
                            onPreviousChapter = { viewModel.previousChapter(startAtEnd = true) },
                            onBack = onBack,
                            onOpenChapters = { activeSheet = ReaderSheet.CHAPTERS },
                            onOpenSettings = { activeSheet = ReaderSheet.SETTINGS },
                            onRetryPage = viewModel::refreshPages,
                        )
                    } else {
                        VerticalReader(
                            state = state,
                            background = background,
                            foreground = foreground,
                            controls = controls,
                            initialPage = state.currentItemIndex,
                            onEntryChanged = viewModel::onEntryChanged,
                            onPreloadNextChapter = viewModel::preloadNextChapter,
                            onPreloadPreviousChapter = viewModel::preloadPreviousChapter,
                            onToggleChrome = { chromeVisible = !chromeVisible },
                            onNextChapter = viewModel::nextChapter,
                            onPreviousChapter = { viewModel.previousChapter(startAtEnd = true) },
                            onBack = onBack,
                            onOpenChapters = { activeSheet = ReaderSheet.CHAPTERS },
                            onOpenSettings = { activeSheet = ReaderSheet.SETTINGS },
                            onRetryPage = viewModel::refreshPages,
                        )
                    }
                }

                AnimatedVisibility(
                    visible = chromeVisible,
                    enter = fadeIn(tween(160)),
                    exit = fadeOut(tween(130)),
                ) {
                    ReaderChrome(
                        state = state,
                        background = background,
                        foreground = foreground,
                        accent = palette.accent,
                        atEndPage = atEndPage,
                        controls = controls,
                        mode = state.readerSettings.mode,
                        onBack = onBack,
                        onOpenChapters = { activeSheet = ReaderSheet.CHAPTERS },
                        onOpenSettings = { activeSheet = ReaderSheet.SETTINGS },
                        showPageNumber = state.readerSettings.showPageNumber,
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                if (state.isChapterLoading) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(background.copy(alpha = 0.78f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(26.dp),
                                color = foreground,
                                strokeWidth = 1.5.dp,
                            )
                            Spacer(Modifier.size(12.dp))
                            Text(
                                text = "正在翻开下一话",
                                style = MaterialTheme.typography.bodySmall,
                                color = foreground.copy(alpha = 0.62f),
                            )
                        }
                    }
                }

                if (state.error != null && state.entries.isNotEmpty() && !state.isChapterLoading) {
                    Column(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .statusBarsPadding()
                            .padding(top = 68.dp)
                            .padding(horizontal = 20.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(background.copy(alpha = 0.94f))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Text(
                            text = "章节切换失败，当前进度已保留。",
                            style = MaterialTheme.typography.bodySmall,
                            color = foreground,
                        )
                        RowActions(
                            onRetry = viewModel::retry,
                            onDismiss = viewModel::dismissError,
                            foreground = foreground,
                        )
                    }
                }
            }
        }

        if (activeSheet == ReaderSheet.CHAPTERS) {
            ReaderChapterSheet(
                chapters = state.chapters,
                currentChapterId = state.currentChapter?.id,
                background = palette.sheet,
                foreground = foreground,
                accent = palette.accent,
                onSelect = { chapter ->
                    activeSheet = null
                    viewModel.openChapter(chapter.id)
                },
                onDismiss = { activeSheet = null },
            )
        }
        if (activeSheet == ReaderSheet.SETTINGS) {
            ReaderSettingsSheet(
                settings = state.readerSettings,
                background = background,
                foreground = foreground,
                sheetColor = palette.sheet,
                onMode = viewModel::setMode,
                onDirection = viewModel::setDirection,
                onBackground = viewModel::setBackground,
                onImageFit = viewModel::setImageFit,
                onPreloadPages = viewModel::setPreloadPages,
                onDismiss = { activeSheet = null },
            )
        }
    }
}

@Composable
private fun RowActions(
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
    foreground: Color,
) {
    androidx.compose.foundation.layout.Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End,
    ) {
        TextButton(onClick = onDismiss) {
            Text("关闭", color = foreground.copy(alpha = 0.55f))
        }
        TextButton(onClick = onRetry) {
            Text("重试", color = foreground)
        }
    }
}

@Composable
private fun PagedReader(
    state: ReaderUiState,
    background: Color,
    foreground: Color,
    controls: ReaderControls,
    initialPage: Int,
    onEntryChanged: (String) -> Unit,
    onPreloadNextChapter: () -> Unit,
    onPreloadPreviousChapter: () -> Unit,
    onToggleChrome: () -> Unit,
    onNextChapter: () -> Unit,
    onPreviousChapter: () -> Unit,
    onBack: () -> Unit,
    onOpenChapters: () -> Unit,
    onOpenSettings: () -> Unit,
    onRetryPage: () -> Unit,
) {
    val totalItems = state.totalItems
    val pagerState = rememberPagerState(
        initialPage = initialPage.coerceIn(0, totalItems),
        pageCount = { totalItems + 1 },
    )
    val scope = rememberCoroutineScope()
    var zoomed by remember { mutableStateOf(false) }
    val hasNext = state.hasNextChapter || state.isPreloadingNext

    fun goForward() {
        if (pagerState.currentPage < totalItems - 1) {
            scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
        } else if (hasNext) {
            onPreloadNextChapter()
            if (totalItems > 0) {
                scope.launch { pagerState.animateScrollToPage(totalItems) }
            }
        }
    }

    fun goBackward() {
        if (pagerState.currentPage == 0) {
            if (state.hasPreviousChapter) onPreloadPreviousChapter()
        } else {
            scope.launch { pagerState.animateScrollToPage(pagerState.currentPage - 1) }
        }
    }

    LaunchedEffect(pagerState, state.entries) {
        snapshotFlow { pagerState.currentPage }
            .distinctUntilChanged()
            .collect { page ->
                (state.entries.getOrNull(page) as? ReaderEntry.Page)?.let { onEntryChanged(it.key) }
            }
    }

    LaunchedEffect(pagerState, totalItems, state.readerSettings.preloadPages) {
        snapshotFlow { pagerState.currentPage }
            .distinctUntilChanged()
            .collect { page ->
                val trigger = (totalItems - state.readerSettings.preloadPages - 1)
                    .coerceAtLeast(0)
                if (page >= trigger) onPreloadNextChapter()
            }
    }

    LaunchedEffect(pagerState, state.readerSettings.preloadPages, state.sections.firstOrNull()?.chapter?.id) {
        snapshotFlow { pagerState.currentPage }
            .distinctUntilChanged()
            .collect { page ->
                if (page <= state.readerSettings.preloadPages) onPreloadPreviousChapter()
            }
    }

    LaunchedEffect(
        pagerState,
        state.currentChapter?.id,
        state.currentPage,
        state.pages.size,
        state.windowVersion,
        state.entries,
        hasNext,
        state.hasPreviousChapter,
    ) {
        val chapterId = state.currentChapter?.id
        controls.totalPages = state.pages.size
        controls.currentPage = state.currentPage
        controls.canGoPrevious = state.currentPage > 0 || state.hasPreviousChapter
        controls.canGoNext = state.currentPage < state.pages.lastIndex || hasNext
        controls.onPrevious = { goBackward() }
        controls.onNext = { goForward() }
        controls.onSeek = { page ->
            val target = state.entries.indexOfFirst { entry ->
                entry is ReaderEntry.Page &&
                    entry.chapter.id == chapterId &&
                    entry.pageIndex == page
            }
            if (target >= 0) {
                scope.launch { pagerState.animateScrollToPage(target) }
            }
        }
    }

    LaunchedEffect(state.windowVersion) {
        if (totalItems > 0) {
            pagerState.scrollToPage(state.currentItemIndex.coerceIn(0, totalItems - 1))
        }
    }

    val accessibilityActions = listOf(
        CustomAccessibilityAction("下一页") {
            goForward()
            true
        },
        CustomAccessibilityAction("上一页") {
            goBackward()
            true
        },
        CustomAccessibilityAction("打开章节列表") {
            onOpenChapters()
            true
        },
        CustomAccessibilityAction("打开阅读设置") {
            onOpenSettings()
            true
        },
    )

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .testTag("reader_pages"),
    ) {
        val pageWidth = with(LocalDensity.current) { maxWidth.toPx() }
        ZoomableReader(
            onZoomChanged = { zoomed = it },
            verticalPanEnabled = true,
            onTap = { tap ->
                if (zoomed) {
                    onToggleChrome()
                } else {
                    val nextOnLeft = state.readerSettings.direction == ReadingDirection.RIGHT_TO_LEFT
                    when {
                        tap.x < pageWidth * 0.32f -> {
                            if (nextOnLeft) goForward() else goBackward()
                        }
                        tap.x > pageWidth * 0.68f -> {
                            if (nextOnLeft) goBackward() else goForward()
                        }
                        else -> onToggleChrome()
                    }
                }
            },
        ) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize(),
                reverseLayout = state.readerSettings.direction == ReadingDirection.RIGHT_TO_LEFT,
                beyondViewportPageCount = state.readerSettings.preloadPages,
                key = { index ->
                    if (index >= totalItems) "reader-tail:$totalItems" else state.entries[index].key
                },
            ) { pageIndex ->
                if (pageIndex >= totalItems) {
                    if (hasNext) {
                        ChapterLoadingPage(
                            background = background,
                            foreground = foreground,
                        )
                    } else {
                        ChapterEndPage(
                            background = background,
                            foreground = foreground,
                            onBack = onBack,
                        )
                    }
                } else {
                    when (val entry = state.entries[pageIndex]) {
                        is ReaderEntry.Divider -> Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(background),
                            contentAlignment = Alignment.Center,
                        ) {
                            ChapterDivider(
                                chapter = entry.chapter,
                                background = background,
                                foreground = foreground,
                            )
                        }
                        is ReaderEntry.Page -> ReaderPage(
                            page = entry.page,
                            modifier = Modifier.testTag("reader_page_${pageIndex + 1}"),
                            pageNumber = entry.pageIndex + 1,
                            totalPages = state.chapterPageCount(entry.chapter.id),
                            showPageNumber = state.readerSettings.showPageNumber,
                            fit = state.readerSettings.imageFit,
                            background = background,
                            foreground = foreground,
                            fillScreen = true,
                            customAccessibilityActions = accessibilityActions,
                            onRetryPage = onRetryPage,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun VerticalReader(
    state: ReaderUiState,
    background: Color,
    foreground: Color,
    controls: ReaderControls,
    initialPage: Int,
    onEntryChanged: (String) -> Unit,
    onPreloadNextChapter: () -> Unit,
    onPreloadPreviousChapter: () -> Unit,
    onToggleChrome: () -> Unit,
    onNextChapter: () -> Unit,
    onPreviousChapter: () -> Unit,
    onBack: () -> Unit,
    onOpenChapters: () -> Unit,
    onOpenSettings: () -> Unit,
    onRetryPage: () -> Unit,
) {
    val totalItems = state.totalItems
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = initialPage.coerceIn(0, totalItems),
    )
    val scope = rememberCoroutineScope()
    var zoomed by remember { mutableStateOf(false) }
    val hasNext = state.hasNextChapter || state.isPreloadingNext

    fun goForward() {
        if (listState.firstVisibleItemIndex < totalItems - 1) {
            scope.launch { listState.animateScrollToItem(listState.firstVisibleItemIndex + 1) }
        } else if (hasNext) {
            onPreloadNextChapter()
            scope.launch { listState.animateScrollToItem(totalItems) }
        }
    }

    fun goBackward() {
        if (listState.firstVisibleItemIndex == 0) {
            if (state.hasPreviousChapter) onPreloadPreviousChapter()
        } else {
            scope.launch { listState.animateScrollToItem(listState.firstVisibleItemIndex - 1) }
        }
    }

    LaunchedEffect(listState, state.entries) {
        snapshotFlow { listState.firstVisibleItemIndex }
            .distinctUntilChanged()
            .collect { index ->
                (state.entries.getOrNull(index) as? ReaderEntry.Page)?.let { onEntryChanged(it.key) }
            }
    }

    LaunchedEffect(listState, totalItems, state.readerSettings.preloadPages) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .distinctUntilChanged()
            .collect { last ->
                val trigger = (totalItems - 2).coerceAtLeast(0)
                if (last >= trigger) onPreloadNextChapter()
            }
    }

    LaunchedEffect(listState, state.sections.firstOrNull()?.chapter?.id) {
        snapshotFlow { listState.firstVisibleItemIndex }
            .distinctUntilChanged()
            .collect { index ->
                if (index <= 1) onPreloadPreviousChapter()
            }
    }

    LaunchedEffect(
        listState,
        state.currentChapter?.id,
        state.currentPage,
        state.pages.size,
        state.windowVersion,
        state.entries,
        hasNext,
        state.hasPreviousChapter,
    ) {
        val chapterId = state.currentChapter?.id
        controls.totalPages = state.pages.size
        controls.currentPage = state.currentPage
        controls.canGoPrevious = state.currentPage > 0 || state.hasPreviousChapter
        controls.canGoNext = state.currentPage < state.pages.lastIndex || hasNext
        controls.onPrevious = { goBackward() }
        controls.onNext = { goForward() }
        controls.onSeek = { page ->
            val target = state.entries.indexOfFirst { entry ->
                entry is ReaderEntry.Page &&
                    entry.chapter.id == chapterId &&
                    entry.pageIndex == page
            }
            if (target >= 0) {
                scope.launch { listState.animateScrollToItem(target) }
            }
        }
    }

    LaunchedEffect(state.windowVersion) {
        if (totalItems > 0) {
            listState.scrollToItem(state.currentItemIndex.coerceIn(0, totalItems - 1))
        }
    }

    val accessibilityActions = listOf(
        CustomAccessibilityAction("上一话") {
            if (state.hasPreviousChapter) onPreviousChapter()
            true
        },
        CustomAccessibilityAction("下一话") {
            if (state.hasNextChapter) onNextChapter()
            true
        },
        CustomAccessibilityAction("显示控制栏") {
            onToggleChrome()
            true
        },
    )

    ZoomableReader(
        onZoomChanged = { zoomed = it },
        verticalPanEnabled = false,
        onTap = { onToggleChrome() },
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .testTag("reader_pages"),
            verticalArrangement = Arrangement.spacedBy(state.readerSettings.pageGap.dp),
        ) {
            itemsIndexed(
                items = state.entries,
                key = { _, entry -> entry.key },
                contentType = { _, entry -> entry::class.java.name },
            ) { index, entry ->
                when (entry) {
                    is ReaderEntry.Divider -> ChapterDivider(
                        chapter = entry.chapter,
                        background = background,
                        foreground = foreground,
                    )
                    is ReaderEntry.Page -> ReaderPage(
                        page = entry.page,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("reader_page_${index + 1}"),
                        pageNumber = entry.pageIndex + 1,
                        totalPages = state.chapterPageCount(entry.chapter.id),
                        showPageNumber = state.readerSettings.showPageNumber,
                        fit = state.readerSettings.imageFit,
                        background = background,
                        foreground = foreground,
                        fillScreen = false,
                        customAccessibilityActions = accessibilityActions,
                        onRetryPage = onRetryPage,
                    )
                }
            }
            item(key = "reader-tail:$totalItems") {
                if (hasNext) {
                    ChapterLoadingPage(
                        background = background,
                        foreground = foreground,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(140.dp),
                    )
                } else {
                    ChapterEndPage(
                        background = background,
                        foreground = foreground,
                        onBack = onBack,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(360.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun ZoomableReader(
    onZoomChanged: (Boolean) -> Unit,
    verticalPanEnabled: Boolean,
    onTap: (Offset) -> Unit,
    content: @Composable () -> Unit,
) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    val zoomed = scale > 1.01f

    fun clampOffset(candidate: Offset, newScale: Float): Offset {
        if (newScale <= 1.01f) return Offset.Zero
        val maxX = (containerSize.width * (newScale - 1f) / 2f).coerceAtLeast(0f)
        val maxY = (containerSize.height * (newScale - 1f) / 2f).coerceAtLeast(0f)
        return Offset(
            x = candidate.x.coerceIn(-maxX, maxX),
            y = candidate.y.coerceIn(-maxY, maxY),
        )
    }

    LaunchedEffect(scale) { onZoomChanged(zoomed) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clipToBounds()
            .onSizeChanged { containerSize = it }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val pressedCount = event.changes.count { it.pressed }
                        if (pressedCount > 1) {
                            val zoomChange = event.calculateZoom()
                            val pan = event.calculatePan()
                            val newScale = (scale * zoomChange).coerceIn(1f, 5f)
                            if (newScale != scale || (scale > 1.01f && pan != Offset.Zero)) {
                                scale = newScale
                                offset = clampOffset(offset + pan, newScale)
                                event.changes.forEach { change ->
                                    if (change.pressed || change.positionChanged()) change.consume()
                                }
                            }
                        } else if (scale > 1.01f) {
                            val pan = event.calculatePan()
                            if (pan != Offset.Zero) {
                                if (verticalPanEnabled) {
                                    // Paged mode: one finger pans the zoomed page in both
                                    // directions and never turns the page.
                                    offset = clampOffset(offset + pan, scale)
                                    event.changes.forEach { change ->
                                        if (change.pressed || change.positionChanged()) change.consume()
                                    }
                                } else if (pan.x != 0f) {
                                    // Vertical mode: pan horizontally, but leave the event
                                    // unconsumed so LazyColumn keeps scrolling vertically.
                                    offset = clampOffset(offset + Offset(pan.x, 0f), scale)
                                }
                            }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { onTap(it) },
                    onDoubleTap = { position ->
                        if (scale > 1.01f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            scale = 2.5f
                            val focus = Offset(
                                x = (containerSize.width / 2f - position.x) * (scale - 1f),
                                y = (containerSize.height / 2f - position.y) * (scale - 1f),
                            )
                            offset = clampOffset(focus, scale)
                        }
                    },
                )
            },
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer(
                    scaleX = scale,
                    scaleY = scale,
                    translationX = offset.x,
                    translationY = offset.y,
                    transformOrigin = TransformOrigin.Center,
                ),
        ) {
            content()
        }
    }
}

@Composable
private fun ChapterDivider(
    chapter: Chapter,
    background: Color,
    foreground: Color,
    modifier: Modifier = Modifier,
) {
    val label = chapter.number?.trim()?.takeIf { it.isNotEmpty() }
        ?.let { "第${it}话" }
        ?: chapter.title
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(56.dp)
            .background(background),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = foreground.copy(alpha = 0.58f),
            fontFamily = BaimiaoSerif,
        )
    }
}

@Composable
private fun ChapterLoadingPage(
    background: Color,
    foreground: Color,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(background),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(
                modifier = Modifier.size(24.dp),
                color = foreground.copy(alpha = 0.7f),
                strokeWidth = 1.5.dp,
            )
            Spacer(Modifier.size(12.dp))
            Text(
                text = "正在加载下一话",
                style = MaterialTheme.typography.bodySmall,
                color = foreground.copy(alpha = 0.62f),
            )
        }
    }
}

@Composable
private fun ChapterEndPage(
    background: Color,
    foreground: Color,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(background),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "已经追上最新一话",
                color = foreground,
                fontFamily = BaimiaoSerif,
                fontSize = 28.sp,
            )
            Spacer(Modifier.size(10.dp))
            Text(
                text = "后面有新章节时会出现在这里。",
                style = MaterialTheme.typography.bodyMedium,
                color = foreground.copy(alpha = 0.58f),
            )
            Spacer(Modifier.size(18.dp))
            TextButton(onClick = onBack) {
                Text("返回", color = foreground.copy(alpha = 0.7f))
            }
        }
    }
}

@Composable
private fun ReaderLoading(
    background: Color,
    foreground: Color,
    onBack: () -> Unit,
) {
    Box(
        Modifier
            .fillMaxSize()
            .testTag("reader_loading"),
    ) {
        IconButton(
            onClick = onBack,
            modifier = Modifier
                .statusBarsPadding()
                .padding(8.dp)
                .size(44.dp),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                contentDescription = "返回",
                tint = foreground.copy(alpha = 0.8f),
            )
        }
        Column(
            modifier = Modifier.align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = "正在翻开",
                color = foreground.copy(alpha = 0.7f),
                fontFamily = BaimiaoSerif,
                fontSize = 28.sp,
            )
            Spacer(Modifier.size(16.dp))
            CircularProgressIndicator(
                modifier = Modifier.size(22.dp),
                color = foreground.copy(alpha = 0.6f),
                strokeWidth = 1.4.dp,
            )
        }
    }
}

@Composable
private fun ReaderFailure(
    message: String,
    background: Color,
    foreground: Color,
    onRetry: () -> Unit,
    onBack: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(background)
            .testTag("reader_error"),
    ) {
        IconButton(
            onClick = onBack,
            modifier = Modifier
                .statusBarsPadding()
                .padding(8.dp)
                .size(44.dp),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                contentDescription = "返回",
                tint = foreground.copy(alpha = 0.8f),
            )
        }
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .padding(horizontal = 40.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = "这一页没能打开",
                color = foreground,
                fontFamily = BaimiaoSerif,
                fontSize = 32.sp,
                lineHeight = 42.sp,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.size(10.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = foreground.copy(alpha = 0.55f),
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.size(22.dp))
            androidx.compose.material3.TextButton(onClick = onRetry) {
                Text("重新加载", color = foreground)
            }
        }
    }
}

private fun readerErrorMessage(error: SourceException): String = when (error) {
    is SourceException.Network -> "网络连接失败，已经下载的章节仍可离线阅读。"
    is SourceException.Timeout -> "加载超时，请稍后再试。"
    is SourceException.RateLimited -> "请求太频繁了，请休息一会儿。"
    is SourceException.NotFound -> "这一话不存在或已经被移除。"
    is SourceException.Http -> "内容源暂时不可用（${error.code}）。"
    is SourceException.Parse -> "页面数据解析失败。"
    is SourceException.Cancelled -> "加载已取消。"
    is SourceException.Unknown -> "出现了意外问题，请稍后重试。"
}
