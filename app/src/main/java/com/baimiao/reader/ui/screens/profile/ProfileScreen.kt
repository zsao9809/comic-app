package com.baimiao.reader.ui.screens.profile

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
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.baimiao.reader.BuildConfig
import com.baimiao.reader.core.model.ReadingStats
import com.baimiao.reader.ui.components.BrandHeader
import com.baimiao.reader.ui.components.FoldLine
import com.baimiao.reader.ui.components.Hairline
import com.baimiao.reader.data.repository.DownloadRepository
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
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { viewModel.refreshDiskUsage() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = BaimiaoSpacing.page)
            .padding(top = 10.dp)
            .testTag("profile_screen"),
    ) {
        BrandHeader()
        Spacer(Modifier.height(18.dp))
        Text(
            text = "我的",
            style = MaterialTheme.typography.displaySmall,
            color = BaimiaoTheme.colors.ink,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "读过的故事，都会留下折痕。",
            style = MaterialTheme.typography.bodyMedium,
            color = BaimiaoTheme.colors.inkMuted,
        )
        Spacer(Modifier.height(24.dp))
        StatsStrip(stats = state.stats, activeDays = state.stats.activeDaysThisWeek)
        Spacer(Modifier.height(30.dp))

        SectionLabel("阅读")
        ProfileRow(
            icon = Icons.Outlined.History,
            label = "阅读记录",
            value = "最近翻阅",
            tag = "profile_history",
            onClick = onHistory,
        )
        Hairline(modifier = Modifier.padding(start = 32.dp))
        ProfileRow(
            icon = Icons.Outlined.Download,
            label = "下载管理",
            value = if (state.completedDownloads > 0) {
                "${state.completedDownloads} 话 · ${DownloadRepository.formatBytes(state.downloadedBytes)}"
            } else {
                "离线阅读"
            },
            tag = "profile_downloads",
            onClick = onDownloads,
        )
        Hairline(modifier = Modifier.padding(start = 32.dp))
        ProfileRow(
            icon = Icons.Outlined.Settings,
            label = "阅读与外观",
            value = "翻页、亮度与主题",
            tag = "profile_settings",
            onClick = onSettings,
        )

        Spacer(Modifier.height(28.dp))
        SectionLabel("内容")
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
            value = "版本 ${BuildConfig.VERSION_NAME.removeSuffix("-debug")}",
            tag = "profile_about",
            onClick = onAbout,
        )

        Spacer(Modifier.height(32.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(0.6.dp)
                .background(BaimiaoTheme.colors.rule),
        )
        Spacer(Modifier.height(20.dp))
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            FoldLine(modifier = Modifier.width(64.dp))
            Spacer(Modifier.height(10.dp))
            Text(
                text = "白描 · 故事从一条线开始",
                style = MaterialTheme.typography.labelSmall,
                color = BaimiaoTheme.colors.inkFaint,
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = "不收集账号，不上传阅读记录。",
                style = MaterialTheme.typography.labelSmall,
                color = BaimiaoTheme.colors.inkFaint,
                textAlign = TextAlign.Center,
            )
        }
        Spacer(Modifier.height(32.dp))
    }
}

@Composable
private fun StatsStrip(stats: ReadingStats, activeDays: Int) {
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
                .padding(vertical = 20.dp),
        ) {
            StatCell(
                value = stats.libraryCount.toString(),
                label = "本藏书",
                modifier = Modifier.weight(1f),
            )
            StatRule()
            StatCell(
                value = stats.completedChapters.toString(),
                label = "章已读",
                modifier = Modifier.weight(1f),
            )
            StatRule()
            StatCell(
                value = stats.chaptersThisWeek.toString(),
                label = "本周翻阅",
                modifier = Modifier.weight(1f),
            )
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(0.6.dp)
                .background(BaimiaoTheme.colors.rule),
        )
        Spacer(Modifier.height(9.dp))
        Text(
            text = if (activeDays > 0) {
                "本周有 $activeDays 天翻开过书页"
            } else {
                "本周还没有翻开一本书"
            },
            style = MaterialTheme.typography.labelSmall,
            color = BaimiaoTheme.colors.inkFaint,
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
        modifier = modifier,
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
        color = BaimiaoTheme.colors.inkFaint,
        modifier = Modifier.padding(bottom = 4.dp),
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
            .let { if (tag != null) it.testTag(tag) else it }
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = BaimiaoTheme.colors.inkMuted,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(14.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = BaimiaoTheme.colors.ink,
            modifier = Modifier.weight(1f),
        )
        if (!value.isNullOrBlank()) {
            Text(
                text = value,
                style = MaterialTheme.typography.bodySmall,
                color = BaimiaoTheme.colors.inkFaint,
            )
            Spacer(Modifier.width(5.dp))
        }
        Icon(
            imageVector = Icons.Outlined.ChevronRight,
            contentDescription = null,
            tint = BaimiaoTheme.colors.inkFaint,
            modifier = Modifier.size(17.dp),
        )
    }
}
