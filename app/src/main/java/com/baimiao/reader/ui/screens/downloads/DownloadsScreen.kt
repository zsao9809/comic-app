package com.baimiao.reader.ui.screens.downloads

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DownloadDone
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.baimiao.reader.core.model.DownloadGroup
import com.baimiao.reader.core.model.DownloadItem
import com.baimiao.reader.core.model.DownloadStatus
import com.baimiao.reader.data.repository.DownloadRepository
import com.baimiao.reader.ui.LocalIsOnline
import com.baimiao.reader.ui.components.BaimiaoSnackbarHost
import com.baimiao.reader.ui.components.EmptyState
import com.baimiao.reader.ui.components.InlineLoading
import com.baimiao.reader.ui.components.MangaCover
import com.baimiao.reader.ui.components.OfflineBanner
import com.baimiao.reader.ui.components.SubpageHeader
import com.baimiao.reader.ui.theme.BaimiaoSpacing
import com.baimiao.reader.ui.theme.BaimiaoTheme

@Composable
fun DownloadsScreen(
    viewModel: DownloadsViewModel,
    onBack: () -> Unit,
    onOpenChapter: (String, String, String) -> Unit,
    onOpenManga: (String, String) -> Unit,
    onDiscover: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val isOnline = LocalIsOnline.current
    val snackbarHostState = remember { SnackbarHostState() }
    var pendingDeleteGroupKey by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingDeleteItemKey by rememberSaveable { mutableStateOf<String?>(null) }
    var groupMenu by rememberSaveable { mutableStateOf<String?>(null) }
    val pendingDeleteGroup = pendingDeleteGroupKey?.let { key ->
        state.groups.firstOrNull { downloadGroupKey(it) == key }
    }
    val pendingDeleteItem = pendingDeleteItemKey?.let { key ->
        state.groups.asSequence()
            .flatMap { it.chapters.asSequence() }
            .firstOrNull { downloadItemKey(it) == key }
    }

    LaunchedEffect(state.message) {
        val message = state.message ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message = message, duration = SnackbarDuration.Short)
        viewModel.clearMessage()
    }

    LaunchedEffect(state.isLoading, state.groups, pendingDeleteGroupKey, pendingDeleteItemKey) {
        if (state.isLoading) return@LaunchedEffect
        if (pendingDeleteGroupKey != null && state.groups.none { downloadGroupKey(it) == pendingDeleteGroupKey }) {
            pendingDeleteGroupKey = null
        }
        if (pendingDeleteItemKey != null) {
            val exists = state.groups.any { group ->
                group.chapters.any { downloadItemKey(it) == pendingDeleteItemKey }
            }
            if (!exists) pendingDeleteItemKey = null
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .testTag("downloads_screen"),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            SubpageHeader(
                title = "下载管理",
                onBack = onBack,
                action = {
                    if (state.groups.isNotEmpty()) {
                        DownloadDoneMark()
                    }
                },
            )
            if (!isOnline) {
                OfflineBanner(
                    message = "离线模式 · 已下载章节仍可阅读，排队任务会等待网络恢复",
                    modifier = Modifier.padding(horizontal = BaimiaoSpacing.page, vertical = 8.dp),
                )
            }
            if (state.error != null && state.groups.isNotEmpty()) {
                InlineDownloadNotice(
                    message = state.error.orEmpty(),
                    actionLabel = "重试",
                    onAction = viewModel::retryLoad,
                )
            }
            when {
                state.isLoading -> InlineLoading(label = "正在整理离线内容")
                state.error != null && state.groups.isEmpty() -> EmptyState(
                    title = "没能读取下载列表",
                    body = state.error.orEmpty(),
                    actionLabel = "重试",
                    onAction = viewModel::retryLoad,
                    modifier = Modifier.fillMaxWidth().padding(top = 48.dp),
                )
                state.groups.isEmpty() -> EmptyState(
                    title = "还没有下载",
                    body = "在作品详情里点下载，就能在地铁、飞机和没有信号的夜里继续阅读。",
                    actionLabel = "去发现",
                    onAction = onDiscover,
                    modifier = Modifier.fillMaxWidth().padding(top = 48.dp),
                )
                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = BaimiaoSpacing.page,
                        end = BaimiaoSpacing.page,
                        top = 8.dp,
                        bottom = 36.dp,
                    ),
                ) {
                    item(key = "summary") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 14.dp),
                        ) {
                            Text(
                                text = buildString {
                                    append("${state.groups.sumOf { it.chapters.size }} 话 · ${DownloadRepository.formatBytes(state.totalBytes)}")
                                    append(" · ")
                                    append(if (state.wifiOnly) "仅 Wi-Fi 下载" else "允许移动网络下载")
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = BaimiaoTheme.colors.inkMuted,
                            )
                        }
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(0.6.dp)
                                .background(BaimiaoTheme.colors.rule),
                        )
                    }

                    state.groups.forEach { group ->
                        item(key = "group-${group.sourceId}-${group.mangaId}-header") {
                            DownloadGroupHeader(
                                group = group,
                                menuOpen = groupMenu == downloadGroupKey(group),
                                onOpenManga = { onOpenManga(group.sourceId, group.mangaId) },
                                onOpenMenu = { groupMenu = downloadGroupKey(group) },
                                onDismissMenu = { groupMenu = null },
                                onDelete = {
                                    groupMenu = null
                                    pendingDeleteGroupKey = downloadGroupKey(group)
                                },
                            )
                        }
                        items(group.chapters, key = { "chapter-${it.sourceId}-${it.chapterId}" }) { item ->
                            DownloadChapterRow(
                                item = item,
                                isOnline = isOnline,
                                wifiOnly = state.wifiOnly,
                                onOpen = {
                                    if (item.state == DownloadStatus.COMPLETED) {
                                        onOpenChapter(item.sourceId, item.mangaId, item.chapterId)
                                    }
                                },
                                onPause = { viewModel.pause(item) },
                                onResume = { viewModel.resume(item) },
                                onRetry = { viewModel.retry(item) },
                                onDelete = { pendingDeleteItemKey = downloadItemKey(item) },
                            )
                        }
                        item(key = "group-${group.sourceId}-${group.mangaId}-gap") {
                            Spacer(Modifier.height(22.dp))
                        }
                    }
                    item(key = "nav") { Spacer(Modifier.navigationBarsPadding()) }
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

    pendingDeleteGroup?.let { group ->
        AlertDialog(
            onDismissRequest = { pendingDeleteGroupKey = null },
            containerColor = BaimiaoTheme.colors.paperRaised,
            titleContentColor = BaimiaoTheme.colors.ink,
            textContentColor = BaimiaoTheme.colors.inkMuted,
            title = { Text("删除全部下载？") },
            text = {
                Text(
                    text = "将删除《${group.mangaTitle}》的 ${group.chapters.size} 话离线内容，释放 ${DownloadRepository.formatBytes(group.bytes)}。",
                    modifier = Modifier
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState()),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteGroup(group)
                        pendingDeleteGroupKey = null
                    },
                ) {
                    Text("删除", color = BaimiaoTheme.colors.seal)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteGroupKey = null }) {
                    Text("取消", color = BaimiaoTheme.colors.inkMuted)
                }
            },
        )
    }

    pendingDeleteItem?.let { item ->
        AlertDialog(
            onDismissRequest = { pendingDeleteItemKey = null },
            containerColor = BaimiaoTheme.colors.paperRaised,
            titleContentColor = BaimiaoTheme.colors.ink,
            textContentColor = BaimiaoTheme.colors.inkMuted,
            title = { Text("删除这一话的下载？") },
            text = {
                Text(
                    text = "将删除《${item.mangaTitle}》「${item.chapterTitle}」的离线内容，释放 ${DownloadRepository.formatBytes(item.bytes)}。",
                    modifier = Modifier
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState()),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.delete(item)
                        pendingDeleteItemKey = null
                    },
                ) {
                    Text("删除", color = BaimiaoTheme.colors.seal)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteItemKey = null }) {
                    Text("取消", color = BaimiaoTheme.colors.inkMuted)
                }
            },
        )
    }
}

private fun downloadGroupKey(group: DownloadGroup): String =
    "${group.sourceId}\u001F${group.mangaId}"

private fun downloadItemKey(item: DownloadItem): String =
    "${item.sourceId}\u001F${item.chapterId}"

@Composable
private fun InlineDownloadNotice(
    message: String,
    actionLabel: String,
    onAction: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = BaimiaoSpacing.page, vertical = 8.dp)
            .clip(RoundedCornerShape(3.dp))
            .background(BaimiaoTheme.colors.indigoSoft)
            .padding(horizontal = 12.dp, vertical = 4.dp),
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

@Composable
private fun DownloadDoneMark() {
    Row(
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Outlined.DownloadDone,
            contentDescription = null,
            tint = BaimiaoTheme.colors.inkFaint,
            modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(5.dp))
        Text(
            text = "仅存本机",
            style = MaterialTheme.typography.labelSmall,
            color = BaimiaoTheme.colors.inkFaint,
        )
    }
}

@Composable
private fun DownloadGroupHeader(
    group: DownloadGroup,
    menuOpen: Boolean,
    onOpenManga: () -> Unit,
    onOpenMenu: () -> Unit,
    onDismissMenu: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 16.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .clickable(
                    onClickLabel = "查看《${group.mangaTitle}》详情",
                    role = Role.Button,
                    onClick = onOpenManga,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MangaCover(
                coverUrl = group.coverUrl,
                title = group.mangaTitle,
                modifier = Modifier
                    .width(40.dp)
                    .height(60.dp),
                cornerDp = 2,
                contentDescription = null,
                retryClickable = false,
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = group.mangaTitle,
                    style = MaterialTheme.typography.titleMedium,
                    color = BaimiaoTheme.colors.ink,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "${group.chapters.size} 话 · ${DownloadRepository.formatBytes(group.bytes)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = BaimiaoTheme.colors.inkFaint,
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
                    contentDescription = "管理《${group.mangaTitle}》的下载",
                    tint = BaimiaoTheme.colors.inkFaint,
                )
            }
            DropdownMenu(
                expanded = menuOpen,
                onDismissRequest = onDismissMenu,
                containerColor = BaimiaoTheme.colors.paperRaised,
            ) {
                DropdownMenuItem(
                    text = { Text("删除这组下载", color = BaimiaoTheme.colors.seal) },
                    onClick = onDelete,
                    modifier = Modifier.heightIn(min = 48.dp),
                )
            }
        }
    }
    Box(
        Modifier
            .fillMaxWidth()
            .height(0.6.dp)
            .background(BaimiaoTheme.colors.rule),
    )
}

@Composable
private fun DownloadChapterRow(
    item: DownloadItem,
    isOnline: Boolean,
    wifiOnly: Boolean,
    onOpen: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onRetry: () -> Unit,
    onDelete: () -> Unit,
) {
    val isActive = item.state == DownloadStatus.DOWNLOADING || item.state == DownloadStatus.QUEUED
    val rowClickModifier = if (item.state == DownloadStatus.COMPLETED) {
        Modifier.clickable(
            onClickLabel = "阅读 ${item.chapterTitle}",
            role = Role.Button,
            onClick = onOpen,
        )
    } else {
        Modifier
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(rowClickModifier)
            .padding(vertical = 11.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.chapterTitle,
                    style = MaterialTheme.typography.bodyLarge,
                    color = BaimiaoTheme.colors.ink,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = downloadStatusLine(item, isOnline, wifiOnly),
                    style = MaterialTheme.typography.labelSmall,
                    color = when (item.state) {
                        DownloadStatus.FAILED -> BaimiaoTheme.colors.seal
                        DownloadStatus.COMPLETED -> BaimiaoTheme.colors.inkFaint
                        else -> BaimiaoTheme.colors.indigo
                    },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            when (item.state) {
                DownloadStatus.COMPLETED -> {
                    IconButton(
                        onClick = onOpen,
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.PlayArrow,
                            contentDescription = "阅读 ${item.chapterTitle}",
                            tint = BaimiaoTheme.colors.indigo,
                        )
                    }
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.DeleteOutline,
                            contentDescription = "删除 ${item.chapterTitle} 的下载",
                            tint = BaimiaoTheme.colors.inkFaint,
                        )
                    }
                }
                DownloadStatus.DOWNLOADING, DownloadStatus.QUEUED -> {
                    IconButton(
                        onClick = onPause,
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Pause,
                            contentDescription = "暂停下载",
                            tint = BaimiaoTheme.colors.inkMuted,
                        )
                    }
                }
                DownloadStatus.PAUSED -> {
                    IconButton(
                        onClick = onResume,
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.PlayArrow,
                            contentDescription = "重新开始下载",
                            tint = BaimiaoTheme.colors.indigo,
                        )
                    }
                }
                DownloadStatus.FAILED -> {
                    TextButton(
                        onClick = onRetry,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(
                            text = "重试",
                            style = MaterialTheme.typography.labelLarge,
                            color = BaimiaoTheme.colors.seal,
                        )
                    }
                }
            }
        }
        if (isActive) {
            Spacer(Modifier.height(7.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(1.5.dp)
                    .clip(CircleShape)
                    .background(BaimiaoTheme.colors.rule),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(item.progress)
                        .height(1.5.dp)
                        .background(BaimiaoTheme.colors.indigo),
                )
            }
        }
    }
}

internal fun downloadStatusLine(
    item: DownloadItem,
    isOnline: Boolean,
    wifiOnly: Boolean,
): String = when (item.state) {
    DownloadStatus.COMPLETED ->
        "已下载 · ${item.pageCount} 页 · ${DownloadRepository.formatBytes(item.bytes)}"
    DownloadStatus.DOWNLOADING -> "正在下载 ${item.downloadedPages}/${item.pageCount} 页"
    DownloadStatus.QUEUED -> when {
        !isOnline -> "离线，等待网络恢复"
        wifiOnly -> "排队中，等待 Wi-Fi 网络（不会使用移动流量）"
        else -> "排队中，等待网络连接"
    }
    DownloadStatus.PAUSED -> "已暂停 · 重新开始会从头下载"
    DownloadStatus.FAILED -> item.error?.takeIf { it.isNotBlank() } ?: "下载失败，请点右侧重试"
}
