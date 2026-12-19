package com.baimiao.reader.ui.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.baimiao.reader.core.model.ReaderMode
import com.baimiao.reader.core.model.ThemeMode
import com.baimiao.reader.data.repository.DownloadRepository
import com.baimiao.reader.ui.components.BaimiaoOptionChip
import com.baimiao.reader.ui.components.BaimiaoPageFrame
import com.baimiao.reader.ui.components.BaimiaoSnackbarHost
import com.baimiao.reader.ui.components.BaimiaoToggleRow
import com.baimiao.reader.ui.components.Hairline
import com.baimiao.reader.ui.components.SettingsSection
import com.baimiao.reader.ui.components.SubpageHeader
import com.baimiao.reader.ui.theme.BaimiaoSpacing
import com.baimiao.reader.ui.theme.BaimiaoTheme

@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit,
    onReaderSettings: () -> Unit,
    onSync: () -> Unit = {},
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var showClearHistoryDialog by rememberSaveable { mutableStateOf(false) }
    var showClearSearchDialog by rememberSaveable { mutableStateOf(false) }
    var showClearCacheDialog by rememberSaveable { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(state.message) {
        val message = state.message ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(
            message = message,
            duration = if (message.contains("失败")) SnackbarDuration.Long else SnackbarDuration.Short,
        )
        viewModel.dismissMessage()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(BaimiaoTheme.colors.paper)
            .testTag("settings_screen"),
    ) {
        BaimiaoPageFrame {
            Column(modifier = Modifier.fillMaxSize()) {
                SubpageHeader(title = "设置", onBack = onBack)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                ) {
                    SettingsSection(title = "外观") {
                        Text(
                            text = "主题",
                            style = MaterialTheme.typography.bodyLarge,
                            color = BaimiaoTheme.colors.ink,
                            modifier = Modifier.padding(top = 14.dp, bottom = 10.dp),
                        )
                        ThemeSelector(
                            selected = state.settings.themeMode,
                            onSelect = viewModel::setThemeMode,
                        )
                    }

                    SettingsSection(title = "阅读") {
                        SettingsRow(
                            title = "阅读设置",
                            value = if (state.settings.reader.mode == ReaderMode.VERTICAL) {
                                "纵向滚动"
                            } else {
                                "左右翻页"
                            },
                            onClick = onReaderSettings,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "省流图片仅在使用 MangaDex 内容源时生效；其他内容源会忽略该选项。",
                            style = MaterialTheme.typography.bodySmall,
                            color = BaimiaoTheme.colors.inkMuted,
                        )
                    }

                    SettingsSection(title = "跨端同步") {
                        SettingsRow(
                            title = "跨端同步（WebDAV）",
                            value = "在本机与桌面版之间同步书架、历史与进度",
                            onClick = onSync,
                            modifier = Modifier.testTag("settings_sync"),
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "支持 WebDAV 手动双向同步、上传/下载合并，以及同步文件导入导出；不包含搜索记录、设置、离线下载与图片缓存。",
                            style = MaterialTheme.typography.bodySmall,
                            color = BaimiaoTheme.colors.inkMuted,
                        )
                    }

                    SettingsSection(title = "下载") {
                        BaimiaoToggleRow(
                            title = "仅 Wi-Fi 下载",
                            subtitle = "只影响排队中和新加入的下载任务；已下载内容不受影响。",
                            checked = state.settings.downloads.wifiOnly,
                            onCheckedChange = viewModel::setWifiOnly,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "仅支持离线下载的内容源会提供下载入口；离线下载请在「我的 → 下载管理」中管理。",
                            style = MaterialTheme.typography.bodySmall,
                            color = BaimiaoTheme.colors.inkMuted,
                        )
                    }

                    SettingsSection(title = "存储") {
                        SettingsRow(
                            title = "清除图片缓存",
                            value = if (state.isClearingCache) {
                                "正在清理…"
                            } else {
                                DownloadRepository.formatBytes(state.imageCacheBytes)
                            },
                            onClick = { showClearCacheDialog = true },
                            showChevron = false,
                            enabled = !state.isClearingCache,
                        )
                        Hairline()
                        SettingsRow(
                            title = "清除搜索记录",
                            onClick = { showClearSearchDialog = true },
                            showChevron = false,
                        )
                        Hairline()
                        SettingsRow(
                            title = "清除阅读记录与进度",
                            onClick = { showClearHistoryDialog = true },
                            showChevron = false,
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "清除图片缓存不会删除离线下载、书架或阅读进度；离线下载请在「我的 → 下载管理」中删除。",
                            style = MaterialTheme.typography.bodySmall,
                            color = BaimiaoTheme.colors.inkMuted,
                        )
                    }

                    Spacer(Modifier.height(24.dp))
                    Spacer(Modifier.navigationBarsPadding())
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

    if (showClearCacheDialog) {
        AlertDialog(
            onDismissRequest = { showClearCacheDialog = false },
            containerColor = BaimiaoTheme.colors.paperRaised,
            titleContentColor = BaimiaoTheme.colors.ink,
            textContentColor = BaimiaoTheme.colors.inkMuted,
            title = { Text("清除图片缓存？") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        "已缓存的在线封面与页面图片会被清空，下次打开章节或封面时会重新联网加载。"
                            + "这个操作不能撤销，但不会影响书架、阅读进度或离线下载。",
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearCacheDialog = false
                        viewModel.clearImageCache()
                    },
                ) {
                    Text("清除", color = BaimiaoTheme.colors.seal)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearCacheDialog = false }) {
                    Text("取消", color = BaimiaoTheme.colors.inkMuted)
                }
            },
        )
    }

    if (showClearSearchDialog) {
        AlertDialog(
            onDismissRequest = { showClearSearchDialog = false },
            containerColor = BaimiaoTheme.colors.paperRaised,
            titleContentColor = BaimiaoTheme.colors.ink,
            textContentColor = BaimiaoTheme.colors.inkMuted,
            title = { Text("清除搜索记录？") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text("所有搜索历史都会被删除。这个操作不能撤销，但不会影响书架、下载或阅读进度。")
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearSearchDialog = false
                        viewModel.clearSearchHistory()
                    },
                ) {
                    Text("清除", color = BaimiaoTheme.colors.seal)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearSearchDialog = false }) {
                    Text("取消", color = BaimiaoTheme.colors.inkMuted)
                }
            },
        )
    }

    if (showClearHistoryDialog) {
        AlertDialog(
            onDismissRequest = { showClearHistoryDialog = false },
            containerColor = BaimiaoTheme.colors.paperRaised,
            titleContentColor = BaimiaoTheme.colors.ink,
            textContentColor = BaimiaoTheme.colors.inkMuted,
            title = { Text("清除阅读记录？") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text("所有阅读进度和已读标记都会被删除，书架里的收藏会保留。这个操作不能撤销。")
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearHistoryDialog = false
                        viewModel.clearReadingHistory()
                    },
                ) {
                    Text("清除", color = BaimiaoTheme.colors.seal)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearHistoryDialog = false }) {
                    Text("取消", color = BaimiaoTheme.colors.inkMuted)
                }
            },
        )
    }
}

@Composable
private fun ThemeSelector(
    selected: ThemeMode,
    onSelect: (ThemeMode) -> Unit,
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ThemeMode.entries.forEach { mode ->
            val label = when (mode) {
                ThemeMode.SYSTEM -> "跟随系统"
                ThemeMode.LIGHT -> "浅色"
                ThemeMode.DARK -> "深色"
            }
            BaimiaoOptionChip(
                label = label,
                selected = mode == selected,
                onClick = { onSelect(mode) },
            )
        }
    }
}

@Composable
private fun SettingsRow(
    title: String,
    value: String? = null,
    onClick: (() -> Unit)? = null,
    showChevron: Boolean = true,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
) {
    val interactive = onClick != null
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = BaimiaoSpacing.touch)
            .then(
                if (interactive) {
                    Modifier.clickable(
                        enabled = enabled,
                        role = Role.Button,
                        onClick = { onClick?.invoke() },
                    )
                } else {
                    Modifier
                },
            )
            .padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (enabled) BaimiaoTheme.colors.ink else BaimiaoTheme.colors.inkFaint,
            )
            if (!value.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = value,
                    style = MaterialTheme.typography.bodySmall,
                    color = BaimiaoTheme.colors.inkMuted,
                )
            }
        }
        if (trailing != null) {
            trailing()
        } else if (showChevron && interactive) {
            Icon(
                imageVector = Icons.Outlined.ChevronRight,
                contentDescription = null,
                tint = BaimiaoTheme.colors.inkMuted,
                modifier = Modifier.size(17.dp),
            )
        }
        Spacer(Modifier.width(4.dp))
    }
}
