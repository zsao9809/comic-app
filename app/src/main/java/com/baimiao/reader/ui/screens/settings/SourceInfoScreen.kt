package com.baimiao.reader.ui.screens.settings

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
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.baimiao.reader.data.source.ComicSource
import com.baimiao.reader.ui.components.Hairline
import com.baimiao.reader.ui.components.SettingsSection
import com.baimiao.reader.ui.components.SubpageHeader
import com.baimiao.reader.ui.theme.BaimiaoSpacing
import com.baimiao.reader.ui.theme.BaimiaoTheme

@Composable
fun SourceInfoScreen(
    viewModel: SourceViewModel,
    onBack: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val uriHandler = LocalUriHandler.current

    Column(
        modifier = Modifier.fillMaxSize(),
    ) {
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
                text = "白描不托管漫画。阅读请求会直接发送到你选择的内容源；隐私与许可见设置。",
                style = MaterialTheme.typography.bodyMedium,
                color = BaimiaoTheme.colors.inkMuted,
            )
            state.message?.let { message ->
                Spacer(Modifier.height(10.dp))
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = BaimiaoTheme.colors.indigo,
                )
            }
            Spacer(Modifier.height(20.dp))

            state.sources.forEach { source ->
                SourceCard(
                    source = source,
                    selected = source.id == state.activeSourceId,
                    onSelect = { viewModel.selectSource(source.id) },
                    onOpenWebsite = source.websiteUrl
                        .takeIf { it.isNotBlank() }
                        ?.let { { runCatching { uriHandler.openUri(it) } } },
                    onResetNetwork = if (source.supportsNetworkReset) {
                        { viewModel.resetNetworkState() }
                    } else {
                        null
                    },
                )
                Spacer(Modifier.height(12.dp))
            }

            SettingsSection(title = "关于内容与版权") {
                Spacer(Modifier.height(12.dp))
                LegalParagraph(
                    "MangaDex 的漫画、章节与封面由该站用户和汉化组上传，白描仅通过公开 API 读取。咚漫内容来自其官网公开的免费章节，白描只读取公开页面，不绕过登录、付费或地区限制。Debug 个人预览还包含非官方聚合源「漫画社」「再漫画」「拷贝漫画」，仅供作者个人使用，release 构建不注册；其内容版权归原平台及作者所有。在线图片会进入设备上的临时图片缓存，可随时清除；离线下载只保存在你的设备上。",
                )
                Spacer(Modifier.height(12.dp))
                LegalParagraph(
                    "如果你认为某部作品的权利受到侵犯，请通过对应内容源的举报与下架流程联系平台。白描不托管内容，也不会远程删除你设备上已下载的文件；已下载副本可在下载管理中自行清除。",
                )
                Spacer(Modifier.height(12.dp))
                LegalParagraph(
                    "演示书库仅存在于 Debug 构建中，其中的画作与故事都是为产品测试原创的虚构内容。正式构建不会注册该内容源。",
                )
                Spacer(Modifier.height(16.dp))
            }

            Spacer(Modifier.height(24.dp))
            Spacer(Modifier.navigationBarsPadding())
        }
    }
}

@Composable
private fun SourceCard(
    source: ComicSource,
    selected: Boolean,
    onSelect: () -> Unit,
    onOpenWebsite: (() -> Unit)?,
    onResetNetwork: (() -> Unit)?,
) {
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
            .selectable(selected = selected, role = Role.RadioButton, onClick = onSelect)
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(if (selected) BaimiaoTheme.colors.indigo else BaimiaoTheme.colors.inkFaint),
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
                    contentDescription = "正在使用",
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
        if (onOpenWebsite != null) {
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .clickable(role = Role.Button, onClick = onOpenWebsite)
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = source.websiteUrl.removePrefix("https://").removeSuffix("/"),
                    style = MaterialTheme.typography.labelMedium,
                    color = BaimiaoTheme.colors.indigo,
                )
                Spacer(Modifier.size(4.dp))
                Icon(
                    imageVector = Icons.Outlined.OpenInNew,
                    contentDescription = null,
                    tint = BaimiaoTheme.colors.indigo,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
        if (onResetNetwork != null) {
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .clickable(role = Role.Button, onClick = onResetNetwork)
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Refresh,
                    contentDescription = null,
                    tint = BaimiaoTheme.colors.indigo,
                    modifier = Modifier.size(14.dp),
                )
                Spacer(Modifier.size(4.dp))
                Text(
                    text = "重置图床候选与健康度",
                    style = MaterialTheme.typography.labelMedium,
                    color = BaimiaoTheme.colors.indigo,
                )
            }
        }
        if (!selected) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = "设为当前内容源",
                style = MaterialTheme.typography.labelSmall,
                color = BaimiaoTheme.colors.inkFaint,
            )
        }
    }
}

@Composable
private fun LegalParagraph(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = BaimiaoTheme.colors.inkMuted,
    )
}
