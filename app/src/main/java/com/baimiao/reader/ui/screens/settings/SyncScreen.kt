package com.baimiao.reader.ui.screens.settings

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.baimiao.reader.ui.components.BaimiaoPageFrame
import com.baimiao.reader.ui.components.BaimiaoPrimaryButton
import com.baimiao.reader.ui.components.BaimiaoSnackbarHost
import com.baimiao.reader.ui.components.Hairline
import com.baimiao.reader.ui.components.SettingsSection
import com.baimiao.reader.ui.components.SubpageHeader
import com.baimiao.reader.ui.theme.BaimiaoSpacing
import com.baimiao.reader.ui.theme.BaimiaoTheme
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private val syncExportTimestampFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("yyyyMMdd-HHmm", Locale.ROOT)

/** Suggested SAF document name: `baimiao-sync-YYYYMMDD-HHmm.json`. */
internal fun defaultSyncExportFileName(now: LocalDateTime = LocalDateTime.now()): String =
    "baimiao-sync-${now.format(syncExportTimestampFormatter)}.json"

@Composable
fun SyncScreen(
    viewModel: SyncViewModel,
    onBack: () -> Unit,
    onOpenConfig: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val moreSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showUploadConfirm by rememberSaveable { mutableStateOf(false) }
    var showClearLocalConfirm by rememberSaveable { mutableStateOf(false) }
    var showMoreSheet by rememberSaveable { mutableStateOf(false) }
    var pendingOverwriteUri by rememberSaveable { mutableStateOf<String?>(null) }
    val actionsEnabled = !state.isBusy && !state.isLoadingConfig

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri != null) viewModel.exportBackup(uri)
    }
    val importMergeLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) viewModel.importMerge(uri)
    }
    val overwriteImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) pendingOverwriteUri = uri.toString()
    }

    LaunchedEffect(state.message) {
        val message = state.message ?: return@LaunchedEffect
        val isError = state.isError
        try {
            snackbarHostState.showSnackbar(
                message = message,
                duration = if (isError) SnackbarDuration.Long else SnackbarDuration.Short,
            )
        } finally {
            // A message is one-shot: consume it even if the snackbar is cancelled on navigation
            // so returning to this page never replays a stale result.
            viewModel.dismissMessage(message)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(BaimiaoTheme.colors.paper)
            .testTag("sync_screen"),
    ) {
        BaimiaoPageFrame(
            modifier = Modifier.fillMaxSize(),
            maxWidth = 720.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .imePadding(),
            ) {
                SubpageHeader(
                    title = "跨端同步",
                    onBack = onBack,
                    action = {
                        TextButton(
                            onClick = onOpenConfig,
                            enabled = !state.isBusy,
                            modifier = Modifier
                                .heightIn(min = BaimiaoSpacing.touch)
                                .testTag("sync_config_entry"),
                            colors = ButtonDefaults.textButtonColors(
                                contentColor = BaimiaoTheme.colors.indigo,
                                disabledContentColor = BaimiaoTheme.colors.inkFaint,
                            ),
                        ) {
                            Text(
                                text = "配置",
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 2,
                                textAlign = TextAlign.Center,
                            )
                        }
                    },
                )
                state.activeOperation?.let { operation ->
                    SyncProgressRow(
                        text = operation.progressText,
                        modifier = Modifier
                            .padding(horizontal = BaimiaoSpacing.page)
                            .padding(bottom = 6.dp)
                            .testTag("sync_progress"),
                    )
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                ) {
                    SettingsSection(title = "WEBDAV") {
                        when {
                            state.isLoadingConfig -> {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 12.dp)
                                        .testTag("sync_status_loading")
                                        .semantics { liveRegion = LiveRegionMode.Polite },
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(15.dp),
                                        color = BaimiaoTheme.colors.indigo,
                                        strokeWidth = 1.6.dp,
                                    )
                                    Text(
                                        text = "正在读取配置…",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = BaimiaoTheme.colors.inkMuted,
                                    )
                                }
                            }
                            state.isConfigured -> {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("sync_status")
                                        .clickable(
                                            enabled = !state.isBusy,
                                            role = Role.Button,
                                            onClick = onOpenConfig,
                                        )
                                        .padding(vertical = 10.dp),
                                ) {
                                    Text(
                                        text = "已配置",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = BaimiaoTheme.colors.ink,
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = state.serverHost.ifBlank { "WebDAV" },
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = BaimiaoTheme.colors.ink,
                                    )
                                    Text(
                                        text = "同步文件：${state.syncFilePath}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = BaimiaoTheme.colors.inkMuted,
                                    )
                                }
                            }
                            else -> {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 10.dp),
                                ) {
                                    Text(
                                        text = "尚未配置",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = BaimiaoTheme.colors.ink,
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        text = "填写 WebDAV 服务器和账号后，即可在设备间合并书架、历史与阅读进度。",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = BaimiaoTheme.colors.inkMuted,
                                    )
                                    Spacer(Modifier.height(14.dp))
                                    BaimiaoPrimaryButton(
                                        text = "配置 WebDAV",
                                        onClick = onOpenConfig,
                                        enabled = !state.isBusy,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("sync_configure_empty"),
                                    )
                                }
                            }
                        }
                    }

                    if (!state.isLoadingConfig) {
                        if (state.isConfigured) {
                            SettingsSection(title = "同步") {
                                Spacer(Modifier.height(12.dp))
                                BaimiaoPrimaryButton(
                                    text = "双向同步",
                                    onClick = viewModel::synchronize,
                                    enabled = actionsEnabled,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("sync_synchronize"),
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = "下载云端并合并到本机，再上传合并后的完整数据。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = BaimiaoTheme.colors.inkMuted,
                                )
                                Spacer(Modifier.height(10.dp))
                                Hairline()
                                SyncActionRow(
                                    title = "上传云端",
                                    subtitle = "用本机数据覆盖云端同步文件（需确认）",
                                    enabled = actionsEnabled,
                                    onClick = { if (actionsEnabled) showUploadConfirm = true },
                                    modifier = Modifier.testTag("sync_upload"),
                                )
                                Hairline()
                                SyncActionRow(
                                    title = "下载合并",
                                    subtitle = "只下载云端合并到本机，不上传",
                                    enabled = actionsEnabled,
                                    onClick = { if (actionsEnabled) viewModel.downloadMerge() },
                                    modifier = Modifier.testTag("sync_download_merge"),
                                )
                                Hairline()
                                SyncActionRow(
                                    title = "更多操作",
                                    subtitle = "本地备份、导入与清理",
                                    enabled = !state.isBusy,
                                    onClick = { if (!state.isBusy) showMoreSheet = true },
                                    modifier = Modifier.testTag("sync_more_actions"),
                                )
                                Spacer(Modifier.height(12.dp))
                                Text(
                                    text = "仅同步书架、历史与阅读进度。v1 不会把删除同步到其他设备，也不会自动同步。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = BaimiaoTheme.colors.inkMuted,
                                    modifier = Modifier.testTag("sync_v1_note"),
                                )
                            }
                        } else {
                            SettingsSection(title = "本地操作") {
                                SyncActionRow(
                                    title = "更多操作",
                                    subtitle = "本地备份、导入与清理",
                                    enabled = !state.isBusy,
                                    onClick = { if (!state.isBusy) showMoreSheet = true },
                                    modifier = Modifier.testTag("sync_more_actions"),
                                )
                                Spacer(Modifier.height(12.dp))
                                Text(
                                    text = "仅同步书架、历史与阅读进度。v1 不会把删除同步到其他设备，也不会自动同步。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = BaimiaoTheme.colors.inkMuted,
                                    modifier = Modifier.testTag("sync_v1_note"),
                                )
                            }
                        }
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
                .imePadding()
                .padding(horizontal = BaimiaoSpacing.page, vertical = 12.dp),
        )
    }

    if (showMoreSheet) {
        ModalBottomSheet(
            onDismissRequest = { showMoreSheet = false },
            sheetState = moreSheetState,
            containerColor = BaimiaoTheme.colors.paper,
            contentColor = BaimiaoTheme.colors.ink,
            scrimColor = BaimiaoTheme.colors.scrim.copy(alpha = 0.42f),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .testTag("sync_more_sheet")
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = BaimiaoSpacing.page)
                    .padding(bottom = 16.dp),
            ) {
                Text(
                    text = "更多操作",
                    style = MaterialTheme.typography.titleLarge,
                    color = BaimiaoTheme.colors.ink,
                    modifier = Modifier
                        .padding(top = 4.dp, bottom = 8.dp)
                        .semantics { heading() },
                )
                Hairline()
                SyncSheetActionRow(
                    title = "导出备份",
                    subtitle = "将三张同步表导出为 JSON 文件",
                    tag = "sync_export",
                    enabled = actionsEnabled,
                    onClick = {
                        if (actionsEnabled) {
                            showMoreSheet = false
                            exportLauncher.launch(defaultSyncExportFileName())
                        }
                    },
                )
                Hairline()
                SyncSheetActionRow(
                    title = "导入合并",
                    subtitle = "从备份合并到本机，较旧记录不会覆盖",
                    tag = "sync_import_merge",
                    enabled = actionsEnabled,
                    onClick = {
                        if (actionsEnabled) {
                            showMoreSheet = false
                            importMergeLauncher.launch(arrayOf("*/*"))
                        }
                    },
                )
                Hairline()
                SyncSheetActionRow(
                    title = "覆盖导入",
                    subtitle = "先写恢复快照，再清空本地三表导入",
                    tag = "sync_overwrite_import",
                    enabled = actionsEnabled,
                    destructive = true,
                    onClick = {
                        if (actionsEnabled) {
                            showMoreSheet = false
                            overwriteImportLauncher.launch(arrayOf("*/*"))
                        }
                    },
                )
                Hairline()
                SyncSheetActionRow(
                    title = "清空本地同步数据",
                    subtitle = "仅清空三张同步表，不影响云端、设置和下载",
                    tag = "sync_clear_local",
                    enabled = actionsEnabled,
                    destructive = true,
                    onClick = {
                        if (actionsEnabled) {
                            showMoreSheet = false
                            showClearLocalConfirm = true
                        }
                    },
                )
            }
        }
    }

    if (showUploadConfirm) {
        UploadCloudConfirmDialog(
            enabled = actionsEnabled,
            onDismiss = { showUploadConfirm = false },
            onConfirm = {
                showUploadConfirm = false
                viewModel.upload()
            },
        )
    }

    pendingOverwriteUri?.let { uriString ->
        OverwriteImportConfirmDialog(
            enabled = actionsEnabled,
            onDismiss = { pendingOverwriteUri = null },
            onConfirm = {
                pendingOverwriteUri = null
                runCatching { Uri.parse(uriString) }.getOrNull()?.let(viewModel::overwriteImport)
            },
        )
    }

    if (showClearLocalConfirm) {
        ClearLocalSyncDataConfirmDialog(
            enabled = actionsEnabled,
            onDismiss = { showClearLocalConfirm = false },
            onConfirm = {
                showClearLocalConfirm = false
                viewModel.clearLocalSyncData()
            },
        )
    }
}

@Composable
private fun SyncActionRow(
    title: String,
    subtitle: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (enabled) BaimiaoTheme.colors.ink else BaimiaoTheme.colors.inkFaint,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = if (enabled) BaimiaoTheme.colors.inkMuted else BaimiaoTheme.colors.inkFaint,
            )
        }
        Spacer(Modifier.size(8.dp))
        Icon(
            imageVector = Icons.Outlined.ChevronRight,
            contentDescription = null,
            tint = if (enabled) BaimiaoTheme.colors.inkMuted else BaimiaoTheme.colors.inkFaint,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun SyncSheetActionRow(
    title: String,
    subtitle: String,
    tag: String,
    enabled: Boolean,
    onClick: () -> Unit,
    destructive: Boolean = false,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .testTag(tag)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = when {
                    !enabled -> BaimiaoTheme.colors.inkFaint
                    destructive -> BaimiaoTheme.colors.seal
                    else -> BaimiaoTheme.colors.ink
                },
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = if (enabled) BaimiaoTheme.colors.inkMuted else BaimiaoTheme.colors.inkFaint,
            )
        }
    }
}

@Composable
internal fun SyncProgressRow(
    text: String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(3.dp))
            .background(BaimiaoTheme.colors.indigoSoft)
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(15.dp),
            color = BaimiaoTheme.colors.indigo,
            strokeWidth = 1.6.dp,
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = BaimiaoTheme.colors.ink,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun UploadCloudConfirmDialog(
    enabled: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("sync_upload_confirm_dialog"),
        containerColor = BaimiaoTheme.colors.paperRaised,
        titleContentColor = BaimiaoTheme.colors.ink,
        textContentColor = BaimiaoTheme.colors.inkMuted,
        title = { Text("上传云端并覆盖？") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "上传云端会用本机书架、历史和阅读进度生成完整同步文件，并整体覆盖云端同步文件（首次会自动创建远程目录与文件）。云端有而本机没有的记录（包括在其他设备上新增或本机已删除的记录）会从云端消失。v1 没有并发锁，请避免在其他设备同时写入。确定继续？",
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                enabled = enabled,
                modifier = Modifier
                    .heightIn(min = BaimiaoSpacing.touch)
                    .testTag("sync_upload_confirm"),
            ) {
                Text(
                    text = "上传并覆盖",
                    color = if (enabled) BaimiaoTheme.colors.seal else BaimiaoTheme.colors.inkFaint,
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = BaimiaoSpacing.touch),
            ) {
                Text("取消", color = BaimiaoTheme.colors.inkMuted)
            }
        },
    )
}

@Composable
private fun OverwriteImportConfirmDialog(
    enabled: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("sync_overwrite_confirm_dialog"),
        containerColor = BaimiaoTheme.colors.paperRaised,
        titleContentColor = BaimiaoTheme.colors.ink,
        textContentColor = BaimiaoTheme.colors.inkMuted,
        title = { Text("覆盖导入？") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "覆盖导入会清空本机书架、历史和阅读进度，再按文件内容导入。确定继续？\n\n确认后会先把当前数据写入应用私有目录的恢复快照（recovery/latest.json，旧快照轮换为 previous.json）；快照写入、轮换、校验或事务任一步失败都会中止并保留当前数据。不影响搜索记录、设置、离线下载、缓存、WebDAV 配置和云端文件。",
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                enabled = enabled,
                modifier = Modifier
                    .heightIn(min = BaimiaoSpacing.touch)
                    .testTag("sync_overwrite_confirm"),
            ) {
                Text(
                    text = "覆盖导入",
                    color = if (enabled) BaimiaoTheme.colors.seal else BaimiaoTheme.colors.inkFaint,
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = BaimiaoSpacing.touch),
            ) {
                Text("取消", color = BaimiaoTheme.colors.inkMuted)
            }
        },
    )
}

@Composable
private fun ClearLocalSyncDataConfirmDialog(
    enabled: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("sync_clear_local_confirm_dialog"),
        containerColor = BaimiaoTheme.colors.paperRaised,
        titleContentColor = BaimiaoTheme.colors.ink,
        textContentColor = BaimiaoTheme.colors.inkMuted,
        title = { Text("清空本地同步数据？") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "将清空本机书架、历史和阅读进度（不影响搜索记录、设置、离线下载、缓存和云端文件）。确定继续？\n\nv1 没有删除墓碑：清空后若执行「上传云端」，云端三表会被空数据覆盖；若执行「双向同步」，云端旧记录会按合并规则重新导入（复活）。",
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                enabled = enabled,
                modifier = Modifier
                    .heightIn(min = BaimiaoSpacing.touch)
                    .testTag("sync_clear_local_confirm"),
            ) {
                Text(
                    text = "清空本地同步数据",
                    color = if (enabled) BaimiaoTheme.colors.seal else BaimiaoTheme.colors.inkFaint,
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = BaimiaoSpacing.touch),
            ) {
                Text("取消", color = BaimiaoTheme.colors.inkMuted)
            }
        },
    )
}
