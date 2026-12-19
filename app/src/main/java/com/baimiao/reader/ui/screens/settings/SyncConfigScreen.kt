package com.baimiao.reader.ui.screens.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.text.BasicTextField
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.baimiao.reader.ui.components.BaimiaoPageFrame
import com.baimiao.reader.ui.components.BaimiaoSnackbarHost
import com.baimiao.reader.ui.components.Hairline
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
                    // Wait for the async config load before composing the inputs so fields appear
                    // once with their real values instead of flashing empty boxes first.
                    if (!state.isLoadingConfig) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = BaimiaoSpacing.page),
                        ) {
                            Spacer(Modifier.height(10.dp))
                            ConfigField(
                                value = state.serverUrl,
                                onValueChange = viewModel::updateServerUrl,
                                label = "服务器地址",
                                placeholder = "https://dav.example.com/dav/",
                                enabled = fieldsEnabled,
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Uri,
                                    imeAction = ImeAction.Next,
                                ),
                                modifier = Modifier.testTag("sync_server_url"),
                            )
                            Spacer(Modifier.height(12.dp))
                            ConfigField(
                                value = state.username,
                                onValueChange = viewModel::updateUsername,
                                label = "用户名",
                                placeholder = "WebDAV 账号",
                                enabled = fieldsEnabled,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                                modifier = Modifier.testTag("sync_username"),
                            )
                            Spacer(Modifier.height(12.dp))
                            ConfigField(
                                value = state.passwordInput,
                                onValueChange = viewModel::updatePasswordInput,
                                label = "密码",
                                placeholder = if (state.hasSavedPassword) {
                                    "已保存，留空保持不变"
                                } else {
                                    "请输入密码"
                                },
                                enabled = fieldsEnabled,
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Password,
                                    imeAction = ImeAction.Done,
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
                                                modifier = Modifier.size(20.dp),
                                            )
                                        }
                                    }
                                } else {
                                    null
                                },
                                modifier = Modifier.testTag("sync_password"),
                            )
                            Spacer(Modifier.height(14.dp))
                            Hairline()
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
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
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
                                Spacer(Modifier.height(8.dp))
                                ConfigField(
                                    value = state.remoteDir,
                                    onValueChange = viewModel::updateRemoteDir,
                                    label = "远程目录",
                                    placeholder = "留空使用根目录",
                                    enabled = fieldsEnabled,
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                                    modifier = Modifier.testTag("sync_remote_dir"),
                                )
                                Spacer(Modifier.height(12.dp))
                                ConfigField(
                                    value = state.fileName,
                                    onValueChange = viewModel::updateFileName,
                                    label = "同步文件名",
                                    placeholder = "baimiao-sync.json",
                                    enabled = fieldsEnabled,
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                    modifier = Modifier.testTag("sync_file_name"),
                                )
                            }
                            Spacer(Modifier.height(18.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                ConfigActionButton(
                                    text = "测试连接",
                                    onClick = viewModel::testConnection,
                                    enabled = fieldsEnabled,
                                    primary = false,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("sync_test_connection"),
                                )
                                ConfigActionButton(
                                    text = "保存配置",
                                    onClick = viewModel::saveConfig,
                                    enabled = fieldsEnabled,
                                    primary = true,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("sync_save_config"),
                                )
                            }
                        }
                        Spacer(Modifier.height(24.dp))
                        Spacer(Modifier.navigationBarsPadding())
                    }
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
private fun ConfigField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    placeholder: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    trailingIcon: (@Composable () -> Unit)? = null,
) {
    val colors = BaimiaoTheme.colors
    val shape = RoundedCornerShape(4.dp)
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val borderColor = when {
        !enabled -> colors.rule
        focused -> colors.indigo
        else -> colors.ink.copy(alpha = 0.32f)
    }
    val containerColor = if (enabled) colors.paperRaised else colors.paper
    val textColor = if (enabled) colors.ink else colors.inkFaint
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (enabled) colors.inkMuted else colors.inkFaint,
            modifier = Modifier.padding(bottom = 6.dp),
        )
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = modifier.fillMaxWidth(),
            enabled = enabled,
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = textColor),
            keyboardOptions = keyboardOptions,
            visualTransformation = visualTransformation,
            interactionSource = interactionSource,
            cursorBrush = SolidColor(colors.seal),
            decorationBox = { innerTextField ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .background(containerColor, shape)
                        .border(width = 0.8.dp, color = borderColor, shape = shape)
                        .padding(
                            start = 14.dp,
                            end = if (trailingIcon != null) 4.dp else 14.dp,
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier.weight(1f),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (value.isEmpty()) {
                            Text(
                                text = placeholder,
                                style = MaterialTheme.typography.bodyLarge,
                                color = colors.inkFaint,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        innerTextField()
                    }
                    if (trailingIcon != null) {
                        trailingIcon()
                    }
                }
            },
        )
    }
}

@Composable
private fun ConfigActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    primary: Boolean = true,
) {
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = 48.dp),
        enabled = enabled,
        shape = RoundedCornerShape(4.dp),
        colors = if (primary) {
            ButtonDefaults.buttonColors(
                containerColor = BaimiaoTheme.colors.indigo,
                contentColor = BaimiaoTheme.colors.onIndigo,
                disabledContainerColor = BaimiaoTheme.colors.rule,
                disabledContentColor = BaimiaoTheme.colors.inkFaint,
            )
        } else {
            ButtonDefaults.buttonColors(
                containerColor = BaimiaoTheme.colors.paperRaised,
                contentColor = BaimiaoTheme.colors.indigo,
                disabledContainerColor = BaimiaoTheme.colors.paper,
                disabledContentColor = BaimiaoTheme.colors.inkFaint,
            )
        },
        border = if (primary) {
            null
        } else {
            BorderStroke(
                width = 0.8.dp,
                color = if (enabled) BaimiaoTheme.colors.indigo else BaimiaoTheme.colors.rule,
            )
        },
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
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
