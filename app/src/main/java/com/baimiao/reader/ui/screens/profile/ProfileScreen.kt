package com.baimiao.reader.ui.screens.profile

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Book
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.baimiao.reader.BuildConfig
import com.baimiao.reader.core.model.ReadingStats
import com.baimiao.reader.ui.components.BaimiaoPageFrame
import com.baimiao.reader.ui.components.BrandHeader
import com.baimiao.reader.ui.components.Hairline
import com.baimiao.reader.ui.theme.BaimiaoSerif
import com.baimiao.reader.ui.theme.BaimiaoSpacing
import com.baimiao.reader.ui.theme.BaimiaoTheme

@Composable
fun ProfileScreen(
    viewModel: ProfileViewModel,
    onDownloads: () -> Unit,
    onHistory: () -> Unit,
    onSettings: () -> Unit,
    onSource: () -> Unit,
    onAbout: () -> Unit,
    onPrivacy: (() -> Unit)? = null,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val downloadSummary = state.downloadSummaryText()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(BaimiaoTheme.colors.paper)
            .testTag("profile_screen"),
    ) {
        BaimiaoPageFrame {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = BaimiaoSpacing.page)
                    .padding(top = 10.dp),
            ) {
                BrandHeader()
                Spacer(Modifier.height(18.dp))
                Text(
                    text = "我的",
                    style = MaterialTheme.typography.displaySmall,
                    color = BaimiaoTheme.colors.ink,
                )
                Spacer(Modifier.height(22.dp))
                StatsStrip(stats = state.stats)
                Spacer(Modifier.height(26.dp))

                SectionLabel("阅读")
                ProfileRow(
                    icon = Icons.Outlined.History,
                    label = "阅读记录",
                    tag = "profile_history",
                    onClick = onHistory,
                )
                Hairline(modifier = Modifier.padding(start = 32.dp))
                ProfileRow(
                    icon = Icons.Outlined.Download,
                    label = "下载管理",
                    value = downloadSummary,
                    tag = "profile_downloads",
                    onClick = onDownloads,
                )

                Spacer(Modifier.height(26.dp))
                SectionLabel("偏好与设置")
                ProfileRow(
                    icon = Icons.Outlined.Settings,
                    label = "设置",
                    value = "外观 · 阅读 · 下载 · 存储",
                    tag = "profile_settings",
                    onClick = onSettings,
                )

                Spacer(Modifier.height(26.dp))
                SectionLabel("内容与关于")
                ProfileRow(
                    icon = Icons.Outlined.Book,
                    label = "内容源",
                    value = state.sourceName,
                    tag = "profile_source",
                    onClick = onSource,
                )
                Hairline(modifier = Modifier.padding(start = 32.dp))
                ProfileRow(
                    icon = Icons.Outlined.Info,
                    label = "关于白描",
                    value = "版本 ${BuildConfig.VERSION_NAME.removeSuffix("-debug")} · 隐私与许可",
                    tag = "profile_about",
                    onClick = onAbout,
                )
                if (onPrivacy != null) {
                    Hairline(modifier = Modifier.padding(start = 32.dp))
                    ProfileRow(
                        icon = Icons.Outlined.Lock,
                        label = "隐私与许可",
                        tag = "profile_privacy",
                        onClick = onPrivacy,
                    )
                }

                Spacer(Modifier.height(32.dp))
            }
        }
    }
}

@Composable
private fun StatsStrip(stats: ReadingStats) {
    Column {
        Box(
            Modifier
                .fillMaxWidth()
                .height(0.6.dp)
                .background(BaimiaoTheme.colors.rule),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 18.dp),
        ) {
            StatCell(
                value = stats.libraryCount.toString(),
                label = "藏书",
                modifier = Modifier.weight(1f),
            )
            StatRule()
            StatCell(
                value = stats.completedChapters.toString(),
                label = "话已读",
                modifier = Modifier.weight(1f),
            )
            StatRule()
            StatCell(
                value = stats.chaptersThisWeek.toString(),
                label = "本周翻阅 · ${stats.activeDaysThisWeek} 天",
                modifier = Modifier.weight(1f),
            )
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(0.6.dp)
                .background(BaimiaoTheme.colors.rule),
        )
    }
}

@Composable
private fun StatCell(
    value: String,
    label: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .padding(horizontal = 4.dp)
            .semantics(mergeDescendants = true) {},
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = value,
            style = MaterialTheme.typography.headlineLarge,
            color = BaimiaoTheme.colors.ink,
            fontFamily = BaimiaoSerif,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = BaimiaoTheme.colors.inkMuted,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun StatRule() {
    Box(
        Modifier
            .width(0.6.dp)
            .height(34.dp)
            .background(BaimiaoTheme.colors.rule),
    )
}

@Composable
private fun SectionLabel(label: String) {
    Text(
        text = label,
        style = MaterialTheme.typography.labelMedium,
        color = BaimiaoTheme.colors.inkMuted,
        modifier = Modifier
            .padding(bottom = 4.dp)
            .semantics { heading() },
    )
}

@Composable
private fun ProfileRow(
    icon: ImageVector,
    label: String,
    value: String? = null,
    tag: String? = null,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = BaimiaoSpacing.touch)
            .let { if (tag != null) it.testTag(tag) else it }
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = BaimiaoTheme.colors.inkMuted,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                color = BaimiaoTheme.colors.ink,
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
        Spacer(Modifier.width(8.dp))
        Icon(
            imageVector = Icons.Outlined.ChevronRight,
            contentDescription = null,
            tint = BaimiaoTheme.colors.inkMuted,
            modifier = Modifier.size(17.dp),
        )
    }
}
