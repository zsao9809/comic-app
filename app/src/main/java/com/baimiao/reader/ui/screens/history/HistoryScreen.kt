package com.baimiao.reader.ui.screens.history

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.baimiao.reader.core.model.HistoryItem
import com.baimiao.reader.ui.LocalIsOnline
import com.baimiao.reader.ui.components.BaimiaoSnackbarHost
import com.baimiao.reader.ui.components.EmptyState
import com.baimiao.reader.ui.components.InlineLoading
import com.baimiao.reader.ui.components.MangaCover
import com.baimiao.reader.ui.components.OfflineBanner
import com.baimiao.reader.ui.components.SubpageHeader
import com.baimiao.reader.ui.theme.BaimiaoSpacing
import com.baimiao.reader.ui.theme.BaimiaoTheme
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun HistoryScreen(
    viewModel: HistoryViewModel,
    onBack: () -> Unit,
    onContinue: (String, String, String) -> Unit,
    onOpenManga: (String, String) -> Unit,
    onDiscover: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val isOnline = LocalIsOnline.current
    val snackbarHostState = remember { SnackbarHostState() }
    var showClearDialog by rememberSaveable { mutableStateOf(false) }
    var openMenuKey by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingProgressClearKey by rememberSaveable { mutableStateOf<String?>(null) }
    val now = remember { System.currentTimeMillis() }
    val groups = remember(state.items, now) { groupByDate(state.items, now) }
    val pendingProgressItem = pendingProgressClearKey?.let { key ->
        state.items.firstOrNull { it.manga.key.value == key }
    }

    LaunchedEffect(state.notice) {
        val notice = state.notice ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message = notice, duration = SnackbarDuration.Short)
        viewModel.dismissNotice()
    }

    LaunchedEffect(state.isLoading, state.items, pendingProgressClearKey) {
        val key = pendingProgressClearKey ?: return@LaunchedEffect
        if (!state.isLoading && state.items.none { it.manga.key.value == key }) {
            pendingProgressClearKey = null
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .testTag("history_screen"),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            SubpageHeader(
                title = "阅读记录",
                onBack = onBack,
                action = {
                    if (state.items.isNotEmpty()) {
                        TextButton(
                            onClick = { showClearDialog = true },
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text(
                                text = "清除",
                                style = MaterialTheme.typography.labelLarge,
                                color = BaimiaoTheme.colors.inkMuted,
                            )
                        }
                    }
                },
            )
            if (!isOnline) {
                OfflineBanner(
                    message = "离线模式 · 已保存的阅读记录仍可查看",
                    modifier = Modifier.padding(horizontal = BaimiaoSpacing.page, vertical = 8.dp),
                )
            }
            when {
                state.isLoading -> InlineLoading(label = "正在翻找书签")
                state.items.isEmpty() -> EmptyState(
                    title = "还没有阅读记录",
                    body = "打开的章节会自动留在这里，方便你随时回到中断的那一页。",
                    actionLabel = "去发现",
                    onAction = onDiscover,
                    modifier = Modifier.fillMaxWidth().padding(top = 48.dp),
                )
                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(
                        start = BaimiaoSpacing.page,
                        end = BaimiaoSpacing.page,
                        top = 4.dp,
                        bottom = 40.dp,
                    ),
                ) {
                    groups.forEach { group ->
                        item(key = "header-${group.label}") {
                            Text(
                                text = group.label,
                                style = MaterialTheme.typography.labelMedium,
                                color = BaimiaoTheme.colors.inkFaint,
                                modifier = Modifier.padding(top = 20.dp, bottom = 8.dp),
                            )
                        }
                        items(group.items, key = { "${it.manga.key.value}-${it.updatedAt}" }) { item ->
                            HistoryRow(
                                item = item,
                                now = now,
                                menuOpen = openMenuKey == item.manga.key.value,
                                onOpenMenu = { openMenuKey = item.manga.key.value },
                                onDismissMenu = { openMenuKey = null },
                                onClick = {
                                    onContinue(item.manga.sourceId, item.manga.id, item.chapter.id)
                                },
                                onOpenManga = {
                                    openMenuKey = null
                                    onOpenManga(item.manga.sourceId, item.manga.id)
                                },
                                onRemove = {
                                    openMenuKey = null
                                    viewModel.removeItem(item)
                                },
                                onClearProgress = {
                                    openMenuKey = null
                                    pendingProgressClearKey = item.manga.key.value
                                },
                            )
                        }
                    }
                    item(key = "history-note") {
                        Text(
                            text = "仅从历史隐藏会保留阅读进度；在单条菜单选择「清除历史与阅读进度」或右上角「清除」会同时删除进度与已读标记。",
                            style = MaterialTheme.typography.labelSmall,
                            color = BaimiaoTheme.colors.inkFaint,
                            modifier = Modifier.padding(top = 18.dp, bottom = 4.dp),
                        )
                    }
                    item(key = "footer") {
                        Spacer(Modifier.navigationBarsPadding())
                        Spacer(Modifier.height(20.dp))
                    }
                }
            }
        }

        BaimiaoSnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = BaimiaoSpacing.page, vertical = 16.dp),
        )
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            containerColor = BaimiaoTheme.colors.paperRaised,
            titleContentColor = BaimiaoTheme.colors.ink,
            textContentColor = BaimiaoTheme.colors.inkMuted,
            title = { Text("清除所有阅读记录？") },
            text = { Text("阅读进度和已读标记都会被删除，书架里的收藏不会受影响。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearDialog = false
                        viewModel.clearHistory()
                    },
                ) {
                    Text("清除", color = BaimiaoTheme.colors.seal)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) {
                    Text("取消", color = BaimiaoTheme.colors.inkMuted)
                }
            },
        )
    }

    if (pendingProgressItem != null) {
        AlertDialog(
            onDismissRequest = { pendingProgressClearKey = null },
            containerColor = BaimiaoTheme.colors.paperRaised,
            titleContentColor = BaimiaoTheme.colors.ink,
            textContentColor = BaimiaoTheme.colors.inkMuted,
            title = { Text("清除历史与阅读进度？") },
            text = {
                Text(
                    text = "将删除《${pendingProgressItem.manga.title}》的全部阅读进度与已读标记，并从历史中移除。书架收藏和已下载内容不受影响，此操作无法撤销。",
                    modifier = Modifier
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState()),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val item = pendingProgressItem
                        pendingProgressClearKey = null
                        viewModel.clearHistoryAndProgress(item)
                    },
                ) {
                    Text("清除", color = BaimiaoTheme.colors.seal)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingProgressClearKey = null }) {
                    Text("取消", color = BaimiaoTheme.colors.inkMuted)
                }
            },
        )
    }
}

@Composable
private fun HistoryRow(
    item: HistoryItem,
    now: Long,
    menuOpen: Boolean,
    onOpenMenu: () -> Unit,
    onDismissMenu: () -> Unit,
    onClick: () -> Unit,
    onOpenManga: () -> Unit,
    onRemove: () -> Unit,
    onClearProgress: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                onClickLabel = "继续阅读 ${item.chapter.displayTitle}",
                role = Role.Button,
                onClick = onClick,
            )
            .padding(vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MangaCover(
            coverUrl = item.manga.coverUrl,
            title = item.manga.title,
            modifier = Modifier
                .width(56.dp)
                .height(84.dp),
            cornerDp = 2,
            contentDescription = null,
            retryClickable = false,
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.manga.title,
                style = MaterialTheme.typography.titleMedium,
                color = BaimiaoTheme.colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = item.chapter.displayTitle,
                style = MaterialTheme.typography.bodySmall,
                color = BaimiaoTheme.colors.inkMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .width(30.dp)
                        .height(1.5.dp)
                        .clip(CircleShape),
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(1.5.dp)
                            .background(BaimiaoTheme.colors.rule),
                    )
                    Box(
                        Modifier
                            .fillMaxWidth(item.progress)
                            .height(1.5.dp)
                            .background(BaimiaoTheme.colors.seal),
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "第 ${item.pageIndex + 1} 页 / 共 ${item.pageCount} 页 · ${relativeTime(item.updatedAt, now)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = BaimiaoTheme.colors.inkFaint,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Box {
            IconButton(
                onClick = onOpenMenu,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.MoreHoriz,
                    contentDescription = "更多操作",
                    tint = BaimiaoTheme.colors.inkFaint,
                )
            }
            DropdownMenu(
                expanded = menuOpen,
                onDismissRequest = onDismissMenu,
                containerColor = BaimiaoTheme.colors.paperRaised,
            ) {
                DropdownMenuItem(
                    text = { Text("继续阅读") },
                    onClick = {
                        onDismissMenu()
                        onClick()
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                )
                DropdownMenuItem(
                    text = { Text("作品详情") },
                    onClick = onOpenManga,
                    modifier = Modifier.heightIn(min = 48.dp),
                )
                DropdownMenuItem(
                    text = { Text("仅从历史隐藏（保留进度）", color = BaimiaoTheme.colors.seal) },
                    onClick = onRemove,
                    modifier = Modifier.heightIn(min = 48.dp),
                )
                DropdownMenuItem(
                    text = { Text("清除历史与阅读进度", color = BaimiaoTheme.colors.seal) },
                    onClick = onClearProgress,
                    modifier = Modifier.heightIn(min = 48.dp),
                )
            }
        }
    }
}

private data class HistoryGroup(val label: String, val items: List<HistoryItem>)

private fun groupByDate(items: List<HistoryItem>, now: Long): List<HistoryGroup> {
    val zone = ZoneId.systemDefault()
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val yesterday = today.minusDays(1)
    val formatter = DateTimeFormatter.ofPattern("M 月 d 日", Locale.SIMPLIFIED_CHINESE)
    return items.groupBy { item ->
        val date = Instant.ofEpochMilli(item.updatedAt).atZone(zone).toLocalDate()
        when (date) {
            today -> "今天"
            yesterday -> "昨天"
            else -> date.format(formatter)
        }
    }.map { (label, rows) -> HistoryGroup(label, rows) }
}

private fun relativeTime(timestamp: Long, now: Long): String {
    val zone = ZoneId.systemDefault()
    val date = Instant.ofEpochMilli(timestamp).atZone(zone)
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val itemDate = date.toLocalDate()
    return when (itemDate) {
        today -> date.format(DateTimeFormatter.ofPattern("HH:mm"))
        today.minusDays(1) -> "昨天"
        else -> date.format(DateTimeFormatter.ofPattern("M 月 d 日"))
    }
}
