package com.baimiao.reader.ui.screens.settings

import androidx.compose.foundation.background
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
import com.baimiao.reader.BuildConfig
import com.baimiao.reader.ui.components.BaimiaoPageFrame
import com.baimiao.reader.ui.components.SettingsSection
import com.baimiao.reader.ui.components.SubpageHeader
import com.baimiao.reader.ui.theme.BaimiaoSpacing
import com.baimiao.reader.ui.theme.BaimiaoTheme

@Composable
fun PrivacyScreen(
    onBack: () -> Unit,
) {
    val isDebugBuild = BuildConfig.DEBUG
    BaimiaoPageFrame(
        modifier = Modifier
            .background(BaimiaoTheme.colors.paper)
            .testTag("privacy_screen"),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            SubpageHeader(title = "隐私与许可", onBack = onBack)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
            ) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "无账号，不收集阅读数据。",
                    modifier = Modifier.padding(horizontal = BaimiaoSpacing.page),
                    style = MaterialTheme.typography.headlineSmall,
                    color = BaimiaoTheme.colors.ink,
                )
                SettingsSection(title = "留在本机") {
                    PolicyParagraph("书架、阅读进度、已读标记、阅读历史、搜索记录、偏好与阅读设置、Debug 个人预览源的可用线路偏好、你主动下载的章节（图片与元数据）只保存在当前设备。可在设置中随时清除图片缓存、搜索记录和阅读记录；卸载应用会删除这些内容，系统云备份已关闭。")
                    PolicyParagraph("可选 WebDAV 同步的服务器地址、用户名与密码也只保存在本机：密码用 Android Keystore AES-GCM 加密后存入应用私有存储，不进入同步包、导出文件、日志或错误提示。覆盖导入前的恢复快照保存在应用私有 recovery 目录。")
                    PolicyParagraph("远程封面与页面图片会进入应用私有的临时图片缓存，上限 256 MB，以便重开章节时更快加载；它不属于离线下载，可随时在设置中清除。")
                }
                SettingsSection(title = "网络请求") {
                    PolicyParagraph("使用发现、搜索、作品详情、在线阅读或下载时，应用会直接通过 HTTPS 请求你选择的内容源及其图片 CDN：默认内容源咚漫（m.dongmanmanhua.cn、cdn.dongmanmanhua.cn、cdn-sns.dongmanmanhua.cn），可选 MangaDex 公共 API（api.mangadex.org、uploads.mangadex.org、*.mangadex.network）。Debug 个人预览还注册非官方聚合源：漫画社（www.311s.com、311s.com、comic.5um.net、manhua.5um.net）、再漫画（v4api.zaimanhua.com、v3api.zaimanhua.com、images.zaimanhua.com、i.zaimanhua.com）、拷贝漫画（api.copy202601.com、api.copy202602.com、api.copy4000.com、api.manga2026.xyz、api.mangacopy.com、www.copy4000.com、www.mangacopy.com、www.copy202601.com、www.copy202602.com、*.mangafunb.fun），JMComic（禁漫官方 App 移动端接口、轮换图片 CDN 及其域名服务文本文件），以及 E站：E-Hentai（e-hentai.org、exhentai.org、ehgt.org、*.hath.network 及观看页返回的其他图片主机；其中 exhentai.org 仅作测速候选，匿名源不登录）。")
                    PolicyParagraph("请求会携带设备 IP、User-Agent（部分源按站点要求使用桌面浏览器 UA）与所请求的作品/章节标识；搜索时还会发送搜索词。各内容源按自身条款与隐私政策处理这些请求。白描没有自建代理服务器，也不接收这些请求的副本；应用不接入广告、分析、崩溃收集或账号 SDK。")
                }
                SettingsSection(title = "可选跨端同步（WebDAV）") {
                    PolicyParagraph("跨端同步默认关闭，保存配置只写入本机；只有你主动点击测试连接或执行同步 / 上传 / 下载时，才会通过 HTTPS 向你在「我的 → 同步与备份」中填写的 WebDAV 服务器发送请求，并使用 Basic Auth 携带你保存的凭据。")
                    PolicyParagraph("同步文件只包含书架、阅读历史和阅读进度三张表与格式元数据；不包含搜索历史、设置、默认内容源、成人确认、离线下载、图片缓存或 WebDAV 凭据。白描不提供同步代理或托管云端，你的 WebDAV 服务按自身条款处理这些数据；请在你信任的自建或托管 WebDAV 上使用。")
                }
                if (isDebugBuild) {
                    SettingsSection(title = "Debug 个人预览源") {
                        PolicyParagraph("Debug 构建额外注册非官方聚合源漫画社、再漫画、拷贝漫画，成人内容源 JMComic、E站（E-Hentai），以及原创虚构的演示书库；它们仅供作者个人调试使用，release 构建不会注册。")
                        PolicyParagraph("JMComic 通过禁漫官方 App 的移动端接口只读取公开免费内容，不爬取网页端；E站（E-Hentai）仅匿名读取 e-hentai.org 的公开画廊页面，不登录、不保存 Cookie，也不接入 ExHentai 账号内容；其返回内容均按成人 / 色情分级标记。首次选择任一成人源前必须确认已成年并了解内容分级，确认前不显示其外部网站链接与测速入口。应用不面向 13 岁以下儿童，本预览不包含实名、身份核验或家长控制。")
                    }
                }
                SettingsSection(title = "权限") {
                    PolicyParagraph("应用仅声明网络与网络状态权限：INTERNET 用于加载内容，ACCESS_NETWORK_STATE 用于显示离线状态和遵守下载网络约束。没有读取存储、通讯录、定位、相机、麦克风或通知权限。")
                }
                SettingsSection(title = "内容与版权") {
                    PolicyParagraph("默认内容源咚漫只读取官网公开的免费章节，不绕过登录、付费或地区限制。可选内容源 MangaDex 的漫画、章节、封面与翻译由该社区的用户与汉化组上传，白描通过公开 API 只读取安全分级的中文与繁体中文内容。Debug 个人预览的漫画社、再漫画、拷贝漫画、JMComic 与 E站（E-Hentai）均为非官方个人调试源，其内容版权同样归原平台、原作者、出版方与汉化组所有。")
                    PolicyParagraph("白描不托管内容、不绕过付费墙或访问限制。作品权利归原作者、出版方和汉化组所有；如你是权利人，请先通过对应内容源的举报/下架流程处理相关内容。应用层不提供按作品远程删除已下载文件的机制；已下载副本可在下载管理中自行清除。演示书库为 Debug 构建原创虚构测试内容。")
                }
                SettingsSection(title = "开源许可") {
                    PolicyParagraph("代码采用 MIT License。品牌字体 Baimiao Serif 基于 Noto Serif SC 2.003 子集并改名，遵循 SIL Open Font License 1.1。AndroidX、Jetpack Compose、Coil、Retrofit、OkHttp、Kotlin 等依赖遵循 Apache License 2.0 等上游许可。完整文本随应用内置（licenses/ 目录）并随项目仓库发布，第三方名称不表示与本项目存在隶属或背书关系。")
                }
                SettingsSection(title = "联系") {
                    PolicyParagraph("安全问题与权利请求请通过项目仓库的私密安全公告或维护者渠道联系。不要在公开 issue 中上传受版权保护的页面或个人信息。")
                }
                Spacer(Modifier.height(24.dp))
                Spacer(Modifier.navigationBarsPadding())
            }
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
