package com.baimiao.reader.ui.screens.reader

import android.app.Activity
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.ScrollableState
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
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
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
import com.baimiao.reader.core.model.ImageFit
import com.baimiao.reader.core.model.ReaderBackground
import com.baimiao.reader.core.model.ReaderMode
import com.baimiao.reader.core.model.ReadingDirection
import com.baimiao.reader.core.model.SourceException
import com.baimiao.reader.core.model.toUserMessage
import com.baimiao.reader.ui.theme.BaimiaoSerif
import com.baimiao.reader.ui.theme.BaimiaoTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield

// Reader position is reported by entry identity so preloading cannot shift the page.
private enum class ReaderSheet {
    CHAPTERS,
    SETTINGS,
}

internal const val READER_WINDOW_VERSION_UNSYNCED = -1

internal enum class ReaderPagedTapAction {
    FORWARD,
    BACKWARD,
    TOGGLE_CHROME,
}

internal fun readerPagedTapAction(
    tapX: Float,
    pageWidth: Float,
    nextOnLeft: Boolean,
): ReaderPagedTapAction = when {
    tapX < pageWidth * 0.32f ->
        if (nextOnLeft) ReaderPagedTapAction.FORWARD else ReaderPagedTapAction.BACKWARD
    tapX > pageWidth * 0.68f ->
        if (nextOnLeft) ReaderPagedTapAction.BACKWARD else ReaderPagedTapAction.FORWARD
    else -> ReaderPagedTapAction.TOGGLE_CHROME
}

internal fun readerWindowIsSynced(
    syncedWindowVersion: Int,
    windowVersion: Int,
): Boolean = syncedWindowVersion == windowVersion

internal fun readerWindowSyncTargetIndex(
    currentItemIndex: Int,
    totalItems: Int,
): Int? = if (totalItems <= 0) {
    null
} else {
    currentItemIndex.coerceIn(0, totalItems - 1)
}

internal enum class ReaderSeekAnimationOutcome {
    COMPLETED,
    INTERRUPTED,
}

/**
 * Runs one programmatic seek animation. Compose's scroll mutator reports a competing user
 * gesture or scroll as CancellationException without cancelling the calling effect, so treat that
 * as an interruption while still propagating real effect cancellation (key changes/disposal).
 */
internal suspend fun runReaderSeekAnimation(
    animate: suspend () -> Unit,
): ReaderSeekAnimationOutcome = try {
    animate()
    ReaderSeekAnimationOutcome.COMPLETED
} catch (cancelled: CancellationException) {
    if (!currentCoroutineContext().isActive) throw cancelled
    ReaderSeekAnimationOutcome.INTERRUPTED
}

/**
 * Retries a programmatic sync scroll when a higher-priority mutator (such as a user gesture)
 * interrupts it. Real cancellation of the calling effect is always rethrown.
 */
internal suspend fun retryReaderScrollSync(
    awaitIdle: suspend () -> Unit,
    scroll: suspend () -> Unit,
) {
    while (true) {
        try {
            scroll()
            return
        } catch (cancelled: CancellationException) {
            if (!currentCoroutineContext().isActive) throw cancelled
            awaitIdle()
        }
    }
}

private suspend fun awaitReaderScrollIdle(scrollableState: ScrollableState) {
    // Yield once so a mutator that just interrupted us can publish its scrolling state before we
    // inspect it, avoiding a tight retry spin on a transiently idle snapshot.
    yield()
    snapshotFlow { scrollableState.isScrollInProgress }
        .first { inProgress -> !inProgress }
}

private data class ZoomResetKey(
    val chapterId: String?,
    val entryKey: String?,
    val windowVersion: Int,
    val tick: Int,
)

internal data class ChapterEndNotice(
    val title: String,
    val subtitle: String,
    val actionLabel: String?,
)

internal fun chapterTransitionMessage(state: ReaderUiState): String {
    val current = state.currentChapter ?: return "正在翻开"
    val targetId = state.chapterLoadTargetId ?: return "正在翻开"
    if (targetId == current.id) return "正在重新载入本章"
    val currentIndex = state.chapters.indexOfFirst { it.id == current.id }
    val targetIndex = state.chapters.indexOfFirst { it.id == targetId }
    return when {
        currentIndex >= 0 && targetIndex >= 0 && targetIndex < currentIndex -> "正在翻开上一话"
        currentIndex >= 0 && targetIndex >= 0 && targetIndex > currentIndex -> "正在翻开下一话"
        else -> "正在打开章节"
    }
}

internal fun chapterEndNotice(
    catalogFailed: Boolean,
    isCatalogLoading: Boolean,
    isLocalOnly: Boolean,
): ChapterEndNotice = when {
    isCatalogLoading -> ChapterEndNotice(
        title = "正在加载章节列表",
        subtitle = "稍候片刻，正在获取后续章节。",
        actionLabel = null,
    )
    isLocalOnly -> ChapterEndNotice(
        title = "仅显示已下载章节",
        subtitle = "联网后可以重试加载完整目录。",
        actionLabel = "重试",
    )
    catalogFailed -> ChapterEndNotice(
        title = "后续章节加载失败",
        subtitle = "章节目录暂时没能加载，可以重试获取完整目录。",
        actionLabel = "重试",
    )
    else -> ChapterEndNotice(
        title = "已经追上最新一话",
        subtitle = "后面有新章节时会出现在这里。",
        actionLabel = null,
    )
}

internal fun readerErrorBannerMessage(context: ReaderErrorContext?): String = when (context) {
    ReaderErrorContext.PAGE_REFRESH -> "页面刷新失败，当前进度已保留。"
    ReaderErrorContext.PRELOAD_NEXT -> "后续章节加载失败，当前进度已保留。"
    ReaderErrorContext.PRELOAD_PREVIOUS -> "上一话加载失败，当前进度已保留。"
    ReaderErrorContext.INITIAL -> "加载失败，请稍后重试。"
    else -> "章节切换失败，当前进度已保留。"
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
    var activeSheet by rememberSaveable { mutableStateOf<ReaderSheet?>(null) }
    var chromeInteraction by remember { mutableIntStateOf(0) }
    var isScrubbing by remember { mutableStateOf(false) }
    var zoomResetTick by remember { mutableIntStateOf(0) }
    val resetZoom: () -> Unit = { zoomResetTick++ }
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

    DisposableEffect(activity, state.readerSettings.brightness) {
        val window = activity?.window
        val previousBrightness = window?.attributes?.screenBrightness
        if (window != null) {
            val params = window.attributes
            params.screenBrightness = state.readerSettings.brightness
                .takeIf { it >= 0f }
                ?.coerceIn(0f, 1f)
                ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            window.attributes = params
        }
        onDispose {
            if (window != null && previousBrightness != null) {
                val params = window.attributes
                params.screenBrightness = previousBrightness
                window.attributes = params
            }
        }
    }

    LaunchedEffect(
        chromeVisible,
        activeSheet,
        chromeInteraction,
        isScrubbing,
        state.isChapterLoading,
    ) {
        if (
            chromeVisible &&
            activeSheet == null &&
            !isScrubbing &&
            !state.isChapterLoading
        ) {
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
                            zoomResetToken = zoomResetTick,
                            onResetZoom = resetZoom,
                            onEntryChanged = viewModel::onEntryChanged,
                            onPreloadNextChapter = viewModel::preloadNextChapter,
                            onPreloadPreviousChapter = viewModel::preloadPreviousChapter,
                            onToggleChrome = { chromeVisible = !chromeVisible },
                            onNextChapter = {
                                resetZoom()
                                viewModel.nextChapter()
                            },
                            onPreviousChapter = {
                                resetZoom()
                                viewModel.previousChapter(startAtEnd = true)
                            },
                            onBack = onBack,
                            onOpenChapters = { activeSheet = ReaderSheet.CHAPTERS },
                            onOpenSettings = { activeSheet = ReaderSheet.SETTINGS },
                            onRetryPage = { chapterId, pageIndex ->
                                viewModel.refreshPages(chapterId, pageIndex)
                            },
                            onRetryCatalog = viewModel::retryCatalog,
                            isRefreshingPages = state.isRefreshingPages,
                            pageRefreshVersion = state.pageRefreshVersion,
                        )
                    } else {
                        VerticalReader(
                            state = state,
                            background = background,
                            foreground = foreground,
                            controls = controls,
                            initialPage = state.currentItemIndex,
                            zoomResetToken = zoomResetTick,
                            onResetZoom = resetZoom,
                            onEntryChanged = viewModel::onEntryChanged,
                            onVerticalScrollPositionChanged = viewModel::onVerticalScrollPositionChanged,
                            onPreloadNextChapter = viewModel::preloadNextChapter,
                            onPreloadPreviousChapter = viewModel::preloadPreviousChapter,
                            onToggleChrome = { chromeVisible = !chromeVisible },
                            onNextChapter = {
                                resetZoom()
                                viewModel.nextChapter()
                            },
                            onPreviousChapter = {
                                resetZoom()
                                viewModel.previousChapter(startAtEnd = true)
                            },
                            onBack = onBack,
                            onOpenChapters = { activeSheet = ReaderSheet.CHAPTERS },
                            onOpenSettings = { activeSheet = ReaderSheet.SETTINGS },
                            onRetryPage = { chapterId, pageIndex ->
                                viewModel.refreshPages(chapterId, pageIndex)
                            },
                            onRetryCatalog = viewModel::retryCatalog,
                            isRefreshingPages = state.isRefreshingPages,
                            pageRefreshVersion = state.pageRefreshVersion,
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
                        onOpenChapters = {
                            chromeInteraction++
                            activeSheet = ReaderSheet.CHAPTERS
                        },
                        onOpenSettings = {
                            chromeInteraction++
                            activeSheet = ReaderSheet.SETTINGS
                        },
                        onRetryCatalog = {
                            chromeInteraction++
                            viewModel.retryCatalog()
                        },
                        onInteraction = { chromeInteraction++ },
                        onScrubbingChanged = { isScrubbing = it },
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
                                text = chapterTransitionMessage(state),
                                style = MaterialTheme.typography.bodySmall,
                                color = foreground.copy(alpha = 0.8f),
                            )
                        }
                    }
                }

                if (state.error != null && state.entries.isNotEmpty() && !state.isChapterLoading) {
                    Column(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .displayCutoutPadding()
                            .statusBarsPadding()
                            .padding(top = 68.dp)
                            .padding(horizontal = 20.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(background.copy(alpha = 0.94f))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Text(
                            text = readerErrorBannerMessage(state.errorContext),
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
                catalogFailed = state.catalogFailed,
                isLocalOnly = state.isLocalOnly,
                isCatalogLoading = state.isCatalogLoading,
                onRetryCatalog = viewModel::retryCatalog,
                onSelect = { chapter ->
                    activeSheet = null
                    chromeInteraction++
                    resetZoom()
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
                onPageGap = viewModel::setPageGap,
                onShowPageNumber = viewModel::setShowPageNumber,
                onKeepScreenOn = viewModel::setKeepScreenOn,
                onDataSaver = viewModel::setDataSaver,
                onBrightness = viewModel::setBrightness,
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
            Text("关闭", color = foreground.copy(alpha = 0.8f))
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
    onRetryPage: (chapterId: String, pageIndex: Int) -> Unit,
    onRetryCatalog: () -> Unit,
    isRefreshingPages: Boolean,
    pageRefreshVersion: Int,
    zoomResetToken: Int,
    onResetZoom: () -> Unit,
) {
    val totalItems = state.totalItems
    val pagerState = rememberPagerState(
        initialPage = initialPage.coerceIn(0, totalItems),
        pageCount = { totalItems + 1 },
    )
    val scope = rememberCoroutineScope()
    val seekGeneration = remember { ReaderSeekGeneration() }
    var seekRequest by remember { mutableStateOf<ReaderSeekRequest?>(null) }
    var syncedWindowVersion by remember {
        mutableIntStateOf(READER_WINDOW_VERSION_UNSYNCED)
    }
    val currentOnEntryChanged by rememberUpdatedState(onEntryChanged)
    val currentOnPreloadNextChapter by rememberUpdatedState(onPreloadNextChapter)
    val currentOnPreloadPreviousChapter by rememberUpdatedState(onPreloadPreviousChapter)
    DisposableEffect(Unit) {
        onDispose {
            seekGeneration.begin()
            controls.activeSeekTarget = null
        }
    }
    var zoomed by remember { mutableStateOf(false) }
    var pendingPreviousFromChapter by remember { mutableStateOf<String?>(null) }
    var pendingNextFromChapter by remember { mutableStateOf<String?>(null) }
    val hasNext = state.hasNextChapter || state.isPreloadingNext

    fun entryIndexForPage(chapterId: String?, pageIndex: Int): Int {
        if (chapterId == null) return -1
        return state.entries.indexOfFirst { entry ->
            entry is ReaderEntry.Page &&
                entry.chapter.id == chapterId &&
                entry.pageIndex == pageIndex
        }
    }

    fun lastPageEntryIndex(chapterId: String?): Int {
        if (chapterId == null) return -1
        return state.entries.indexOfLast { entry ->
            entry is ReaderEntry.Page && entry.chapter.id == chapterId
        }
    }

    fun firstPageEntryIndex(chapterId: String?): Int {
        if (chapterId == null) return -1
        return state.entries.indexOfFirst { entry ->
            entry is ReaderEntry.Page &&
                entry.chapter.id == chapterId &&
                entry.pageIndex == 0
        }
    }

    fun goForward() {
        controls.activeSeekTarget = null
        val chapterId = state.currentChapter?.id
        val nextInChapter = entryIndexForPage(chapterId, state.currentPage + 1)
        if (nextInChapter >= 0) {
            onResetZoom()
            scope.launch { pagerState.animateScrollToPage(nextInChapter) }
            return
        }
        if (!hasNext) return
        val nextChapterId = state.nextChapter?.id
        val nextFirst = firstPageEntryIndex(nextChapterId)
        onResetZoom()
        if (nextFirst >= 0) {
            scope.launch { pagerState.animateScrollToPage(nextFirst) }
        } else {
            pendingNextFromChapter = chapterId
            onPreloadNextChapter()
            if (totalItems > 0) {
                scope.launch { pagerState.animateScrollToPage(totalItems) }
            }
        }
    }

    fun goBackward() {
        controls.activeSeekTarget = null
        val chapterId = state.currentChapter?.id
        val previousInChapter = entryIndexForPage(chapterId, state.currentPage - 1)
        if (previousInChapter >= 0) {
            onResetZoom()
            scope.launch { pagerState.animateScrollToPage(previousInChapter) }
            return
        }
        if (!state.hasPreviousChapter) return
        val previousChapterId = state.previousChapter?.id
        val previousLast = lastPageEntryIndex(previousChapterId)
        onResetZoom()
        if (previousLast >= 0) {
            scope.launch { pagerState.animateScrollToPage(previousLast) }
        } else {
            pendingPreviousFromChapter = chapterId
            onPreloadPreviousChapter()
        }
    }

    LaunchedEffect(
        state.entries,
        state.chapters,
        state.currentChapter?.id,
        state.currentPage,
        pendingPreviousFromChapter,
        state.isPreloadingPrevious,
        state.error,
    ) {
        val fromChapter = pendingPreviousFromChapter ?: return@LaunchedEffect
        if (state.currentChapter?.id != fromChapter || state.currentPage != 0) {
            pendingPreviousFromChapter = null
            return@LaunchedEffect
        }
        val previousLast = lastPageEntryIndex(state.previousChapter?.id)
        if (previousLast >= 0) {
            pendingPreviousFromChapter = null
            pagerState.animateScrollToPage(previousLast)
        } else if (!state.isPreloadingPrevious) {
            pendingPreviousFromChapter = null
        }
    }

    LaunchedEffect(
        state.entries,
        state.chapters,
        state.currentChapter?.id,
        state.currentPage,
        pendingNextFromChapter,
        state.isPreloadingNext,
        state.error,
    ) {
        val fromChapter = pendingNextFromChapter ?: return@LaunchedEffect
        if (state.currentChapter?.id != fromChapter || state.currentPage != state.pages.lastIndex) {
            pendingNextFromChapter = null
            return@LaunchedEffect
        }
        val nextFirst = firstPageEntryIndex(state.nextChapter?.id)
        if (nextFirst >= 0) {
            pendingNextFromChapter = null
            pagerState.animateScrollToPage(nextFirst)
        } else if (!state.isPreloadingNext) {
            pendingNextFromChapter = null
        }
    }

    LaunchedEffect(
        pagerState,
        state.entries,
        syncedWindowVersion,
        state.windowVersion,
    ) {
        if (!readerWindowIsSynced(syncedWindowVersion, state.windowVersion)) {
            return@LaunchedEffect
        }
        snapshotFlow { pagerState.currentPage }
            .distinctUntilChanged()
            .collect { page ->
                (state.entries.getOrNull(page) as? ReaderEntry.Page)
                    ?.let { currentOnEntryChanged(it.key) }
            }
    }

    LaunchedEffect(
        pagerState,
        totalItems,
        state.chapters,
        state.hasNextChapter,
        state.readerSettings.preloadPages,
        syncedWindowVersion,
        state.windowVersion,
    ) {
        if (!readerWindowIsSynced(syncedWindowVersion, state.windowVersion)) {
            return@LaunchedEffect
        }
        snapshotFlow { pagerState.currentPage }
            .distinctUntilChanged()
            .collect { page ->
                val trigger = (totalItems - state.readerSettings.preloadPages - 1)
                    .coerceAtLeast(0)
                if (page >= trigger) currentOnPreloadNextChapter()
            }
    }

    LaunchedEffect(
        pagerState,
        state.readerSettings.preloadPages,
        state.sections.firstOrNull()?.chapter?.id,
        state.chapters,
        state.hasPreviousChapter,
        syncedWindowVersion,
        state.windowVersion,
    ) {
        if (!readerWindowIsSynced(syncedWindowVersion, state.windowVersion)) {
            return@LaunchedEffect
        }
        snapshotFlow { pagerState.currentPage }
            .distinctUntilChanged()
            .collect { page ->
                if (page <= state.readerSettings.preloadPages) {
                    currentOnPreloadPreviousChapter()
                }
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
            val destination = chapterId?.let {
                ReaderSeekDestination(chapterId = it, pageIndex = page)
            }
            if (
                destination != null &&
                readerSeekDestinationIndex(state.entries, destination) >= 0
            ) {
                onResetZoom()
                val token = seekGeneration.begin()
                controls.activeSeekTarget = page
                seekRequest = ReaderSeekRequest(
                    token = token,
                    destination = destination,
                    windowVersion = state.windowVersion,
                )
            } else {
                seekGeneration.begin()
                controls.activeSeekTarget = null
                seekRequest = null
            }
        }
    }

    LaunchedEffect(seekRequest, state.entries, state.windowVersion) {
        val request = seekRequest ?: return@LaunchedEffect
        if (!seekGeneration.isCurrent(request.token)) {
            if (seekRequest == request) seekRequest = null
            return@LaunchedEffect
        }
        if (request.windowVersion != state.windowVersion) {
            controls.activeSeekTarget = null
            if (seekRequest == request) seekRequest = null
            return@LaunchedEffect
        }
        val targetIndex = readerSeekDestinationIndex(state.entries, request.destination)
        if (targetIndex < 0) {
            controls.activeSeekTarget = null
            if (seekRequest == request) seekRequest = null
            return@LaunchedEffect
        }
        var outcome: ReaderSeekAnimationOutcome? = null
        try {
            outcome = runReaderSeekAnimation {
                pagerState.animateScrollToPage(targetIndex)
            }
        } finally {
            if (
                outcome != null &&
                seekRequest == request &&
                seekGeneration.isCurrent(request.token)
            ) {
                seekRequest = null
                if (outcome == ReaderSeekAnimationOutcome.INTERRUPTED) {
                    controls.activeSeekTarget = null
                }
            }
        }
    }

    LaunchedEffect(state.windowVersion) {
        if (seekRequest != null) {
            seekGeneration.begin()
            seekRequest = null
        }
        controls.activeSeekTarget = null
        syncedWindowVersion = READER_WINDOW_VERSION_UNSYNCED
        val targetIndex = readerWindowSyncTargetIndex(
            currentItemIndex = state.currentItemIndex,
            totalItems = totalItems,
        )
        if (targetIndex != null) {
            retryReaderScrollSync(
                awaitIdle = { awaitReaderScrollIdle(pagerState) },
                scroll = { pagerState.scrollToPage(targetIndex) },
            )
        }
        syncedWindowVersion = state.windowVersion
    }

    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.isScrollInProgress }
            .distinctUntilChanged()
            .collect { inProgress ->
                if (inProgress && seekRequest == null) {
                    controls.activeSeekTarget = null
                }
            }
    }

    val accessibilityActions = listOf(
        CustomAccessibilityAction("上一页") {
            goBackward()
            true
        },
        CustomAccessibilityAction("下一页") {
            goForward()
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
            resetKey = ZoomResetKey(
                chapterId = state.currentChapter?.id,
                entryKey = state.entries.getOrNull(state.currentItemIndex)?.key,
                windowVersion = state.windowVersion,
                tick = zoomResetToken,
            ),
            onZoomChanged = { zoomed = it },
            verticalPanEnabled = true,
            onTap = { tap ->
                if (zoomed) {
                    onToggleChrome()
                } else {
                    when (
                        readerPagedTapAction(
                            tapX = tap.x,
                            pageWidth = pageWidth,
                            nextOnLeft =
                                state.readerSettings.direction == ReadingDirection.RIGHT_TO_LEFT,
                        )
                    ) {
                        ReaderPagedTapAction.FORWARD -> goForward()
                        ReaderPagedTapAction.BACKWARD -> goBackward()
                        ReaderPagedTapAction.TOGGLE_CHROME -> onToggleChrome()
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
                            catalogFailed = state.catalogFailed,
                            isLocalOnly = state.isLocalOnly,
                            isCatalogLoading = state.isCatalogLoading,
                            onRetryCatalog = onRetryCatalog,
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
                            chapterId = entry.chapter.id,
                            pageIndex = entry.pageIndex,
                            modifier = Modifier.testTag("reader_page_${pageIndex + 1}"),
                            pageNumber = entry.pageIndex + 1,
                            totalPages = state.chapterPageCount(entry.chapter.id),
                            showPageNumber = state.readerSettings.showPageNumber,
                            fit = state.readerSettings.imageFit,
                            background = background,
                            foreground = foreground,
                            fillScreen = true,
                            customAccessibilityActions = accessibilityActions,
                            isRefreshing = isRefreshingPages,
                            refreshVersion = pageRefreshVersion,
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
    onVerticalScrollPositionChanged: (Int, Int) -> Unit,
    onPreloadNextChapter: () -> Unit,
    onPreloadPreviousChapter: () -> Unit,
    onToggleChrome: () -> Unit,
    onNextChapter: () -> Unit,
    onPreviousChapter: () -> Unit,
    onBack: () -> Unit,
    onOpenChapters: () -> Unit,
    onOpenSettings: () -> Unit,
    onRetryPage: (chapterId: String, pageIndex: Int) -> Unit,
    onRetryCatalog: () -> Unit,
    isRefreshingPages: Boolean,
    pageRefreshVersion: Int,
    zoomResetToken: Int,
    onResetZoom: () -> Unit,
) {
    val totalItems = state.totalItems
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = initialPage.coerceIn(0, totalItems),
    )
    val scope = rememberCoroutineScope()
    val seekGeneration = remember { ReaderSeekGeneration() }
    var seekRequest by remember { mutableStateOf<ReaderSeekRequest?>(null) }
    val currentOnEntryChanged by rememberUpdatedState(onEntryChanged)
    val currentOnVerticalScrollPositionChanged by rememberUpdatedState(
        onVerticalScrollPositionChanged,
    )
    val currentOnPreloadNextChapter by rememberUpdatedState(onPreloadNextChapter)
    val currentOnPreloadPreviousChapter by rememberUpdatedState(onPreloadPreviousChapter)
    DisposableEffect(Unit) {
        onDispose {
            seekGeneration.begin()
            controls.activeSeekTarget = null
        }
    }
    var zoomed by remember { mutableStateOf(false) }
    var restoredWindowVersion by remember {
        mutableIntStateOf(READER_WINDOW_VERSION_UNSYNCED)
    }
    var handledWindowVersion by remember { mutableIntStateOf(-1) }
    val hasNext = state.hasNextChapter || state.isPreloadingNext

    fun goForward() {
        controls.activeSeekTarget = null
        if (listState.firstVisibleItemIndex < totalItems - 1) {
            onResetZoom()
            scope.launch { listState.animateScrollToItem(listState.firstVisibleItemIndex + 1) }
        } else if (hasNext) {
            onResetZoom()
            onPreloadNextChapter()
            scope.launch { listState.animateScrollToItem(totalItems) }
        }
    }

    fun goBackward() {
        controls.activeSeekTarget = null
        if (listState.firstVisibleItemIndex == 0) {
            if (state.hasPreviousChapter) onPreloadPreviousChapter()
        } else {
            onResetZoom()
            scope.launch { listState.animateScrollToItem(listState.firstVisibleItemIndex - 1) }
        }
    }

    LaunchedEffect(
        listState,
        state.entries,
        restoredWindowVersion,
        state.windowVersion,
    ) {
        if (!readerWindowIsSynced(restoredWindowVersion, state.windowVersion)) {
            return@LaunchedEffect
        }
        snapshotFlow { listState.firstVisibleItemIndex }
            .distinctUntilChanged()
            .collect { index ->
                (state.entries.getOrNull(index) as? ReaderEntry.Page)
                    ?.let { currentOnEntryChanged(it.key) }
            }
    }

    LaunchedEffect(
        listState,
        totalItems,
        state.chapters,
        state.hasNextChapter,
    ) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .distinctUntilChanged()
            .collect { last ->
                val trigger = (totalItems - 2).coerceAtLeast(0)
                if (last >= trigger) currentOnPreloadNextChapter()
            }
    }

    LaunchedEffect(
        listState,
        state.sections.firstOrNull()?.chapter?.id,
        state.chapters,
        state.hasPreviousChapter,
    ) {
        snapshotFlow { listState.firstVisibleItemIndex }
            .distinctUntilChanged()
            .collect { index ->
                if (index <= 1) currentOnPreloadPreviousChapter()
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
            val destination = chapterId?.let {
                ReaderSeekDestination(chapterId = it, pageIndex = page)
            }
            if (
                destination != null &&
                readerSeekDestinationIndex(state.entries, destination) >= 0
            ) {
                onResetZoom()
                val token = seekGeneration.begin()
                controls.activeSeekTarget = page
                seekRequest = ReaderSeekRequest(
                    token = token,
                    destination = destination,
                    windowVersion = state.windowVersion,
                )
            } else {
                seekGeneration.begin()
                controls.activeSeekTarget = null
                seekRequest = null
            }
        }
    }

    LaunchedEffect(seekRequest, state.entries, state.windowVersion) {
        val request = seekRequest ?: return@LaunchedEffect
        if (!seekGeneration.isCurrent(request.token)) {
            if (seekRequest == request) seekRequest = null
            return@LaunchedEffect
        }
        if (request.windowVersion != state.windowVersion) {
            controls.activeSeekTarget = null
            if (seekRequest == request) seekRequest = null
            return@LaunchedEffect
        }
        val targetIndex = readerSeekDestinationIndex(state.entries, request.destination)
        if (targetIndex < 0) {
            controls.activeSeekTarget = null
            if (seekRequest == request) seekRequest = null
            return@LaunchedEffect
        }
        var outcome: ReaderSeekAnimationOutcome? = null
        try {
            outcome = runReaderSeekAnimation {
                listState.animateScrollToItem(targetIndex)
            }
        } finally {
            if (
                outcome != null &&
                seekRequest == request &&
                seekGeneration.isCurrent(request.token)
            ) {
                seekRequest = null
                if (outcome == ReaderSeekAnimationOutcome.INTERRUPTED) {
                    controls.activeSeekTarget = null
                }
            }
        }
    }

    LaunchedEffect(state.windowVersion) {
        if (seekRequest != null) {
            seekGeneration.begin()
            seekRequest = null
        }
        controls.activeSeekTarget = null
    }

    LaunchedEffect(
        listState,
        state.windowVersion,
        state.entries,
        state.restoreScrollKey,
        state.restoreScrollOffset,
        totalItems,
    ) {
        val restoreKey = state.restoreScrollKey
        val restoreIndex = restoreKey?.let { key ->
            state.entries.indexOfFirst { it.key == key }
        }?.takeIf { it >= 0 }
        val needsScroll = restoreIndex != null ||
            handledWindowVersion != state.windowVersion ||
            restoredWindowVersion != state.windowVersion
        if (needsScroll && totalItems > 0) {
            if (seekRequest != null) {
                seekGeneration.begin()
                seekRequest = null
            }
            controls.activeSeekTarget = null
            restoredWindowVersion = READER_WINDOW_VERSION_UNSYNCED
            val targetIndex = restoreIndex
                ?: state.currentItemIndex.coerceIn(0, totalItems - 1)
            val targetOffset = if (restoreIndex != null) {
                state.restoreScrollOffset.coerceAtLeast(0)
            } else {
                0
            }
            retryReaderScrollSync(
                awaitIdle = { awaitReaderScrollIdle(listState) },
                scroll = {
                    listState.scrollToItem(
                        index = targetIndex,
                        scrollOffset = targetOffset,
                    )
                },
            )
            handledWindowVersion = state.windowVersion
        }
        restoredWindowVersion = state.windowVersion
        snapshotFlow { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }
            .distinctUntilChanged()
            .drop(1)
            .collect { (index, offset) ->
                currentOnVerticalScrollPositionChanged(index, offset)
            }
    }

    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }
            .distinctUntilChanged()
            .collect { inProgress ->
                if (inProgress && seekRequest == null) {
                    controls.activeSeekTarget = null
                }
            }
    }

    val accessibilityActions = listOf(
        CustomAccessibilityAction("向上翻页") {
            goBackward()
            true
        },
        CustomAccessibilityAction("向下翻页") {
            goForward()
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

    ZoomableReader(
        resetKey = ZoomResetKey(
            chapterId = state.currentChapter?.id,
            entryKey = null,
            windowVersion = state.windowVersion,
            tick = zoomResetToken,
        ),
        onZoomChanged = { zoomed = it },
        verticalPanEnabled = false,
        onTap = { onToggleChrome() },
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.TopCenter,
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxHeight()
                    .widthIn(max = 760.dp)
                    .fillMaxWidth()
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
                            chapterId = entry.chapter.id,
                            pageIndex = entry.pageIndex,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("reader_page_${index + 1}"),
                            pageNumber = entry.pageIndex + 1,
                            totalPages = state.chapterPageCount(entry.chapter.id),
                            showPageNumber = state.readerSettings.showPageNumber,
                            fit = ImageFit.WIDTH,
                            background = background,
                            foreground = foreground,
                            fillScreen = false,
                            customAccessibilityActions = accessibilityActions,
                            isRefreshing = isRefreshingPages,
                            refreshVersion = pageRefreshVersion,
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
                            catalogFailed = state.catalogFailed,
                            isLocalOnly = state.isLocalOnly,
                            isCatalogLoading = state.isCatalogLoading,
                            onRetryCatalog = onRetryCatalog,
                        )
                    }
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
    resetKey: Any? = null,
    content: @Composable () -> Unit,
) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    val zoomed by remember { derivedStateOf { scale > READER_ZOOM_THRESHOLD } }
    val currentOnTap by rememberUpdatedState(onTap)
    val currentOnZoomChanged by rememberUpdatedState(onZoomChanged)
    val currentVerticalPanEnabled by rememberUpdatedState(verticalPanEnabled)
    val scope = rememberCoroutineScope()
    val zoomAnimation = remember(scope) {
        ReaderZoomAnimator(scope) { transform ->
            scale = transform.scale
            offset = transform.offset
        }
    }

    LaunchedEffect(resetKey) {
        zoomAnimation.cancel()
        scale = 1f
        offset = Offset.Zero
    }

    DisposableEffect(Unit) {
        onDispose { zoomAnimation.cancel() }
    }

    LaunchedEffect(zoomed) { currentOnZoomChanged(zoomed) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clipToBounds()
            .onSizeChanged { containerSize = it }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    // A new touch immediately takes ownership of the current zoom values.
                    zoomAnimation.cancel()
                    do {
                        val event = awaitPointerEvent()
                        val pressedCount = event.changes.count { it.pressed }
                        if (pressedCount > 1) {
                            val zoomChange = event.calculateZoom()
                            val pan = event.calculatePan()
                            val newScale = (scale * zoomChange)
                                .coerceIn(READER_ZOOM_MIN, READER_ZOOM_MAX)
                            if (newScale != scale || (scale > READER_ZOOM_THRESHOLD && pan != Offset.Zero)) {
                                scale = newScale
                                offset = clampReaderZoomOffset(offset + pan, newScale, containerSize)
                                event.changes.forEach { change ->
                                    if (change.pressed || change.positionChanged()) change.consume()
                                }
                            }
                        } else if (scale > READER_ZOOM_THRESHOLD) {
                            val pan = event.calculatePan()
                            if (pan != Offset.Zero) {
                                if (currentVerticalPanEnabled) {
                                    // Paged mode: one finger pans the zoomed page in both
                                    // directions and never turns the page.
                                    offset = clampReaderZoomOffset(offset + pan, scale, containerSize)
                                    event.changes.forEach { change ->
                                        if (change.pressed || change.positionChanged()) change.consume()
                                    }
                                } else if (pan.x != 0f) {
                                    // Vertical mode: pan horizontally, but leave the event
                                    // unconsumed so LazyColumn keeps scrolling vertically.
                                    offset = clampReaderZoomOffset(
                                        offset + Offset(pan.x, 0f),
                                        scale,
                                        containerSize,
                                    )
                                }
                            }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { currentOnTap(it) },
                    onDoubleTap = { position ->
                        val target = readerDoubleTapTarget(
                            currentScale = scale,
                            tapPosition = position,
                            containerSize = containerSize,
                        )
                        zoomAnimation.animateTo(
                            fromScale = scale,
                            fromOffset = offset,
                            target = target,
                        )
                    },
                )
            },
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                    transformOrigin = TransformOrigin.Center
                },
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
            color = foreground.copy(alpha = 0.78f),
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
                color = foreground.copy(alpha = 0.85f),
                strokeWidth = 1.5.dp,
            )
            Spacer(Modifier.size(12.dp))
            Text(
                text = "正在加载下一话",
                style = MaterialTheme.typography.bodySmall,
                color = foreground.copy(alpha = 0.8f),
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
    catalogFailed: Boolean = false,
    isLocalOnly: Boolean = false,
    isCatalogLoading: Boolean = false,
    onRetryCatalog: (() -> Unit)? = null,
) {
    val notice = chapterEndNotice(
        catalogFailed = catalogFailed,
        isCatalogLoading = isCatalogLoading,
        isLocalOnly = isLocalOnly,
    )
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(background),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (isCatalogLoading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(22.dp),
                    color = foreground.copy(alpha = 0.85f),
                    strokeWidth = 1.5.dp,
                )
                Spacer(Modifier.size(14.dp))
            }
            Text(
                text = notice.title,
                color = foreground,
                fontFamily = BaimiaoSerif,
                fontSize = 28.sp,
            )
            Spacer(Modifier.size(10.dp))
            Text(
                text = notice.subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = foreground.copy(alpha = 0.78f),
            )
            if (notice.actionLabel != null && onRetryCatalog != null) {
                Spacer(Modifier.size(14.dp))
                TextButton(onClick = onRetryCatalog) {
                    Text(notice.actionLabel, color = foreground)
                }
            }
            Spacer(Modifier.size(18.dp))
            TextButton(onClick = onBack) {
                Text("返回", color = foreground.copy(alpha = 0.86f))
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
                .displayCutoutPadding()
                .statusBarsPadding()
                .padding(8.dp)
                .size(48.dp),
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
                color = foreground.copy(alpha = 0.86f),
                fontFamily = BaimiaoSerif,
                fontSize = 28.sp,
            )
            Spacer(Modifier.size(16.dp))
            CircularProgressIndicator(
                modifier = Modifier.size(22.dp),
                color = foreground.copy(alpha = 0.8f),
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
                .displayCutoutPadding()
                .statusBarsPadding()
                .padding(8.dp)
                .size(48.dp),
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
                color = foreground.copy(alpha = 0.8f),
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.size(22.dp))
            androidx.compose.material3.TextButton(onClick = onRetry) {
                Text("重新加载", color = foreground)
            }
        }
    }
}

private fun readerErrorMessage(error: SourceException): String = error.toUserMessage()
