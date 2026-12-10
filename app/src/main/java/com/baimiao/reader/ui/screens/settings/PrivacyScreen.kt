package com.baimiao.reader.ui.screens.settings

import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.baimiao.reader.ui.components.SettingsSection
import com.baimiao.reader.ui.components.SubpageHeader
import com.baimiao.reader.ui.theme.BaimiaoSpacing
import com.baimiao.reader.ui.theme.BaimiaoTheme

@Composable
fun PrivacyScreen(
    onBack: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .testTag("privacy_screen"),
    ) {
        SubpageHeader(title = "隐私与许可", onBack = onBack)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState()),
        ) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = "白描不需要账号，也不收集你的阅读数据。",
                modifier = Modifier.padding(horizontal = BaimiaoSpacing.page),
                style = MaterialTheme.typography.headlineSmall,
                color = BaimiaoTheme.colors.ink,
            )
            SettingsSection(title = "留在本机") {
                PolicyParagraph("书架、阅读进度、历史、搜索记录和下载文件只保存在当前设备。应用退出或重启后仍然可用；卸载应用会删除这些内容。系统云备份已关闭。")
            }
            SettingsSection(title = "网络请求") {
                PolicyParagraph("发现、搜索、作品详情和在线阅读会直接请求 MangaDex 公共 API 及其图片 CDN。请求会携带设备 IP、User-Agent 和所请求的作品/章节标识；这些请求受 MangaDex 的隐私政策约束。白描没有自建代理服务器，也不接入广告、分析、崩溃收集或账号 SDK。")
            }
            SettingsSection(title = "权限") {
                PolicyParagraph("应用仅声明网络与网络状态权限：INTERNET 用于加载内容，ACCESS_NETWORK_STATE 用于显示离线状态和遵守下载网络约束。没有读取存储、通讯录、定位、相机或通知权限。")
            }
            SettingsSection(title = "内容与版权") {
                PolicyParagraph("MangaDex 的漫画、章节、封面和翻译由该社区的用户与汉化组上传。白描不托管内容、不绕过付费墙或访问限制，只读取公开 API 中安全分级的中文内容。作品权利归原作者、出版方和汉化组所有；如你是权利人，请先通过 MangaDex 的举报/下架流程处理对应上传。应用层不提供按作品远程删除已下载文件的机制。")
            }
            SettingsSection(title = "开源许可") {
                PolicyParagraph("代码采用 MIT License。品牌字体 Baimiao Serif 基于 Noto Serif SC 2.003 子集并改名，遵循 SIL Open Font License 1.1。AndroidX、Jetpack Compose、Coil、Retrofit、OkHttp、Kotlin 等依赖遵循 Apache License 2.0 等上游许可。完整文本随项目仓库的 licenses/ 目录发布，第三方名称不表示与本项目存在隶属或背书关系。")
            }
            SettingsSection(title = "联系") {
                PolicyParagraph("安全问题与权利请求请通过项目仓库的私密安全公告或维护者渠道联系。不要在公开 issue 中上传受版权保护的页面或个人信息。")
            }
            Spacer(Modifier.height(24.dp))
            Spacer(Modifier.navigationBarsPadding())
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun PolicyParagraph(text: String) {
    Text(
        text = text,
        modifier = Modifier.padding(top = 12.dp),
        style = MaterialTheme.typography.bodyMedium,
        color = BaimiaoTheme.colors.inkMuted,
    )
}
