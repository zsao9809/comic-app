package com.baimiao.reader.ui.screens.settings

import androidx.compose.foundation.background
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.baimiao.reader.BuildConfig
import com.baimiao.reader.ui.components.BaimiaoPageFrame
import com.baimiao.reader.ui.components.BaimiaoTextButton
import com.baimiao.reader.ui.components.FoldLine
import com.baimiao.reader.ui.components.SealMark
import com.baimiao.reader.ui.components.SubpageHeader
import com.baimiao.reader.ui.theme.BaimiaoSpacing
import com.baimiao.reader.ui.theme.BaimiaoTheme

@Composable
fun AboutScreen(onBack: () -> Unit, onPrivacy: () -> Unit) {
    val contentBody = buildString {
        append("默认内容源为咚漫官网公开的免费章节，可选 MangaDex 公共 API（仅安全分级的中文与繁体中文内容）。")
        if (BuildConfig.DEBUG) {
            append("当前为 Debug 个人预览，还注册非官方聚合源「漫画社」「再漫画」「拷贝漫画」、成人内容源「JMComic」「E站（E-Hentai）」与演示书库，仅供作者个人调试使用，release 构建不注册；两个成人源首次选择前需确认已成年并了解成人内容分级。")
        }
        append("白描不托管漫画，也不绕过任何付费或登录限制。作品与汉化内容归原作者、出版方与汉化组所有，请在条件允许时支持正版。")
    }
    BaimiaoPageFrame(
        modifier = Modifier
            .background(BaimiaoTheme.colors.paper)
            .testTag("about_screen"),
    ) {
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
                    Box(Modifier.padding(start = 10.dp)) {
                        SealMark(sizeDp = 20)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "版本 ${BuildConfig.VERSION_NAME.removeSuffix("-debug")} · 技术预览",
                    style = MaterialTheme.typography.labelSmall,
                    color = BaimiaoTheme.colors.inkMuted,
                )
                Spacer(Modifier.height(24.dp))
                BaimiaoTextButton(
                    text = "查看隐私与许可",
                    onClick = onPrivacy,
                    modifier = Modifier.testTag("about_privacy"),
                )
                Spacer(Modifier.height(20.dp))
                FoldLine(modifier = Modifier.fillMaxWidth(0.42f))
                Spacer(Modifier.height(24.dp))

                AboutSection(
                    title = "关于这本应用",
                    body = "白描是一个安静、本地优先的中文漫画阅读器。它把发现、追更、下载和沉浸阅读收进一本足够简单的书里。没有账号，没有广告，没有社交信息流。",
                )
                AboutSection(
                    title = "内容与版权",
                    body = contentBody,
                )
                AboutSection(
                    title = "隐私",
                    body = "你的书架、阅读进度、搜索记录和下载只保存在本机。应用不创建账号、不上传阅读数据。加载网络图片与内容时，请求会直接发送到你选择的内容源及其图片 CDN，搜索时还会发送搜索词；在线图片会进入最多 256 MB 的本地缓存，可在设置中清除。",
                )
                AboutSection(
                    title = "开源与致谢",
                    body = "使用 Kotlin、Jetpack Compose、Room、Coil、Retrofit、OkHttp、WorkManager 与 kotlinx.serialization 构建。演示书库中的画作与故事均为原创虚构内容，只存在于 Debug 构建。界面排版使用基于 Noto Serif SC 子集改名的 Baimiao Serif，遵循 SIL Open Font License。完整许可文本随应用内置并随仓库 licenses/ 目录发布。",
                )
                Spacer(Modifier.height(16.dp))
                Spacer(Modifier.navigationBarsPadding())
            }
        }
    }
}

@Composable
private fun AboutSection(title: String, body: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 24.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = BaimiaoTheme.colors.ink,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(7.dp))
        Text(
            text = body,
            style = MaterialTheme.typography.bodyMedium,
            color = BaimiaoTheme.colors.inkMuted,
        )
    }
}
