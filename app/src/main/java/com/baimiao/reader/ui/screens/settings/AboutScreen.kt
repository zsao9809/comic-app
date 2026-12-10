package com.baimiao.reader.ui.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.baimiao.reader.BuildConfig
import com.baimiao.reader.ui.components.FoldLine
import com.baimiao.reader.ui.components.SealMark
import com.baimiao.reader.ui.components.SubpageHeader
import com.baimiao.reader.ui.theme.BaimiaoSpacing
import com.baimiao.reader.ui.theme.BaimiaoTheme

@Composable
fun AboutScreen(onBack: () -> Unit, onPrivacy: () -> Unit) {
    Column(modifier = Modifier.fillMaxSize()) {
        SubpageHeader(title = "关于白描", onBack = onBack)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = BaimiaoSpacing.page),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(30.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "白描",
                    style = MaterialTheme.typography.displayMedium,
                    color = BaimiaoTheme.colors.ink,
                )
                Spacer(Modifier.height(0.dp))
                Box(Modifier.padding(start = 10.dp)) {
                    SealMark(sizeDp = 20)
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = "故事，从一条线开始。",
                style = MaterialTheme.typography.bodyMedium,
                color = BaimiaoTheme.colors.inkMuted,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "版本 ${BuildConfig.VERSION_NAME.removeSuffix("-debug")} · 技术预览",
                style = MaterialTheme.typography.labelSmall,
                color = BaimiaoTheme.colors.inkFaint,
            )
            Spacer(Modifier.height(28.dp))
            FoldLine(modifier = Modifier.fillMaxWidth(0.42f))
            Spacer(Modifier.height(28.dp))

            AboutSection(
                title = "关于这本应用",
                body = "白描是一个安静、本地优先的中文漫画阅读器。它把发现、追更、下载和沉浸阅读收进一本足够简单的书里。没有账号，没有广告，没有社交信息流。",
            )
            AboutSection(
                title = "内容与版权",
                body = "内置的远程内容来自 MangaDex 公共 API。白描不托管漫画、不提供盗版站点，也不绕过任何付费或登录限制。作品与汉化内容归原作者、出版方与汉化组所有，请在条件允许时支持正版。",
            )
            AboutSection(
                title = "隐私",
                body = "你的书架、阅读进度、搜索记录和下载只保存在本机。应用不创建账号、不上传阅读数据。加载网络图片与内容时，请求会直接发送到你选择的内容源。",
            )
            AboutSection(
                title = "开源与致谢",
                body = "使用 Kotlin、Jetpack Compose、Room、Coil、Retrofit、OkHttp、WorkManager 与 kotlinx.serialization 构建。演示书库中的画作与故事均为原创虚构内容。界面排版使用基于 Noto Serif SC 子集改名的 Baimiao Serif，遵循 SIL Open Font License。完整第三方许可见仓库 licenses/ 目录。",
            )
            Text(
                text = "查看隐私与许可",
                modifier = Modifier
                    .clickable(onClick = onPrivacy)
                    .padding(vertical = 12.dp),
                style = MaterialTheme.typography.labelLarge,
                color = BaimiaoTheme.colors.indigo,
            )
            Spacer(Modifier.height(12.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(0.6.dp)
                    .background(BaimiaoTheme.colors.rule),
            )
            Spacer(Modifier.height(18.dp))
            Text(
                text = "克制，是一种阅读方式。\n白描 · 2026",
                style = MaterialTheme.typography.labelSmall,
                color = BaimiaoTheme.colors.inkFaint,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(32.dp))
            Spacer(Modifier.navigationBarsPadding())
        }
    }
}

@Composable
private fun AboutSection(title: String, body: String) {
    Column(modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = BaimiaoTheme.colors.ink,
        )
        Spacer(Modifier.height(7.dp))
        Text(
            text = body,
            style = MaterialTheme.typography.bodyMedium,
            color = BaimiaoTheme.colors.inkMuted,
        )
    }
}
