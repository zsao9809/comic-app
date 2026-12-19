package com.baimiao.reader.ui.screens.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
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
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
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
import com.baimiao.reader.ui.components.SettingsSection
import com.baimiao.reader.ui.components.SubpageHeader
import com.baimiao.reader.ui.theme.BaimiaoSpacing
import com.baimiao.reader.ui.theme.BaimiaoTheme

@Composable
fun SyncConfigScreen(
    viewModel: SyncConfigViewModel,
    onBack: () -> Unit,
    onSaved: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var passwordVisible by remember { mutableStateOf(false) }
    var advancedExpanded by rememberSaveable { mutableStateOf(false) }
    var handledSaved by rememberSaveable { mutableStateOf(false) }
    val fieldsEnabled = !state.isBusy && !state.isLoadingConfig
    val progressText = when {
        state.isLoadingConfig -> "正在读取配置…"
        state.isSaving -> "正在保存配置…"
        state.isTesting -> "正在测试连接，不会创建远程目录…"
        else -> null
    }

    // While saving/testing, keep this screen in place so the shared sync summary cannot be left
    // stale by an early back press. Loading the saved config never traps the user on this page.
    BackHandler(enabled = state.isBusy) {}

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

    LaunchedEffect(state.configSavedCounter) {
        if (state.configSavedCounter > 0 && !handledSaved) {
            handledSaved = true
            onSaved()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(BaimiaoTheme.colors.paper)
            .testTag("sync_config_screen"),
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
                    title = "WebDAV 配置",
                    onBack = { if (!state.isBusy) onBack() },
                )
                if (progressText != null) {
                    SyncProgressRow(
                        text = progressText,
                        modifier = Modifier
                            .padding(horizontal = BaimiaoSpacing.page)
                            .padding(bottom = 6.dp)
                            .testTag("sync_config_progress"),
                    )
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                ) {
                    SettingsSection(title = "服务器") {
                        Spacer(Modifier.height(10.dp))
                        ConfigTextField(
                            value = state.serverUrl,
                            onValueChange = viewModel::updateServerUrl,
                            label = "WebDAV 地址（HTTPS）",
                            placeholder = "https://dav.example.com/remote.php/dav/files/用户名/",
                            enabled = fieldsEnabled,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Uri,
                                imeAction = ImeAction.Next,
                            ),
                            modifier = Modifier.testTag("sync_server_url"),
                        )
                        Spacer(Modifier.height(12.dp))
                        ConfigTextField(
                            value = state.username,
                            onValueChange = viewModel::updateUsername,
                            label = "用户名",
                            placeholder = "WebDAV 账号",
                            enabled = fieldsEnabled,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                            modifier = Modifier.testTag("sync_username"),
                        )
                        Spacer(Modifier.height(12.dp))
                        ConfigTextField(
                            value = state.passwordInput,
                            onValueChange = viewModel::updatePasswordInput,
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
                            enabled = fieldsEnabled,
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
                                        onClick = { passwordVisible = !passwordVisible },
                                        enabled = fieldsEnabled,
                                    ) {
                                        Icon(
                                            imageVector = if (passwordVisible) {
                                                Icons.Outlined.VisibilityOff
                                            } else {
                                                Icons.Outlined.Visibility
                                            },
                                            contentDescription = if (passwordVisible) {
                                                "隐藏密码"
                                            } else {
                                                "显示密码"
                                            },
                                            tint = if (fieldsEnabled) {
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
                    }

                    SettingsSection(title = "高级") {
                        val remoteSummary = state.remoteDir.ifBlank { "（根目录）" }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = BaimiaoSpacing.touch)
                                .testTag("sync_advanced_toggle")
                                .clickable(
                                    enabled = fieldsEnabled,
                                    role = Role.Button,
                                    onClick = { advancedExpanded = !advancedExpanded },
                                )
                                .semantics {
                                    stateDescription = if (advancedExpanded) "已展开" else "已收起"
                                }
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "远程目录与文件名",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = if (fieldsEnabled) {
                                        BaimiaoTheme.colors.ink
                                    } else {
                                        BaimiaoTheme.colors.inkFaint
                                    },
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = "$remoteSummary / ${state.fileName}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (fieldsEnabled) {
                                        BaimiaoTheme.colors.inkMuted
                                    } else {
                                        BaimiaoTheme.colors.inkFaint
                                    },
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Icon(
                                imageVector = if (advancedExpanded) {
                                    Icons.Outlined.KeyboardArrowUp
                                } else {
                                    Icons.Outlined.KeyboardArrowDown
                                },
                                contentDescription = null,
                                tint = if (fieldsEnabled) {
                                    BaimiaoTheme.colors.inkMuted
                                } else {
                                    BaimiaoTheme.colors.inkFaint
                                },
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        if (advancedExpanded) {
                            Spacer(Modifier.height(6.dp))
                            ConfigTextField(
                                value = state.remoteDir,
                                onValueChange = viewModel::updateRemoteDir,
                                label = "远程目录",
                                placeholder = "留空表示 WebDAV 地址根目录",
                                enabled = fieldsEnabled,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                                modifier = Modifier.testTag("sync_remote_dir"),
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "默认 Baimiao；可包含多级目录，留空表示地址根目录。",
                                style = MaterialTheme.typography.bodySmall,
                                color = BaimiaoTheme.colors.inkMuted,
                            )
                            Spacer(Modifier.height(12.dp))
                            ConfigTextField(
                                value = state.fileName,
                                onValueChange = viewModel::updateFileName,
                                label = "同步文件名",
                                placeholder = "baimiao-sync.json",
                                enabled = fieldsEnabled,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                modifier = Modifier.testTag("sync_file_name"),
                            )
                        }
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = BaimiaoSpacing.page),
                    ) {
                        Spacer(Modifier.height(18.dp))
                        Text(
                            text = "仅支持 HTTPS；密码用 Android Keystore AES-GCM 加密保存在本机，不写入同步包、导出文件或错误提示。",
                            style = MaterialTheme.typography.bodySmall,
                            color = BaimiaoTheme.colors.inkMuted,
                        )
                        Spacer(Modifier.height(14.dp))
                        BaimiaoPrimaryButton(
                            text = "保存配置",
                            onClick = viewModel::saveConfig,
                            enabled = fieldsEnabled,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("sync_save_config"),
                        )
                        Spacer(Modifier.height(10.dp))
                        ConfigOutlinedButton(
                            text = "测试连接",
                            onClick = viewModel::testConnection,
                            enabled = fieldsEnabled,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("sync_test_connection"),
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "测试连接只验证当前输入，不保存配置，也不会创建远程目录。",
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
                .imePadding()
                .padding(horizontal = BaimiaoSpacing.page, vertical = 12.dp),
        )
    }
}

@Composable
private fun ConfigTextField(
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
private fun ConfigOutlinedButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = 52.dp),
        enabled = enabled,
        shape = RoundedCornerShape(4.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = BaimiaoTheme.colors.paperRaised,
            contentColor = BaimiaoTheme.colors.indigo,
            disabledContainerColor = BaimiaoTheme.colors.paper,
            disabledContentColor = BaimiaoTheme.colors.inkFaint,
        ),
        border = BorderStroke(
            width = 0.8.dp,
            color = if (enabled) BaimiaoTheme.colors.indigo else BaimiaoTheme.colors.rule,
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
