package com.baimiao.reader.ui.screens.details

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.FirstPage
import androidx.compose.material.icons.outlined.LastPage
import androidx.compose.material.icons.outlined.Numbers
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.DownloadDone
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.baimiao.reader.core.AuthorSearch
import com.baimiao.reader.core.model.Chapter
import com.baimiao.reader.core.model.DownloadItem
import com.baimiao.reader.core.model.DownloadStatus
import com.baimiao.reader.core.model.PublicationStatus
import com.baimiao.reader.core.model.toUserMessage
import com.baimiao.reader.ui.components.BaimiaoPrimaryButton
import com.baimiao.reader.ui.components.ErrorState
import com.baimiao.reader.ui.components.ExpandableTitleText
import com.baimiao.reader.ui.components.Hairline
import com.baimiao.reader.ui.components.MangaCover
import com.baimiao.reader.ui.components.InlineLoading
import com.baimiao.reader.ui.components.LocalSelectionController
import com.baimiao.reader.ui.components.OfflineBanner
import com.baimiao.reader.ui.components.SelectableCopyText
import com.baimiao.reader.ui.components.SelectionOverlayHost
import com.baimiao.reader.ui.components.normalizeSelectedSearchQuery
import com.baimiao.reader.ui.components.rememberSelectionController
import com.baimiao.reader.ui.LocalIsOnline
import com.baimiao.reader.ui.screens.explore.normalizeTagQuery
import com.baimiao.reader.ui.theme.BaimiaoSpacing
import com.baimiao.reader.ui.theme.BaimiaoTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun DetailsScreen(
    viewModel: DetailsViewModel,
    onBack: () -> Unit,
    onReadChapter: (String, String, String) -> Unit,
    onDownloads: () -> Unit,
    onSearchAuthor: (String) -> Unit,
    onSearchTag: (String) -> Unit = onSearchAuthor,
    onSearchText: (String) -> Unit = {},
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val searchSelectedText: (String) -> Unit = { raw ->
        val query = normalizeSelectedSearchQuery(raw)
        if (query.isNotEmpty()) onSearchText(query)
    }
    val listState = rememberLazyListState()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var jumpDialogVisible by rememberSaveable { mutableStateOf(false) }
    var jumpPageText by rememberSaveable { mutableStateOf("") }
    var jumpPageSizeText by rememberSaveable { mutableStateOf("") }
    val haptics = LocalHapticFeedback.current
    val view = LocalView.current
    val isDarkTheme = BaimiaoTheme.colors.isDark
    val selectionController = rememberSelectionController()
    val scrolled by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 170
        }
    }
    val isListScrolling by remember {
        derivedStateOf { listState.isScrollInProgress }
    }
    val hasHero = state.manga != null
    val isOnline = LocalIsOnline.current
    var lastChapterPage by remember { mutableStateOf(state.chapterPage) }
    LaunchedEffect(state.chapterPage, state.chapters.size) {
        if (state.chapters.isNotEmpty() && state.chapterPage != lastChapterPage) {
            lastChapterPage = state.chapterPage
            listState.animateScrollToItem(if (isOnline) 3 else 4)
        }
    }

    BackHandler(enabled = selectionController.hasActive) {
        selectionController.clear()
    }
    LaunchedEffect(isListScrolling) {
        if (isListScrolling) {
            selectionController.clear()
        }
    }
    val exitScreen: () -> Unit = {
        selectionController.clear()
        onBack()
    }

    // Keep the status bar legible while the dark cover artwork scrolls under it.
    SideEffect {
        val activity = view.context as? Activity ?: return@SideEffect
        WindowCompat.getInsetsController(activity.window, view).isAppearanceLightStatusBars =
            !isDarkTheme && (scrolled || (!hasHero && state.detailsError != null))
    }
    DisposableEffect(Unit) {
        onDispose {
            val activity = view.context as? Activity ?: return@onDispose
            WindowCompat.getInsetsController(activity.window, view).isAppearanceLightStatusBars =
                !isDarkTheme
        }
    }

    LaunchedEffect(state.message) {
        val message = state.message ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        delay(180)
        viewModel.clearMessage()
    }

    val overlayDensity = LocalDensity.current
    val overlaySafeTopPx = with(overlayDensity) {
        WindowInsets.statusBars.asPaddingValues().calculateTopPadding().roundToPx()
    }
    val overlaySafeBottomPx = with(overlayDensity) {
        WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding().roundToPx()
    }
    SelectionOverlayHost(
        controller = selectionController,
        modifier = Modifier.fillMaxSize(),
        onSearchSelected = searchSelectedText,
        safeTopInsetPx = overlaySafeTopPx,
        safeBottomInsetPx = overlaySafeBottomPx,
    ) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(BaimiaoTheme.colors.paper)
            .testTag("details_screen"),
    ) {
        if (state.detailsError != null && state.manga == null) {
            Column(modifier = Modifier.fillMaxSize()) {
                DetailTopBar(
                    scrolled = true,
                    title = "作品详情",
                    showDownload = false,
                    onBack = exitScreen,
                    onDownloads = onDownloads,
                )
                ErrorState(
                    message = state.detailsError?.toUserMessage()
                        ?: "没有找到这本作品。",
                    onRetry = viewModel::retryDetails,
                    modifier = Modifier.padding(top = 60.dp),
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 0.dp),
            ) {
                item(key = "hero") {
                    MangaHero(
                        state = state,
                        collapseTitleExpansion = isListScrolling,
                        onSearchText = searchSelectedText,
                        onSearchAuthor = { author ->
                            if (state.supportsAuthorSearch) {
                                onSearchAuthor(author)
                            } else {
                                scope.launch {
                                    snackbarHostState.showSnackbar("该内容源暂不支持按作者搜索")
                                }
                            }
                        },
                    )
                }
                item(key = "actions") {
                    DetailsActions(
                        state = state,
                        onRead = {
                            val chapter = state.continueChapter ?: return@DetailsActions
                            onReadChapter(state.sourceId, state.mangaId, chapter.id)
                        },
                        onToggleFollow = {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            viewModel.toggleFollow()
                        },
                    )
                }
                if (!isOnline) {
                    item(key = "offline") {
                        OfflineBanner(
                            message = "当前离线，只能打开已下载章节",
                            modifier = Modifier.padding(
                                start = BaimiaoSpacing.page,
                                end = BaimiaoSpacing.page,
                                top = 10.dp,
                            ),
                        )
                    }
                }
                item(key = "description") {
                    DescriptionSection(
                        state = state,
                        onSearchTag = { tag ->
                            val query = normalizeTagQuery(tag)
                            if (query.isNotBlank()) {
                                if (state.supportsTagSearch) {
                                    onSearchTag(query)
                                } else {
                                    scope.launch {
                                        snackbarHostState.showSnackbar("该内容源暂不支持按标签搜索")
                                    }
                                }
                            }
                        },
                    )
                }
                item(key = "chapter-header") {
                    ChapterHeader(state = state)
                }
                if (state.chaptersLoading) {
                    item(key = "chapter-loading") {
                        InlineLoading(label = "正在排好章节")
                    }
                } else if (state.chaptersError != null && state.chapters.isEmpty()) {
                    item(key = "chapter-error") {
                        ErrorState(
                            message = state.chaptersError!!.toUserMessage(),
                            onRetry = viewModel::retryChapters,
                        )
                    }
                } else if (state.chapters.isEmpty()) {
                    item(key = "chapter-empty") {
                        Text(
                            text = "这部作品暂时没有可读章节。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = BaimiaoTheme.colors.inkMuted,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = BaimiaoSpacing.page, vertical = 24.dp),
                        )
                    }
                } else {
                    items(
                        items = state.pagedChapters,
                        key = { it.id },
                        contentType = { "chapter" },
                    ) { chapter ->
                        ChapterRow(
                            chapter = chapter,
                            readState = state.readStates[chapter.id],
                            download = state.downloads[chapter.id],
                            supportsDownload = state.supportsDownload,
                            onClick = { onReadChapter(state.sourceId, state.mangaId, chapter.id) },
                            onDownload = { viewModel.downloadChapter(chapter) },
                        )
                    }
                    item(key = "chapter-pager-bottom") {
                        ChapterPager(
                            page = state.chapterPage,
                            pageCount = state.chapterPageCount,
                            onFirst = viewModel::firstChapterPage,
                            onPrevious = viewModel::previousChapterPage,
                            onNext = viewModel::nextChapterPage,
                            onLast = viewModel::lastChapterPage,
                            onJump = {
                                jumpPageText = (state.chapterPage + 1).toString()
                                jumpPageSizeText = state.chapterPageSize.toString()
                                jumpDialogVisible = true
                            },
                        )
                    }
                }
                item(key = "bottom-space") {
                    if (state.chaptersError != null && state.chapters.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = BaimiaoSpacing.page, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = state.chaptersError?.toUserMessage()
                                    ?: "更多章节加载失败，请稍后重试。",
                                style = MaterialTheme.typography.labelSmall,
                                color = BaimiaoTheme.colors.inkFaint,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = viewModel::retryChapters) {
                                Text("重试", color = BaimiaoTheme.colors.indigo)
                            }
                        }
                    }
                    Spacer(Modifier.navigationBarsPadding())
                    Spacer(Modifier.height(28.dp))
                }
            }

            DetailTopBar(
                scrolled = scrolled,
                title = if (scrolled) state.manga?.title else null,
                showDownload = state.manga != null,
                supportsDownload = state.supportsDownload,
                onBack = exitScreen,
                onDownloads = onDownloads,
            )
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = BaimiaoSpacing.page, vertical = 16.dp),
        )
    }
    }

    if (jumpDialogVisible) {
        AlertDialog(
            onDismissRequest = { jumpDialogVisible = false },
            containerColor = BaimiaoTheme.colors.paperRaised,
            titleContentColor = BaimiaoTheme.colors.ink,
            textContentColor = BaimiaoTheme.colors.inkMuted,
            title = { Text("跳转章节页") },
            text = {
                val previewSize = jumpPageSizeText.toIntOrNull()?.coerceIn(5, 20)
                    ?: state.chapterPageSize
                val previewPages = ((state.chapters.size + previewSize - 1) / previewSize)
                    .coerceAtLeast(1)
                Column {
                    Text("当前 ${state.chapterPageCount} 页；每页 $previewSize 条时共 $previewPages 页")
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = jumpPageText,
                        onValueChange = { value ->
                            jumpPageText = value.filter(Char::isDigit).take(4)
                        },
                        singleLine = true,
                        label = { Text("页码") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = jumpPageSizeText,
                        onValueChange = { value ->
                            jumpPageSizeText = value.filter(Char::isDigit).take(2)
                        },
                        singleLine = true,
                        label = { Text("每页条数（5–20）") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val pageSize = jumpPageSizeText.toIntOrNull()?.coerceIn(5, 20)
                            ?: state.chapterPageSize
                        viewModel.setChapterPageSize(pageSize)
                        jumpPageText.toIntOrNull()?.let { page ->
                            viewModel.setChapterPage(page - 1)
                        }
                        jumpDialogVisible = false
                    },
                ) {
                    Text("跳转", color = BaimiaoTheme.colors.indigo)
                }
            },
            dismissButton = {
                TextButton(onClick = { jumpDialogVisible = false }) {
                    Text("取消", color = BaimiaoTheme.colors.inkMuted)
                }
            },
        )
    }
}

@Composable
private fun DetailTopBar(
    scrolled: Boolean,
    title: String?,
    showDownload: Boolean,
    onBack: () -> Unit,
    onDownloads: () -> Unit,
    supportsDownload: Boolean = true,
) {
    val background by animateColorAsState(
        targetValue = if (scrolled) BaimiaoTheme.colors.paper else Color.Transparent,
        animationSpec = tween(180),
        label = "detail-topbar-bg",
    )
    val iconColor by animateColorAsState(
        targetValue = if (scrolled) BaimiaoTheme.colors.ink else Color(0xFFF4F1E8),
        animationSpec = tween(160),
        label = "detail-topbar-icon",
    )
    val buttonBackground by animateColorAsState(
        targetValue = if (scrolled) Color.Transparent else Color(0x55000000),
        animationSpec = tween(160),
        label = "detail-topbar-button",
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(background)
            .statusBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DetailIconButton(
                icon = Icons.AutoMirrored.Outlined.ArrowBack,
                description = "返回",
                tint = iconColor,
                background = buttonBackground,
                onClick = onBack,
                modifier = Modifier.testTag("details_back"),
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 4.dp),
            ) {
                DetailTopBarTitle(title = title)
            }
            if (showDownload && supportsDownload) {
                DetailIconButton(
                    icon = Icons.Outlined.DownloadDone,
                    description = "下载管理",
                    tint = iconColor,
                    background = buttonBackground,
                    onClick = onDownloads,
                    modifier = Modifier.testTag("details_downloads"),
                )
                Spacer(Modifier.width(4.dp))
            }
        }
        if (scrolled) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(0.6.dp)
                    .background(BaimiaoTheme.colors.rule),
            )
        }
    }
}

@Composable
private fun DetailTopBarTitle(title: String?) {
    AnimatedVisibility(
        visible = title != null,
        enter = fadeIn(),
        exit = fadeOut(),
    ) {
        Text(
            text = title.orEmpty(),
            style = MaterialTheme.typography.titleMedium,
            color = BaimiaoTheme.colors.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun DetailIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    tint: Color,
    background: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .size(48.dp)
            .clip(CircleShape)
            .background(background)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            tint = tint,
            modifier = Modifier.size(21.dp),
        )
    }
}

@Composable
private fun MangaHero(
    state: DetailsUiState,
    collapseTitleExpansion: Boolean,
    onSearchText: (String) -> Unit,
    onSearchAuthor: (String) -> Unit,
) {
    val manga = state.manga
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(360.dp)
            .background(Color(0xFF263A57)),
    ) {
        // A fixed editorial panel, shared by light and dark app themes. The cover remains a
        // separate object rather than a ghosted, text-bearing background.
        Canvas(Modifier.fillMaxSize()) {
            drawCircle(
                color = Color(0xFFF4F1E8).copy(alpha = 0.045f),
                radius = size.width * 0.62f,
                center = Offset(size.width * 0.96f, size.height * 0.12f),
            )
            drawLine(
                color = Color(0xFFF4F1E8).copy(alpha = 0.12f),
                start = Offset(size.width * 0.52f, size.height * 0.10f),
                end = Offset(size.width * 0.88f, size.height * 0.44f),
                strokeWidth = 1.dp.toPx(),
            )
        }
        if (manga != null) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(horizontal = BaimiaoSpacing.page)
                    .padding(bottom = 26.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                Box(
                    modifier = Modifier
                        .width(112.dp)
                        .height(168.dp)
                        .border(
                            0.7.dp,
                            Color(0xFFF4F1E8).copy(alpha = 0.3f),
                            RoundedCornerShape(3.dp),
                        ),
                ) {
                    MangaCover(
                        coverUrl = manga.coverUrl,
                        title = manga.title,
                        modifier = Modifier.fillMaxSize(),
                        contentDescription = null,
                    )
                }
                Spacer(Modifier.width(18.dp))
                Column(modifier = Modifier.weight(1f)) {
                    ExpandableTitleText(
                        text = manga.title,
                        style = MaterialTheme.typography.displaySmall,
                        color = Color(0xFFF7F3E9),
                        maxLines = 2,
                        collapseSignal = collapseTitleExpansion,
                        onSearchText = onSearchText,
                    )
                    Spacer(Modifier.height(9.dp))
                    val author = AuthorSearch.query(manga.author)
                    val latestLabel = manga.latestChapter
                        ?.takeIf { it.isNotBlank() }
                        ?.let { "更新至$it" }
                    val metaColor = Color(0xFFF4F1E8).copy(alpha = 0.76f)
                    val metaText = if (author == null) {
                        AnnotatedString(latestLabel.orEmpty())
                    } else {
                        val authorStyle = SpanStyle(
                            color = Color(0xFFF4F1E8).copy(alpha = 0.95f),
                            textDecoration = TextDecoration.None,
                        )
                        buildAnnotatedString {
                            withStyle(authorStyle) {
                                val authorStart = length
                                append(author)
                                addLink(
                                    LinkAnnotation.Clickable(
                                        tag = "details_author",
                                        styles = TextLinkStyles(style = authorStyle),
                                        linkInteractionListener = { onSearchAuthor(author) },
                                    ),
                                    start = authorStart,
                                    end = length,
                                )
                            }
                            if (latestLabel != null) {
                                withStyle(SpanStyle(color = metaColor)) {
                                    append("  ·  ")
                                    append(latestLabel)
                                }
                            }
                        }
                    }
                    Text(
                        text = metaText,
                        style = MaterialTheme.typography.bodySmall,
                        color = metaColor,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(horizontal = BaimiaoSpacing.page)
                    .padding(bottom = 26.dp),
            ) {
                Box(
                    Modifier
                        .width(112.dp)
                        .height(168.dp)
                        .background(Color(0xFFF4F1E8).copy(alpha = 0.1f)),
                )
            }
        }
    }
}

@Composable
private fun DetailsActions(
    state: DetailsUiState,
    onRead: () -> Unit,
    onToggleFollow: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = BaimiaoSpacing.page)
            .padding(top = 16.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        BaimiaoPrimaryButton(
            text = when {
                state.continueChapter == null -> "开始阅读"
                state.history != null -> "继续阅读"
                else -> "从第一话开始"
            },
            onClick = onRead,
            enabled = state.continueChapter != null,
            modifier = Modifier.weight(1f).testTag("details_read"),
            leading = {
                Icon(
                    imageVector = Icons.Outlined.PlayArrow,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
            },
        )
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(RoundedCornerShape(4.dp))
                .border(
                    0.8.dp,
                    if (state.isFollowed) BaimiaoTheme.colors.indigo else BaimiaoTheme.colors.rule,
                    RoundedCornerShape(4.dp),
                )
                .toggleable(
                    value = state.isFollowed,
                    role = Role.Checkbox,
                    onValueChange = { onToggleFollow() },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (state.isFollowed) Icons.Outlined.Bookmark else Icons.Outlined.BookmarkBorder,
                contentDescription = if (state.isFollowed) "从书架移除" else "加入书架",
                tint = if (state.isFollowed) BaimiaoTheme.colors.indigo else BaimiaoTheme.colors.inkMuted,
                modifier = Modifier.size(20.dp),
            )
        }
    }
    val chapter = state.continueChapter
    if (chapter != null && state.history != null) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = BaimiaoSpacing.page)
                .padding(top = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = chapter.displayTitle,
                style = MaterialTheme.typography.bodySmall,
                color = BaimiaoTheme.colors.inkMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = if (state.continuePage > 0) {
                    "第 ${state.continuePage + 1} 页"
                } else {
                    "第 1 页"
                },
                style = MaterialTheme.typography.labelSmall,
                color = BaimiaoTheme.colors.inkFaint,
            )
        }
    }
}

@Composable
private fun DescriptionSection(
    state: DetailsUiState,
    onSearchTag: (String) -> Unit,
) {
    val manga = state.manga ?: return
    val selectionController = LocalSelectionController.current
    var expanded by rememberSaveable(manga.id) { mutableStateOf(false) }
    val description = manga.description?.trim().orEmpty()
    val hasTags = manga.tags.isNotEmpty()
    val metadata = state.detailMetadataItems()
    val isLongDescription = description.length > 110 || description.lines().size > 4
    var collapsedOverflow by remember(description) { mutableStateOf(false) }
    var selectAllRequest by remember(manga.id, description) { mutableIntStateOf(0) }
    val showExpandControl = isLongDescription || collapsedOverflow || expanded
    val expandOnLongPress = !expanded && (isLongDescription || collapsedOverflow)
    Column(
        modifier = Modifier.padding(horizontal = BaimiaoSpacing.page),
    ) {
        Spacer(Modifier.height(16.dp))
        if (metadata.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.padding(
                    bottom = if (description.isNotBlank() || hasTags) 12.dp else 0.dp,
                ),
            ) {
                metadata.forEach { item ->
                    Text(
                        text = item,
                        style = MaterialTheme.typography.labelMedium,
                        color = BaimiaoTheme.colors.inkMuted,
                    )
                }
            }
        }
        if (description.isNotBlank()) {
            SelectableCopyText(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = BaimiaoTheme.colors.inkMuted,
                maxLines = if (expanded) Int.MAX_VALUE else 4,
                overflow = TextOverflow.Ellipsis,
                onTextLayout = { layout ->
                    if (!expanded) {
                        collapsedOverflow = layout.hasVisualOverflow
                    }
                },
                onLongClick = if (expandOnLongPress) {
                    {
                        expanded = true
                        selectAllRequest += 1
                    }
                } else {
                    null
                },
                selectionRequest = selectAllRequest,
                controller = selectionController,
            )
            if (showExpandControl) {
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .heightIn(min = 48.dp)
                        .clickable(role = Role.Button) {
                            if (expanded) {
                                selectionController.clear()
                            }
                            expanded = !expanded
                        },
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Text(
                        text = if (expanded) "收起" else "展开简介",
                        style = MaterialTheme.typography.labelMedium,
                        color = BaimiaoTheme.colors.indigo,
                    )
                }
            }
            if (hasTags) {
                Spacer(Modifier.height(if (showExpandControl) 2.dp else 16.dp))
            }
        }
        if (hasTags) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                manga.tags.take(8).forEach { tag ->
                    val query = normalizeTagQuery(tag)
                    if (query.isNotEmpty()) {
                        val label = "#$query"
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall,
                            color = BaimiaoTheme.colors.inkMuted,
                            modifier = Modifier
                                .clickable(
                                    role = Role.Button,
                                    onClickLabel = "搜索标签 $label",
                                ) { onSearchTag(tag) }
                                .padding(horizontal = 1.dp, vertical = 2.dp),
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Hairline(modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun ChapterHeader(state: DetailsUiState) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = BaimiaoSpacing.page)
            .padding(top = 20.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "章节",
            style = MaterialTheme.typography.headlineMedium,
            color = BaimiaoTheme.colors.ink,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = when {
                state.chaptersError != null && state.chapters.isEmpty() -> "章节加载失败"
                state.chaptersLoading -> "正在加载章节"
                state.chaptersCount == 0 -> "暂无可读章节"
                state.readCount > 0 -> "已读 ${state.readCount} / ${state.chaptersCount} 话"
                state.hasMoreChapters -> "已加载 ${state.chaptersCount} 话"
                else -> "${state.chaptersCount} 话"
            },
            style = MaterialTheme.typography.bodyMedium,
            color = BaimiaoTheme.colors.inkMuted,
            textAlign = TextAlign.End,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun ChapterPager(
    page: Int,
    pageCount: Int,
    onFirst: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onLast: () -> Unit,
    onJump: () -> Unit,
) {
    val canGoBack = page > 0
    val canGoForward = page < pageCount - 1
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        // Keep the five 48dp touch targets on one line; narrow screens give the spare width
        // to the page indicator instead of wrapping the controls.
        val horizontalPadding = if (maxWidth < 360.dp) 0.dp else BaimiaoSpacing.page
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = horizontalPadding, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PagerIconButton(
                    icon = Icons.Outlined.FirstPage,
                    description = "首页",
                    iconSize = 19.dp,
                    enabled = canGoBack,
                    onClick = onFirst,
                )
                PagerIconButton(
                    icon = Icons.Outlined.ChevronLeft,
                    description = "上一页",
                    iconSize = 21.dp,
                    enabled = canGoBack,
                    onClick = onPrevious,
                )
            }
            PagerIndicator(
                text = "${page + 1} / $pageCount",
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 2.dp)
                    .testTag("chapter_pager_indicator"),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                PagerIconButton(
                    icon = Icons.Outlined.ChevronRight,
                    description = "下一页",
                    iconSize = 21.dp,
                    enabled = canGoForward,
                    onClick = onNext,
                )
                PagerIconButton(
                    icon = Icons.Outlined.LastPage,
                    description = "尾页",
                    iconSize = 19.dp,
                    enabled = canGoForward,
                    onClick = onLast,
                )
                PagerIconButton(
                    icon = Icons.Outlined.Numbers,
                    description = "跳转页",
                    iconSize = 19.dp,
                    enabled = true,
                    onClick = onJump,
                )
            }
        }
    }
}

@Composable
private fun PagerIconButton(
    icon: ImageVector,
    description: String,
    iconSize: Dp,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.size(48.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            tint = if (enabled) BaimiaoTheme.colors.inkMuted else BaimiaoTheme.colors.inkFaint,
            modifier = Modifier.size(iconSize),
        )
    }
}

@Composable
private fun PagerIndicator(
    text: String,
    modifier: Modifier = Modifier,
) {
    val baseStyle = MaterialTheme.typography.labelMedium
    val color = BaimiaoTheme.colors.inkMuted
    BoxWithConstraints(modifier = modifier, contentAlignment = Alignment.Center) {
        val maxWidthPx = constraints.maxWidth
        val fontScale = LocalDensity.current.fontScale
        val textMeasurer = rememberTextMeasurer()
        val fittedStyle = remember(text, baseStyle, maxWidthPx, fontScale) {
            val baseFontSize = baseStyle.fontSize.value
            val baseLineHeight = baseStyle.lineHeight.value
            var fontSize = baseFontSize
            var style = baseStyle
            if (maxWidthPx > 0) {
                while (true) {
                    style = baseStyle.copy(
                        fontSize = fontSize.sp,
                        lineHeight = (baseLineHeight * fontSize / baseFontSize).sp,
                    )
                    val measuredWidth = textMeasurer.measure(
                        text = AnnotatedString(text),
                        style = style,
                        maxLines = 1,
                        softWrap = false,
                    ).size.width
                    if (measuredWidth <= maxWidthPx || fontSize <= 8f) break
                    fontSize -= 0.5f
                }
            }
            style
        }
        Text(
            text = text,
            style = fittedStyle,
            color = color,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun ChapterRow(
    chapter: Chapter,
    readState: com.baimiao.reader.core.model.ChapterReadState?,
    download: DownloadItem?,
    onClick: () -> Unit,
    onDownload: () -> Unit,
    supportsDownload: Boolean = true,
) {
    val completed = readState?.completed == true
    val partial = readState != null && !completed && readState.pageIndex > 0
    val readStateDescription = when {
        completed -> "已读"
        partial -> "读到 ${readState!!.pageIndex + 1}/${readState.pageCount} 页"
        else -> "未读"
    }
    val meta = chapterMeta(chapter, readState)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = BaimiaoSpacing.touch)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { stateDescription = readStateDescription }
            .padding(horizontal = BaimiaoSpacing.page)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .width(14.dp)
                .height(14.dp)
                .clip(CircleShape)
                .background(if (completed) BaimiaoTheme.colors.seal else Color.Transparent)
                .border(
                    0.8.dp,
                    if (completed) BaimiaoTheme.colors.seal else BaimiaoTheme.colors.inkFaint.copy(alpha = 0.5f),
                    CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (completed) {
                Icon(
                    imageVector = Icons.Outlined.Check,
                    contentDescription = null,
                    tint = BaimiaoTheme.colors.paperRaised,
                    modifier = Modifier.size(10.dp),
                )
            } else if (partial) {
                Box(
                    Modifier
                        .size(4.dp)
                        .clip(CircleShape)
                        .background(BaimiaoTheme.colors.indigo),
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = chapter.displayTitle,
                style = MaterialTheme.typography.bodyLarge,
                color = if (completed) BaimiaoTheme.colors.inkMuted else BaimiaoTheme.colors.ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (meta.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = meta,
                    style = MaterialTheme.typography.labelSmall,
                    color = BaimiaoTheme.colors.inkFaint,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (supportsDownload) {
            Spacer(Modifier.width(8.dp))
            DownloadAction(download = download, onClick = onDownload)
        }
    }
}

@Composable
private fun DownloadAction(download: DownloadItem?, onClick: () -> Unit) {
    when (download?.state) {
        DownloadStatus.COMPLETED -> {
            Box(
                modifier = Modifier.size(48.dp),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Check,
                    contentDescription = "已下载",
                    tint = BaimiaoTheme.colors.indigo,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        DownloadStatus.DOWNLOADING, DownloadStatus.QUEUED -> {
            Box(
                modifier = Modifier.size(48.dp),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(
                    progress = { download.progress },
                    modifier = Modifier.size(16.dp),
                    color = BaimiaoTheme.colors.indigo,
                    trackColor = BaimiaoTheme.colors.rule,
                    strokeWidth = 1.5.dp,
                )
            }
        }
        DownloadStatus.PAUSED, DownloadStatus.FAILED -> {
            IconButton(onClick = onClick) {
                Icon(
                    imageVector = Icons.Outlined.Download,
                    contentDescription = if (download?.state == DownloadStatus.PAUSED) {
                        "继续下载"
                    } else {
                        "重试下载"
                    },
                    tint = BaimiaoTheme.colors.seal,
                    modifier = Modifier.size(19.dp),
                )
            }
        }
        null -> {
            IconButton(onClick = onClick) {
                Icon(
                    imageVector = Icons.Outlined.Download,
                    contentDescription = "下载 ${chapterTitleDescription(download)}",
                    tint = BaimiaoTheme.colors.inkFaint,
                    modifier = Modifier.size(19.dp),
                )
            }
        }
    }
}

private fun chapterTitleDescription(download: DownloadItem?): String =
    download?.chapterTitle ?: "这一话"

private fun chapterMeta(chapter: Chapter, readState: com.baimiao.reader.core.model.ChapterReadState?): String {
    val parts = mutableListOf<String>()
    if (chapter.volume != null) parts += "第 ${chapter.volume} 卷"
    val partial = readState != null && !readState.completed && readState.pageIndex > 0
    if (partial) {
        parts += "读到 ${readState!!.pageIndex + 1}/${readState.pageCount} 页"
    } else if (chapter.pageCount > 0) {
        parts += "${chapter.pageCount} 页"
    }
    return parts.joinToString("  ")
}

internal fun DetailsUiState.detailMetadataItems(): List<String> = buildList {
    if (sourceName.isNotBlank()) add("来源 $sourceName")
    val current = manga ?: return@buildList
    if (current.status != PublicationStatus.UNKNOWN) {
        add("状态 ${statusLabel(current.status)}")
    }
    current.year?.let { add("年份 $it") }
    current.altTitle?.trim()?.takeIf { it.isNotEmpty() }?.let { add("别名 $it") }
    current.artist?.trim()?.takeIf { it.isNotEmpty() }?.let { add("画师 $it") }
}

private fun statusLabel(status: PublicationStatus): String = when (status) {
    PublicationStatus.ONGOING -> "连载中"
    PublicationStatus.COMPLETED -> "已完结"
    PublicationStatus.HIATUS -> "休刊"
    PublicationStatus.CANCELLED -> "已取消"
    PublicationStatus.UNKNOWN -> "未知"
}
