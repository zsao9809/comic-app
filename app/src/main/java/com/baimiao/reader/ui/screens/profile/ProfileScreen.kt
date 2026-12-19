package com.baimiao.reader.ui.screens.profile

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Book
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.baimiao.reader.BuildConfig
import com.baimiao.reader.R
import com.baimiao.reader.core.model.ReadingStats
import com.baimiao.reader.ui.components.BaimiaoSnackbarHost
import com.baimiao.reader.ui.components.Hairline
import com.baimiao.reader.ui.components.SectionSurface
import com.baimiao.reader.ui.components.TopLevelHeader
import com.baimiao.reader.ui.screens.settings.SyncOperation
import com.baimiao.reader.ui.screens.settings.SyncViewModel
import com.baimiao.reader.ui.theme.BaimiaoSerif
import com.baimiao.reader.ui.theme.BaimiaoSpacing
import com.baimiao.reader.ui.theme.BaimiaoTheme
import kotlinx.coroutines.flow.distinctUntilChanged

@Composable
fun ProfileScreen(
    viewModel: ProfileViewModel,
    syncViewModel: SyncViewModel,
    onDownloads: () -> Unit,
    onHistory: () -> Unit,
    onSync: () -> Unit,
    onSettings: () -> Unit,
    onSource: () -> Unit,
    onAbout: () -> Unit,
    reselectSignal: Int = 0,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val syncState by syncViewModel.state.collectAsStateWithLifecycle()
    val downloadSummary = state.downloadSummaryText()
    val snackbarHostState = remember { SnackbarHostState() }
    val scrollState = rememberScrollState(initial = viewModel.initialScrollOffset)
    var handledReselectSignal by remember { mutableStateOf(reselectSignal) }
    LaunchedEffect(reselectSignal) {
        if (reselectSignal > handledReselectSignal) {
            handledReselectSignal = reselectSignal
            scrollState.animateScrollTo(0)
        }
    }
    LaunchedEffect(scrollState, viewModel) {
        snapshotFlow { scrollState.value }
            .distinctUntilChanged()
            .collect { offset -> viewModel.onScrollChanged(offset) }
    }
    DisposableEffect(scrollState, viewModel) {
        onDispose { viewModel.onScrollChanged(scrollState.value) }
    }
    LaunchedEffect(syncState.message) {
        val message = syncState.message ?: return@LaunchedEffect
        val isError = syncState.isError
        try {
            snackbarHostState.showSnackbar(
                message = message,
                duration = if (isError) SnackbarDuration.Long else SnackbarDuration.Short,
            )
        } finally {
            // A message is one-shot: consume it even if the snackbar is cancelled on navigation
            // so returning to this page never replays a stale result.
            syncViewModel.dismissMessage(message)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(BaimiaoTheme.colors.paper)
            .statusBarsPadding()
            .testTag("profile_screen"),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            TopLevelHeader(
                title = stringResource(R.string.nav_profile),
                modifier = Modifier.fillMaxWidth(),
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(scrollState)
                    .padding(horizontal = BaimiaoSpacing.page)
                    .padding(top = 18.dp),
            ) {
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

                Spacer(Modifier.height(18.dp))
                SectionLabel("同步与备份")
                ProfileSyncHeaderRow(
                    icon = Icons.Outlined.Sync,
                    label = "WebDAV",
                    value = when {
                        syncState.isLoadingConfig -> ""
                        syncState.isConfigured -> "已配置"
                        else -> "未配置"
                    },
                    onSync = onSync,
                )
                when {
                    syncState.isLoadingConfig -> Unit
                    syncState.isConfigured -> ProfileSyncActions(
                        isBusy = syncState.isBusy,
                        activeOperation = syncState.activeOperation,
                        onSynchronize = syncViewModel::synchronize,
                        onUpload = syncViewModel::upload,
                        onDownloadMerge = syncViewModel::downloadMerge,
                    )
                    else -> Text(
                        text = "配置 WebDAV 后可在这里直接同步",
                        style = MaterialTheme.typography.bodySmall,
                        color = BaimiaoTheme.colors.inkMuted,
                        modifier = Modifier
                            .padding(top = 4.dp)
                            .testTag("profile_sync_hint"),
                    )
                }

                Spacer(Modifier.height(26.dp))
                SectionLabel("偏好与设置")
                ProfileRow(
                    icon = Icons.Outlined.Settings,
                    label = "设置",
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
                    value = profileVersionLabel(BuildConfig.VERSION_NAME),
                    tag = "profile_about",
                    onClick = onAbout,
                )

                Spacer(Modifier.height(32.dp))
            }
        }

        BaimiaoSnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = BaimiaoSpacing.page, vertical = 12.dp),
        )
    }
}

internal fun profileVersionLabel(versionName: String): String =
    versionName.removeSuffix("-debug")

@Composable
private fun StatsStrip(stats: ReadingStats) {
    SectionSurface {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
        ) {
            StatCell(
                value = stats.libraryCount.toString(),
                label = "藏书",
                modifier = Modifier.weight(1f),
            )
            StatDivider(modifier = Modifier.align(Alignment.CenterVertically))
            StatCell(
                value = stats.completedChapters.toString(),
                label = "已读",
                modifier = Modifier.weight(1f),
            )
            StatDivider(modifier = Modifier.align(Alignment.CenterVertically))
            StatCell(
                value = stats.chaptersThisWeek.toString(),
                label = "本周翻阅",
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun StatDivider(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .width(0.6.dp)
            .height(30.dp)
            .background(BaimiaoTheme.colors.rule),
    )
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
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = BaimiaoTheme.colors.inkMuted,
            textAlign = TextAlign.Center,
        )
    }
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
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = BaimiaoTheme.colors.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (!value.isNullOrBlank()) {
            Spacer(Modifier.width(10.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.bodySmall,
                color = BaimiaoTheme.colors.inkMuted,
                textAlign = TextAlign.End,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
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

@Composable
private fun ProfileSyncHeaderRow(
    icon: ImageVector,
    label: String,
    value: String?,
    onSync: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .testTag("profile_sync")
            .clickable(role = Role.Button, onClick = onSync),
        contentAlignment = Alignment.BottomStart,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 3.dp),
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
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (!value.isNullOrBlank()) {
                Spacer(Modifier.width(10.dp))
                Text(
                    text = value,
                    style = MaterialTheme.typography.bodySmall,
                    color = BaimiaoTheme.colors.inkMuted,
                    textAlign = TextAlign.End,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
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
}

@Composable
private fun ProfileSyncActions(
    isBusy: Boolean,
    activeOperation: SyncOperation?,
    onSynchronize: () -> Unit,
    onUpload: () -> Unit,
    onDownloadMerge: () -> Unit,
) {
    val enabled = !isBusy
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ProfileSyncButton(
                text = "双向同步",
                tag = "profile_sync_synchronize",
                enabled = enabled,
                primary = true,
                onClick = onSynchronize,
                modifier = Modifier.weight(1f),
            )
            ProfileSyncButton(
                text = "上传云端",
                tag = "profile_sync_upload",
                enabled = enabled,
                primary = false,
                onClick = onUpload,
                modifier = Modifier.weight(1f),
            )
            ProfileSyncButton(
                text = "下载合并",
                tag = "profile_sync_download",
                enabled = enabled,
                primary = false,
                onClick = onDownloadMerge,
                modifier = Modifier.weight(1f),
            )
        }
        if (activeOperation != null) {
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("profile_sync_progress")
                    .semantics { liveRegion = LiveRegionMode.Polite },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(14.dp),
                    color = BaimiaoTheme.colors.indigo,
                    strokeWidth = 1.6.dp,
                )
                Text(
                    text = activeOperation.progressText,
                    style = MaterialTheme.typography.bodySmall,
                    color = BaimiaoTheme.colors.inkMuted,
                )
            }
        }
    }
}

@Composable
private fun ProfileSyncButton(
    text: String,
    tag: String,
    enabled: Boolean,
    primary: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val background = when {
        !enabled -> BaimiaoTheme.colors.paper
        primary -> BaimiaoTheme.colors.indigoSoft
        else -> BaimiaoTheme.colors.paperRaised
    }
    val textColor = when {
        !enabled -> BaimiaoTheme.colors.inkFaint
        primary -> BaimiaoTheme.colors.indigo
        else -> BaimiaoTheme.colors.ink
    }
    val borderColor = when {
        !enabled -> BaimiaoTheme.colors.rule
        primary -> null
        else -> BaimiaoTheme.colors.ink.copy(alpha = 0.32f)
    }
    val fontWeight = if (primary) FontWeight.SemiBold else FontWeight.Medium
    val shape = RoundedCornerShape(4.dp)
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .testTag(tag)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 34.dp)
                .clip(shape)
                .background(background)
                .let { if (borderColor != null) it.border(0.8.dp, borderColor, shape) else it }
                .padding(horizontal = 4.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    fontWeight = fontWeight,
                ),
                color = textColor,
                maxLines = 2,
                textAlign = TextAlign.Center,
            )
        }
    }
}
