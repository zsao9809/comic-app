# Independent review log

项目要求验证不能只由实现者自证。下面记录的是**已经发生过的 Round 1** 以及截至当前树的修复状态；不新增未发生的评审轮次。评审来自 fresh-context agents，结论映射到代码、测试或明确的剩余限制。

## Round 1 — 2026-12-10

| Reviewer role | Scope | Key findings | 当前状态（2026-12-11 对账） |
| --- | --- | --- | --- |
| Product/UX research | 参考产品、IA、阅读器交互、视觉方向 | 认可纸墨方向；要求真实翻页/seek、离线态、阅读器独立色板、无障碍、减少装饰性设置 | 已实现：`ReaderChrome` 翻页/seek/目录/设置；`ReaderPalette` 绝对色板；发现/书架/详情离线 banner；阅读器自定义无障碍动作；设置收敛为外观/阅读/下载/存储/内容。首页仍无全局离线条 |
| Source engineering | MangaDex API 与合法源 | safe-only、`zh`+`zh-hk`、外链章节、at-home URL、署名；反对盗版聚合 | 已实现：safe rating、中文语言、external/empty 过滤、at-home data-saver/回退、来源与版权说明。正式构建仍只有 MangaDex；来源过滤仅 safe + 中文语言 |
| Build/QA engineering | Gradle/Compose/Actions、截图 | artifact 路径错误、阅读设置截图竞态、截图断言弱、存储保留过长 | 已实现：APK staging 到 `ci-artifacts/`；`run-qa.sh` 在测试失败后继续截图；PNG 头/大小/数量检查；retention 统一 **1 天**；cleanup（后于 2026-12-21 移除定时触发，仅保留手动 `workflow_dispatch`）。截图仍无像素基线 |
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


> 注：上述 Round 3 的 UI 行记录的是 preview.107 时的布局（设置页入口、单一 `SyncViewModel`）。2026-12-19 同步 UI 改版已移到「我的 → 同步与备份」，拆分共享操作会话与路由级配置表单，见 Round 4。

### Round 4 — WebDAV 同步 UI 改版独立复核（2026-12-19）

三路 fresh-context、只读复核（无本地 Gradle 构建）：UI / 交互 / 导航、状态层 / 测试、全树接线 / 协议回归。改版需求为用户确认的：我的页新增「同步与备份」分组与 WebDAV 状态行、配置后显示三个快捷按钮（未配置隐藏）、详情页配置 / 文件操作收起、独立配置子页、快捷上传 / 下载不弹确认（详情页上传仍确认）。

| 复核线 | 发现 | 处理 |
| --- | --- | --- |
| UI / 交互 / 导航 | **阻塞项**：配置页在保存 / 测试中按返回会弹出路由级 ViewModel，可能导致共享摘要陈旧或退出动画期间重复 `onSaved` 二次 pop；非阻塞：Profile snackbar 双重 `navigationBarsPadding` 偏高、`isLoadingConfig` 未用于禁用表单、快捷按钮大字体可能截断 | 已修：保存 / 测试 / 加载期间 `fieldsEnabled=false` 并显示进度行；保存 / 测试期间用 `BackHandler` 与标题栏返回保护（加载期间允许返回），`handledSaved` 保证 `onSaved` 只触发一次；Profile snackbar 去掉重复 inset；按钮改 `heightIn(min=48dp)` + 两行换行；加载完成后才允许编辑 / 保存 / 测试 |
| 状态层 / 测试 | 无阻塞：共享 `SyncViewModel` 的摘要刷新、锁、错误脱敏与 `SyncConfigViewModel` 密码规则 / 慢加载保护 / 测试连接不保存、测试 fake 与 URI 测试均通过静态与本地纯 JVM harness | 顺手修：空配置 `refreshConfig` 清理旧错误消息；新增 `SyncConfigViewModelTest`（25）与共享操作测试；测试数 58（UI/ViewModel/文件名/URI，含新增 23） |
| 全树接线 / 协议回归 | 静态编译与接线通过，后端未变。**阻塞项**：新增分组把 `profile_settings` / `profile_about` 下移，现有 `BaimiaoUiTest` 与截图脚本直接点击可能点不到；文档 / 测试计数仍为 preview.107 数值 | 已修：`BaimiaoUiTest` 点击前 `performScrollTo()`；`capture-screenshots.sh` 增加上下滚动重试 helper 并用于设置 / 关于 / 历史 / 下载行；同步更新测试计数、旧同步文档 UI 章节、PRIVACY / LEGAL 中可选 WebDAV 披露与文案 |

**证据边界**：三路复核均为静态阅读；实现代理在受限环境用本地 jar harness 编译主代码 / 测试并运行纯 JVM 测试（不运行 Gradle / Robolectric 运行时）。随后云端 run `50493573218` 的 `verify` 与 `Publish technical preview` 通过（593 个 JVM/Robolectric 测试、Lint、debug / release / androidTest 编译，发布 `1.0.0-preview.108`）；本次未运行 Emulator Compose QA，未新增 Compose instrumentation 测试覆盖我的页同步区 / 配置页，真实 Android Keystore 与桌面端 ↔ Android 真机互操作仍需真机验收。

### Round 5 — 同步 UI 最终简化与首页卡片瘦身（2026-12-19）

三路 fresh-context 只读复核（无本地 Gradle 构建）：UI / 布局还原、Compose API / 行为 / 无障碍、全树回归 / 协议与文档。改版目标：我的页纯文字快捷操作条；详情页移除页头配置入口、整宽主按钮与「更多操作」弹层，改为状态卡 +「云端 / 本地」两组扁平列表（说明最多一行）；配置页改为加载完成后渲染的静态标签输入框，移除长脚注、并排紧凑按钮；首页继续阅读卡去掉「继续阅读」小字。

| 复核线 | 发现 | 处理 |
| --- | --- | --- |
| UI / 布局 | 通过。确认我的页纯文字三列、状态卡描边/内边距/点击区、云端 3 行与本地 4 行分组及 confirm 保留、配置页加载门控 + 静态标签 + 48dp 并排按钮、间距 10/12/14/18dp、深浅色 token 均正确；非阻塞：非主快捷项继承 SemiBold、页尾 23 字在 320dp/大字体可能换行 | 已把上传 / 下载快捷文字显式设为 Normal、仅双向同步 SemiBold；页尾允许自然换行 |
| Compose API / 行为 | 通过。`BasicTextField` + `MutableInteractionSource` / `collectIsFocusedAsState` / `decorationBox`、Button border、图标与颜色 token 均与 BOM 2024.10.01 匹配；加载 / 保存 / 测试 / 返回保护、单次 `onSaved`、创 SAF → 确认流、凭据不进状态均通过 | 清理 `SyncActionRow` 未用参数与配置页禁用标签色；更新 `SyncConfigViewModel` 过时注释；静态标签的 TalkBack 关联保留为非阻塞后续项 |
| 全树回归 / 文档 | 通过，后端 / ViewModel / 导航 / 脚本 / 测试数量未变（593 + 6）；发现旧文档仍描述预览.108 的按钮/弹层/配置入口，并新增首页卡片 `Hero.kt` 改动 | 同步更新同步实现说明 §6、ARCHITECTURE、DESIGN、README、CHANGELOG、TESTING、SECURITY 与 REVIEWS；首页 `ContinueReadingCard` 将 kicker 设为 null（保留「继续阅读 作品名」读屏点击描述与今天精选「最近上架」） |

**证据边界**：三路均为静态复核；随后云端 run `50503095849` 的 `verify` 与 `Publish technical preview` 通过（593 个 JVM/Robolectric 测试、Lint、debug / release / androidTest 编译，发布 `1.0.0-preview.109`）；本次未运行 Emulator Compose QA，当前树仍无 Profile/Sync/Config 的 Compose instrumentation 测试，配置页静态标签的 TalkBack 显式关联、真实大字体与键盘交互需真机 / 模拟器验收。

> 注：Round 5 后按用户反馈再次调整：首页恢复「继续阅读」小字并让封面点击进入作品详情；我的页快捷操作改为正常三等分紧凑小按钮并收紧与 WebDAV 行间距，见 Round 6。


### Round 6 — 首页封面详情入口与我的页三等分紧凑按钮（2026-12-20）

两路 fresh-context 只读复核（无本地 Gradle 构建）：UI / 语义 / 可点击区，以及静态编译 / 回归 / 文档。

| 复核线 | 发现 | 处理 |
| --- | --- | --- |
| UI / 语义 | 通过。ContinueReadingCard 恢复 `继续阅读`（双行标题 + 单行章节卡片回到约 175dp）；封面 84×126dp 独立可点进作品详情、无叠加文字，读屏为「《标题》封面，查看作品详情」，卡片其余区域与箭头继续阅读；TodayPickCard 不变。我的页三等分小按钮（可视 34dp / 触控 48dp、间距 8dp、双向同步 indigoSoft、其余纸色浅描边）与 WebDAV 行视觉间距约 10dp，不再复用通用行的 13dp 内边距 | 非阻塞小项已顺手修：禁用主按钮补 `rule` 描边、按钮 Row 垂直居中（保留外层 48dp 触控热区；ripple 仍覆盖整个热区） |
| 编译 / 回归 / 文档 | 通过。仅改 `Hero.kt`、`HomeScreen.kt`、`ProfileScreen.kt` 与文档；回调接线至 `onOpenManga` 详情页与 `onContinueReading` 阅读器正确；后端 / 同步详情 / 配置页 / 测试 / 脚本未变（593 + 6） | 非阻塞项已修：WebDAV 自定义行改为 `heightIn(min = 48dp)` 防大字体裁切；文档中快捷操作条/旧 Hero 尺寸漂移更新；新增本 Round 记录 |

**证据边界**：两路均为静态复核；随后云端 run `50510431731` 的 `verify` 与 `Publish technical preview` 通过（593 个 JVM/Robolectric 测试、Lint、debug / release / androidTest 编译，发布 `1.0.0-preview.110`），本次未运行 Emulator Compose QA。仍无首页封面点击 / Profile 快捷按钮的 Compose instrumentation 测试，触控与 TalkBack 需真机 / 模拟器验收；封面嵌套点击与快捷按钮视觉/触控热区需在真机或模拟器上验收。

> 注：Round 6 后按用户反馈，我的页撤掉三等分快捷按钮，只保留正常列表行 WebDAV（并将「偏好与设置」移到「同步与备份」上方）；随后跨端同步状态卡右侧 `已配置 ›` / `未配置 ›` 改为相对整卡垂直居中，见 Round 7。

### Round 7 — 我的页恢复 WebDAV 入口并重排设置、状态卡右侧垂直居中（2026-12-20）

两路 fresh-context 只读复核（无本地 Gradle 构建）+ 一轮增量复验：UI / 编译 / 需求，以及回归 / 安全 / 文档。

| 复核线 | 发现 | 处理 |
| --- | --- | --- |
| UI / 编译 / 需求 | 通过。我的页只保留通用 `ProfileRow` 的 WebDAV 行（状态加载中留空 / 已配置 / 未配置，点击进入详情），快捷按钮、提示、进度行与自定义 helper 全部移除且全仓无残留引用；顺序为 阅读 → 偏好与设置（设置）→ 同步与备份（WebDAV）→ 内容与关于，间距统一 26dp；同步详情页全部云端 / 本地操作与确认弹窗完整；Snackbar 按消息匹配一次性消费 | 无代码阻塞项；状态卡改动确认左列（WebDAV / host / 文件路径或未配置说明）+ 右侧 `已配置 ›` / `未配置 ›` 相对整卡垂直居中，`sync_status` / `sync_configure_empty` / 确认弹窗 tags 保留 |
| 回归 / 安全 / 文档 | 通过。后端 / 凭据 / 导航 / VM / 测试 / 脚本均未改；Hero / HomeScreen 保持 preview.110 状态；`BaimiaoUiTest` 与截图脚本所用 profile tags 完整 | **文档阻塞项**：`app/src/main/assets/PRIVACY.md` 仍含已删除的“Profile 快捷按钮”句子，且 DESIGN / 同步说明仍残留“快捷区 / 同步操作条”措辞。已修复：assets 与 docs/PRIVACY 字节同步，DESIGN、ARCHITECTURE、TESTING、README、CHANGELOG、同步实现说明、PRIVACY 与 Round 7 全部同步当前「只保留 WebDAV 列表入口」状态 |

**证据边界**：复核为静态阅读；随后云端 run `50514986622` 的 `verify` 与 `Publish technical preview` 通过（593 个 JVM/Robolectric 测试、Lint、debug / release / androidTest 编译，发布 `1.0.0-preview.111`），本次未运行 Emulator Compose QA。我的页新入口与详情页状态卡布局无 Compose instrumentation 测试；首页封面点击、详情页状态卡垂直居中与入口导航仍建议真机 / 模拟器验收。

### Round 8 — Debug 三源多候选线路与失败切换（2026-12-23）

两路 fresh-context 只读复核（无本地 Gradle 构建）：端点池 / 失败切换正确性，以及集成 / 文档回归。目标：漫画社（`www.311s.com` / `311s.com`）、再漫画（`v4api` / `v3api`）、拷贝漫画（`api.copy202601.com` / `api.copy202602.com` 等 API 与网页候选）统一接入 `SourceEndpointPool`，失败切换、指数冷却、记住可用线路、可重置，测速页列出全部候选；不新增依赖、不改变 release 官方源范围、不触碰同步后端。

| 复核线 | 发现 | 处理 |
| --- | --- | --- |
| 端点池 / 取消 / 持久化 | 无阻塞。**重要**：混合 `NotFound` 与真实故障时会用 `NotFound` 覆盖真实错误；`reset()` 后旧在途请求完成会把偏好 / 冷却写回；冷却默认用墙钟；每次成功都重复写 SharedPreferences | 已修：`NotFound` 单独记录，真实故障优先，仅全部 `NotFound` 才返回 `NotFound`；`reset()` 递增代号，旧在途请求的成功 / 失败均忽略；默认冷却时钟改单调时钟；仅在首选线路变化时持久化。新增混合错误与重置竞态测试，`SourceEndpointPoolTest` 17 个通过 |
| 三源接入 / 解析 | 无阻塞。**重要**：漫画社解析在池外且先缓存原始 HTML，200 非内容页会被记为健康；相对资源仍硬编码主站；再漫画详情移除了原有瞬时失败重试；再漫画 / 拷贝漫画忽略 HTTP 200 内的协议错误码 / 缺失负载；拷贝漫画 API 空负载被当作成功、API 与网页均失败时错误优先级不清 | 已修：漫画社解析 / 内容校验移入端点池，仅成功后缓存 HTML + 胜出候选，相对资源按胜出候选解析，图片测速 Referer 跟随当前首选；再漫画恢复一次 250ms 详情重试、详情锁改为按 manga id 分片、校验 `errno` / `data`；拷贝漫画校验 `code` / `results` / `chapter`，空页面视为候选失败，API 与网页都失败时优先保留真实故障（仅全 `NotFound` 返回 `NotFound`），并记录 API 20s + 网页 8s 最坏 28s 预算 |
| 集成 / 回归 / 文档 | 无阻塞。**重要**：统一“线路”文案对 JMComic 不准确（其只重置图床）；`AppContainer` 无条件创建端点偏好存储；文档 / 隐私域名与测试计数滞后 | 已修：`ComicSource.networkResetLabel` 默认「线路」，JMComic 覆盖为「图床」，UI 标签 / 按钮 / Snackbar 按源显示；偏好存储仅在 `BuildConfig.DEBUG` 创建，release 使用 `NoOpEndpointPreferenceStore`，三源仍仅 Debug 注册；PRIVACY（docs 与 assets 字节一致）、PrivacyScreen、ARCHITECTURE、TESTING、README、CHANGELOG 同步新域名、行为与 629 个 JVM/Robolectric 测试计数 |

**证据边界**：两路复核均为静态阅读；实现后在本地用真实 OkHttp 4.12.0 / MockWebServer / kotlinx-serialization 1.7.3 / Jsoup 1.18.1 / JUnit 4 的纯 JVM `kotlinc` harness（不跑 Gradle）编译并运行 9 个相关测试类共 **80 个测试全部通过**（端点池 17、三源 33、三源解析器 16、`SourceSpeedEndpointsTest` 6、`SourceSpeedTesterTest` 8）。仓库于 2026-12-23 转为公开后，标准 `ubuntu-latest` runner 免费额度生效，云端 run `51226131645`（提交 `9fc3b89`）的 `verify` 通过：629 个 JVM/Robolectric 测试、Lint、`assembleDebug`、`assembleRelease`、`assembleDebugAndroidTest` 全部成功；本次未触发 Emulator QA 与 Release 发布，最新已发布仍是 `1.0.0-preview.111`。未做真实网络长时故障 / 冷却恢复 smoke；拷贝漫画网页候选在当前网络均不可用（530 / 超时），网页兜底仅由 MockWebServer 验证；漫画社图片 CDN 的 Referer 仍固定为 `www.311s.com`，未实测主域下线时 CDN 对备用 Referer 的接受情况。

### Round 9 — 再漫画搜索结果旧库 ID 导致详情失败（2026-12-23）

用户反馈：再漫画首页、推荐列表、搜索列表与封面正常，但点击搜索结果进入详情页显示“没能翻开这一页”，副标题为“没有找到这本作品”。先只读排查（不改文件）确认：

- 首页 / 推荐（`/comic/filter/list` 当前目录）前 20+20 个作品调用 `manga()` + `chapters()` 全部成功（40/40），详情响应 `errno=0`、约 5.6 KB / 0.2s；v4api 与 v3api 一致。
- 旧搜索接口 `/search/index` 返回的条目普遍 `comic_id=0`、`last_update_chapter_id=0`、`last_updatetime=0`，详情接口对其返回 `errno=2, errmsg=漫画不存在或已被删除`，映射为 `SourceException.NotFound`。实测“恋爱”20/20、“海贼王”16/16、“原神”17/17、“和组织宿敌”18/20 搜索条目详情失败；封面仍由旧 CDN 路径托管，因此列表看似正常。
- 同源 PC 当前目录搜索接口 `/api/v1/comic2/search?keyword=&page=&size=`（v4api / v3api / manhua.zaimanhua.com 一致）返回当前作品 ID，且空结果 / 尾页返回 `comicList: null`；实测“恋爱”19 条、“原神”10 条、“和组织宿敌”20 条，抽查详情与章节图片全部成功。

修复（不改变详情接口与三源端点池机制）：

- `ZaimanhuaSource.search` 对非空关键词改用同源 `/api/v1/comic2/search`（由 API origin 派生，仍走同一 `SourceEndpointPool` 候选池），空关键词继续使用筛选列表。
- `ZaimanhuaParser` 将 `comicList` / `list` 改为可空并启用 `coerceInputValues`，`comicList: null` 映射为空结果而非解析失败；`/search/index` 旧接口不再用于新搜索。
- 测试更新为断言 `/api/v1/comic2/search`、`page` / `size` 参数与 PC 搜索 JSON 结构，新增尾页 `comicList: null` 空结果用例（`ZaimanhuaSourceTest` 13 个）。

**证据边界**：本地纯 JVM harness（真实 OkHttp / MockWebServer / kotlinx-serialization / Jsoup / JUnit 4）编译并运行 9 个相关测试类共 **81 个测试全部通过**；线上只读 smoke 验证搜索首批结果详情与章节图片正常。随后云端 run `51334054523`（提交 `06c03f5`）的 `verify` 通过：630 个 JVM/Robolectric 测试、Lint、`assembleDebug`、`assembleRelease`、`assembleDebugAndroidTest` 全部成功；本次未触发 Emulator QA 与 Release 发布。已存在的历史 / 书架旧搜索结果 ID 属于已删除作品，仍会显示“没有找到这本作品”。

### Round 10 — 拷贝漫画章节被截断为 5 页（2026-12-26）

用户反馈：拷贝漫画有的章节只有 5 页，怀疑被截断。排查确认不是章节本身短，而是 CopyManga 服务端对移动 / App UA 的 `chapter2` 请求只返回前 5 页：

| 同一话 `duiwoyantinjicondeguanjiayouxiekepa` 第01話（`size=29`） | `chapter2.contents` | `words` |
| --- | ---: | --- |
| 桌面 Chrome / curl 默认 UA | 29 | 0..28 |
| `Baimiao/1.0.0-preview.114-debug (Android; ...)` | 5 | 0..4 |
| Android Chrome 手机 UA | 5 | 0..4 |

- 预览版 114 把 `chapter2` API 放在网页阅读器之前；`apiRequest()` 未单独设置 UA，被 `AppContainer` 注入的 `Baimiao/... (Android; ...)`，服务端按移动端截断为 5 页且仍返回 `code=200`，客户端当成完整章节，不会进入带桌面 UA 的网页兜底。
- 修复：`CopyMangaSource` 的 API 与网页请求统一显式发送桌面 Chrome UA（`Mozilla/5.0 (Windows NT 10.0; Win64; x64) ... Chrome/131`），覆盖 `AppContainer` 的默认 App UA；测试断言搜索、详情/章节、`chapter2` 与网页兜底请求均使用桌面 UA 且不含 `Android`。

**证据边界**：修复后本地纯 JVM harness 编译并运行 9 个相关测试类共 **81 个测试全部通过**；用带 `Baimiao/... (Android; ...)` 拦截器的 OkHttpClient 实测同一话 `CopyMangaSource.pages()` 返回 **29 页**，章节列表 12 话正常。随后云端 run `51953780273`（提交 `27e2282`）的 `verify` 通过：630 个 JVM/Robolectric 测试、Lint、`assembleDebug`、`assembleRelease`、`assembleDebugAndroidTest` 全部成功，生成 `baimiao-1.0.0-preview.115-debug.apk` 供真机验证完整章节；未触发 Emulator QA 与 Release 发布。

### Round 11 — 拷贝漫画章节图片乱序（2026-12-26）

用户反馈：修复 5 页截断后页数完整，但约第 7 页后顺序错乱。线上抓包确认（同一话 `size=29`）：

- 桌面 UA 的 `chapter2.results.chapter.contents` 有 29 项，但只有前若干项有序，后半段被服务端打乱；同响应的 `words` 是 `0..28` 的页码排列，按 `words` 重排后图片 URL 时间戳严格递增。
- 两次请求 `contents` 打乱顺序不同（`words` 随之变化），说明不能用 `contents` 原顺序，也不能依赖固定前缀。
- 此前 `CopyMangaParser.parsePages()` 直接按 `contents` 顺序映射，忽略了 `words`，因此完整但乱序；上次验证只检查了页数、首尾 URL，没有逐页校验顺序。

修复：

- `CopyMangaParser.parsePages()` 按 `words` 映射把每张图放回 `words[i]` 位置；`words` 为空时兼容按 `contents` 原顺序返回；`words` 数量不符、页码越界或重复时抛出 `SourceException.Parse`，触发端点池切换候选。
- 测试：`CopyMangaParserTest` 新增 `contents` 乱序 + `words` 重排及非法排列用例；`CopyMangaSourceTest` 的 `CHAPTER2_JSON` fixture 改为乱序 + `words`，确保源层输出顺序正确。

**证据边界**：本地纯 JVM harness 9 个相关测试类共 **82 个测试全部通过**；线上用带 `Baimiao/... (Android; ...)` 拦截器的客户端实测同一话返回 29 页，页码索引连续且文件名时间戳严格递增。随后云端 run `51958929646`（提交 `36a8067`）的 `verify` 通过：631 个 JVM/Robolectric 测试、Lint、`assembleDebug`、`assembleRelease`、`assembleDebugAndroidTest` 全部成功，生成 `baimiao-1.0.0-preview.116-debug.apk`；未触发 Emulator QA 与 Release 发布。

### Round 12 — 新增 Debug-only E站（E-Hentai）源（2026-12-27）

用户要求新增 E-Hentai / ExHentai 数据源「E站」（id `ehentai`）：仅 Debug 注册、按成人源做年龄 / 内容确认门禁，并特别要求健壮、借鉴现有 JMComic 的接入方式，避免乱序、截断、缺页等历史问题。

实现：

- **变体隔离**：`EhentaiProvider` 接口 + `src/debug` 的 `EhentaiProviderFactory`（真实源 / 双 OkHttpClient / `ehimg://` Coil fetcher）与 `src/release` 空实现；`AppContainer` 仅在注册列表中追加 `source`、在 Coil 组件中追加 `imageFetcherFactory`，release APK 不链接任何 E-Hentai 实现类。`SourceRegistry` 将 E站与 JMComic 同排（成人源在官方源与三聚合源之后、demo 之前），保证永远不会成为默认首源。
- **数据与分页**：匿名读取 `e-hentai.org` 公开页面（不登录、不保存 Cookie），列表 / 搜索使用 `?next=` 游标会话与进程内缓存并按 app 的 `offset/limit` 切片，`/popular` 单页缓存；`pages()` 把画廊映射为单章节 `gid-token`，拉取全部 `?p=N` 批次并校验页号从 `1..total` 连续、无缺口、无重复。HTML 解析覆盖紧凑 / 扩展 `glte` / 缩略图列表、懒加载封面、`nexturl` 脚本与 `#dnext` 锚点，以及无结果 / 配额 / 封禁 / Cloudflare 错误页；画廊详情校验 `gid` 与 `token` 并双 key 缓存。
- **限流与容错**：`EhRequestGate` 统一节流（普通请求 800ms、搜索 3s）并在 reset 时递增代号避免旧等待回写；`EhSiteClient` 对 500/502/503/408/429 与 IO 重试并设 60 秒总重试预算，429 遵循 `Retry-After` 且超预算立即返回限流错误，509 立即 `RateLimited(60)`，400/403/404 不重试。
- **图片链路**：`ehimg://page|cover` 自定义 Coil fetcher；下载器懒解析阅读页 `img#img`、发送桌面 UA 与阅读页 Referer，图片 403 过期时优先用 `?nl=<reloadKey>` 重开阅读页（仅一次），509/429 不重试，HTML / 过期占位 / 损坏图片拒收；解析 URL 以阅读页路径缓存约 5 分钟（LRU、时钟回拨失效）。fetcher 仅在完整解码成功后写入 Coil 磁盘缓存（GIF 做实际帧解码，损坏缓存忽略并重下），缓存 key 与图床主机无关。
- **UI / 能力 / 文档**：`supportsDownload=false`、`supportsDataSaver=false`、`supportsNetworkReset=false`、`supportsLatest=true`，无排序 / 状态 / 标签 / 作者筛选；两个成人源（JMComic、E站）在年龄确认前都隐藏外部网站与测速入口；`SourceInfoScreen` 仅在可用时显示重置入口与测速；PRIVACY / TAKEDOWN docs 与 assets 字节一致，TERMS / LEGAL / ARCHITECTURE / PRODUCT / README / CHANGELOG 同步。

三路只读复核（集成 / 文档、核心健壮性、对抗性边界测试）发现并已修复：

| 复核线 | 发现 | 处理 |
| --- | --- | --- |
| 集成 / 文档 | 列表会话请求失败会污染为已启动 / 空；带正常站点 chrome 的配额页误判为空列表；未确认年龄的成人源仍可点测速暴露域名；E站被当成可重置线路的源；`detail()` 未校验 gid/token 且 token 大小写过严；文档类名 / JM 年龄确认 / UA / 缓存描述滞后 | 仅在抓取并解析成功后提交 session；调换错误检测与结构判断顺序；`SourceInfoScreen` 对未确认成人源隐藏测速入口；E站 `supportsNetworkReset=false` 并保留 `resetNetworkState()` 清缓存；详情校验 `gid` 且 token 规则放宽为字母数字并双 key 缓存；同步文档与 `PRIVACY`/`TAKEDOWN` 副本 |
| 核心健壮性 | 带 `nextUrl` 的空结果页会截断后续结果；`Retry-After` 无上限且持锁长睡；扩展布局 / 全 malformed 行静默空结果；阅读页标题含错误短语误判；`ehimg://` token 允许 `..` 路径穿越；fetcher 以 header-only 校验缓存 GIF；`EhRequestGate.reset` 与等待竞态；`InterruptedIOException` 未映射 Timeout；超大页数逐一请求；列表语言码未走共享映射 | 空过滤页继续跟随游标并按 `seenIds` 去重；429 增加 60s 总预算、超预算立即抛 `RateLimited`；支持 `table.itg.glte` 与缩略图布局，有行但全解析失败抛 `Parse`；`parseViewer` 先识别有效 `img#img`；token 限定 `[A-Za-z0-9]+`；fetcher 缓存读取前校验、成功后才写盘；`EhRequestGate` 使用 generation；取消映射为 Timeout；`pageCount` 超限立即失败；语言由 tags 推导 |
| 对抗性边界测试 | 零进展游标（同一条目配永不重复 cursor）导致无限翻页与请求洪水；详情页 Length 与批次 total 不一致时静默截断 / 少画（如 27 页只返回 27 或 20 页）；仅 magic 的损坏 GIF 被下载器接受、header-valid 截断 GIF 可写缓存；畸形阅读页图片 URL（`https://`、含空格）被缓存导致后续不再重开阅读页；含错误短语标题的结构化空批次被误判 NotFound；脚本 `nexturl="#"` / `javascript:` 遮蔽合法锚点；单引号 `nl()` 与 `%2E` 编码 509 占位未识别；`+5` / `0005` / 重复 query / `buildPage` 未校验 token / 畸形封面 URL；运行时缓存 TTL 在墙钟回拨后永不过期 | 会话记录连续无进展页数，>=2 页即耗尽并设单次调用翻页上限，新增回归测试；`collectPageRefs` 每批以上报 total 对账，首批恰好填满 20 的整数边界时额外探测下一批，数量 / 顺序不符抛 `Parse`；fetcher 完整解码后缓存并拒绝损坏 GIF；`parseViewer` 与 downloader 双重校验 `http(s)` URL 主机，失败不写运行时缓存；先判结构化画廊页再检错；脚本 `nexturl` 与锚点共用合法值过滤；重载 key 支持单双引号并识别 `%2E`；页面号限 `[1-9][0-9]*`、拒绝重复参数、`buildPage` 校验并 `require` 合法 token、封面严格校验 authority；TTL 仅接受 `0..ttlMs` 非负年龄 |

**证据边界**：本地纯 JVM harness（真实 OkHttp 4.12.0 / MockWebServer / Jsoup 1.18.1 / JUnit 4，不跑 Gradle）编译并运行 6 个 E站测试类共 **100 个测试全部通过**；另以真实 Coil 3.0.4 `coil-core-android` / `coil-android` 类库分别编译 debug provider / fetcher 与 release 空 provider 通过（`EhentaiProviderDebug` / `EhentaiProviderRelease`）。用安全 HTML fixtures（首页分页、`popular` 70 条、搜索后续页、8 页与 1307 页画廊、`p=65/66` clamp、阅读页图片 / 重载 key / 尺寸、错误页、扩展 / 缩略图布局）验证解析与分页。随后云端 run `52121369290`（提交 `b12c31f`）的 `verify` 通过：**733 个 JVM/Robolectric 测试**（83 个测试类：`app/src/test` 551 + `app/src/testDebug` 182，其中 E站 100 个 + 成人门禁 / 源排序 2 个）、Lint、`assembleDebug`、`assembleRelease`、`assembleDebugAndroidTest` 全部成功，生成 `baimiao-1.0.0-preview.117-debug.apk`；未触发 Emulator QA 与 Release 发布。**已知边界**：当前服务器对 `e-hentai.org` 的 DNS / SNI 被污染，未从 app 客户端做真实网络端到端阅读 smoke；ExHentai 需要登录 Cookie，本版未集成（`exhentai.org` 仅作为测速域名候选）；`ehimg://` fetcher / Provider 未做 Robolectric 或真机图片解码测试；1307 页大画廊按限速串行抓取全部批次耗时较长；不支持离线下载、状态 / 标签 / 作者筛选与排序。

## 结论

Round 1/2 的修复已落地，并由 fresh-context 审阅者复核；`48638066943` 云端 run 的 verify、emulator QA 与 Release 发布通过。Round 3 的 WebDAV 跨端同步经三路独立复核与终检修复后，云端 run `50483671205` 的 verify 与 Release 发布通过（`preview.107`）；Round 4 的同步 UI 改版经三路复核与修复后，云端 run `50493573218` 的 verify 与 Release 发布通过（`preview.108`）；Round 5 的同步 UI 最终简化与首页卡片瘦身经三路复核及增量复验后，云端 run `50503095849` 的 verify 与 Release 发布通过（`preview.109`）；Round 6 的首页封面详情入口 / 「继续阅读」恢复与我的页三等分紧凑按钮经两路复核后，云端 run `50510431731` 的 verify 与 Release 发布通过（`preview.110`）；Round 7 撤掉我的页快捷按钮只留 WebDAV 列表入口、将设置移到其上方并把状态卡右侧状态垂直居中，经两路复核及增量复验后，云端 run `50514986622` 的 verify 与 Release 发布通过（`preview.111`）；Round 8 为 Debug 三源接入多候选线路与失败切换，经两路独立复核及修复后，本地纯 JVM harness 通过 80 个相关测试，仓库转公开后云端 run `51226131645` 的 `verify` 通过（629 个 JVM/Robolectric 测试、Lint 与 debug / release / androidTest 编译），尚未运行 Emulator QA 与 Release 发布。Round 9 修复再漫画搜索返回已删除旧库 ID 导致详情 NotFound 的问题，改用同源 PC 当前目录搜索接口并兼容 `comicList: null`，本地 81 个相关测试通过，随后云端 run `51334054523` 的 `verify` 通过（630 个 JVM/Robolectric 测试、Lint 与 debug / release / androidTest 编译），尚未运行 Emulator QA 与 Release 发布。Round 10 修复拷贝漫画 `chapter2` 因 App/Android UA 被服务端截断为前 5 页的问题，API / 网页请求改用桌面 Chrome UA，本地 81 个相关测试通过，随后云端 run `51953780273` 的 `verify` 通过（630 个 JVM/Robolectric 测试、Lint 与 debug / release / androidTest 编译），生成 `preview.115-debug` APK 供真机复验，尚未运行 Emulator QA 与 Release 发布。Round 11 修复拷贝漫画 `chapter2.contents` 乱序：解析按 `words` 页码映射重排并校验排列，本地 82 个相关测试与线上逐页时间戳复验通过，随后云端 run `51958929646` 的 `verify` 通过（631 个 JVM/Robolectric 测试、Lint 与 debug / release / androidTest 编译），生成 `preview.116-debug` APK，尚未运行 Emulator QA 与 Release 发布。Round 12 新增 Debug-only E站（E-Hentai）源：通过 Provider 变体边界隔离 release、游标会话 / 全批次页清单校验、统一限速重试与懒解析图片链路，经三路独立复核（集成 / 文档、核心健壮性、对抗性边界测试）修复问题后，本地 100 个 E站测试与真实 Coil 3.0.4 变体编译通过，随后云端 run `52121369290` 的 `verify` 通过（733 个 JVM/Robolectric 测试、Lint 与 debug / release / androidTest 编译），生成 `preview.117-debug` APK，尚未运行 Emulator QA 与 Release 发布。它仍是一个 **debug 签名技术预览**：没有生产签名/AAB/商店材料，未做 API 26/35/36、TalkBack、200% 字体、旋转/进程死亡的完整人工验收。任何公开分发前应基于发布时的完整 CI run、artifact 与人工设备检查重新验收；本文不构成法律意见。
