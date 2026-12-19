# Independent review log

项目要求验证不能只由实现者自证。下面记录的是**已经发生过的 Round 1** 以及截至当前树的修复状态；不新增未发生的评审轮次。评审来自 fresh-context agents，结论映射到代码、测试或明确的剩余限制。

## Round 1 — 2026-12-10

| Reviewer role | Scope | Key findings | 当前状态（2026-12-11 对账） |
| --- | --- | --- | --- |
| Product/UX research | 参考产品、IA、阅读器交互、视觉方向 | 认可纸墨方向；要求真实翻页/seek、离线态、阅读器独立色板、无障碍、减少装饰性设置 | 已实现：`ReaderChrome` 翻页/seek/目录/设置；`ReaderPalette` 绝对色板；发现/书架/详情离线 banner；阅读器自定义无障碍动作；设置收敛为外观/阅读/下载/存储/内容。首页仍无全局离线条 |
| Source engineering | MangaDex API 与合法源 | safe-only、`zh`+`zh-hk`、外链章节、at-home URL、署名；反对盗版聚合 | 已实现：safe rating、中文语言、external/empty 过滤、at-home data-saver/回退、来源与版权说明。正式构建仍只有 MangaDex；来源过滤仅 safe + 中文语言 |
| Build/QA engineering | Gradle/Compose/Actions、截图 | artifact 路径错误、阅读设置截图竞态、截图断言弱、存储保留过长 | 已实现：APK staging 到 `ci-artifacts/`；`run-qa.sh` 在测试失败后继续截图；PNG 头/大小/数量检查；retention 统一 **1 天**；每日 cleanup。截图仍无像素基线 |
| Code audit（fresh context） | 全部生产模块 | 切章竞态、retry no-op、下载 retry/pause 状态、删除历史误伤进度、图片适配、失效 deep link、离线缺失、源过滤、死设置 | 已修复：request token + force retry（`ReaderViewModel.kt:101-178`）；Cancellation-safe 下载暂停；retry/backoff + 图片头/40MB 校验；移除历史只删 history、不清进度；`ImageFit`；导航只保留内部 route（当前无 deep link）；NetworkMonitor + 3 个 banner；active source 选择。`maxConcurrentChapters` 仍未接线，见下 |
| UX/accessibility audit（fresh context） | 全部界面 | 深色下纸色被错误压暗、无翻页控件/seek、`inkFaint` 当时约 2.58:1、选中态缺失、固定高度、Wi‑Fi 开关语义重复 | 已修复：阅读器绝对色板；页按钮 + Slider；当前 `inkFaint/paper` 为 **4.84:1（light）/ 6.81:1（dark）**；选择控件补 `selectable`/`toggleable` + role；开关行只保留一个 semantics。固定高度仍有残余（详情头图 380dp、Onboarding 插画 420dp），大字体未验收 |
| Test audit（fresh context） | 测试与 CI | 过期文案断言、APK 路径、UI 测试在 loading 画面就通过、共享状态、Demo tag filter、路径检查 | 已修复：`details_read` 等 enabled 后再点击；APK staging；DemoSource tag 过滤；下载路径/存在性/扩展名测试。当前 73 个 unit/Robolectric + 5 个 instrumentation，见 [TESTING.md](TESTING.md) |

## 剩余限制（当前树）

### 分发与发布

- Debug 预览仍是 **debug 签名**，不是生产签名；没有 AAB、Play/国内商店上架、备案或内容授权。
- `release` 构建 `isMinifyEnabled=false`、`isShrinkResources=false`；CI 发布的是 `app-debug.apk`，不是 release 包（[RELEASE.md](RELEASE.md)）。
- DemoSource 只在 `BuildConfig.DEBUG` 注册；正式包没有演示书库，也没有内置第三方盗版站点。

### 设备与无障碍

- Emulator 只跑 **API 30 / x86_64 / Pixel 5**；`minSdk 26`、`targetSdk 35` 没有真机或 API 26/35/36 矩阵。
- **TalkBack 手动走查未记录**；200% 字体、高对比度、RTL UI、旋转、进程死亡都没有验收。截图脚本固定 `font_scale=1.0`。

### 下载与离线

- 没有前台服务；长章节在后台/Doze 可能被 WorkManager 推迟。暂停后继续会校验并复用已完成的页文件前缀，损坏/缺失页才重下。
- 并发由 `DownloadConcurrencyLimiter` 按 `maxConcurrentChapters` 设置动态限制；UI 入口如未暴露仍为后续项。
- 没有 `DownloadWorker`/`DownloadRepository` 的直接自动化测试；长下载、锁屏续传、进程被杀未验证。

### 阅读器与分页

- **页内重试已实现**：图片失败显示“重新加载”，重建图片请求并调用 `refreshPages()` 重取 URL（`ReaderPage.kt:187-205`、`ReaderViewModel.kt:196-238`）；但尚无独立自动化测试。
- 阅读器章节目录最多 5 个 feed page × 100 = **500 话**；详情页每页 100 条、可手动 load more，客户端没有 500 上限。500 条目录之外的章节从详情仍可打开，但可能不在阅读器上下话/目录中。
- 搜索每页 20 条；历史页最多 60 条；搜索历史存 20 条，发现页搜索历史浮层可滚动显示全部 20 条。
- 没有 deep link / 分享入口；作品与阅读导航是应用内 route，内容源网站用系统浏览器打开。没有自定义源导入或标签屏蔽。

### Round 2 — final independent correctness audit（2026-12-11）

- 审阅者发现两个 P1：页面刷新可能用旧章节结果覆盖新章节（已改为共享 `chapterRequestId` + job slot + 章节 ID 校验）；下载 worker 在任意 cancellation 时写 PAUSED，导致 pause→resume/约束停止后永久卡住（已移除该写入，状态由 pause/delete 显式管理）。
- P2 中已处理：进程重建恢复当前章节（`SavedStateHandle` + key）；AVIF 只在 API 31+ 被接受；删除下载树改到 IO；Wi‑Fi 约束文案改为只影响新任务；隐私/法律文案补上 256 MB 图片缓存和搜索查询披露；详情页历史加载竞态。
- 仍未处理：章节 feed 失败时的“追上最新”文案、未知 source 的 MangaDex 回退、WorkManager 长任务/前台服务、完整 API/TalkBack 矩阵、DownloadWorker 直接自动化测试。详见 [TESTING.md](TESTING.md)。

### 证据

- `scripts/capture-screenshots.sh` 现在定义并严格检查 **18 个场景**（含隐私页），完整截图提交在 [docs/screenshots](screenshots/)；同时仍上传 1 天 Actions artifact。
- 18 个场景里只有 3 个深色（首页/详情/阅读器）；没有深色发现、书架、设置、下载、Onboarding。
- 截图有流程断言、PNG 头/大小/数量与 FATAL 检查，没有 pixel diff 或基线；隐私截图会等待 `privacy_screen`，其余步骤仍多数 `|| true`。
- 5 个 Compose 测试共用一个 application/DB，只在 instrumentation 启动前 `pm clear`，没有逐测试清库；测试间状态隔离仍不完整。
- 仓库已提交 18 张 PNG 和 instrumentation `OK (5 tests)` 文本；JUnit XML、Lint HTML、完整 logcat 仍只在 1 天 Actions artifact 中。
- 最近一次完整云端 run `48638066943`：`verify`、`Emulator tests & screenshots` 与 `Publish technical preview` 均成功；5 个 Compose 测试通过、18 张截图通过计数检查，Release asset 已上传。
- 没有真实 MangaDex 网络 smoke test；source 测试使用 MockWebServer/fixtures。

### Round 3 — WebDAV 跨端同步独立复核（2026-12-19）

三路 fresh-context、只读复核（无本地 Gradle 构建）按 `baimiao-sync` v1 协议 §11 验收清单分线检查：

| 复核线 | 范围 | 发现与处理 |
| --- | --- | --- |
| 同步包 / 合并 / 恢复 | `SyncContract`、`SyncModels`、`SyncValidator`、`SyncCodec`、`SyncRepository`、`SyncRecoveryStore`、新增 DAO 查询及测试 | 确认严格校验、Android 字段映射、LWW 合并、Room 事务与导出排序通过。**阻塞项**：恢复快照先提交 `previous.json` 再提交 `latest.json`，若后者失败，旧 `previous` 已丢失或首次轮换会留下新建 `previous.json`。已改为预读 / 备份旧 `previous` + 失败回滚（`previous` 不存在则删除新建文件）+ 回滚失败诚实报错 + 临时文件清理，并补失败注入测试（首次轮换、已有 previous、备份失败、最新提交失败、回滚失败） |
| WebDAV / 凭据 / 操作语义 | `WebDavClient`、`WebDavConfigValidator`、`WebDavConfigStore`、`SyncDocumentStore`、`SyncDocumentStreams`、`SyncManager`、`AppContainer` 接线 | 确认 HTTPS 硬约束、重定向拒绝、OPTIONS / PROPFIND、递归 MKCOL 409、PUT 状态码、无 ETag / If-Match / DELETE、操作失败语义、清空仅三表和凭据不出现在同步包/错误中通过。**阻塞项**：`serverUrl` 未拒绝 ISO 控制字符和反斜杠，解析器会重写路径。已改为解析前硬拒绝并补公开入口测试。同时补强：校验非空用户名 / 非空原始密码（空格密码保留）、配置存储空密码复用与损坏旧条目覆盖、`Mutex` 与 Keystore key 创建串行化、OkHttp 调用取消覆盖响应体读取 |
| UI / 导航 / DI | `SyncScreen`、`SyncViewModel`、设置入口、`settings/sync` 路由、ViewModel 工厂、`AppContainer.syncManager` | 确认接线、SAF 合约、默认导出文件名、确认弹窗、进度与禁用态、密码脱敏和测试编译逻辑。已修：`SyncViewModel` 不再裁剪密码、非 `SyncException` 使用可读兜底文案、慢速初始加载不覆盖用户已编辑字段并防陈旧保存覆盖。仍有非阻塞项：操作进行中返回会取消并清理本页 ViewModel；`SyncScreen` 无 Compose instrumentation 测试；导入 MIME 使用 `*/*` |

**终检补充**：最终独立复核发现 `SyncRepositoryTest` 的「本地独有记录保留」用例把 2 条来源记录写成 `inserted=2, replaced=1`（应为 `inserted=1, replaced=1`），已修正；并补上 `remoteDir` 在 `trim()` 前拒绝首尾控制字符的校验与用例。

**证据边界**：本轮复核为静态阅读 + 实现代理在受限环境下编译并运行纯 JVM / stub 测试；随后云端 run `50483671205` 的 `verify` 与 `Publish technical preview` 通过（570 个 JVM/Robolectric 测试含 `SyncRepositoryTest`、Lint、debug / release / androidTest 编译，发布 `preview.107`）。真实 Android Keystore 设备差异与桌面端 ↔ Android 真机互操作仍需后续真机验收；本次未运行 Emulator Compose QA。v1 已知边界（无墓碑、无 ETag / 并发锁、不自动同步）保留并在 UI 明示。

## 结论

Round 1/2 的修复已落地，并由 fresh-context 审阅者复核；`48638066943` 云端 run 的 verify、emulator QA 与 Release 发布通过。Round 3 的 WebDAV 跨端同步经三路独立复核与终检修复后，云端 run `50483671205` 的 verify 与 Release 发布通过（`preview.107`）。它仍是一个 **debug 签名技术预览**：没有生产签名/AAB/商店材料，未做 API 26/35/36、TalkBack、200% 字体、旋转/进程死亡的完整人工验收。任何公开分发前应基于发布时的完整 CI run、artifact 与人工设备检查重新验收；本文不构成法律意见。
