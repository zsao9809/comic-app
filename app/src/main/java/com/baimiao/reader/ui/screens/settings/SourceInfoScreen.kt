package com.baimiao.reader.ui.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Speed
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.baimiao.reader.BuildConfig
import com.baimiao.reader.data.source.ComicSource
import com.baimiao.reader.ui.components.BaimiaoInlineAction
import com.baimiao.reader.ui.components.BaimiaoPageFrame
import com.baimiao.reader.ui.components.BaimiaoSnackbarHost
import com.baimiao.reader.ui.components.SettingsSection
import com.baimiao.reader.ui.components.SubpageHeader
import com.baimiao.reader.ui.theme.BaimiaoSpacing
import com.baimiao.reader.ui.theme.BaimiaoTheme

@Composable
fun SourceInfoScreen(
    viewModel: SourceViewModel,
    onBack: () -> Unit,
    onSpeedTest: (String) -> Unit = {},
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val uriHandler = LocalUriHandler.current
    val snackbarHostState = remember { SnackbarHostState() }
    val isDebugBuild = BuildConfig.DEBUG

    LaunchedEffect(state.message) {
        val message = state.message ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(
            message = message,
            duration = if (message.contains("失败") || message.contains("无法打开")) {
                SnackbarDuration.Long
            } else {
                SnackbarDuration.Short
            },
        )
        viewModel.dismissMessage()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(BaimiaoTheme.colors.paper)
            .testTag("source_info_screen"),
    ) {
        BaimiaoPageFrame {
            Column(modifier = Modifier.fillMaxSize()) {
                SubpageHeader(title = "内容源", onBack = onBack)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = BaimiaoSpacing.page)
                        .padding(top = 6.dp),
                ) {
                    Text(
                        text = if (isDebugBuild) {
                            "白描不托管漫画。阅读请求会直接发送到你选择的内容源：默认内容源为咚漫，可选 MangaDex 公共 API。当前为 Debug 个人预览，还包含仅作者个人使用的非官方源。隐私与许可可在「我的 → 关于白描」中查看。"
                        } else {
                            "白描不托管漫画。阅读请求会直接发送到你选择的内容源：默认内容源为咚漫，可选 MangaDex 公共 API。隐私与许可可在「我的 → 关于白描」中查看。"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = BaimiaoTheme.colors.inkMuted,
                    )
                    Spacer(Modifier.height(20.dp))

                    val officialSources = state.sources.filter { it.isOfficial }
                    val personalSources = state.sources.filterNot { it.isOfficial }

                    if (officialSources.isNotEmpty()) {
                        SourceGroupHeader(
                            title = "官方内容源",
                            subtitle = "正式构建内置：默认咚漫，可选 MangaDex",
                        )
                        officialSources.forEach { source ->
                            SourceCard(
                                source = source,
                                selected = source.id == state.activeSourceId,
                                adultConfirmed = true,
                                onSelect = { viewModel.selectSource(source.id) },
                                onSpeedTest = { onSpeedTest(source.id) },
                                onOpenWebsite = source.websiteUrl
                                    .takeIf { it.isNotBlank() }
                                    ?.let { url ->
                                        {
                                            runCatching { uriHandler.openUri(url) }
                                                .onFailure { viewModel.reportOpenWebsiteFailed(source.id) }
                                        }
                                    },
                                onResetNetwork = if (source.supportsNetworkReset) {
                                    { viewModel.resetNetworkState(source.id) }
                                } else {
                                    null
                                },
                            )
                            Spacer(Modifier.height(12.dp))
                        }
                        Spacer(Modifier.height(8.dp))
                    }

                    if (personalSources.isNotEmpty()) {
                        SourceGroupHeader(
                            title = "Debug 个人预览源",
                            subtitle = "非官方聚合源、成人源（JMComic、E站）与演示书库，仅供作者个人调试；release 构建不注册",
                        )
                        personalSources.forEach { source ->
                            val adultConfirmed = !source.isAdultContent ||
                                source.id in state.confirmedAdultSourceIds
                            SourceCard(
                                source = source,
                                selected = source.id == state.activeSourceId,
                                adultConfirmed = adultConfirmed,
                                onSelect = { viewModel.selectSource(source.id) },
                                onSpeedTest = { onSpeedTest(source.id) },
                                onOpenWebsite = if (
                                    adultConfirmed && source.websiteUrl.isNotBlank()
                                ) {
                                    {
                                        runCatching { uriHandler.openUri(source.websiteUrl) }
                                            .onFailure { viewModel.reportOpenWebsiteFailed(source.id) }
                                    }
                                } else {
                                    null
                                },
                                onResetNetwork = if (source.supportsNetworkReset) {
                                    { viewModel.resetNetworkState(source.id) }
                                } else {
                                    null
                                },
                            )
                            Spacer(Modifier.height(12.dp))
                        }
                    }

                    SettingsSection(title = "关于内容与版权") {
                        Spacer(Modifier.height(12.dp))
                        LegalParagraph(
                            "默认内容源为咚漫：只读取官网公开的免费章节，不绕过登录、付费或地区限制。可选内容源 MangaDex 通过公开 API 读取用户和汉化组上传的中文 / 繁体中文漫画，仅展示安全内容分级；MangaDex 是社区平台，不是版权许可方。",
                        )
                        if (isDebugBuild) {
                            Spacer(Modifier.height(12.dp))
                            LegalParagraph(
                                "Debug 个人预览还注册非官方聚合源「漫画社」「再漫画」「拷贝漫画」以及成人内容源「JMComic」「E站（E-Hentai）」，仅供作者个人调试使用，release 构建不注册。JMComic 通过禁漫官方 App 的移动端接口只读取公开免费内容，不爬取网页端，内容按成人分级标记；E站仅匿名读取 e-hentai.org 公开画廊页面，不登录、不保存 Cookie，也不接入 ExHentai 账号内容，内容按成人分级标记；首次选择任一成人源前必须确认已成年并了解内容分级，确认前不显示其外部网站链接与测速入口。所有作品、封面与汉化内容的版权归原平台、原作者、出版方与汉化组所有。",
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        LegalParagraph(
                            "如果你认为某部作品的权利受到侵犯，请先通过对应内容源的举报与下架流程联系平台。白描不托管内容，也不会远程删除你设备上已下载的文件；在线图片会进入设备上的临时图片缓存（最多 256 MB），可随时在设置中清除；离线下载只保存在你的设备上，可在下载管理中自行清除。",
                        )
                        if (isDebugBuild) {
                            Spacer(Modifier.height(16.dp))
                            LegalParagraph(
                                "演示书库仅存在于 Debug 构建中，其中的画作与故事都是为产品测试原创的虚构内容。正式构建不会注册该内容源。",
                            )
                        }
                        Spacer(Modifier.height(16.dp))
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
                .padding(horizontal = BaimiaoSpacing.page, vertical = 12.dp),
        )
    }

    state.pendingAdultSource?.let { pending ->
        AlertDialog(
            onDismissRequest = viewModel::dismissAdultConfirmation,
            containerColor = BaimiaoTheme.colors.paperRaised,
            titleContentColor = BaimiaoTheme.colors.ink,
            textContentColor = BaimiaoTheme.colors.inkMuted,
            title = { Text("确认进入成人内容源？") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        "「${pending.name}」是仅限 Debug 个人预览的非官方成人内容源，包含成人 / 色情分级内容，仅供年满 18 岁（或你所在地区法定成年年龄）的用户个人调试使用。\n\n继续即表示你确认已成年并自行承担访问责任；确认后才会切换到该源并显示其外部网站链接。",
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = viewModel::confirmAdultSource,
                    modifier = Modifier.heightIn(min = BaimiaoSpacing.touch),
                ) {
                    Text("我已成年，继续", color = BaimiaoTheme.colors.seal)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = viewModel::dismissAdultConfirmation,
                    modifier = Modifier.heightIn(min = BaimiaoSpacing.touch),
                ) {
                    Text("取消", color = BaimiaoTheme.colors.inkMuted)
                }
            },
        )
    }
}

@Composable
private fun SourceGroupHeader(title: String, subtitle: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 10.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = BaimiaoTheme.colors.ink,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(3.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = BaimiaoTheme.colors.inkMuted,
        )
    }
}

@Composable
private fun SourceCard(
    source: ComicSource,
    selected: Boolean,
    adultConfirmed: Boolean,
    onSelect: () -> Unit,
    onSpeedTest: () -> Unit,
    onOpenWebsite: (() -> Unit)?,
    onResetNetwork: (() -> Unit)?,
) {
    val tags = buildList {
        if (source.isAdultContent) add("成人内容 · 需年龄确认")
        if (source.isOfficial) add("官方公开内容") else add("仅 Debug 个人预览")
        add(if (source.supportsDownload) "支持离线下载" else "仅在线阅读")
        if (source.supportsStatusFilter) add("支持状态筛选")
        if (source.supportsAuthorSearch) add("支持作者搜索")
        if (source.supportsDataSaver) add("支持省流图片")
        if (source.supportsNetworkReset) add("可重置${source.networkResetLabel}")
    }

    // The whole card selects the source (ripple clipped to card shape); nested
    // BaimiaoInlineAction rows consume their own taps for website/speed/reset.
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(4.dp))
            .background(BaimiaoTheme.colors.paperRaised)
            .border(
                0.8.dp,
                if (selected) BaimiaoTheme.colors.indigo else BaimiaoTheme.colors.rule,
                RoundedCornerShape(4.dp),
            )
            .testTag("source_card_${source.id}")
            .selectable(selected = selected, role = Role.RadioButton, onClick = onSelect)
            .padding(16.dp),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(
                            if (selected) BaimiaoTheme.colors.indigo else BaimiaoTheme.colors.inkFaint,
                        ),
                )
                Spacer(Modifier.size(8.dp))
                Text(
                    text = source.name,
                    style = MaterialTheme.typography.titleLarge,
                    color = BaimiaoTheme.colors.ink,
                    modifier = Modifier.weight(1f),
                )
                if (selected) {
                    Icon(
                        imageVector = Icons.Outlined.Check,
                        contentDescription = null,
                        tint = BaimiaoTheme.colors.indigo,
                        modifier = Modifier.size(19.dp),
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = source.description,
                style = MaterialTheme.typography.bodySmall,
                color = BaimiaoTheme.colors.inkMuted,
            )
            if (tags.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    tags.forEach { tag ->
                        CapabilityTag(
                            text = tag,
                            highlight = tag.startsWith("成人内容"),
                        )
                    }
                }
            }
            if (source.isAdultContent && !adultConfirmed) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "年满 18 岁并确认内容分级后显示外部网站与测速",
                    style = MaterialTheme.typography.labelSmall,
                    color = BaimiaoTheme.colors.inkMuted,
                )
            }
            if (!selected) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "设为当前内容源",
                    style = MaterialTheme.typography.labelSmall,
                    color = BaimiaoTheme.colors.inkMuted,
                )
            }
        }
        if (!(source.isAdultContent && !adultConfirmed) && onOpenWebsite != null) {
            Spacer(Modifier.height(4.dp))
            BaimiaoInlineAction(
                text = source.websiteUrl.removePrefix("https://").removeSuffix("/"),
                onClick = onOpenWebsite,
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Outlined.OpenInNew,
                        contentDescription = null,
                        tint = BaimiaoTheme.colors.indigo,
                        modifier = Modifier.size(14.dp),
                    )
                },
            )
        }
        if (!(source.isAdultContent && !adultConfirmed)) {
            Spacer(Modifier.height(4.dp))
            BaimiaoInlineAction(
                text = "测速「${source.name}」",
                onClick = onSpeedTest,
                modifier = Modifier.testTag("source_speed_test_${source.id}"),
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Outlined.Speed,
                        contentDescription = null,
                        tint = BaimiaoTheme.colors.indigo,
                        modifier = Modifier.size(14.dp),
                    )
                },
            )
        }
        if (onResetNetwork != null) {
            Spacer(Modifier.height(2.dp))
            BaimiaoInlineAction(
                text = "重置「${source.name}」${source.networkResetLabel}候选与健康度",
                onClick = onResetNetwork,
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = null,
                        tint = BaimiaoTheme.colors.indigo,
                        modifier = Modifier.size(14.dp),
                    )
                },
            )
        }
    }
}

@Composable
private fun CapabilityTag(text: String, highlight: Boolean) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = if (highlight) BaimiaoTheme.colors.seal else BaimiaoTheme.colors.inkMuted,
        modifier = Modifier
            .clip(RoundedCornerShape(3.dp))
            .background(BaimiaoTheme.colors.paper)
            .border(
                0.6.dp,
                if (highlight) BaimiaoTheme.colors.seal else BaimiaoTheme.colors.rule,
                RoundedCornerShape(3.dp),
            )
            .padding(horizontal = 7.dp, vertical = 3.dp),
    )
}

@Composable
private fun LegalParagraph(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = BaimiaoTheme.colors.inkMuted,
    )
}
