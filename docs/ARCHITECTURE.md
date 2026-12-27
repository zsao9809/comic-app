# 架构说明 · Baimiao

本文描述当前 `main` 工作树中的实现，而不是历史提交。范围是单 `:app` 模块；构建只在 GitHub Actions 中执行，本地不做 Android 构建。产品边界见 [PRODUCT.md](../PRODUCT.md)，内容与隐私见 [LEGAL.md](LEGAL.md)。

## 1. 模块与版本

只有一个 Android application 模块：`:app`（`settings.gradle.kts`）。包按 `core / data / ui` 分层，依赖方向固定；没有 feature module、dynamic feature 或独立 design system 模块。

```
core/
  model/            领域模型、章节排序、错误/设置类型；不依赖 Android UI
  TimeProvider.kt   可注入时间源
data/
  source/           ComicSource、SourceRegistry
  source/mangadex/  Retrofit API、DTO、mapper、限流器、错误归一化
  source/jmcomic/   Debug 专用源码集（`app/src/debug/java`）：移动端签名 API、AES 解密、域名 / 图床容灾；释放包通过 `JmComicProvider` 空实现隔离
  source/ehentai/   Debug 专用源码集（`app/src/debug/java`）：E站（E-Hentai）公开页面解析、限流与 `ehimg://` 图片解析；释放包通过 `EhentaiProvider` 空实现隔离
  local/            Room（5 张表）、DAO、TypeConverter
  preferences/      DataStore 设置仓库
  repository/       Catalog / Library / Reading / Download / SearchHistory
  network/          NetworkMonitor
  download/         DownloadStore、DownloadWorker
demo/               仅 Debug 注册的原创演示源与 seed
ui/
  theme/            纸墨色板、字体、形状、间距
  components/       Wordmark、封面、Hero、空态/错误态等
  navigation/       Destinations、底部导航、ViewModel 工厂
  screens/          按功能分包；Compose + ViewModel
```

实际版本（`app/build.gradle.kts`、`gradle/libs.versions.toml`）：

| 项 | 版本 |
| --- | --- |
| `applicationId` / namespace | `com.baimiao.reader` |
| `versionCode` / `versionName` | GitHub run number / `1.0.0-preview.<run>`（本地默认 `1` / `1.0.0-preview`；debug 后缀 `-debug`） |
| `minSdk` / `compileSdk` / `targetSdk` | 26 / 35 / 35 |
| Java / Kotlin | 17 / 2.0.21 |
| AGP / KSP | 8.7.3 / 2.0.21-1.0.28 |
| Compose BOM | 2024.10.01 |
| Navigation Compose | 2.8.4 |
| Room / DataStore / WorkManager | 2.6.1 / 1.1.1 / 2.9.1 |
| Retrofit / OkHttp | 2.11.0 / 4.12.0 |
| Coil | 3.0.4 |
| Coroutines / kotlinx.serialization | 1.8.1 / 1.7.3 |
| JUnit / Robolectric | 4.13.2 / 4.14.1 |

## 2. 入口、导航与 DI

- 单 Activity：`MainActivity` + Compose；`enableEdgeToEdge()`，系统栏透明（`MainActivity.kt:20-47`）。
- `BaimiaoApp` 收集 `SettingsRepository.settings` 和 `NetworkMonitor.isOnline`，用 `Crossfade(360ms)` 在 Onboarding 与主界面之间切换（`ui/BaimiaoApp.kt:36-84`）。
- 主界面是 Navigation Compose 单 NavHost：`home / explore / library / profile / profile/sync / profile/sync/config / manga/{sourceId}/{mangaId} / search/{query}/{sourceId} / reader/{sourceId}/{mangaId}/{chapterId} / downloads / history / settings / settings/reader / settings/source / settings/source/speed/{sourceId} / settings/about / settings/privacy`（`ui/navigation/Destinations.kt`）。底部导航只在四个 top-level route 显示；四个 tab 的 ViewModel 各自以 Activity 作用域持有并在 tab 切换间复用。
- **没有 deep link。** Manifest 只有 `MAIN/LAUNCHER` intent-filter，NavHost 没有 `navDeepLink`；所有作品/阅读跳转都是应用内 route 字符串，内容源网站用系统浏览器打开。
- **手工 DI。** `BaimiaoApplication.onCreate()` 创建 `AppContainer`（`BaimiaoApplication.kt:10-14`、`AppContainer.kt`）；`BaimiaoViewModelFactory` 用 `SavedStateHandle` + 显式构造器创建 14 个 ViewModel：Home、Explore、Library、Profile、Details、SearchResults、Reader、Settings、Source、SourceSpeedTest、History、Downloads、Sync、SyncConfig（`ui/navigation/BaimiaoViewModelFactory.kt`）。没有 Hilt、Koin 或运行时反射图；KSP 只用于 Room 编译器。
- `AppContainer` 同时提供：OkHttp client、`SourceSpeedProber`（独立 5s/8s 超时的测速 client）、Room、NetworkMonitor、咚漫 + MangaDex +（Debug）Demo source、SourceRegistry、各 repository、`DownloadStore`、`Semaphore(2)` 和 Coil `ImageLoader`；`DownloadRepository` 内部使用默认 `WorkManager`。ViewModel 不直接碰 Retrofit 或 DAO。`AppContainer.syncManager: SyncCoordinator` 注入同步页面（`SyncManager` 组合 `SyncRepository`、专用 `syncOkHttpClient` 的 `WebDavClient`、`WebDavConfigStore`、`SyncDocumentStore`、`filesDir/recovery` 的 `SyncRecoveryStore`）。

## 3. 数据流

```
MangaDex public API
      │ Retrofit + kotlinx.serialization
      ▼
MangaDexApi ── DTO ── MangaDexMapper ── 领域模型
                                         │
ComicSource / SourceRegistry ── CatalogRepository
                                         │
Room / DataStore ◄── Repository / SettingsRepository ◄── ViewModel
      │                                                     │
      ├── StateFlow<UiState> ── collectAsStateWithLifecycle ── Compose
      └── WorkManager (DownloadWorker)
```

- UI 只通过 `StateFlow<UiState>` 读取状态，用户动作调用 ViewModel 方法；没有事件总线或双向绑定。
- Room 是书架、阅读进度、历史、搜索历史和下载状态的**唯一事实源**。5 张表：`library`（`sourceId+mangaId` 复合主键）、`history`（`sourceId+mangaId`）、`chapter_progress`（`sourceId+chapterId`）、`downloads`（`sourceId+chapterId`）、`search_history`（query 主键）。数据库 version 1、`exportSchema=true`，只配置了 `fallbackToDestructiveMigrationOnDowngrade()`；没有 migration 测试（`data/local/BaimiaoDatabase.kt`）。
- 阅读进度写入使用 `database.withTransaction`，同时更新 `chapter_progress` 和 `history`；`completed` 是粘性的，回看旧页不清除完成状态（`data/repository/ReadingRepository.kt:36-92`）。
- **可选跨端同步（WebDAV，`baimiao-sync` v1）**：`SyncManager.synchronize` 先 `GET`（404 视为空）→ 严格解码校验 → `SyncRepository.mergePackage` 单事务 LWW 合并三表 → 导出全量 → 递归 `MKCOL` → `PUT`；合并提交后上传失败不回滚。上传直接导出并 `PUT`；下载合并不 `PUT`；覆盖导入先原子写 `filesDir/recovery/latest.json`（旧 `latest` 轮转为 `previous.json`，失败带回滚）再单事务清空三表并导入。WebDAV 配置存 `baimiao_webdav_config` SharedPreferences，密码使用 Android Keystore AES-GCM；SAF 导入导出走 `SyncDocumentStore`。UI 入口在「我的 → 同步与备份」：共享 Activity 作用域 `SyncViewModel` 只暴露配置摘要 / 进度 / 消息，配置表单在独立的 `SyncConfigViewModel` 与 `profile/sync/config`；已保存密码不进入任何 UI 状态，配置页仅在路由作用域 `SyncConfigUiState.passwordInput` 暂存当前输入。
- DataStore 使用 14 个显式 key：主题、阅读方式/方向/背景/图片适配/页距/常亮/省流/页码、Wi-Fi、并发章节数、Onboarding、当前内容源、上次更新检查时间（`data/preferences/SettingsRepository.kt:115-158`）。主题/阅读设置变化通过 Flow 即时反映到 Compose。
- 阅读器的首次读取是**本地优先**：先查 `downloads` 中 COMPLETED 且 `pageFiles` 完整的章节；命中则立即用本地文件，再在后台合并远程目录（`ReaderViewModel.kt:284-434`）。未命中才请求远程章节与页面。

### 各页面数据来源

- **首页**：并发请求 `latest` 和 `popular`（各 20 条，`CatalogRepository.PAGE_SIZE=20`），分别展示前 6 / 9 条；继续阅读取最近 5 条历史中的第 1 条；书架 rail 取库中所有有 `latestChapter` 的条目（`HomeViewModel.kt:51-140`）。
- **发现**：初始加载 `popular` + tags；搜索每页 20 条，滚动触底自动加载，按 `MangaKey` 去重；搜索历史存 20 条，发现页搜索框聚焦浮层固定「最近搜索 / 清空」头部并可在下方滚动显示全部 20 条（`ExploreViewModel.kt`、`ExploreScreen.kt`、`SearchHistoryRepository`）。
- **书架**：本地库 + 进度合并；筛选（全部/在读/未开始）和排序（最近阅读/最近加入/标题）在内存完成；检查更新逐本请求 `manga` 并更新元数据，失败只影响该本（`LibraryViewModel.kt:75-117`）。
- **详情**：并发请求作品与章节第一页，章节每页 100 条，按 `ChapterOrdering` 在内存排序；“加载更多章节”按当前原始 offset 再取 100 条，客户端没有固定总上限（`DetailsViewModel.kt:124-238`）。
- **历史页**：最多 60 条；删除某条历史只删 `history` 行，不清除 `chapter_progress`（`HistoryViewModel.kt` / `ReadingRepository.removeHistoryForManga`）。
- **源站测速**：从内容源详情进入，`speedTestEndpoints()` 给出公开 API / 备用 API / 域名分发 / 图片 CDN 端点；三源的多候选 API、备用网页与图片 CDN 逐条列出（主线路沿用原 ID / 名称，备用线路带 `-2`/`-3` 与「（备用 N）」后缀）；`SourceSpeedTestViewModel` 通过 `SourceSpeedProber` 以最多 3 个并发直接请求（不读缓存）并逐行更新耗时、HTTP 状态与失败原因，支持完成后重新测速；当前内容源标记跟随 `SettingsRepository`。
- **跨端同步页（我的 → 同步与备份）**：`ProfileScreen` 只在「同步与备份」分组保留一行正常列表项 `WebDAV`（右侧显示已配置 / 未配置，加载中留空；整行点击进入详情页），不再放快捷操作按钮、提示或进度行；状态摘要与详情页共享同一个 Activity 作用域 `SyncViewModel`（`sync_session`），只依赖 `SyncCoordinator`，不把已保存密码放进 UI 状态。详情页 `profile/sync` 页头仅返回 + 标题，WebDAV 状态卡片本身可点进入配置；配置后显示「云端」组（双向同步 / 上传云端确认 / 下载合并）与始终显示的「本地」组（导出备份 / 导入合并 / 覆盖导入 / 清空本地同步数据，后两项朱砂红并确认），所有操作为单行说明的扁平列表行，无整宽主按钮、无「更多操作」弹层。配置页 `profile/sync/config` 在配置加载完成前不组合表单，输入框用静态标签 + 48dp 紧凑框（`BasicTextField`，无浮动 label 动画），远程目录 / 文件名折叠在可展开行内，测试连接与保存配置并排紧凑按钮；保存后返回并提示「WebDAV 配置已保存」，测试连接不保存；确认弹窗保留，错误只显示脱敏后的可读 `SyncException` 消息。

## 4. 内容源策略

- 正式构建注册 **咚漫（默认源）** 与 **MangaDex** 两个内容源；Debug 构建额外注册 `JmcomicSource`（非官方移动端接口）、`EhSource`（E站，非官方匿名公开页面，成人源）、`ManhuasheSource`、`ZaimanhuaSource`、`CopyMangaSource`（非官方个人聚合源）与 `DemoSource`。Demo 仅用于 UI 测试/截图，release 不注册。正式构建没有用户导入源、JS/Java 插件、聚合站点或镜像源；Debug 个人预览的漫画社/再漫画/拷贝漫画与 E站例外。
- 咚漫（`DongmanSource`）通过官网移动页与公开 JSON 接口读取简体中文条漫：榜单与更新页提供热门/最新，`searchResult` 提供搜索，作品页一次给出完整章节，阅读页给出公开图片地址。只读取免费公开章节，不处理登录、付费或地区限制。
- 漫画社（`ManhuasheSource`，仅 Debug 个人预览）读取 `www.311s.com`（备用 `311s.com`，同站别名）的公开分类/搜索/详情/阅读页：92k 级目录、服务端渲染章节列表、`comic.5um.net` / `manhua.5um.net` 图片直链。解析在端点池内完成，仅在解析 / 内容校验成功后写入缓存；相对封面与图片地址按实际胜出候选解析。非官方聚合源，仅供作者个人使用，release 构建不注册。
- 再漫画（`ZaimanhuaSource`，仅 Debug 个人预览）读取 `v4api.zaimanhua.com/app/v1` 的公开 JSON（备用 `v3api.zaimanhua.com/app/v1`，同构且实测全链路一致）：搜索、筛选列表、详情章节组、HD 阅读页。关键词搜索使用同源 PC 目录接口 `/api/v1/comic2/search?keyword=&page=&size=`（由 API origin 派生），避免旧 `/search/index` 返回已删除条目 ID 导致详情 `errno=2`；接口返回 `comicList: null` 时视为空结果。`errno != 0` 或缺少 `data` 的响应按解析失败切换；详情保留一次 250ms 重试，并发详情按 manga id 分片锁单飞合并。
- 拷贝漫画（`CopyMangaSource`，仅 Debug 个人预览）使用公开 v3 接口候选（`api.copy202601.com/api/v3`、`api.copy202602.com/api/v3`、`api.copy4000.com/api/v3`、`api.manga2026.xyz/api/v3`、`api.mangacopy.com/api/v3`）与网页阅读兜底候选（`www.copy4000.com`、`www.mangacopy.com`、`www.copy202601.com`、`www.copy202602.com`）：搜索/榜单/详情/章节组；`code != 200`、缺少 `results` / `chapter` 或空页面负载视为候选失败。阅读页先走 `chapter2` 接口候选，全部失败再切网页并用页面内 AES 密钥解密。API 与网页请求均显式发送桌面 Chrome UA：`chapter2` 对移动 / Android UA 只返回前 5 页（同一话实测桌面 UA 29 页、Baimiao/Android 与手机浏览器 UA 均 5 页）。`chapter2.contents` 在若干页后会被服务端打乱，解析按同响应 `words` 的页码排列重排（`words` 缺失时保持原顺序，数量不符 / 越界 / 重复视为解析失败切换候选）。当前网络下旧 `api.copy4000.com` 不可达，新域 `api.copy202601.com` / `api.copy202602.com` 实测完整可用。
- 三源共用 `SourceEndpointPool`（`data/source/EndpointPool.kt`）：按「上次成功线路 → 其他健康候选（配置顺序）→ 冷却中候选（按冷却到期先后）」排序；单次尝试 8s、单次操作总预算 20s；失败按 60s 起、逐次翻倍至 10 分钟冷却（单调时钟）；`SourceException.NotFound` 不冷却主机但继续尝试其他镜像，全部失败时优先抛出真实网络 / HTTP / 协议 / 解析故障，仅当所有候选都 `NotFound` 才返回 `NotFound`；协程取消（含外层超时）立即透传且不触发冷却；成功线路写入 `source_endpoints` SharedPreferences，重启后优先复用；`reset()` 递增代号并清空偏好 / 冷却，在途请求完成后不再回写旧状态。拷贝漫画 `pages` 先走 API 候选（最多 20s），全失败后再走网页兜底候选（单次 4s / 总 8s，最坏约 28s）。源信息页按源显示重置入口：三源为「重置线路候选与健康度」，JMComic 为「重置图床候选与健康度」；E站不提供重置入口（刷新即清空瞬时缓存）。
- JMComic（`JmcomicSource`，仅 Debug 个人预览）使用禁漫官方 App 的移动端接口：请求带 `token` / `tokenparam` 签名，响应 `data` 为 base64 + AES 加密正文，客户端解密后再解析；不访问网页端、不做 Cloudflare 绕过、不登录。提供热门/最新、关键词搜索、9 类分类与热门/最新排序、详情、章节列表与在线阅读；列表与搜索按服务端 80 条/页翻页，服务端把 `total` 截断在约 10000 条。域名三层容灾：内置种子域名 → 官方“域名服务器”文本（约一天刷新一次并持久化）→ `/setting` 回填的 `base_url` / `img_host`。API 与图片下载使用两个独立 OkHttpClient（图片 client 不带 Cookie）与各自的 suspend 滑动窗口限流（API 2 次/秒、并发 3；图片 8 次/秒、并发 4），所有 JM HTTP 调用基于可取消的 OkHttp `enqueue` + 协程取消；API 与图片单次操作各有 30 秒总预算。域名发现与 6 小时一轮的 API 主机后台探测不阻塞首屏，`/setting` 预热最多等待 4 秒；主机健康采用粘性延迟排序并持久化到 SharedPreferences（`api_health` / `image_health`），失败主机按 60 秒至 10 分钟的指数冷却退避，冷却/失败主机不会抢占健康主机。封面与页面图都走主机无关的 `jmimg://...?path=` URL（封面 `strip=0`），不固定图床主机，下载时按当前健康排序动态选路（单页最多尝试 3 个图床），失败图床先冷却并被跳过，下载/探测结果回写延迟与健康；Coil 磁盘缓存 key 与图床无关，且仅在解码成功后写入缓存；详情页并发加载详情与章节时 `/album` 请求单飞合并为一次；源信息页可手动重置图床候选与健康度；首页/发现支持下拉刷新，封面加载失败可点角标重试。图片是与官方 App 同源的原图，客户端用自定义 Coil fetcher（`jmimg://` 页面 URL）按章节 id 推导条带数做反混淆后再交给 Coil 显示，图片缓存与其它源共用同一个 256MB Coil 磁盘缓存。该源 `supportsDownload=false`、`supportsStatusFilter=false`：UI 隐藏下载入口与“连载状态”筛选，需要登录、购买或已下架的作品显示“暂时无法阅读”。接口内容按 `ContentRating.PORNOGRAPHIC` 标记；与 E站一样需在首次选择前完成年龄与内容分级确认，确认前隐藏外部网站与测速入口。
- E站（`EhSource`，仅 Debug 个人预览）通过 `EhentaiProvider` 变体边界注册：debug provider 提供源与 `ehimg://` 图片 fetcher，release provider 返回空实现。仅匿名读取 `e-hentai.org` 公开画廊页面，不登录、不保存 Cookie；ExHentai 需要登录 Cookie，不用于内容，仅作为测速域名候选。列表与搜索采用游标分页并带进程内会话缓存，热门读取 `/popular`；详情把每个画廊映射为一个合成章节 `gid-token`；`pages()` 拉取全部 `?p=N` 画廊页批次并校验页数与顺序，不做截断（校验失败即报错，不返回部分章节）。请求使用桌面 UA 并统一限流；阅读页图片采用懒解析：自定义 `ehimg://` Coil fetcher 打开阅读页解析 `img#img` 地址并发送 Referer，图片过期时通过阅读页 `nl()` 重新加载或重开阅读页重试，拒绝 509 / 配额 / HTML 等非图片响应。内容按 `ContentRating.PORNOGRAPHIC` 标记，首次选择前需完成年龄与内容确认，确认前隐藏外部网站与测速入口；`supportsDownload=false`、`supportsDataSaver=false`、`supportsNetworkReset=false`、`supportsAuthorSearch=false`、`supportsTagSearch=false`、`supportsTagFilter=false`、`supportsMultiTagFilter=false`、`supportsStatusFilter=false`、`supportedSorts=emptySet()`。不接入原图登录，不支持离线下载，release 构建不注册。
- MangaDex 请求只请求 **`contentRating[]=safe`**，语言 **`zh` + `zh-hk`**；作品列表要求 `hasAvailableChapters=true`，并带 `cover_art / author / artist`；章节 feed 不包含 external URL 与 empty pages，映射层还会用 `Chapter.isReadable` 二次过滤（`source/mangadex/MangaDexApi.kt:8-61`、`MangaDexSource.kt:79-96`）。
- 不绕过登录、地区、付费或年龄限制；正式构建不内置第三方聚合站点（Debug 个人预览的漫画社 / 再漫画 / 拷贝漫画 / E站除外）。没有账号服务器，也没有远端同步。
- 没有额外的来源/标签屏蔽功能。当前“源策略”只有：safe rating、中文语言、外链/空页过滤，以及用户在已注册源之间切换 active source。不要把它描述成“屏蔽了某些来源”。
- 客户端限流：API client 安装 `ApiRateLimiter`，默认 **4 请求/秒**（`ApiRateLimiter.kt`），低于 MangaDex 约 5 req/s 的提示。图片/下载走基础 client，不经过这个 limiter。
- 超时：基础 client connect 15s、read 30s、write 30s、call 45s；来源元数据 client call 20s（三源再由端点池限制单次尝试 8s / 总预算 20s；拷贝漫画 `pages` 的 API 尝试 20s 后失败再进入网页池，网页池单次 4s / 总 8s，最坏约 28s）；`retryOnConnectionFailure=true`；默认 `User-Agent: Baimiao/{versionName}`（`AppContainer.kt`），拷贝漫画与 E站按站点要求显式使用桌面 Chrome UA。
- 错误归一化：timeout → `Timeout`；404 → `NotFound`；429 → `RateLimited(retryAfter)`；其它 HTTP → `Http(code)`；IO → `Network`；序列化 → `Parse`；未知 → `Unknown`。UI 只消费领域错误（`source/mangadex/MangaDexSource.kt`、`core/model/SourceException.kt`）；三源在归一化前由端点池对网络 / HTTP / 协议码 / 解析失败做候选切换，全部候选失败后若存在真实故障（网络 / HTTP / 解析 / 超时）则优先抛出真实故障，仅当全部候选 `NotFound` 时返回 `NotFound`。
- Tag 列表在进程内缓存一次（`cachedTags`），没有持久化；没有 HTTP response cache。

## 5. 阅读器状态机

`ReaderUiState` 的核心字段：`isLoading`（首次打开）、`isChapterLoading`（切章/刷新）、`pages`、`currentPage`、`chapterIndex`、`isLocal`、`error`、`chapters`（`ReaderViewModel.kt:36-57`）。

```
初始
 ├─ 本地已下载且完整 ──► Ready(local=true) ──后台合并远程目录──► Ready
 └─ 远程 manga/chapters/pages ──► Ready
        │
        ├─ pages 为空 + error ──► ReaderFailure ── retry ──► 初始
        └─ 切章: openChapter(id)
                ├─ local pages? 用本地
                └─ 否则请求远程 pages
                        ├─ 成功 ──► Ready(新章节)
                        └─ 失败 ──► Ready + error banner（保留旧 pages/进度）
        │
        ├─ 下一页/上一页 ──► 章节末页 ──► ChapterEndPage ──► 下一话 / 已追上
        └─ 图片加载失败 ──► PageLoadError ──► 重建图片请求 + refreshPages()
```

关键实现：

- **竞态处理**：每次切章 `chapterRequestId++` 并取消旧 `chapterJob`；旧请求返回时比对 requestId，过期结果丢弃。失败重试通过 `pendingChapterId` 保留目标章节，`retry()` 以 `openChapter(..., force=true)` 重新打开，不会 no-op（`ReaderViewModel.kt:101-178`、`:91-99`）。
- **章节排序**：`ChapterOrdering` 不信任接口顺序。数字章节用 `BigDecimal` 比较；无编号短篇始终排在最后（倒序也排最后）；重复章节按“简体中文优先 → 页数多 → 发布时间新”去重；卷号只作 tie-breaker（`core/model/ChapterOrdering.kt`）。
- **全量章节**：阅读器为了填充目录/上一话/下一话，最多请求 **50 个 chapter feed page**（MangaDex 每页 100 条，咚漫直接切分完整目录）；详情页首屏后会在后台自动继续加载，直到取完或达到同一上限。
- **进度**：`onPageChanged` 对同一页去重，`Mutex` 串行化写入，并在写事务前再次确认当前页未变；页末标记完成，回看不清除完成（`ReaderViewModel.kt:240-263`、`ReadingRepository.saveProgress`）。
- **显示模式**：`VERTICAL` 是 `LazyColumn` 连续阅读，支持 `pageGap`（0/8/16dp）；`PAGED` 是 `HorizontalPager`，`reverseLayout=true` 实现 RTL。两种模式都在末尾加一页 `ChapterEndPage`。
- **纵向切话预取**：纵向模式不读取「预加载页数」，仍按位置自动加载上下话清单（末尾最后一个可见条目到达 `totalItems - 2` 时加载下一话）；仅纵向模式下，`preloadNextChapter()` 在下一话页面清单并入前通过 Coil 主动预取下一话前 2 页图片（跳过已下载章节），让用户滑过分隔页时优先命中内存/磁盘缓存。同一话内仍由 `LazyColumn` 按需组合加载，不做重复预取。
- **手势**：双指缩放 1×–5×，双击在 1× 与 2.5× 间切换，>1× 时拖动平移且禁用 Pager 手势；分页模式点左/右 32% 区域翻页、中间切 chrome，并按阅读方向镜像；纵向模式点击任意位置切 chrome（`ReaderPage.kt:114-153`、`ReaderScreen.kt:424-470`、`:592-593`）。双击缩放/还原为平滑动画（统一 200ms，共享进度同步缩放与偏移，保持焦点和边界），动画中新手势立即接管当前值，翻页/切章/跳页的 `resetKey` 变化直接复位不播放动画；缩放/平移不保存到进度。缩放、待提交页码与吸附触感逻辑见 `ReaderZoom.kt`、`ReaderSeekBar.kt`。
- **chrome / 进度条**：进入时显示，3.2s 后自动隐藏；切章重新显示。顶栏返回/目录/设置，底栏页码、Slider、上一页/下一页。系统栏进入隐藏，退出恢复；屏幕常亮跟随设置（`ReaderScreen.kt:121-135`、`:100-119`）。进度条只显示/操作当前话页数：拖动期间不改真实页面或 `ReaderControls.currentPage`，本地预览页码同步到可见“第 n 页 / 共 N 页”与无障碍描述；滑块按页离散吸附并隐藏默认密集刻度点，跨页时触发一次 `TEXT_HANDLE_MOVE`（API 26 回退 `CLOCK_TICK`），松手才调用既有 `onSeek` 并保留预览直到实际页码到达；`ReaderControls.activeSeekTarget` + 代次令牌跟踪正在执行的跳页动画，外部拖动/翻页打断或章节范围变化时清理预览，避免卡在旧目标（`ReaderSeekBar.kt`、`ReaderChrome.kt`、`ReaderScreen.kt`）。
- **无障碍**：分页模式提供“上一页/下一页/打开章节列表/打开阅读设置”自定义动作；纵向模式提供“上一话/下一话/显示控制栏”；页面语义为“第 x 页，共 y 页”（`ReaderScreen.kt:399-416`、`:553-562`、`ReaderPage.kt:108-113`）。
- **单页失败**：`ReaderPage` 在 Coil 失败态显示页内“重新加载”，重建图片请求并调用 `refreshPages()`，后者重新取本章页面 URL（MangaDex@Home token 可能过期），而不是只重试图片缓存（`ReaderPage.kt:187-205`、`ReaderViewModel.kt:196-238`）。

## 6. 离线下载与 WorkManager

- 下载状态以 Room 为准，状态为 `QUEUED / DOWNLOADING / PAUSED / FAILED / COMPLETED`（`data/local/Entities.kt:82-88`）。WorkManager 只是执行器，UI 从 DAO Flow 读状态。
- 每个章节一个唯一任务：`baimiao-download-{sourceId}-{chapterId}`，`enqueueUniqueWork(..., REPLACE, ...)`；enqueue/resume 都会替换旧任务（`DownloadRepository.kt:154-185`）。
- 约束：默认 `wifiOnly=true` 时 `NetworkType.UNMETERED`，否则 `CONNECTED`；指数退避，初始 30s。Wi-Fi 开关只影响**之后新加入**的任务，已排队任务的约束在入队时已经固定（设置页也这样说明）。
- 并发：`DownloadConcurrencyLimiter` 按 `downloads.maxConcurrentChapters` 动态控制（默认 2，范围由设置钳制），临时调高/调低会唤醒或限制等待 Worker；同一章节由 `DownloadCoordinator` 的 attempt token + 条件 DAO 更新保证不被暂停/删除/新 Worker 的旧任务覆盖，HTTP 使用可取消 OkHttp 回调。暂停/继续会校验并复用已落盘的完整页前缀，不再从头重下；本地 Demo 页面使用 `NOT_REQUIRED` 网络约束。`detail`/下载列表的并发设置 UI 若尚未暴露仍为后续项。
- 文件路径：`files/downloads/{safe(source)}/{safe(manga)}/{safe(chapter)}/page_0001.ext`。每段只保留 `[A-Za-z0-9_-]`、最长 64 字符，并追加 8 位 SHA-256 前缀；`chapterDirectory`/`pageFile` 都做 canonical path 校验，拒绝越出下载根目录（`DownloadStore.kt:12-48`、`:82-89`）。
- Worker 流程：获取信号量 → 复查 DB 状态（等待期间可能被暂停/删除）→ 设 DOWNLOADING → 取页面 URL → 清空旧章节目录 → 逐页下载 → 校验图片 magic（jpg/png/gif/webp/avif）→ 写 `.part` 后 rename → 更新 `pageFiles/bytes/downloadedPages` 与 WorkManager progress → COMPLETED。单页上限 40MB（`DownloadWorker.kt:29-127`、`:172-251`）。
- 暂停/删除/重新入队：通过章节级协调器失效当前 attempt token、条件更新数据库并在不可取消区间内完成状态/清理，再取消 WorkManager；Worker 的 token 清理与并发许可释放均在 `NonCancellable`/外层 finally 中完成。继续/重试会校验已有页文件并复用已完成前缀，缺失或损坏的页重新下载。
- 失败：可重试错误（`SourceException.Network/Timeout/RateLimited`、HTTP 408/429/5xx、IO、空 body）→ `Result.retry()`，退避 30s 指数；`runAttemptCount < MAX_ATTEMPTS(3)`，即初次执行外最多再重试 3 次。图片非法、页面过大、HTTP 4xx、无页面、目录不可创建等 fatal 错误直接 FAILED。
- 本地阅读只信任 COMPLETED：`localPages` 要求 `pageFiles.size == pageCount` 且文件真实存在、非空；否则回源（`DownloadRepository.kt:134-143`）。
- 删除：取消 unique work、递归删章节目录、删 DAO 行；“删除一组”逐章删除。
- **没有前台服务**。WorkManager 在后台/Doze 下可能推迟执行，长章节中断依赖 Worker 的取消/重试语义；暂无长下载自动化测试。

## 7. 缓存、网络与安全

- 没有 OkHttp 请求日志。`logging-interceptor` 在 version catalog 和 `app/build.gradle.kts` 中存在，但 `AppContainer` 没有安装 `HttpLoggingInterceptor`；debug 下只有 `ReaderViewModel` 的少量 `Log.w`。debug 网络问题需要靠错误对象/logcat 而不是拦截器日志。
- 图片缓存：Coil 3 单例，磁盘缓存 `cacheDir/baimiao_images`，上限 256MB；`crossfade(150)`；没有自定义内存缓存比例/RGB_565。设置里“清除图片缓存”会清内存和磁盘缓存。
- 没有 Retrofit/OkHttp HTTP cache；MangaDex tags、咚漫榜单与近期作品、E站列表/搜索游标会话、画廊详情与页清单、图片解析 URL（约 5 分钟）只在进程内缓存；E站章节页清单可跨次复用，其余源章节页面每次阅读/刷新都会重新取 URL。
- 清单：`usesCleartextTraffic=false`，network security config 只信任 system CA；`allowBackup=false`，`data_extraction_rules` 排除 database/sharedpref/file。`INTERNET` 与 `ACCESS_NETWORK_STATE` 之外没有存储、位置、相机、通知权限（`AndroidManifest.xml`、`res/xml/network_security_config.xml`、`res/xml/data_extraction_rules.xml`）。
- 下载路径有 canonical 校验；本地数据库/偏好/下载默认不上传，仅用户主动触发的 WebDAV 同步会把三张同步表上传到用户自备的仅 HTTPS 服务器；WebDAV 密码以 Android Keystore AES-GCM 加密存应用私有 SharedPreferences，不进入同步包/导出/日志/错误。无广告、分析、崩溃 SDK。
- `NetworkMonitor` 用 `registerDefaultNetworkCallback` 同时检查 `NET_CAPABILITY_INTERNET` 和 `VALIDATED`。`LocalIsOnline` 在 Explore / Library / Details 中实际渲染 `OfflineBanner`；Home 也读取该状态但当前没有全局离线条。

## 8. 已知边界

- 正式可发布物目前是 **固定非生产预览签名的技术预览**：`release` 构建 `isMinifyEnabled=false`、`isShrinkResources=false`；CI 发布的是 `app-debug.apk`，不是 AAB/生产签名包。详见 [RELEASE.md](RELEASE.md)。
- 没有账号、推送通知、CBZ/EPUB 导入、评论或广告；没有自定义源导入、来源/标签屏蔽或 deep link。跨端同步只有用户自备 WebDAV 的三表 `baimiao-sync` v1：不包含搜索历史、设置、下载、缓存或凭据；v1 无墓碑（删除不传播）、无 ETag / If-Match、无并发锁与自动后台同步；桌面端独有字段在 Android 胜出后回退默认值 / `null`。
- 阅读器与详情最多加载 50 页章节（MangaDex 每页 100 条原始记录；咚漫一次解析完整目录后在进程内切分）；搜索每页 20 条；首页热门/最新展示 9/12 条；历史页最多 60 条；搜索历史存 20 条，浮层可滚动显示全部 20 条。
- 单次 MangaDex 请求 `limit` 上限 100（`MAX_LIMIT/MAX_CHAPTER_LIMIT`）；超过 100 话只能靠分页，429 归一化为可重试错误。MangaDex 章节 feed 使用 `zh / zh-hk`，按话号去重时优先简体中文；详情和阅读器最多加载 50 页章节。
- 平板/折叠屏只有 760dp 内容上限和网格列数变化，没有双栏/支架模式；没有动态色。
- 测试只在 API 30 x86_64 emulator 上跑；`minSdk 26` 与 `targetSdk 35` 没有真机矩阵。见 [TESTING.md](TESTING.md)。

## 9. 验证

构建/测试/Lint/截图全部在 GitHub Actions，见 [TESTING.md](TESTING.md)。CI 历史修复见 [REVIEWS.md](REVIEWS.md)。本文不声称每个模块都已由独立评审验收；当前仓库也没有提交的 CI 报告或截图。
