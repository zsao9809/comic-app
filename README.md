# 白描 · Baimiao

> 故事，从一条线开始。

白描是一款中文优先的 Android 漫画阅读器。它把发现、追更、离线下载和沉浸阅读收进一本安静的书里：没有账号，没有广告，没有社交信息流。

<p align="center">
  <img src="assets/icon-512.png" width="112" alt="白描应用图标">
</p>

## 状态

**1.0.0 技术预览。** APK 通过 GitHub Actions 在云端构建，使用固定的非生产预览签名，适合安装体验与验收，不是应用商店发行包。生产签名、Google Play / 中国应用商店上架材料、备案与内容授权不在本仓库交付范围内；详见 [docs/RELEASE.md](docs/RELEASE.md)。

## 设计

视觉世界来自纸本漫画的编辑语言：冷纸色、墨色、靛蓝和一枚极少的朱砂印。封面与画面提供全部颜色，界面像一张安静的纸。不是 Material 默认样式的换色，也不使用玻璃拟态或通用圆角卡片堆叠。

- 品牌字体：Baimiao Serif（基于 Noto Serif SC 2.003 的子集，SIL OFL 1.1），正文使用系统中文字体
- 深色主题与独立阅读器纸色 / 夜色 / 纯黑背景
- 四个主动线：首页、发现、书架、我的
- 阅读器：纵向连续 / 左右分页、LTR/RTL、双指缩放、双击放大、进度拖动、目录、即时设置、断点续读
- 完整的加载、空、错误和离线状态

更多设计决策见 [DESIGN.md](DESIGN.md)，产品定义见 [PRODUCT.md](PRODUCT.md)。

## 功能

| 区域 | 已实现 |
| --- | --- |
| 发现 | 咚漫官方免费条漫（默认源）、MangaDex 中文内容、JMComic 与 E站 / E-Hentai（成人源，需年龄确认，仅 Debug 个人预览）、热门 / 最新、关键词搜索、题材 / 状态 / 排序筛选、分页加载、搜索历史 |
| 书架 | 收藏与进度合并、在读 / 未开始筛选、最近阅读 / 加入 / 标题排序、检查更新 |
| 作品详情 | 沉浸式封面、来源与章节数、收藏、章节正倒序、逐话下载、已读 / 进度标记 |
| 阅读器 | 纵向 / 分页、方向、缩放、进度拖动、章节切换、自动隐藏控制栏、离线内容、阅读设置即时生效、页码开关 |
| 离线 | WorkManager 下载、队列状态、暂停 / 继续 / 重试 / 删除、文件存在性与图片头校验、Wi-Fi 约束 |
| 跨端同步（可选） | 「我的 → 同步与备份」只保留 WebDAV 列表入口（显示已配置 / 未配置）；同步详情页以「云端」「本地」两组平铺全部操作（双向同步 / 上传云端 / 下载合并 / 导出备份 / 导入合并 / 覆盖导入 / 清空三张同步表）；独立配置页使用静态标签输入框（加载完成后渲染）、高级目录 / 文件名折叠与并排测试 / 保存按钮；自备 WebDAV（仅 HTTPS）与 `baimiao-sync` v1 三表 LWW 合并，凭据仅存本机并以 Android Keystore AES-GCM 加密密码 |
| 个人 | 阅读统计、历史、下载管理、跨端同步、内容源、设置入口、关于与隐私说明 |
| 隐私 | 无账号、无分析 SDK、本地数据库、备份关闭、明文流量关闭、可选自备 WebDAV 同步、应用内隐私说明 |

## 内容源与版权

正式构建注册 **咚漫官网公开免费章节**（默认内容源）与 **MangaDex 公共 API** 两个远程内容源；Debug 预览额外注册非官方聚合源「漫画社」「再漫画」「拷贝漫画」，仅供作者个人使用，release 构建不注册。咚漫只读取官网公开的免费页面，不绕过登录、付费或地区限制；MangaDex 只请求安全内容分级与中文 / 繁体中文章节，不再补入英文。Debug 预览另注册「JMComic」：使用禁漫官方 App 的移动端接口，只读公开免费内容，不爬取网页端，接口内容按成人分级（`ContentRating.PORNOGRAPHIC`）标记；该源仅 Debug 注册，release 构建不注册，仅供作者个人调试，公开发布前应移除。Debug 预览还注册「E站（E-Hentai）」成人内容源：仅匿名读取 e-hentai.org 公开画廊页面，不登录、不保存 Cookie，不接入 ExHentai 账号内容（ExHentai 需要登录 Cookie，未集成，仅作为测速域名候选）；提供最新 / 热门 / 搜索 / 详情 / 阅读，列表与搜索为游标分页，章节页清单拉取全部批次并校验数量与顺序（不做截断），图片懒解析并在过期时重新加载；内容按成人分级标记，首次选择前需确认已成年，仅 Debug 注册，release 构建不注册，公开发布前应移除。白描不托管漫画；正式构建不内置第三方聚合站点，Debug 个人预览的漫画社/再漫画/拷贝漫画/E站仅供作者个人使用，公开发布前应移除。Debug 构建还包含一个完全原创的虚构演示书库，仅用于 UI 测试与截图。Debug 聚合源均支持多候选线路与失败切换（漫画社 `www.311s.com` / `311s.com`；再漫画 `v4api.zaimanhua.com` / `v3api.zaimanhua.com`；拷贝漫画 `api.copy202601.com` / `api.copy202602.com` 等 API 与网页候选），失败线路指数冷却并在本机记住可用线路，可在内容源信息页重置。

如果你计划商用或上架，请先阅读 [docs/LEGAL.md](docs/LEGAL.md) 并就所在地区的版权、备案、隐私和未成年人保护要求咨询专业人士。

## 安装

从 [Releases](https://github.com/zsao9809/comic-app/releases/tag/v1.0.0-preview) 下载 `baimiao-1.0.0-preview.apk`，或从最新一次 `main` 构建的 Actions artifact 下载。云端构建号会写入 `versionCode`/`versionName`，且使用固定预览签名；从旧的随机 debug 签名预览升级需要卸载一次，之后可直接覆盖安装。

- 最低系统：Android 8.0（API 26）
- 目标：Android 15（API 35）
- 首次运行不需要登录；发现页需要网络，已下载章节可离线阅读
- 校验：`sha256sum baimiao-1.0.0-preview.apk`（发布页同时提供 `SHA256SUMS.txt`）

## 构建与测试（仅云端）

本地不执行 Android 构建。所有校验在 GitHub Actions 完成：

```bash
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleRelease :app:assembleDebugAndroidTest
```

- `verify`：单元 / Room / ViewModel 测试、Lint、debug APK、release 变体编译检查、androidTest APK；失败报告保留 1 天
- `android-qa`：API 30 Emulator 上运行 6 个 Compose 旅程测试，并截图 18 个浅色 / 深色 / 阅读器 / 设置 / 隐私 / Onboarding 场景；测试失败也会继续截图以便定位
- 截图与测试报告：Actions artifact（1 天）与 [docs/screenshots](docs/screenshots)
- Release：仅在 `main` 上的手动 dispatch 或 `[release]` 提交，且 `verify` 通过后重新构建 debug APK 并更新技术预览 Release
- Storage cleanup：已移除定时触发，仅保留手动 `workflow_dispatch`；artifact 采用 1 天保留期自动过期。配额耗尽时 artifact 上传会跳过，QA 与 Release 各自构建 APK，不依赖 artifact 下载

最近一次发布验证（2026-12-20）：run `50514986622` 的 `verify` 与 `Publish technical preview` 通过；593 个 JVM/Robolectric 测试（76 个测试类，含 `testDebug` 82 个）、Lint、debug / release / androidTest 编译通过，发布 `1.0.0-preview.111`（`versionCode=111`），包含我的页只保留 WebDAV 列表入口（设置位于其上方）、同步详情状态卡右侧状态垂直居中、首页继续阅读卡封面进详情与「继续阅读」小字恢复、同步详情 / 配置页简化。此后 Debug 个人预览通过云端 `verify`（最近为 2026-12-27 run `52121369290`，提交 `b12c31f`，733 个测试，含 Debug-only E站 / E-Hentai 源）并生成 `preview.117-debug` APK，未触发 Emulator QA 与 Release 发布。完整 Compose QA 仍为 run `48732092364` 的 6 个测试与 18 张截图。详细矩阵见 [docs/TESTING.md](docs/TESTING.md)，架构见 [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)，独立评审与修复记录见 [docs/REVIEWS.md](docs/REVIEWS.md)。

## 截图

<p align="center">
  <img src="docs/screenshots/01-onboarding-welcome.png" width="24%" alt="Onboarding">
  <img src="docs/screenshots/03-home-light.png" width="24%" alt="Home light">
  <img src="docs/screenshots/04-explore-light.png" width="24%" alt="Discover">
  <img src="docs/screenshots/07-library-light.png" width="24%" alt="Library">
</p>
<p align="center">
  <img src="docs/screenshots/08-details-light.png" width="24%" alt="Details">
  <img src="docs/screenshots/09-reader-light.png" width="24%" alt="Reader">
  <img src="docs/screenshots/12b-privacy.png" width="24%" alt="Privacy and licenses">
  <img src="docs/screenshots/15-home-dark.png" width="24%" alt="Home dark">
</p>

全部 18 张浅色 / 深色 / 阅读器 / 设置 / 隐私 / Onboarding 截图见 [docs/screenshots](docs/screenshots)。截图由真实 Emulator 上的 CI 生成，使用 Debug 演示书库；正式构建不注册演示源。

## 项目结构

```
app/src/main/java/com/baimiao/reader/
  core/model/       领域模型与章节排序
  data/source/      ComicSource、MangaDex、咚漫、演示源；Debug 源集含漫画社/再漫画/拷贝漫画/JMComic/E站（release 不注册）
  data/local/       Room
  data/repository/  目录、书架、阅读、下载、搜索历史
  data/download/    DownloadStore、WorkManager Worker
  data/sync/        WebDAV 客户端、baimiao-sync 编解码 / 校验、LWW 合并、恢复快照
  ui/theme/         纸墨设计令牌
  ui/components/    共享 Compose 组件
  ui/screens/       功能屏幕与 ViewModel
```

## 明确未包含

- 生产签名、AAB、Play / 国内应用商店上架、ICP / 软著、内容授权
- 账号系统、托管云同步、推送、评论 / 社交、付费或订阅（跨端同步仅支持用户自备 WebDAV 的三表 `baimiao-sync` v1；v1 无墓碑 / ETag、无自动后台同步）
- iOS、平板专用双栏布局、CBZ/EPUB 本地导入
- 分析、广告、崩溃收集 SDK
- 未成年人模式、实名认证、内容审核后台

## 许可与隐私

代码采用 [MIT License](LICENSE)。Baimiao Serif / Noto Serif SC 子集遵循 [SIL OFL 1.1](licenses/OFL-BaimiaoSerif.txt)，第三方通知见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。演示书库的画作、作品名与作者均为本项目原创的虚构内容；人物与故事纯属虚构。

隐私说明见 [docs/PRIVACY.md](docs/PRIVACY.md)，使用条款见 [docs/TERMS.md](docs/TERMS.md)，权利请求见 [docs/TAKEDOWN.md](docs/TAKEDOWN.md)。应用内“我的 → 关于白描 → 查看隐私与许可”提供同一份说明。跨端同步协议与 Android 实现说明见 [docs/2026-12-19-webdav-sync.md](docs/2026-12-19-webdav-sync.md)。

## 反馈

通过仓库 Issues 反馈可复现的阅读器、下载或可访问性问题。请勿上传受版权保护的页面或个人数据。
