# 测试与验证 · Baimiao

所有 Android 构建、单元测试、Lint、仪器化测试与截图都在 GitHub Actions 完成；本地不执行 Android 构建。本文只记录当前树里实际存在的测试和命令。

## 0. 证据边界

- 当前树有 **733 个 JVM/Robolectric `@Test`（83 个测试类）**：`app/src/test` 551 个 / 66 个类，`app/src/testDebug` 182 个 / 17 个类（JM 源集 11 + E站源集 6）；另有 **6 个仪器化 `@Test`（1 个类）**，合计 739。本轮新增 102 个：E站（E-Hentai）源测试 100 + 成人门禁 / 源排序 2（`SourceViewModelTest`）；此前 Round 8–11 还有 38 个端点池 / 三源 / 拷贝漫画修复测试。
- 本轮改动已通过云端 run `52121369290`（2026-12-27，提交 `b12c31f`，包含 Round 12 Debug-only E站 / E-Hentai 源与三路复核修复；仓库公开后标准 `ubuntu-latest` runner 免费额度）的 `verify`：**733 个 JVM/Robolectric 测试**（83 个测试类）、Lint、`assembleDebug`、`assembleRelease`、`assembleDebugAndroidTest` 全部通过（`Assemble · test · lint` 成功，Emulator QA 与 Release 发布未触发），产物 `baimiao-1.0.0-preview.117-debug.apk`。此前 run `51958929646`（提交 `36a8067`，631 个测试，Round 11 拷贝漫画 `words` 页序修复）、`51953780273`（提交 `27e2282`，630 个测试，Round 10 桌面 UA 修复）、`51334054523`（提交 `06c03f5`，630 个测试，Round 9 再漫画搜索修复）与 `51226131645`（提交 `9fc3b89`，629 个测试）也通过。E站 100 个测试另由本地纯 JVM harness（真实 OkHttp 4.12.0 / MockWebServer / Jsoup 1.18.1 / JUnit 4，不跑 Gradle）运行通过（6 个测试类：解析 32、来源 28、图片 URL 16、下载器 14、限流闸门 7、端点 3），并用真实 Coil 3.0.4 类库编译 debug / release 变体 provider 与 fetcher 通过；此前三源 / 端点池 82 个测试（9 个测试类）也由同一 harness 通过。
- WebDAV 跨端同步相关 JVM/Robolectric 测试共 156 个（后端 98 + UI/ViewModel/文件名/URI 58；同步 UI 改版将配置表单拆出后新增 23 个），逐类明细见 [2026-12-19-webdav-sync.md](2026-12-19-webdav-sync.md)。
- 仓库提交了精选的 18 张 Emulator PNG（[screenshots](screenshots/)）和同样的 instrumentation 结果文字证据；JUnit XML / Lint HTML / 完整 Actions artifact 仍只保留 1 天。
- 最近一次云端发布 run `50514986622`（2026-12-20，preview.111，改动前）的 `verify` 与 `Publish technical preview` 通过：593 个 JVM/Robolectric 测试、Lint、`assembleDebug`、`assembleRelease`、`assembleDebugAndroidTest`，发布 `1.0.0-preview.111`（`versionCode=111`），包含我的页只保留 WebDAV 列表入口并重排设置、详情状态卡右侧状态垂直居中、首页封面进详情与「继续阅读」小字恢复。

## 1. 测试分层

| 层 | 数量 | 位置 / 方式 | 覆盖 |
| --- | ---: | --- | --- |
| JVM / Robolectric / ViewModel 单元 | 733（83 类） | `app/src/test` 551 + `app/src/testDebug` 182；JUnit 4 + `runTest`/`runBlocking` + Robolectric（`@Config(sdk=[34])`）+ 内存 Room + MockWebServer | 来源解析与 JM、E站解析 / 站点 / 图片下载、三源端点池 / 失败切换、同步包 / 合并 / 恢复 / WebDAV / 凭据 / ViewModel、下载、阅读器、历史、设置、发现、首页、书架 |
| Compose instrumentation | 6 | `BaimiaoUiTest`，AndroidJUnit4 | 演示源主链路、搜索与顶栏切换、搜索筛选、设置 / 隐私、Onboarding、书架滚动 |
| Emulator 截图 | 18 场景 | `scripts/capture-screenshots.sh` + adb | 非像素断言的视觉证据 |

说明：`app/src/test` 有 71 个 `.kt`，其中 4 个是 `testutil` 辅助类、1 个是 `SyncFakeCoordinator` 测试替身，不含 `@Test`；`app/src/testDebug` 有 17 个 `.kt`（JM 11 + E站 6）。实际单元/Robolectric 测试类为 66 + 17 = 83 个，加 1 个仪器化类，共 84 个测试类。

### 分组数量（可核对）

| 范围 | `@Test` | 说明 |
| --- | ---: | --- |
| 来源解析 / 来源 / JM / E站（含 `testDebug`） | 294 | MockWebServer / fixtures：MangaDex、咚漫、漫画社、再漫画、拷贝漫画、E站（100）、源注册与测速、端点池 / 失败切换 / 协议校验 / 搜索与页序修复（38）、JM 11 个源集测试类（82） |
| 下载与本地存储状态 | 36 | 下载协调器、条件 DAO 迁移、暂停/继续/取消、路径安全、状态文案、下载仓库状态 |
| Room / Repository / 偏好 | 25 | 阅读事务、书架合并、设置、搜索历史、基础 DAO |
| WebDAV 同步后端 | 98 | 以下 8 个类 |
| WebDAV 同步 UI / ViewModel | 58 | 以下 4 个类（含文件名测试） |
| 阅读器 | 59 | 呈现、进度条、缩放、ReaderViewModel |
| Demo 演示源 | 4 | 确定性标题、章节页数、搜索 |
| 其他 ViewModel / UI / core | 159 | 首页、发现、详情、历史、书架、搜索、设置、个人页、成人门禁 / 源排序、作者搜索、章节标题等 |
| **合计** | **733** | `app/src/test` 551 + `app/src/testDebug` 182 |

### WebDAV 跨端同步测试（156）

| 测试类 | `@Test` | 说明 |
| --- | ---: | --- |
| `data/sync/SyncCodecTest` | 14 | 严格字段 / 枚举 / 时间戳 / 页码 / 版本、重复主键后者胜出、排序、32 MiB、Android 字段默认值与往返 |
| `data/sync/SyncRepositoryTest` | 10 | Robolectric + 内存 Room：LWW 插入 / 严格大于覆盖 / 平局保留、整条覆盖、覆盖导入、仅清三表 |
| `data/sync/SyncRecoveryStoreTest` | 12 | 恢复快照格式、首次 / 已有 previous 轮换、各提交与备份失败回滚、回滚失败诚实报错、临时文件清理 |
| `data/sync/SyncManagerTest` | 19 | 各操作成功 / 失败 / 404 / 部分失败 / 本地未改动 / 清空三表 / 配置校验 / 计数 |
| `data/sync/WebDavClientTest` | 19 | MockWebServer：OPTIONS / PROPFIND 回退、GET / 404 / 大小上限、PUT 状态码、递归 MKCOL 409、不重定向、认证与头、取消、不泄露凭据 |
| `data/sync/WebDavConfigValidatorTest` | 6 | 硬 HTTPS、URL 规范化、路径规则、控制字符、反斜杠、凭据校验 |
| `data/sync/WebDavConfigStoreTest` | 11 | Robolectric：加密存取、留空复用、空格密码、损坏 / 错误类型条目、覆盖恢复、互斥与损坏提示 |
| `data/sync/SyncDocumentStoreTest` | 7 | SAF 读取上限 / 精确边界、权限与 IO 错误、写入与流关闭 |
| `ui/screens/settings/SyncConfigViewModelTest` | 25 | 配置表单加载、慢加载保护、保存 / 复用密码 / 空格密码、测试连接不保存、锁、脱敏与兜底 |
| `ui/screens/settings/SyncViewModelTest` | 25 | 共享配置摘要、刷新 / 保存后提示、三个同步操作与文件操作、进度 / 锁、取消与脱敏 |
| `ui/screens/settings/SyncViewModelUriTest` | 6 | Robolectric `Uri`：文件导出 / 导入 / 覆盖导入 / 清空 |
| `ui/screens/settings/SyncExportFileNameTest` | 2 | `baimiao-sync-YYYYMMDD-HHmm.json` 补零与格式 |

### 源多线路容错测试（38）

| 测试类 | `@Test` | 说明 |
| --- | ---: | --- |
| `data/source/SourceEndpointPoolTest` | 17 | 主线路失败切备用并成为首选、偏好跨实例持久化与非法值忽略、冷却跳过与到期重试、全部失败与全冷却恢复、`NotFound` 不冷却、混合 `NotFound` 与真实故障时保留真实错误、`reset()`、在途请求在重置后完成不回写偏好 / 冷却、单次尝试超时、总预算上限、外层取消 / 超时透传、去重、指数退避上限、冷却排序、空候选拒绝 |
| `data/source/manhuashe/ManhuasheSourceTest` | 9（+3） | 主站 500 自动切 `311s.com` 候选并粘住、重置后回到主站；200 非内容 HTML 在详情 / 阅读页 / 列表均切备用且不污染缓存，相对资源按胜出候选解析；备用候选测速探针 ID / 名称 / Referer |
| `data/source/zaimanhua/ZaimanhuaSourceTest` | 13（+7） | 搜索改走 `/api/v1/comic2/search` 且尾页 `comicList: null` 返回空页；非 JSON 解析失败与 500 切换、粘住与重置；偏好跨实例持久化；详情瞬时失败重试一次；备用候选测速；默认 `v4api` / `v3api` 探针 |
| `data/source/copymanga/CopyMangaSourceTest` | 12（+8） | `chapter2` 接口优先、API / 网页请求桌面 UA 断言、乱序 `contents` + `words` fixture 输出正确页序、API 候选失败切换 / 重置、空 API 负载视为候选失败、页面 API 候选切换且不触网页、API 全失败切网页 AES 解密、API 与网页均失败时保留网页错误、候选测速、默认 10 个探针 |
| `data/source/zaimanhua/ZaimanhuaParserTest` | 6（+1） | `errno != 0` / 缺少 `data` 的列表、详情、阅读页响应映射为 `Parse`；下架详情仍为 `NotFound` |
| `data/source/copymanga/CopyMangaParserTest` | 7（+2） | 非 200 `code` 与缺少 `results` / `chapter` 的响应映射为 `Parse`；`chapter2` 的 `contents` 按 `words` 重排、重复 / 越界 `words` 映射为 `Parse`；正常列表 / 详情 / 章节 / 阅读页映射不回归 |

### E站（E-Hentai）源测试（100）

| 测试类 | `@Test` | 说明 |
| --- | ---: | --- |
| `data/source/ehentai/EhHtmlParserTest` | 32 | 紧凑 / 扩展 / 缩略图列表、懒加载封面、JS 与 DOM 游标、无结果 / 配额 / 封禁 / Cloudflare 错误、画廊详情与批次排序去重、空批次、Viewer 图片 URL / 重载 key / 尺寸 / 509 占位 / 错误页、标题短语误判防护、语言与评分 / 时间戳 |
| `data/source/ehentai/EhSourceTest` | 28 | 首页 / 搜索游标分页与跨页切片、失败重试不污染会话、空过滤页继续跟随 cursor、无进展循环防护、`popular` 缓存切片、详情 / 章节单飞、全部画廊页批次拼接与数量 / 顺序校验、批次总数不一致对账 / 截断拒绝、测试缓存清理 / 重置、站点重试 / 429 Retry-After 上限 / 509 快失败 |
| `data/source/ehentai/EhImageDownloaderTest` | 14 | Viewer 懒解析与缓存复用、桌面 UA / Referer 请求头、403 过期后 `nl()` 重载与二次失败上限、509 / HTML / 损坏图片拒绝、封面、超时与取消 |
| `data/source/ehentai/EhImageUrlTest` | 16 | `ehimg://` 页面 / 封面构建与解析、缓存 key 与宿主无关、路径穿越 / 非法页面号 / 重复参数拒绝、运行时解析缓存 TTL / LRU / 时钟回拨 |
| `data/source/ehentai/EhRequestGateTest` | 7 | 请求间隔、并发串行、零间隔、重置、取消释放等待 |
| `data/source/ehentai/EhSourceEndpointsTest` | 3 | 首页 / 热门 / 排行 / ExHentai 域名 / 缩略图 CDN 测速探针、桌面请求头、自定义 base、无网络构建与能力声明 |

### 仪器化 Compose（6）

`app/src/androidTest/java/com/baimiao/reader/BaimiaoUiTest.kt`：

1. `demoNavigation_reachesHomeExploreLibraryDetailsAndReader`
2. `homeSearchSwitchesToExploreTabAndBottomBarKeepsWorking`
3. `homeSearchLaunchesExploreAndShowsResultsForGenreFilter`
4. `profileOpensSettingsAndReaderSettings`（实际还进入隐私页）
5. `onboardingAdvancesAndShowsReadingSetup`
6. `libraryCanScrollWithoutCrashing`

这些测试使用 `createComposeRule` + 真实 `AppContainer`，由 `DemoSeeder` 预置演示源/书架；等待 `details_read` 从 disabled 变为 enabled 后才点击。不是 `createAndroidComposeRule<MainActivity>` 的全 Activity 旋转/进程重建测试。

## 2. 云端命令

### verify（每次 push/PR 到 main）

```bash
./gradlew --no-daemon --stacktrace \
  :app:testDebugUnitTest \
  :app:lintDebug \
  :app:assembleDebug \
  :app:assembleRelease \
  :app:assembleDebugAndroidTest
```

等价的最小写法（仍仅限云端执行）：

```bash
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleRelease :app:assembleDebugAndroidTest
```

### Emulator tests + screenshots

```bash
bash scripts/run-qa.sh apk/app-debug.apk apk/app-debug-androidTest.apk screenshots
```

`run-qa.sh` 的顺序：

```bash
bash scripts/run-instrumented-tests.sh apk/app-debug.apk apk/app-debug-androidTest.apk screenshots
bash scripts/capture-screenshots.sh apk/app-debug.apk screenshots
```

- 仪器化测试失败时**仍会继续截图**，最后优先返回测试失败状态；这是为了让失败现场也有 PNG/log 可看。
- `run-instrumented-tests.sh` 只运行 `-e class com.baimiao.reader.BaimiaoUiTest`。新增其他 instrumentation 类不会自动进入这个脚本。
- `capture-screenshots.sh` 会安装 APK、`pm clear`、设置 1080×2340/420dpi、字体 1.0、关闭系统动画；逐张校验 PNG magic 和文件 >10KB，最后要求至少 **15** 张，出现 `FATAL EXCEPTION` 则失败。
- Emulator 配置：API 30、x86_64、Pixel 5、无 snapshot、SwiftShader、禁用动画（`.github/workflows/android.yml:136-147`）。

## 3. 触发、产物、保留期

| Job | 触发 | 产物 | 保留 |
| --- | --- | --- | --- |
| `verify` | push/PR 到 `main`；push 忽略 `docs/**`、`design/**`、`**.md` | `baimiao-debug-apk`（debug + androidTest APK + schemas + SHA256SUMS）、`room-schema`、`verification-reports`、失败时 `failure-reports-<run_id>` | **1 天** |
| `android-qa` | `workflow_dispatch` 或 head commit message 含 `[shots]`；依赖 `verify`；自行构建 APK，不依赖 artifact 下载 | `baimiao-visual-qa-<run_id>`（`screenshots/`，含 `instrumented-tests.txt` 和失败 logcat）；artifact 配额满时跳过上传 | **1 天** |
| `release` | `main` 上的手动 `workflow_dispatch` 或 `[release]` 提交，且 `verify` 通过；自行构建 APK，不依赖 artifact 下载 | `baimiao-1.0.0-preview.apk` + `SHA256SUMS.txt` 到 GitHub Release | Release 资产 |

- 所有 `upload-artifact` 都是 `retention-days: 1`，没有更长的测试产物保留；配额耗尽时 `continue-on-error` 让 verify 仍然通过。
- `cleanup.yml` 已移除定时触发，只保留手动 `workflow_dispatch`；artifact 采用 1 天保留期自动过期。0.5GB 是运营目标，不是平台保证（见 [CI_STORAGE.md](CI_STORAGE.md)）。
- Gradle cache 显式关闭（`cache-disabled: true`）；不提交 `build/`、APK、AVD snapshot 或视频。

## 4. 截图清单（18）

`scripts/capture-screenshots.sh` 当前定义以下场景：

```text
01-onboarding-welcome.png       02-onboarding-setup.png
03-home-light.png               04-explore-light.png
05-filter-sheet.png             06-search-results.png
07-library-light.png            08-details-light.png
09-reader-light.png             10-reader-settings.png
11-profile-light.png            12-settings-light.png
12b-privacy.png
13-history-light.png            14-downloads-light.png
15-home-dark.png                16-details-dark.png
17-reader-dark.png
```

- 01–02 是首次安装的 Onboarding；03–14 与 12b 是主流程、隐私、浅色与阅读器设置；15–17 是深色首页/详情/阅读器。
- **没有**深色发现、书架、设置、下载、Onboarding 截图，也没有 RTL、横屏、平板、font scale 2.0 截图。
- 完整 18 张截图提交在 `docs/screenshots/`；CI 仍上传 1 天 artifact。截图不是像素基线测试，只是人工查看的证据。
- 脚本现在要求恰好 18 张；任一张截取失败会让脚本以非零退出，但为了保留诊断证据，wrapper 仍会上传已得到的截图。固定文案断言仍只覆盖部分关键场景。

## 5. 当前未覆盖 / 已知空白

- **DownloadWorker / WorkManager 端到端**：没有直接测试 `DownloadWorker`、暂停/恢复、指数退避、网络约束、DB 状态迁移；只测了 `DownloadStore` 的路径/文件逻辑。`DownloadRepository` 本身也没有单测。
- **ViewModel / Compose 覆盖不均衡**：没有 `DownloadsViewModelTest`；`ProfileScreen` 同步入口、`SyncScreen` / `SyncConfigScreen` 与确认弹窗尚无 Compose instrumentation 测试（仅有 ViewModel / UI 静态构建检查与 Robolectric URI 测试）；下载管理、清缓存等页面只有局部测试或间接覆盖。
- **没有真实 MangaDex 网络测试**：source 测试全部是 MockWebServer/fixtures，不访问第三方内容；真实限流、图片 CDN、中文章节可用性没有自动化 smoke test。
- **Room**：跨端同步的 DAO（`clear/all`）与 LWW 事务由 `SyncRepositoryTest` 在 CI 中以 Robolectric + 内存 Room 执行；没有 migration 测试（当前 version 1），没有并发/大库/磁盘满场景。
- **设备/API 矩阵**：emulator 只有 API 30 x86_64；Robolectric 固定 sdk 34；没有 API 26/35/36、真机、低内存、旋转、进程死亡测试。
- **源多线路容错**：已通过云端 `verify` 的 MockWebServer 单测（含 38 个新增用例）与本地纯 JVM harness；未做真实网络长时故障切换 / 冷却恢复 smoke，也未运行 Emulator QA；第三方候选域名可能变化，需要后续维护。
- **E站（E-Hentai）源**：仅用本地纯 JVM harness（MockWebServer 与安全 HTML fixtures）和静态 / 真实 Coil 3.0.4 编译检查验证；本机网络对 e-hentai 域名解析被污染，未从当前服务器做端到端实网阅读 smoke；ExHentai 需登录 Cookie，当前未集成（仅测速域名探针）；`ehimg://` Coil fetcher / Provider 无 Robolectric / 真机图片解码测试；大画廊（如 1307 页）需按站点限速串行抓取全部分页批次，耗时较长；不支持离线下载、作者 / 标签 / 状态 / 排序筛选。
- **WebDAV 跨端同步**：`WebDavClientTest` 通过内部测试端点对 MockWebServer 本地 HTTP 端口验证传输，公开入口仍硬性要求 HTTPS；真实 HTTPS WebDAV 服务商互操作、真实 Android Keystore（非 Robolectric）以及桌面端 ↔ Android 真机往返尚无自动化 / 人工记录。`ProfileScreen` 同步入口 / `SyncScreen` / `SyncConfigScreen` 的 Compose 交互与弹窗无 instrumentation；v1 无墓碑 / ETag / 并发锁 / 自动同步。
- **无障碍**：没有 TalkBack 手动记录；没有 font scale 200%、高对比度或 RTL UI 测试。Compose 测试只验证 tag 可见/可点，不验证朗读顺序。
- **截图**：无 pixel diff、无基线、无失败阈值；只校验 PNG 头/大小/数量与 FATAL EXCEPTION。深色覆盖不完整。
- **测试隔离**：6 个 Compose 测试共用一个 `BaimiaoApplication`/数据库，只在 instrumentation 启动前 `pm clear`；没有逐测试清库，失败顺序可能影响状态。
- **长下载/后台**：没有前台服务，WorkManager 在 Doze/后台可能被推迟；长章节、锁屏续传、进程被杀没有测试。
- **阅读器专项**：页内重试（`refreshPages`）已实现但没有自动化测试；5000 条以上目录、目录外章节从详情打开、RTL 翻页、缩放后手势冲突没有 UI 测试。
- **发布**：预览使用仓库内固定的非生产 PKCS12 签名，没有生产 release signing、AAB、minify/shrink 或 store 检查；从旧随机 debug 签名升级需卸载一次。
- **Lint/构建通过状态**：命令存在，但结果只存在于 1 天 artifact；本文不声称某次 Lint 已通过。

## 6. 独立复核

历史复核记录见 [REVIEWS.md](REVIEWS.md)。那里记录的是当时的发现与修复清单，不等于当前每个模块都已回归验收；本轮文档对账也不替代一次完整的 CI 运行。
