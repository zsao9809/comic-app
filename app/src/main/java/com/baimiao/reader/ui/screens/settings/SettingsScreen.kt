package com.baimiao.reader.ui.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.baimiao.reader.core.model.ReaderMode
import com.baimiao.reader.core.model.ThemeMode
import com.baimiao.reader.data.repository.DownloadRepository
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
    onSource: () -> Unit,
    onAbout: () -> Unit,
    onPrivacy: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var showClearHistoryDialog by rememberSaveable { mutableStateOf(false) }
    var showClearSearchDialog by rememberSaveable { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(state.message) {
        val message = state.message ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message = message, duration = SnackbarDuration.Short)
        viewModel.dismissMessage()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .testTag("settings_screen"),
    ) {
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
                    Spacer(Modifier.height(16.dp))
                }

                SettingsSection(title = "阅读") {
                    SettingsRow(
                        title = "阅读设置",
                        value = if (state.settings.reader.mode == ReaderMode.VERTICAL) "纵向滚动" else "左右翻页",
                        onClick = onReaderSettings,
                    )
                }

                SettingsSection(title = "下载") {
                    SettingsSwitchRow(
                        title = "仅 Wi-Fi 下载",
                        checked = state.settings.downloads.wifiOnly,
                        onCheckedChange = viewModel::setWifiOnly,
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
                        onClick = viewModel::clearImageCache,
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
                    Spacer(Modifier.height(4.dp))
                }

                SettingsSection(title = "内容") {
                    SettingsRow(
                        title = "内容源",
                        value = state.sourceName,
                        onClick = onSource,
                    )
                    Hairline()
                    SettingsRow(
                        title = "关于白描",
                        onClick = onAbout,
                    )
                    Hairline()
                    SettingsRow(
                        title = "隐私与许可",
                        onClick = onPrivacy,
                    )
                }

                Spacer(Modifier.height(24.dp))
                Spacer(Modifier.navigationBarsPadding())
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = BaimiaoSpacing.page, vertical = 16.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
        )
    }

    if (showClearSearchDialog) {
        AlertDialog(
            onDismissRequest = { showClearSearchDialog = false },
            containerColor = BaimiaoTheme.colors.paperRaised,
            titleContentColor = BaimiaoTheme.colors.ink,
            textContentColor = BaimiaoTheme.colors.inkMuted,
            title = { Text("清除搜索记录？") },
            text = { Text("所有搜索历史都会被删除。这个操作不能撤销，但不会影响书架、下载或阅读进度。") },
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
            text = { Text("所有阅读进度和已读标记都会被删除，书架里的收藏会保留。这个操作不能撤销。") },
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
private fun SettingsSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            color = BaimiaoTheme.colors.ink,
            modifier = Modifier.weight(1f),
        )
        Switch(
            checked = checked,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = BaimiaoTheme.colors.onIndigo,
                checkedTrackColor = BaimiaoTheme.colors.indigo,
                uncheckedThumbColor = BaimiaoTheme.colors.inkFaint,
                uncheckedTrackColor = BaimiaoTheme.colors.rule,
                uncheckedBorderColor = BaimiaoTheme.colors.rule,
            ),
        )
    }
}

@Composable
private fun ThemeSelector(
    selected: ThemeMode,
    onSelect: (ThemeMode) -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ThemeMode.entries.forEach { mode ->
            val isSelected = mode == selected
            val label = when (mode) {
                ThemeMode.SYSTEM -> "跟随系统"
                ThemeMode.LIGHT -> "浅色"
                ThemeMode.DARK -> "深色"
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = if (isSelected) BaimiaoTheme.colors.onIndigo else BaimiaoTheme.colors.inkMuted,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(3.dp))
                    .background(if (isSelected) BaimiaoTheme.colors.indigo else BaimiaoTheme.colors.paper)
                    .border(
                        0.8.dp,
                        if (isSelected) BaimiaoTheme.colors.indigo else BaimiaoTheme.colors.rule,
                        RoundedCornerShape(3.dp),
                    )
                    .selectable(
                        selected = isSelected,
                        role = Role.RadioButton,
                        onClick = { onSelect(mode) },
                    )
                    .padding(horizontal = 13.dp, vertical = 9.dp),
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
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                enabled = enabled && onClick != null,
                role = Role.Button,
                onClick = { onClick?.invoke() },
            )
            .padding(vertical = 15.dp),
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
                    color = BaimiaoTheme.colors.inkFaint,
                )
            }
        }
        if (trailing != null) {
            trailing()
        } else if (showChevron) {
            Icon(
                imageVector = Icons.Outlined.ChevronRight,
                contentDescription = null,
                tint = BaimiaoTheme.colors.inkFaint,
                modifier = Modifier.size(17.dp),
            )
        }
        Spacer(Modifier.width(4.dp))
    }
}
