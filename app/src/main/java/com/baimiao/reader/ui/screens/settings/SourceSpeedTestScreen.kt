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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.baimiao.reader.core.model.EndpointProbeState
import com.baimiao.reader.core.model.SourceEndpointKind
import com.baimiao.reader.data.source.ComicSource
import com.baimiao.reader.ui.LocalIsOnline
import com.baimiao.reader.ui.components.BaimiaoPageFrame
import com.baimiao.reader.ui.components.BaimiaoPrimaryButton
import com.baimiao.reader.ui.components.BaimiaoSnackbarHost
import com.baimiao.reader.ui.components.EmptyState
import com.baimiao.reader.ui.components.OfflineBanner
import com.baimiao.reader.ui.components.SubpageHeader
import com.baimiao.reader.ui.theme.BaimiaoSpacing
import com.baimiao.reader.ui.theme.BaimiaoTheme

private val endpointKindOrder = listOf(
    SourceEndpointKind.API,
    SourceEndpointKind.BACKUP,
    SourceEndpointKind.DOMAIN,
    SourceEndpointKind.IMAGE,
)

@Composable
fun SourceSpeedTestScreen(
    viewModel: SourceSpeedTestViewModel,
    onBack: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val isOnline = LocalIsOnline.current
    val snackbarHostState = remember { SnackbarHostState() }
    val sourceMissing = state.isSourceMissing

    LaunchedEffect(state.message, sourceMissing) {
        val message = state.message ?: return@LaunchedEffect
        if (sourceMissing) return@LaunchedEffect
        snackbarHostState.showSnackbar(
            message = message,
            duration = SnackbarDuration.Short,
        )
        viewModel.dismissMessage()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(BaimiaoTheme.colors.paper)
            .testTag("source_speed_test_screen"),
    ) {
        BaimiaoPageFrame {
            Column(modifier = Modifier.fillMaxSize()) {
                SubpageHeader(title = "源站测速", onBack = onBack)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = BaimiaoSpacing.page)
                        .padding(top = 6.dp),
                ) {
                    if (sourceMissing) {
                        EmptyState(
                            title = state.message ?: "未找到该内容源",
                            body = "请返回内容源列表重新选择要测速的内容源。",
                            modifier = Modifier.testTag("speed_test_missing_source"),
                        )
                    } else {
                        SourceSummaryCard(
                            state = state,
                            isOnline = isOnline,
                        )
                        Spacer(Modifier.height(14.dp))
                        Text(
                            text = "测速会直接请求该内容源的公开端点/域名（不读取缓存），显示本次从本机到端点的响应耗时；列表/首页平时可能命中内存或图片缓存，看到卡顿时可对比这里的结果。结果受当前网络波动影响。",
                            style = MaterialTheme.typography.bodySmall,
                            color = BaimiaoTheme.colors.inkMuted,
                        )
                        Spacer(Modifier.height(16.dp))
                        SpeedTestActions(
                            state = state,
                            onRun = viewModel::runTest,
                        )
                        if (state.rows.isEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            val isDemo = state.sourceId == ComicSource.SOURCE_ID_DEMO
                            EmptyState(
                                title = "该内容源没有可测速的远程端点",
                                body = if (isDemo) {
                                    "本地演示源不发起网络请求，因此没有可测速的远程端点。"
                                } else {
                                    "该内容源当前没有公开的 API、备用地址、域名或图片端点可供测速。"
                                },
                                modifier = Modifier.testTag("speed_test_empty"),
                            )
                        } else {
                            Spacer(Modifier.height(20.dp))
                            endpointKindOrder.forEach { kind ->
                                val groupRows = state.rows.filter { it.endpoint.kind == kind }
                                if (groupRows.isNotEmpty()) {
                                    Spacer(Modifier.height(10.dp))
                                    Text(
                                        text = kind.label,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = BaimiaoTheme.colors.inkMuted,
                                        modifier = Modifier
                                            .padding(bottom = 8.dp)
                                            .semantics { heading() },
                                    )
                                    groupRows.forEachIndexed { index, row ->
                                        SpeedProbeCard(row = row)
                                        if (index != groupRows.lastIndex) {
                                            Spacer(Modifier.height(10.dp))
                                        }
                                    }
                                }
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
                .padding(horizontal = BaimiaoSpacing.page, vertical = 12.dp),
        )
    }
}

@Composable
private fun SourceSummaryCard(
    state: SourceSpeedTestUiState,
    isOnline: Boolean,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(4.dp))
            .background(BaimiaoTheme.colors.paperRaised)
            .border(0.8.dp, BaimiaoTheme.colors.rule, RoundedCornerShape(4.dp))
            .padding(16.dp)
            .testTag("speed_test_source_card"),
    ) {
        Text(
            text = state.sourceName,
            style = MaterialTheme.typography.titleLarge,
            color = BaimiaoTheme.colors.ink,
        )
        Spacer(Modifier.height(8.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (state.isActiveSource) {
                SummaryBadge(
                    text = "当前内容源",
                    highlighted = true,
                )
            }
            SummaryBadge(
                text = "${state.endpointCount} 个端点",
                highlighted = false,
            )
            if (state.websiteUrl.isNotBlank()) {
                Text(
                    text = state.websiteUrl,
                    style = MaterialTheme.typography.labelSmall,
                    color = BaimiaoTheme.colors.inkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(vertical = 3.dp),
                )
            }
        }
        if (state.sourceDescription.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = state.sourceDescription,
                style = MaterialTheme.typography.bodySmall,
                color = BaimiaoTheme.colors.inkMuted,
            )
        }
        if (!isOnline) {
            Spacer(Modifier.height(10.dp))
            OfflineBanner(
                message = "当前离线，测速可能全部失败",
                modifier = Modifier.testTag("speed_test_offline_banner"),
            )
        }
    }
}

@Composable
private fun SummaryBadge(
    text: String,
    highlighted: Boolean,
) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = if (highlighted) BaimiaoTheme.colors.indigo else BaimiaoTheme.colors.inkMuted,
        modifier = Modifier
            .clip(RoundedCornerShape(3.dp))
            .background(
                if (highlighted) BaimiaoTheme.colors.indigoSoft else BaimiaoTheme.colors.paper,
            )
            .border(
                0.6.dp,
                if (highlighted) BaimiaoTheme.colors.indigo else BaimiaoTheme.colors.rule,
                RoundedCornerShape(3.dp),
            )
            .padding(horizontal = 7.dp, vertical = 3.dp),
    )
}

@Composable
private fun SpeedTestActions(
    state: SourceSpeedTestUiState,
    onRun: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        BaimiaoPrimaryButton(
            text = when {
                state.isRunning -> "正在测速…"
                state.hasRun -> "重新测速"
                else -> "开始测速"
            },
            onClick = onRun,
            enabled = !state.isRunning && state.rows.isNotEmpty(),
            modifier = Modifier.testTag("speed_test_run"),
        )
        val summary = when {
            state.isRunning -> "${state.completedCount}/${state.endpointCount}"
            state.hasRun -> "${state.reachableCount} 个可达 · ${state.failedCount} 个失败"
            else -> null
        }
        if (summary != null) {
            Text(
                text = summary,
                style = MaterialTheme.typography.labelMedium,
                color = BaimiaoTheme.colors.inkMuted,
                modifier = Modifier
                    .weight(1f)
                    .semantics { liveRegion = LiveRegionMode.Polite }
                    .testTag("speed_test_summary"),
            )
        }
    }
}

@Composable
private fun SpeedProbeCard(row: SpeedProbeRow) {
    val endpoint = row.endpoint
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(4.dp))
            .background(BaimiaoTheme.colors.paperRaised)
            .border(0.8.dp, BaimiaoTheme.colors.rule, RoundedCornerShape(4.dp))
            .padding(14.dp)
            .testTag("speed_probe_${endpoint.id}"),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = endpoint.name,
                style = MaterialTheme.typography.titleSmall,
                color = BaimiaoTheme.colors.ink,
                modifier = Modifier.weight(1f),
            )
            ProbeStatus(state = row.state)
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = endpoint.url,
            style = MaterialTheme.typography.labelSmall,
            color = BaimiaoTheme.colors.inkMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        val note = endpoint.note?.takeIf { it.isNotBlank() }
        if (note != null) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = note,
                style = MaterialTheme.typography.bodySmall,
                color = BaimiaoTheme.colors.inkMuted,
            )
        }
    }
}

@Composable
private fun ProbeStatus(state: EndpointProbeState) {
    Box(
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        contentAlignment = Alignment.CenterEnd,
    ) {
        when (state) {
            EndpointProbeState.Idle -> {
                Text(
                    text = "未测速",
                    style = MaterialTheme.typography.labelMedium,
                    color = BaimiaoTheme.colors.inkFaint,
                )
            }
            EndpointProbeState.Testing -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        color = BaimiaoTheme.colors.indigo,
                        strokeWidth = 1.5.dp,
                    )
                    Text(
                        text = "测速中",
                        style = MaterialTheme.typography.labelMedium,
                        color = BaimiaoTheme.colors.inkMuted,
                    )
                }
            }
            is EndpointProbeState.Reachable -> {
                Text(
                    text = "${state.latencyMs} ms · HTTP ${state.statusCode}",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (state.statusCode in 200..399) {
                        BaimiaoTheme.colors.success
                    } else {
                        BaimiaoTheme.colors.seal
                    },
                    textAlign = TextAlign.End,
                )
            }
            is EndpointProbeState.Failed -> {
                Text(
                    text = state.reason.ifBlank { "测速失败" },
                    style = MaterialTheme.typography.labelMedium,
                    color = BaimiaoTheme.colors.seal,
                    textAlign = TextAlign.End,
                )
            }
        }
    }
}
