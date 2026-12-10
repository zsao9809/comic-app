# 白描 · Baimiao

> 故事，从一条线开始。

白描是一款中文优先的 Android 漫画阅读器。它把发现、追更、离线下载和沉浸阅读收进一本安静的书里：没有账号，没有广告，没有社交信息流。

<p align="center">
  <img src="assets/icon-512.png" width="120" alt="白描应用图标">
</p>

## 设计

视觉世界来自纸本漫画的编辑语言：冷纸色、墨色、靛蓝和一枚极少的朱砂印。封面与画面提供全部颜色，界面像一张安静的纸。不是 Material 默认样式的换色，也不使用玻璃拟态、装饰渐变或通用圆角卡片堆叠。

- 品牌字体：Noto Serif SC 子集（SIL OFL 1.1），正文使用系统中文字体
- 深色主题与独立阅读器纸色/夜色/纯黑背景
- 4 个主动线：首页、发现、书架、我的
- 阅读器：纵向连续 / 左右分页、LTR/RTL、双指缩放、双击放大、进度拖动、目录、即时设置、序号恢复
- 完整的加载、空、错误和离线状态

更多设计决策见 [DESIGN.md](DESIGN.md)，产品定义见 [PRODUCT.md](PRODUCT.md)。

## 功能

| 区域 | 已实现 |
| --- | --- |
| 发现 | MangaDex 中文内容、热门/最新、关键词搜索、题材/状态/排序筛选、分页加载、搜索历史 |
| 书架 | 追更与进度合并、在读/未开始筛选、最近阅读/加入/标题排序、检查更新 |
| 作品详情 | 沉浸式封面、来源与章节数、收藏、章节正倒序、逐话下载、已读/进度标记 |
| 阅读器 | 纵向/分页、方向、缩放、进度拖动、章节切换、自动隐藏控制栏、离线内容、阅读设置即时生效 |
| 离线 | WorkManager 下载、队列状态、暂停/继续/重试/删除、完整性校验、Wi-Fi 约束 |
| 个人 | 阅读统计、历史、下载管理、内容源、主题与阅读设置、关于与许可 |
| 隐私 | 无账号、无分析 SDK、本地数据库、备份关闭、明文流量关闭 |

## 内容源与版权

正式构建只注册 **MangaDex 公共 API** 作为远程内容源，只请求安全内容分级与中文翻译章节。MangaDex 是用户上传社区，不是版权许可方；白描不托管漫画，不内置第三方盗版站点，也不绕过登录、付费或地区限制。Debug 构建还包含一个完全原创的虚构演示书库，仅用于 UI 测试与截图。

如果你计划商用或上架，请先阅读 [docs/LEGAL.md](docs/LEGAL.md) 并就所在地区的版权、备案和未成年人保护要求咨询专业人士。

## 安装

CI 在每次通过验证的 `main` 推送后产出 debug APK（GitHub Actions artifact，保留 1–2 天）。如果你看到 Release，请从 Release 下载 `baimiao-*.apk`。

- 最低系统：Android 8.0（API 26）
- 目标：Android 15（API 35）
- 首次运行不需要登录；发现页需要网络，已下载章节可离线阅读

## 构建与测试（仅云端）

本地不执行 Android 构建。所有校验在 GitHub Actions 完成：

```bash
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleDebugAndroidTest
```

- `verify`：单元测试、Lint、debug APK、androidTest APK
- `android-qa`：真机风格 Emulator 上运行 Compose 测试并截取浅色/深色、阅读器、设置、Onboarding 等截图；`workflow_dispatch` 或提交信息包含 `[shots]` 时运行
- `Storage cleanup`：每日清理超过 1 天的 artifact 与残留 cache，保证不触碰 0.5 GB 存储上限

详细测试矩阵见 [docs/TESTING.md](docs/TESTING.md)，架构见 [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)。

## 项目结构

```
app/src/main/java/com/baimiao/reader/
  core/model/       领域模型与章节排序
  data/source/      ComicSource、MangaDex、演示源
  data/local/       Room
  data/repository/  目录、书架、阅读、下载、搜索历史
  data/download/    DownloadStore、WorkManager Worker
  ui/theme/         纸墨设计令牌
  ui/components/    共享 Compose 组件
  ui/screens/       功能屏幕与 ViewModel
```

## 许可

代码采用 [MIT License](LICENSE)。Noto Serif SC 字体遵循 [SIL OFL 1.1](licenses/OFL-NotoSerifSC.txt)。演示书库的画作、作品名与作者均为本项目原创的虚构内容。第三方依赖遵循各自许可。

## 状态

第一版（1.0.0）正在完成云端验证与视觉 QA。欢迎通过 issue 反馈阅读器、下载或可访问性问题。
