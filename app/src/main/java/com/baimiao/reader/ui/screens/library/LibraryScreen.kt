package com.baimiao.reader.ui.screens.library

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Sort
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.baimiao.reader.R
import com.baimiao.reader.core.model.LibraryItem
import com.baimiao.reader.core.model.toUserMessage
import com.baimiao.reader.ui.components.BaimiaoSnackbarHost
import com.baimiao.reader.ui.components.EmptyState
import com.baimiao.reader.ui.components.InlineLoading
import com.baimiao.reader.ui.components.MangaCover
import com.baimiao.reader.ui.components.TopLevelHeader
import com.baimiao.reader.ui.theme.BaimiaoSpacing
import com.baimiao.reader.ui.theme.BaimiaoTheme
import kotlinx.coroutines.flow.distinctUntilChanged

@Composable
fun LibraryScreen(
    viewModel: LibraryViewModel,
    onOpenManga: (String, String) -> Unit,
    onContinue: (String, String, String) -> Unit,
    onDiscover: () -> Unit,
    reselectSignal: Int = 0,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val gridState = rememberLazyGridState(
        initialFirstVisibleItemIndex = viewModel.initialGridFirstVisibleItemIndex,
        initialFirstVisibleItemScrollOffset = viewModel.initialGridFirstVisibleItemScrollOffset,
    )
    var handledReselectSignal by remember { mutableStateOf(reselectSignal) }
    LaunchedEffect(reselectSignal) {
        if (reselectSignal > handledReselectSignal) {
            handledReselectSignal = reselectSignal
            gridState.animateScrollToItem(0)
        }
    }
    LaunchedEffect(gridState, viewModel) {
        snapshotFlow { gridState.firstVisibleItemIndex to gridState.firstVisibleItemScrollOffset }
            .distinctUntilChanged()
            .collect { (index, offset) -> viewModel.onGridScrollChanged(index, offset) }
    }
    DisposableEffect(gridState, viewModel) {
        onDispose {
            viewModel.onGridScrollChanged(
                gridState.firstVisibleItemIndex,
                gridState.firstVisibleItemScrollOffset,
            )
        }
    }
    val snackbarHostState = remember { SnackbarHostState() }
    var sortMenuOpen by rememberSaveable { mutableStateOf(false) }
    var selectionMode by rememberSaveable { mutableStateOf(false) }
    var selectedKeys by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var menuKey by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingRemovalKeys by rememberSaveable { mutableStateOf(emptyList<String>()) }
    val selectedSet = selectedKeys.toSet()
    val toggleSelection: (String) -> Unit = { key ->
        val next = if (key in selectedSet) selectedKeys - key else selectedKeys + key
        selectedKeys = next
        selectionMode = next.isNotEmpty()
    }

    val backAction = libraryBackAction(
        hasPendingRemoval = pendingRemovalKeys.isNotEmpty(),
        itemMenuOpen = menuKey != null,
        sortMenuOpen = sortMenuOpen,
        selectionActive = selectionMode || selectedKeys.isNotEmpty(),
    )
    BackHandler(enabled = backAction != LibraryBackAction.None) {
        when (backAction) {
            LibraryBackAction.DismissRemovalDialog -> pendingRemovalKeys = emptyList()
            LibraryBackAction.DismissItemMenu -> menuKey = null
            LibraryBackAction.DismissSortMenu -> sortMenuOpen = false
            LibraryBackAction.ExitSelection -> {
                selectionMode = false
                selectedKeys = emptyList()
                pendingRemovalKeys = emptyList()
            }
            LibraryBackAction.None -> Unit
        }
    }

    LaunchedEffect(state.isLoading, state.allItems, selectedKeys, pendingRemovalKeys) {
        if (state.isLoading) return@LaunchedEffect
        val validKeys = state.allItems.map { it.manga.key.value }.toSet()
        val prunedSelected = selectedKeys.filter { it in validKeys }
        if (prunedSelected != selectedKeys) {
            selectedKeys = prunedSelected
            if (prunedSelected.isEmpty()) selectionMode = false
        }
        val prunedPending = pendingRemovalKeys.filter { it in validKeys }
        if (prunedPending != pendingRemovalKeys) {
            pendingRemovalKeys = prunedPending
        }
    }

    LaunchedEffect(state.notice, state.error) {
        val notice = state.notice ?: return@LaunchedEffect
        if (state.error != null) {
            viewModel.dismissNotice()
            return@LaunchedEffect
        }
        try {
            snackbarHostState.showSnackbar(message = notice, duration = SnackbarDuration.Short)
        } finally {
            // The ViewModel is Activity-scoped; clear even when this screen leaves mid-snackbar
            // so the same notice does not replay on the next visit.
            viewModel.dismissNotice()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .testTag("library_screen"),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            if (selectionMode) {
                LibrarySelectionHeader(
                    selectedCount = selectedKeys.size,
                    onCancel = {
                        selectionMode = false
                        selectedKeys = emptyList()
                        pendingRemovalKeys = emptyList()
                    },
                    onRemove = {
                        if (selectedKeys.isNotEmpty()) {
                            pendingRemovalKeys = selectedKeys
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = BaimiaoSpacing.page)
                        .padding(top = 10.dp),
                )
            } else {
                LibraryHeader(
                    isRefreshing = state.isRefreshing,
                    refreshCompleted = state.refreshCompleted,
                    refreshTotal = state.refreshTotal,
                    onCancel = viewModel::cancelCheckForUpdates,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                val columns = when {
                    maxWidth >= 840.dp -> 6
                    maxWidth >= 600.dp -> 4
                    else -> 3
                }
                val gridContent: @Composable () -> Unit = {
                    LazyVerticalGrid(
                        state = gridState,
                        columns = GridCells.Fixed(columns),
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = BaimiaoSpacing.page,
                            end = BaimiaoSpacing.page,
                            top = 18.dp,
                            bottom = 32.dp,
                        ),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        item(span = { GridItemSpan(maxLineSpan) }, key = "filters") {
                            Column {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    FlowRow(
                                        modifier = Modifier.weight(1f),
                                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                                        verticalArrangement = Arrangement.spacedBy(0.dp),
                                    ) {
                                        LibraryFilter.entries.forEach { filter ->
                                            LibraryFilterTab(
                                                label = filter.label,
                                                selected = state.filter == filter,
                                                onClick = { viewModel.setFilter(filter) },
                                            )
                                        }
                                    }
                                    Box {
                                        IconButton(
                                            onClick = { sortMenuOpen = true },
                                            modifier = Modifier.size(48.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.Sort,
                                                contentDescription = "书架排序：${state.sort.label}",
                                                tint = BaimiaoTheme.colors.inkMuted,
                                                modifier = Modifier.size(19.dp),
                                            )
                                        }
                                        DropdownMenu(
                                            expanded = sortMenuOpen,
                                            onDismissRequest = { sortMenuOpen = false },
                                            containerColor = BaimiaoTheme.colors.paperRaised,
                                        ) {
                                            LibrarySort.entries.forEach { sort ->
                                                DropdownMenuItem(
                                                    text = {
                                                        Text(
                                                            text = sort.label,
                                                            style = MaterialTheme.typography.bodyMedium,
                                                            color = if (state.sort == sort) {
                                                                BaimiaoTheme.colors.indigo
                                                            } else {
                                                                BaimiaoTheme.colors.ink
                                                            },
                                                        )
                                                    },
                                                    onClick = {
                                                        sortMenuOpen = false
                                                        viewModel.setSort(sort)
                                                    },
                                                    modifier = Modifier.heightIn(min = 48.dp),
                                                )
                                            }
                                        }
                                    }
                                }
                                Spacer(Modifier.height(14.dp))
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .height(0.6.dp)
                                        .background(BaimiaoTheme.colors.rule),
                                )
                            }
                        }

                        val error = state.error
                        if (error != null) {
                            item(span = { GridItemSpan(maxLineSpan) }, key = "error") {
                                InlineNotice(
                                    message = error.toUserMessage(),
                                    actionLabel = "重试",
                                    onAction = viewModel::checkForUpdates,
                                )
                            }
                        }

                        when {
                            state.isLoading -> {
                                item(span = { GridItemSpan(maxLineSpan) }, key = "loading") {
                                    InlineLoading(label = "正在整理书架")
                                }
                            }
                            state.allItems.isEmpty() -> {
                                item(span = { GridItemSpan(maxLineSpan) }, key = "empty") {
                                    EmptyState(
                                        title = "书架还是空的",
                                        body = "收藏喜欢的作品，更新与阅读进度都会留在这里。已经下载的章节也会出现在下载管理中。",
                                        actionLabel = "去发现",
                                        onAction = onDiscover,
                                    )
                                }
                            }
                            state.items.isEmpty() -> {
                                item(span = { GridItemSpan(maxLineSpan) }, key = "filtered-empty") {
                                    EmptyState(
                                        title = "这里还没有作品",
                                        body = when (state.filter) {
                                            LibraryFilter.READING -> "还没有开始阅读的作品。打开一本书，留下第一段进度。"
                                            LibraryFilter.UNREAD -> "书架里的书都已经开始读了。"
                                            LibraryFilter.ALL -> "换一种筛选方式看看。"
                                        },
                                        actionLabel = "查看全部",
                                        onAction = { viewModel.setFilter(LibraryFilter.ALL) },
                                    )
                                }
                            }
                            else -> {
                                items(
                                    items = state.items,
                                    key = { it.manga.key.value },
                                    contentType = { "library-item" },
                                ) { item ->
                                    val key = item.manga.key.value
                                    LibraryTile(
                                        item = item,
                                        selectionMode = selectionMode,
                                        selected = key in selectedSet,
                                        menuOpen = menuKey == key,
                                        onClick = {
                                            if (selectionMode) {
                                                toggleSelection(key)
                                            } else {
                                                onOpenManga(item.manga.sourceId, item.manga.id)
                                            }
                                        },
                                        onLongClick = {
                                            if (selectionMode) {
                                                toggleSelection(key)
                                            } else {
                                                menuKey = key
                                            }
                                        },
                                        onDismissMenu = { menuKey = null },
                                        onStartSelection = {
                                            menuKey = null
                                            selectionMode = true
                                            if (key !in selectedKeys) selectedKeys = selectedKeys + key
                                        },
                                        onRemoveRequest = {
                                            menuKey = null
                                            pendingRemovalKeys = listOf(key)
                                        },
                                        onContinue = {
                                            val chapterId = item.lastReadChapterId
                                            if (chapterId != null) {
                                                onContinue(item.manga.sourceId, item.manga.id, chapterId)
                                            } else {
                                                onOpenManga(item.manga.sourceId, item.manga.id)
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
                if (selectionMode) {
                    gridContent()
                } else {
                    PullToRefreshBox(
                        isRefreshing = state.isRefreshing,
                        onRefresh = viewModel::checkForUpdates,
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        gridContent()
                    }
                }
            }
        }
        BaimiaoSnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = BaimiaoSpacing.page, vertical = 16.dp),
        )
    }

    if (pendingRemovalKeys.isNotEmpty()) {
        val pendingItems = state.allItems.filter { it.manga.key.value in pendingRemovalKeys }
        AlertDialog(
            onDismissRequest = { pendingRemovalKeys = emptyList() },
            containerColor = BaimiaoTheme.colors.paperRaised,
            titleContentColor = BaimiaoTheme.colors.ink,
            textContentColor = BaimiaoTheme.colors.inkMuted,
            title = {
                Text(
                    if (pendingItems.size > 1) {
                        "移除 ${pendingItems.size} 本作品？"
                    } else {
                        "从书架移除？"
                    },
                )
            },
            text = {
                Text(
                    text = if (pendingItems.size == 1) {
                        "将《${pendingItems.single().manga.title}》移出书架，阅读记录与已下载内容会保留。"
                    } else {
                        "将所选作品移出书架，阅读记录与已下载内容会保留。"
                    },
                    modifier = Modifier
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState()),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val items = pendingItems
                        pendingRemovalKeys = emptyList()
                        selectionMode = false
                        selectedKeys = emptyList()
                        viewModel.removeItems(items)
                    },
                ) {
                    Text("移除", color = BaimiaoTheme.colors.seal)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingRemovalKeys = emptyList() }) {
                    Text("取消", color = BaimiaoTheme.colors.inkMuted)
                }
            },
        )
    }
}

@Composable
private fun LibrarySelectionHeader(
    selectedCount: Int,
    onCancel: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .testTag("library_selection_header"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "已选 $selectedCount 本",
            style = MaterialTheme.typography.headlineSmall,
            color = BaimiaoTheme.colors.ink,
            modifier = Modifier.weight(1f),
        )
        TextButton(
            onClick = onCancel,
            modifier = Modifier.heightIn(min = 48.dp),
        ) {
            Text("取消", color = BaimiaoTheme.colors.inkMuted)
        }
        TextButton(
            onClick = onRemove,
            enabled = selectedCount > 0,
            modifier = Modifier.heightIn(min = 48.dp),
        ) {
            Text("移除", color = BaimiaoTheme.colors.seal)
        }
    }
}

@Composable
private fun LibraryHeader(
    isRefreshing: Boolean,
    refreshCompleted: Int,
    refreshTotal: Int,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        TopLevelHeader(
            title = stringResource(R.string.nav_library),
            modifier = Modifier.fillMaxWidth(),
        )
        if (isRefreshing) {
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = BaimiaoSpacing.page)
                    .testTag("library_update_progress"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    color = BaimiaoTheme.colors.indigo,
                    strokeWidth = 1.5.dp,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (refreshTotal > 0) {
                        "正在检查更新 $refreshCompleted/$refreshTotal"
                    } else {
                        "正在检查更新"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = BaimiaoTheme.colors.inkMuted,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = onCancel,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("取消", color = BaimiaoTheme.colors.inkMuted)
                }
            }
        }
    }
}

internal enum class LibraryBackAction {
    DismissRemovalDialog,
    DismissItemMenu,
    DismissSortMenu,
    ExitSelection,
    None,
}

/**
 * Decides what system back should dismiss in the library screen. Overlays (the removal
 * confirmation dialog, then open item/sort menus) take priority over selection mode; when
 * nothing is active back is left to the system/default navigation.
 */
internal fun libraryBackAction(
    hasPendingRemoval: Boolean,
    itemMenuOpen: Boolean,
    sortMenuOpen: Boolean,
    selectionActive: Boolean,
): LibraryBackAction = when {
    hasPendingRemoval -> LibraryBackAction.DismissRemovalDialog
    itemMenuOpen -> LibraryBackAction.DismissItemMenu
    sortMenuOpen -> LibraryBackAction.DismissSortMenu
    selectionActive -> LibraryBackAction.ExitSelection
    else -> LibraryBackAction.None
}

@Composable
private fun LibraryFilterTab(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .selectable(selected = selected, role = Role.Tab, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) BaimiaoTheme.colors.ink else BaimiaoTheme.colors.inkFaint,
        )
        Spacer(Modifier.height(5.dp))
        Box(
            modifier = Modifier
                .width(16.dp)
                .height(2.dp)
                .background(if (selected) BaimiaoTheme.colors.seal else Color.Transparent),
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LibraryTile(
    item: LibraryItem,
    selectionMode: Boolean,
    selected: Boolean,
    menuOpen: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onDismissMenu: () -> Unit,
    onStartSelection: () -> Unit,
    onRemoveRequest: () -> Unit,
    onContinue: () -> Unit,
) {
    Box {
        Column(
            modifier = Modifier
                .testTag("manga_${item.manga.id}")
                .combinedClickable(
                    onClickLabel = if (selectionMode) {
                        if (selected) "取消选择" else "选择"
                    } else {
                        "查看《${item.manga.title}》详情"
                    },
                    role = Role.Button,
                    onLongClickLabel = if (selectionMode) null else "更多操作",
                    onLongClick = onLongClick,
                    onClick = onClick,
                ),
        ) {
            Box {
                MangaCover(
                    coverUrl = item.manga.coverUrl,
                    title = item.manga.title,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(2f / 3f),
                    contentDescription = null,
                    retryClickable = false,
                )
                if (selectionMode) {
                    Icon(
                        imageVector = if (selected) {
                            Icons.Outlined.CheckCircle
                        } else {
                            Icons.Outlined.RadioButtonUnchecked
                        },
                        contentDescription = if (selected) "已选择" else "未选择",
                        tint = if (selected) BaimiaoTheme.colors.indigo else BaimiaoTheme.colors.inkMuted,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp)
                            .size(22.dp)
                            .background(BaimiaoTheme.colors.paper.copy(alpha = 0.86f), CircleShape),
                    )
                } else if (item.lastReadChapterId == null) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(7.dp)
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(BaimiaoTheme.colors.seal),
                    )
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .height(2.dp)
                        .background(BaimiaoTheme.colors.night.copy(alpha = 0.12f)),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(item.progress)
                            .height(2.dp)
                            .background(BaimiaoTheme.colors.seal),
                    )
                }
            }
            Spacer(Modifier.height(7.dp))
            val titleSlotHeight = with(LocalDensity.current) {
                MaterialTheme.typography.titleSmall.lineHeight.toDp() * 2
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = titleSlotHeight),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(
                    text = item.manga.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = BaimiaoTheme.colors.ink,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(2.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 28.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = when {
                        item.lastReadChapterId != null -> "读到 ${item.lastReadChapterTitle ?: "上次阅读"}"
                        item.manga.latestChapter != null -> "更新至${item.manga.latestChapter}"
                        else -> item.manga.author ?: "尚未开始"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = BaimiaoTheme.colors.inkFaint,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (!selectionMode) {
                    Box(
                        modifier = Modifier
                            .heightIn(min = 28.dp)
                            .clickable(role = Role.Button, onClick = onContinue)
                            .padding(start = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = if (item.lastReadChapterId != null) "继续 ›" else "开始读 ›",
                            style = MaterialTheme.typography.labelSmall,
                            color = BaimiaoTheme.colors.indigo,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
        DropdownMenu(
            expanded = menuOpen,
            onDismissRequest = onDismissMenu,
            containerColor = BaimiaoTheme.colors.paperRaised,
        ) {
            DropdownMenuItem(
                text = { Text("从书架移除", color = BaimiaoTheme.colors.seal) },
                onClick = onRemoveRequest,
                modifier = Modifier.heightIn(min = 48.dp),
            )
            DropdownMenuItem(
                text = { Text("选择多本") },
                onClick = onStartSelection,
                modifier = Modifier.heightIn(min = 48.dp),
            )
        }
    }
}

@Composable
private fun InlineNotice(
    message: String,
    actionLabel: String,
    onAction: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(3.dp))
            .background(BaimiaoTheme.colors.indigoSoft)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = BaimiaoTheme.colors.ink,
            modifier = Modifier.weight(1f),
        )
        TextButton(
            onClick = onAction,
            modifier = Modifier.heightIn(min = 48.dp),
        ) {
            Text(
                text = actionLabel,
                style = MaterialTheme.typography.labelLarge,
                color = BaimiaoTheme.colors.indigo,
            )
        }
    }
}
