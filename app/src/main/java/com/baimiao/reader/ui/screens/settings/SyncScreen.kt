package com.baimiao.reader.ui.screens.settings

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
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
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var showUploadConfirm by rememberSaveable { mutableStateOf(false) }
    var showClearLocalConfirm by rememberSaveable { mutableStateOf(false) }
    var pendingOverwriteUri by rememberSaveable { mutableStateOf<String?>(null) }
    var passwordVisible by remember { mutableStateOf(false) }
    val actionsEnabled = !state.isBusy && !state.isTesting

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

    LaunchedEffect(state.passwordInput.isEmpty()) {
        if (state.passwordInput.isEmpty()) passwordVisible = false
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
                SubpageHeader(title = "跨端同步", onBack = onBack)
                if (state.isBusy || state.isTesting) {
                    SyncProgressRow(
                        text = if (state.isTesting) {
                            "正在测试连接，不会创建远程目录…"
                        } else {
                            "正在处理同步操作，请保持网络连接并停留在本页…"
                        },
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
                    WebDavConfigSection(
                        state = state,
                        passwordVisible = passwordVisible,
                        actionsEnabled = actionsEnabled,
                        onServerUrlChange = viewModel::updateServerUrl,
                        onUsernameChange = viewModel::updateUsername,
                        onPasswordInputChange = viewModel::updatePasswordInput,
                        onTogglePasswordVisibility = { passwordVisible = !passwordVisible },
                        onRemoteDirChange = viewModel::updateRemoteDir,
                        onFileNameChange = viewModel::updateFileName,
                        onSave = viewModel::saveConfig,
                        onTestConnection = viewModel::testConnection,
                    )

                    WebDavOperationsSection(
                        actionsEnabled = actionsEnabled,
                        onSynchronize = viewModel::synchronize,
                        onUpload = { showUploadConfirm = true },
                        onDownloadMerge = viewModel::downloadMerge,
                    )

                    FileOperationsSection(
                        actionsEnabled = actionsEnabled,
                        onExport = {
                            if (actionsEnabled) {
                                exportLauncher.launch(defaultSyncExportFileName())
                            }
                        },
                        onImportMerge = {
                            if (actionsEnabled) {
                                importMergeLauncher.launch(arrayOf("*/*"))
                            }
                        },
                        onOverwriteImport = {
                            if (actionsEnabled) {
                                overwriteImportLauncher.launch(arrayOf("*/*"))
                            }
                        },
                    )

                    MoreSyncActionsSection(
                        actionsEnabled = actionsEnabled,
                        onClearLocalData = { showClearLocalConfirm = true },
                    )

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
private fun WebDavConfigSection(
    state: SyncUiState,
    passwordVisible: Boolean,
    actionsEnabled: Boolean,
    onServerUrlChange: (String) -> Unit,
    onUsernameChange: (String) -> Unit,
    onPasswordInputChange: (String) -> Unit,
    onTogglePasswordVisibility: () -> Unit,
    onRemoteDirChange: (String) -> Unit,
    onFileNameChange: (String) -> Unit,
    onSave: () -> Unit,
    onTestConnection: () -> Unit,
) {
    SettingsSection(title = "WebDAV 配置") {
        Spacer(Modifier.height(12.dp))
        SyncCard {
            SyncTextField(
                value = state.serverUrl,
                onValueChange = onServerUrlChange,
                label = "WebDAV 地址（HTTPS）",
                placeholder = "https://dav.example.com/remote.php/dav/files/用户名/",
                enabled = actionsEnabled,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Next,
                ),
                modifier = Modifier.testTag("sync_server_url"),
            )
            Spacer(Modifier.height(12.dp))
            SyncTextField(
                value = state.username,
                onValueChange = onUsernameChange,
                label = "用户名",
                placeholder = "WebDAV 账号",
                enabled = actionsEnabled,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                modifier = Modifier.testTag("sync_username"),
            )
            Spacer(Modifier.height(12.dp))
            SyncTextField(
                value = state.passwordInput,
                onValueChange = onPasswordInputChange,
                label = if (state.hasSavedPassword) {
                    "密码（已保存）"
                } else {
                    "密码 / 应用专用密码"
                },
                placeholder = if (state.hasSavedPassword) {
                    "已保存，可留空保持不变"
                } else {
                    "请输入 WebDAV 密码"
                },
                enabled = actionsEnabled,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Next,
                ),
                visualTransformation = if (passwordVisible) {
                    VisualTransformation.None
                } else {
                    PasswordVisualTransformation()
                },
                trailingIcon = if (state.passwordInput.isNotEmpty()) {
                    {
                        IconButton(
                            onClick = onTogglePasswordVisibility,
                            enabled = actionsEnabled,
                        ) {
                            Icon(
                                imageVector = if (passwordVisible) {
                                    Icons.Outlined.VisibilityOff
                                } else {
                                    Icons.Outlined.Visibility
                                },
                                contentDescription = if (passwordVisible) "隐藏密码" else "显示密码",
                                tint = if (actionsEnabled) {
                                    BaimiaoTheme.colors.inkMuted
                                } else {
                                    BaimiaoTheme.colors.inkFaint
                                },
                            )
                        }
                    }
                } else {
                    null
                },
                modifier = Modifier.testTag("sync_password"),
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = if (state.hasSavedPassword) {
                    "已保存，可留空保持不变"
                } else {
                    "仅保存在本机，不写入同步包、导出文件或日志"
                },
                style = MaterialTheme.typography.bodySmall,
                color = BaimiaoTheme.colors.inkMuted,
            )
            if (state.hasSavedPassword) {
                Text(
                    text = "输入新密码并保存后会覆盖本机凭据；不输入时继续使用已保存的密码。",
                    style = MaterialTheme.typography.bodySmall,
                    color = BaimiaoTheme.colors.inkMuted,
                )
            }
            Spacer(Modifier.height(12.dp))
            SyncTextField(
                value = state.remoteDir,
                onValueChange = onRemoteDirChange,
                label = "远程目录",
                placeholder = "留空表示 WebDAV 地址根目录",
                enabled = actionsEnabled,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                modifier = Modifier.testTag("sync_remote_dir"),
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = if (state.remoteDir.isBlank()) {
                    "当前留空：直接使用 WebDAV 地址根目录（默认目录名为 Baimiao）。"
                } else {
                    "位于 WebDAV 地址下，默认 Baimiao；可包含多级目录，留空表示地址根目录。"
                },
                style = MaterialTheme.typography.bodySmall,
                color = BaimiaoTheme.colors.inkMuted,
            )
            Spacer(Modifier.height(12.dp))
            SyncTextField(
                value = state.fileName,
                onValueChange = onFileNameChange,
                label = "同步文件名",
                placeholder = "baimiao-sync.json",
                enabled = actionsEnabled,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                modifier = Modifier.testTag("sync_file_name"),
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "仅支持 HTTPS（硬性拒绝 HTTP）；保存后账号和密码只保留在本机，后续同步自动复用。测试连接只验证地址与认证，不会保存配置，也不会创建远程目录。",
                style = MaterialTheme.typography.bodySmall,
                color = BaimiaoTheme.colors.inkMuted,
            )
            Spacer(Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                BaimiaoPrimaryButton(
                    text = "保存配置",
                    onClick = onSave,
                    enabled = actionsEnabled,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("sync_save_config"),
                )
                SyncOutlinedButton(
                    text = "测试连接",
                    onClick = onTestConnection,
                    enabled = actionsEnabled,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("sync_test_connection"),
                )
            }
        }
    }
}

@Composable
private fun WebDavOperationsSection(
    actionsEnabled: Boolean,
    onSynchronize: () -> Unit,
    onUpload: () -> Unit,
    onDownloadMerge: () -> Unit,
) {
    SettingsSection(title = "云端同步") {
        Spacer(Modifier.height(12.dp))
        Text(
            text = "双向同步会先下载云端并合并到本机，再把合并后的完整结果上传云端；上传云端会用本机数据整体覆盖云端文件。",
            style = MaterialTheme.typography.bodySmall,
            color = BaimiaoTheme.colors.inkMuted,
        )
        Spacer(Modifier.height(12.dp))
        BaimiaoPrimaryButton(
            text = "双向同步",
            onClick = onSynchronize,
            enabled = actionsEnabled,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("sync_synchronize"),
        )
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SyncOutlinedButton(
                text = "下载合并",
                onClick = onDownloadMerge,
                enabled = actionsEnabled,
                modifier = Modifier
                    .weight(1f)
                    .testTag("sync_download_merge"),
            )
            SyncOutlinedButton(
                text = "上传云端",
                onClick = onUpload,
                enabled = actionsEnabled,
                destructive = true,
                modifier = Modifier
                    .weight(1f)
                    .testTag("sync_upload"),
            )
        }
        Spacer(Modifier.height(14.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SyncBullet(
                "双向同步：首次使用会自动创建远程目录与同步文件；若本机已合并但上传云端失败，合并结果会保留，可重试「上传云端」或再次同步。",
            )
            SyncBullet(
                "下载合并：只下载并合并到本机，不上传、不修改云端；云端尚无同步文件（404）时不会改动本地数据。",
            )
            SyncBullet(
                "上传云端：会用本机书架、历史和阅读进度整体覆盖云端同步文件，云端有而本机没有的记录会被移除，操作前会再次确认。",
            )
        }
        Spacer(Modifier.height(12.dp))
        SyncWarningBox(
            title = "v1 删除与并发限制",
            text = "本机删除不会同步到云端（v1 没有墓碑），云端旧记录在之后双向同步或下载合并时可能重新出现（复活）。v1 不发送 ETag/If-Match，多设备同时写入时后上传者会整份覆盖先上传者；请避免同时操作，同步仅在点击按钮时手动执行，不会后台自动同步。",
        )
    }
}

@Composable
private fun FileOperationsSection(
    actionsEnabled: Boolean,
    onExport: () -> Unit,
    onImportMerge: () -> Unit,
    onOverwriteImport: () -> Unit,
) {
    SettingsSection(title = "文件导入与导出") {
        Spacer(Modifier.height(12.dp))
        Text(
            text = "导出文件与云端使用同一份 baimiao-sync v1 JSON，只包含书架、阅读历史和章节进度；不包含搜索记录、应用设置、离线下载、缓存、WebDAV 配置或密码。",
            style = MaterialTheme.typography.bodySmall,
            color = BaimiaoTheme.colors.inkMuted,
        )
        Spacer(Modifier.height(12.dp))
        SyncCard {
            FileOperationBlock(
                title = "导出备份",
                description = "把本机三张同步表导出为 JSON 文件，默认文件名 baimiao-sync-YYYYMMDD-HHmm.json（按当前时间生成），通过系统保存对话框选择位置。",
                buttonText = "导出备份",
                buttonTag = "sync_export",
                enabled = actionsEnabled,
                onClick = onExport,
            )
            Spacer(Modifier.height(14.dp))
            Hairline()
            Spacer(Modifier.height(14.dp))
            FileOperationBlock(
                title = "导入合并",
                description = "通过系统文件选择器选择同步 JSON。完整校验通过后按更新时间合并到本机（来源严格更新才覆盖，平局保留本地），不修改云端；文件无效或版本过新时整包拒绝且不改动本地数据。",
                buttonText = "导入合并",
                buttonTag = "sync_import_merge",
                enabled = actionsEnabled,
                onClick = onImportMerge,
            )
            Spacer(Modifier.height(14.dp))
            Hairline()
            Spacer(Modifier.height(14.dp))
            FileOperationBlock(
                title = "覆盖导入",
                description = "确认后先把当前三表写入应用私有目录的恢复快照（recovery/latest.json，旧快照轮换为 previous.json），再清空本机三表并按文件内容原样导入。快照或校验任一步失败都会中止并保留当前数据；不影响搜索记录、设置、离线下载、缓存、WebDAV 配置和云端文件。",
                buttonText = "覆盖导入",
                buttonTag = "sync_overwrite_import",
                enabled = actionsEnabled,
                onClick = onOverwriteImport,
                destructive = true,
            )
        }
    }
}

@Composable
private fun MoreSyncActionsSection(
    actionsEnabled: Boolean,
    onClearLocalData: () -> Unit,
) {
    SettingsSection(title = "更多操作") {
        Spacer(Modifier.height(12.dp))
        Text(
            text = "清空本地同步数据只清除本机书架、阅读历史和章节进度三张同步表，不影响搜索记录、设置、离线下载、图片缓存、WebDAV 配置、云端同步文件或恢复快照。",
            style = MaterialTheme.typography.bodySmall,
            color = BaimiaoTheme.colors.inkMuted,
        )
        Spacer(Modifier.height(10.dp))
        SyncOutlinedButton(
            text = "清空本地同步数据",
            onClick = onClearLocalData,
            enabled = actionsEnabled,
            destructive = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("sync_clear_local"),
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "注意：v1 没有删除墓碑。清空后若先执行「双向同步」，云端旧记录会按合并规则重新导入（复活）；若先执行「上传云端」，则云端三表会被空数据覆盖。",
            style = MaterialTheme.typography.bodySmall,
            color = BaimiaoTheme.colors.seal,
        )
    }
}

@Composable
private fun SyncTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    placeholder: String? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    trailingIcon: (@Composable () -> Unit)? = null,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        enabled = enabled,
        singleLine = true,
        label = { Text(label) },
        placeholder = if (placeholder != null) {
            { Text(placeholder) }
        } else {
            null
        },
        trailingIcon = trailingIcon,
        visualTransformation = visualTransformation,
        keyboardOptions = keyboardOptions,
        shape = RoundedCornerShape(4.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = BaimiaoTheme.colors.ink,
            unfocusedTextColor = BaimiaoTheme.colors.ink,
            disabledTextColor = BaimiaoTheme.colors.inkFaint,
            focusedContainerColor = BaimiaoTheme.colors.paperRaised,
            unfocusedContainerColor = BaimiaoTheme.colors.paperRaised,
            disabledContainerColor = BaimiaoTheme.colors.paper,
            cursorColor = BaimiaoTheme.colors.seal,
            focusedBorderColor = BaimiaoTheme.colors.indigo,
            unfocusedBorderColor = BaimiaoTheme.colors.ink.copy(alpha = 0.32f),
            disabledBorderColor = BaimiaoTheme.colors.rule,
            focusedLabelColor = BaimiaoTheme.colors.indigo,
            unfocusedLabelColor = BaimiaoTheme.colors.inkMuted,
            disabledLabelColor = BaimiaoTheme.colors.inkFaint,
            focusedPlaceholderColor = BaimiaoTheme.colors.inkFaint,
            unfocusedPlaceholderColor = BaimiaoTheme.colors.inkFaint,
            disabledPlaceholderColor = BaimiaoTheme.colors.inkFaint,
            focusedTrailingIconColor = BaimiaoTheme.colors.indigo,
            unfocusedTrailingIconColor = BaimiaoTheme.colors.inkMuted,
            disabledTrailingIconColor = BaimiaoTheme.colors.inkFaint,
        ),
    )
}

@Composable
private fun SyncOutlinedButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    destructive: Boolean = false,
) {
    val accent = if (destructive) BaimiaoTheme.colors.seal else BaimiaoTheme.colors.indigo
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = 52.dp),
        enabled = enabled,
        shape = RoundedCornerShape(4.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = BaimiaoTheme.colors.paperRaised,
            contentColor = accent,
            disabledContainerColor = BaimiaoTheme.colors.paper,
            disabledContentColor = BaimiaoTheme.colors.inkFaint,
        ),
        border = BorderStroke(
            width = 0.8.dp,
            color = if (enabled) accent else BaimiaoTheme.colors.rule,
        ),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
        elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 2,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun SyncCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(4.dp))
            .background(BaimiaoTheme.colors.paperRaised)
            .border(0.8.dp, BaimiaoTheme.colors.rule, RoundedCornerShape(4.dp))
            .padding(16.dp),
        content = content,
    )
}

@Composable
private fun SyncProgressRow(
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
private fun FileOperationBlock(
    title: String,
    description: String,
    buttonText: String,
    buttonTag: String,
    enabled: Boolean,
    onClick: () -> Unit,
    destructive: Boolean = false,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = BaimiaoTheme.colors.ink,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = description,
            style = MaterialTheme.typography.bodySmall,
            color = BaimiaoTheme.colors.inkMuted,
        )
        Spacer(Modifier.height(10.dp))
        SyncOutlinedButton(
            text = buttonText,
            onClick = onClick,
            enabled = enabled,
            destructive = destructive,
            modifier = Modifier
                .fillMaxWidth()
                .testTag(buttonTag),
        )
    }
}

@Composable
private fun SyncBullet(text: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .padding(top = 7.dp)
                .size(4.dp)
                .clip(CircleShape)
                .background(BaimiaoTheme.colors.inkFaint),
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = BaimiaoTheme.colors.inkMuted,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun SyncWarningBox(
    title: String,
    text: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(4.dp))
            .background(BaimiaoTheme.colors.sealSoft)
            .padding(12.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium,
            color = BaimiaoTheme.colors.seal,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = BaimiaoTheme.colors.ink,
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
