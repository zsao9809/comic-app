package com.baimiao.reader.ui.screens.settings

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.baimiao.reader.ui.components.BaimiaoPageFrame
import com.baimiao.reader.ui.components.BaimiaoSnackbarHost
import com.baimiao.reader.ui.components.Hairline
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
    var showUploadConfirm by rememberSaveable { mutableStateOf(false) }
    var showClearLocalConfirm by rememberSaveable { mutableStateOf(false) }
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
                    Spacer(Modifier.height(10.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = BaimiaoSpacing.page),
                    ) {
                        when {
                            state.isLoadingConfig -> LoadingStatusCard()
                            state.isConfigured -> ConfiguredStatusCard(
                                serverHost = state.serverHost,
                                syncFilePath = state.syncFilePath,
                                enabled = !state.isBusy,
                                onClick = onOpenConfig,
                            )
                            else -> UnconfiguredStatusCard(
                                enabled = !state.isBusy,
                                onClick = onOpenConfig,
                            )
                        }
                    }

                    if (!state.isLoadingConfig) {
                        if (state.isConfigured) {
                            Spacer(Modifier.height(14.dp))
                            SyncActionGroup(title = "云端") {
                                SyncActionRow(
                                    title = "双向同步",
                                    subtitle = "下载合并后上传最新数据",
                                    tag = "sync_synchronize",
                                    enabled = actionsEnabled,
                                    emphasize = true,
                                    onClick = { if (actionsEnabled) viewModel.synchronize() },
                                )
                                Hairline()
                                SyncActionRow(
                                    title = "上传云端",
                                    subtitle = "用本机数据覆盖云端",
                                    tag = "sync_upload",
                                    enabled = actionsEnabled,
                                    onClick = { if (actionsEnabled) showUploadConfirm = true },
                                )
                                Hairline()
                                SyncActionRow(
                                    title = "下载合并",
                                    subtitle = "只下载合并，不上传",
                                    tag = "sync_download_merge",
                                    enabled = actionsEnabled,
                                    onClick = { if (actionsEnabled) viewModel.downloadMerge() },
                                )
                            }
                            Spacer(Modifier.height(18.dp))
                        } else {
                            Spacer(Modifier.height(14.dp))
                        }
                        SyncActionGroup(title = "本地") {
                            SyncActionRow(
                                title = "导出备份",
                                subtitle = "导出三张同步表为 JSON",
                                tag = "sync_export",
                                enabled = actionsEnabled,
                                onClick = {
                                    if (actionsEnabled) {
                                        exportLauncher.launch(defaultSyncExportFileName())
                                    }
                                },
                            )
                            Hairline()
                            SyncActionRow(
                                title = "导入合并",
                                subtitle = "合并到本机，较旧记录不覆盖",
                                tag = "sync_import_merge",
                                enabled = actionsEnabled,
                                onClick = {
                                    if (actionsEnabled) {
                                        importMergeLauncher.launch(arrayOf("*/*"))
                                    }
                                },
                            )
                            Hairline()
                            SyncActionRow(
                                title = "覆盖导入",
                                subtitle = "清空本地后按备份导入",
                                tag = "sync_overwrite_import",
                                enabled = actionsEnabled,
                                destructive = true,
                                onClick = {
                                    if (actionsEnabled) {
                                        overwriteImportLauncher.launch(arrayOf("*/*"))
                                    }
                                },
                            )
                            Hairline()
                            SyncActionRow(
                                title = "清空本地同步数据",
                                subtitle = "仅清空三张同步表",
                                tag = "sync_clear_local",
                                enabled = actionsEnabled,
                                destructive = true,
                                onClick = { if (actionsEnabled) showClearLocalConfirm = true },
                            )
                        }
                        Text(
                            text = "仅同步书架、历史、进度；删除不传播，不自动同步",
                            style = MaterialTheme.typography.bodySmall,
                            color = BaimiaoTheme.colors.inkMuted,
                            modifier = Modifier
                                .padding(horizontal = BaimiaoSpacing.page)
                                .padding(top = 14.dp)
                                .testTag("sync_v1_note"),
                        )
                    }
                    Spacer(Modifier.navigationBarsPadding())
                    Spacer(Modifier.height(24.dp))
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

private val syncStatusCardShape = RoundedCornerShape(4.dp)

@Composable
private fun LoadingStatusCard() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(syncStatusCardShape)
            .background(BaimiaoTheme.colors.paperRaised)
            .border(1.dp, BaimiaoTheme.colors.rule, syncStatusCardShape)
            .padding(14.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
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
}

@Composable
private fun ConfiguredStatusCard(
    serverHost: String,
    syncFilePath: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(syncStatusCardShape)
            .background(BaimiaoTheme.colors.paperRaised)
            .border(1.dp, BaimiaoTheme.colors.rule, syncStatusCardShape)
            .testTag("sync_status")
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "WebDAV",
                style = MaterialTheme.typography.labelMedium,
                color = BaimiaoTheme.colors.inkMuted,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = serverHost.ifBlank { "WebDAV" },
                style = MaterialTheme.typography.bodyLarge,
                color = BaimiaoTheme.colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = syncFilePath,
                style = MaterialTheme.typography.bodySmall,
                color = BaimiaoTheme.colors.inkMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.size(8.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = "已配置",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = BaimiaoTheme.colors.indigo,
            )
            Icon(
                imageVector = Icons.Outlined.ChevronRight,
                contentDescription = null,
                tint = BaimiaoTheme.colors.inkMuted,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun UnconfiguredStatusCard(
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(syncStatusCardShape)
            .background(BaimiaoTheme.colors.paperRaised)
            .border(1.dp, BaimiaoTheme.colors.rule, syncStatusCardShape)
            .testTag("sync_status")
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "WebDAV",
                style = MaterialTheme.typography.labelMedium,
                color = BaimiaoTheme.colors.inkMuted,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "点击填写服务器地址与账号",
                style = MaterialTheme.typography.bodySmall,
                color = BaimiaoTheme.colors.inkMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("sync_configure_empty"),
            )
        }
        Spacer(Modifier.size(8.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = "未配置",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = BaimiaoTheme.colors.inkMuted,
            )
            Icon(
                imageVector = Icons.Outlined.ChevronRight,
                contentDescription = null,
                tint = BaimiaoTheme.colors.inkMuted,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun SyncActionGroup(
    title: String,
    content: @Composable () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = BaimiaoSpacing.page),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium,
            color = BaimiaoTheme.colors.inkMuted,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(2.dp))
        content()
    }
}

@Composable
private fun SyncActionRow(
    title: String,
    subtitle: String,
    tag: String,
    enabled: Boolean,
    onClick: () -> Unit,
    emphasize: Boolean = false,
    destructive: Boolean = false,
) {
    val resolvedTitleColor = when {
        !enabled -> BaimiaoTheme.colors.inkFaint
        destructive -> BaimiaoTheme.colors.seal
        emphasize -> BaimiaoTheme.colors.indigo
        else -> BaimiaoTheme.colors.ink
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .testTag(tag)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = resolvedTitleColor,
                fontWeight = if (emphasize) FontWeight.SemiBold else null,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = if (enabled) BaimiaoTheme.colors.inkMuted else BaimiaoTheme.colors.inkFaint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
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
