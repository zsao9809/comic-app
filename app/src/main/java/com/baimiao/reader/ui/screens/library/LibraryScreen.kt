package com.baimiao.reader.ui.screens.library

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.baimiao.reader.core.model.LibraryItem
import com.baimiao.reader.ui.LocalIsOnline
import com.baimiao.reader.ui.components.BrandHeader
import com.baimiao.reader.ui.components.EmptyState
import com.baimiao.reader.ui.components.InlineLoading
import com.baimiao.reader.ui.components.MangaCover
import com.baimiao.reader.ui.components.OfflineBanner
import com.baimiao.reader.ui.screens.home.toUserMessage
import com.baimiao.reader.ui.theme.BaimiaoSpacing
import com.baimiao.reader.ui.theme.BaimiaoTheme

@Composable
fun LibraryScreen(
    viewModel: LibraryViewModel,
    onOpenManga: (String, String) -> Unit,
    onContinue: (String, String, String) -> Unit,
    onDiscover: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val isOnline = LocalIsOnline.current
    var sortMenuOpen by rememberSaveable { mutableStateOf(false) }
    var selectionMode by rememberSaveable { mutableStateOf(false) }
    var selectedKeys by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var menuKey by remember { mutableStateOf<String?>(null) }
    var pendingRemovalKeys by rememberSaveable { mutableStateOf(emptyList<String>()) }
    val selectedSet = selectedKeys.toSet()
    val toggleSelection: (String) -> Unit = { key ->
        val next = if (key in selectedSet) selectedKeys - key else selectedKeys + key
        selectedKeys = next
        selectionMode = next.isNotEmpty()
    }

    PullToRefreshBox(
        isRefreshing = state.isRefreshing,
        onRefresh = viewModel::checkForUpdates,
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .testTag("library_screen"),
    ) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val columns = when {
                maxWidth >= 840.dp -> 6
                maxWidth >= 600.dp -> 4
                else -> 3
            }
            LazyVerticalGrid(
                columns = GridCells.Fixed(columns),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = BaimiaoSpacing.page,
                    end = BaimiaoSpacing.page,
                    top = 10.dp,
                    bottom = 32.dp,
                ),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "header") {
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
                        )
                    } else {
                        LibraryHeader(
                            isRefreshing = state.isRefreshing,
                            onRefresh = viewModel::checkForUpdates,
                        )
                    }
                }

                item(span = { GridItemSpan(maxLineSpan) }, key = "filters") {
                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                horizontalArrangement = Arrangement.spacedBy(20.dp),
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
                                    modifier = Modifier.size(38.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.SwapVert,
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

                if (!isOnline) {
                    item(span = { GridItemSpan(maxLineSpan) }, key = "offline") {
                        OfflineBanner(message = "离线模式 · 书架、进度与已下载内容仍可用")
                    }
                }

                val error = state.error
                val notice = state.notice
                if (error != null) {
                    item(span = { GridItemSpan(maxLineSpan) }, key = "error") {
                        InlineNotice(
                            message = error.toUserMessage(),
                            actionLabel = "重试",
                            onAction = viewModel::checkForUpdates,
                        )
                    }
                } else if (notice != null) {
                    item(span = { GridItemSpan(maxLineSpan) }, key = "notice") {
                        InlineNotice(
                            message = notice,
                            actionLabel = "知道了",
                            onAction = viewModel::dismissNotice,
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
                    if (pendingItems.size == 1) {
                        "将《${pendingItems.single().manga.title}》移出书架，阅读记录与已下载内容会保留。"
                    } else {
                        "将所选作品移出书架，阅读记录与已下载内容会保留。"
                    },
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
) {
    Row(
        modifier = Modifier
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
        TextButton(onClick = onCancel) {
            Text("取消", color = BaimiaoTheme.colors.inkMuted)
        }
        TextButton(onClick = onRemove, enabled = selectedCount > 0) {
            Text("移除", color = BaimiaoTheme.colors.seal)
        }
    }
}

@Composable
private fun LibraryHeader(
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
) {
    Column {
        BrandHeader(
            trailing = {
                IconButton(
                    onClick = onRefresh,
                    enabled = !isRefreshing,
                    modifier = Modifier.size(40.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = if (isRefreshing) "正在检查更新" else "检查更新",
                        tint = if (isRefreshing) BaimiaoTheme.colors.inkFaint else BaimiaoTheme.colors.ink,
                        modifier = Modifier.size(20.dp),
                    )
                }
            },
        )
        Spacer(Modifier.height(18.dp))
        Text(
            text = "书架",
            style = MaterialTheme.typography.displaySmall,
            color = BaimiaoTheme.colors.ink,
        )
        Spacer(Modifier.height(16.dp))
    }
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
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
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
                        "查看详情"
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
            Text(
                text = item.manga.title,
                style = MaterialTheme.typography.titleSmall,
                color = BaimiaoTheme.colors.ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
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
            )
            if (!selectionMode) {
                Text(
                    text = if (item.lastReadChapterId != null) "继续 ›" else "开始读 ›",
                    style = MaterialTheme.typography.labelSmall,
                    color = BaimiaoTheme.colors.indigo,
                    modifier = Modifier
                        .padding(top = 4.dp)
                        .clickable(role = Role.Button, onClick = onContinue)
                        .padding(vertical = 2.dp),
                )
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
            )
            DropdownMenuItem(
                text = { Text("选择多本") },
                onClick = onStartSelection,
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
        Text(
            text = actionLabel,
            style = MaterialTheme.typography.labelLarge,
            color = BaimiaoTheme.colors.indigo,
            modifier = Modifier
                .clickable(role = Role.Button, onClick = onAction)
                .padding(start = 10.dp, top = 4.dp, bottom = 4.dp),
        )
    }
}
