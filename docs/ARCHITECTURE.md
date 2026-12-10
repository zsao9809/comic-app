# 架构说明 · Baimiao

## 1. 约束与选择

- **单 `:app` 模块**：这个应用的核心风险在阅读器交互、离线一致性和云构建反馈速度，而不是模块数量。单模块让每次 GitHub Actions 构建更短，也让个人维护者更容易保持边界。代码按 `core / data / ui` 分包，依赖方向固定。
- **手工依赖注入**：使用 `AppContainer` + `BaimiaoViewModelFactory`。没有 Hilt/KSP 注解处理带来的额外构建面，也没有运行时反射图。副作用是新增 ViewModel 时需要在工厂中显式列出，这种显式性反而方便审计。
- **Compose + Navigation Compose**：单 Activity。阅读器是全屏 route，不使用底部导航。
- **只通过 GitHub Actions 构建**：本地仓库不包含构建产物、APK 或 Gradle 缓存。Gradle Wrapper 存在，但验证工作流使用 setup-gradle 与无缓存模式。

## 2. 目录

```
core/
  model/            领域模型；不依赖 Android UI，不暴露数据源 DTO
data/
  source/           ComicSource 接口、SourceRegistry
  source/mangadex/  MangaDex API、DTO、映射、错误归一化
  local/            Room 数据库、DAO、实体、TypeConverter
  preferences/      DataStore 设置仓库
  repository/       Catalog / Library / Reading / Download / SearchHistory
  download/         DownloadStore、WorkManager Worker
demo/               仅 Debug 注册的原创演示源与截图 seed
ui/
  theme/            纸墨朱砂设计令牌、字体、形状
  components/       共享组件：封面、编辑式 Hero、标题、空态、错误态
  navigation/       路由、底部导航、ViewModel 工厂
  screens/          按功能分包；每个屏幕一个 Composable + ViewModel
```

## 3. 数据流

```
MangaDex API ──> MangaDexDataSource ──> ComicSource 领域模型
                                         │
Room <── Repository ── ViewModel ── StateFlow<UiState> ── Compose
  │        │
  │        └── DataStore 偏好
  └── WorkManager 下载
```

- Source 层的错误统一为 `SourceException`（Network / Timeout / RateLimited / Http / NotFound / Parse / Unknown）。UI 只消费领域错误，不展示协议细节。
- 阅读进度一次写入 Room 中的“章节进度”和“最近阅读”两张表，事务保证历史与续读一致。
- 下载状态以数据库为唯一事实源，WorkManager 只做执行器。阅读器优先读取本地文件，失败后才回源站。
- 浏览、搜索历史和书架全部本地优先。应用没有账号，也没有远端同步。

## 4. 关键设计决策

### 4.1 源抽象

`ComicSource` 只暴露有限、稳定的能力：列表、详情、章节、页面、标签。DTO 永远留在数据源内部，UI 不会出现 MangaDex 的类型。演示源与真实源实现同一接口，因此截图、UI 测试和离线演示不需要网络或第三方版权内容。

正式构建只注册 MangaDex 公共 API；未获授权的聚合站点、登录绕过和付费墙绕过不在产品范围内。未来接入合法授权提供方时只需新增一个实现。

### 4.2 阅读器

- 两种模式：纵向连续与左右分页；左右分页支持 LTR/RTL，所有点击区域按阅读方向镜像。
- 章节顺序由 `ChapterOrdering` 决定，不信任接口默认顺序：`BigDecimal` 比较、无编号短篇恒在末尾、跨语言重复章节优先简体中文、更多页、更新时间。
- 阅读进度每次翻页去重写入；达到最后一页标记完成，回看旧页不会清除完成状态。
- 页面缩放使用自定义 pointer input：缩放到 1× 时不消费单指拖动，确保 Pager/LazyColumn 手势不被抢走；大于 1× 时消费拖动以平移查看。
- 阅读器提供自定义无障碍动作（上一页/下一页/目录/设置）作为纯手势操作的替代。
- 系统栏进入时隐藏，退出时恢复；屏幕常亮跟随设置。

### 4.3 离线下载

- 每个章节是一个唯一 WorkManager 任务；根据设置约束 Wi-Fi。
- 页面文件写在应用私有目录 `files/downloads/{source}/{manga}/{chapter}/`，文件名由 Worker 生成，杜绝使用远端文件名拼路径。
- 逐页写入临时文件再 rename，成功后写入 Room 的 `pageFiles` 列表；阅读器只信任状态为 COMPLETED 的记录。
- 失败、暂停与删除均为数据库显式状态。重试会清空该章目录后重新下载。

### 4.4 设置与状态

DataStore 使用类型明确的 key；时间戳使用 `longPreferencesKey`。主题、阅读背景和阅读方式变化即时反映到 Compose 主题/阅读器。没有动态取色，品牌色不会随壁纸漂移。

### 4.5 演示模式

`DemoSource` 只在 `BuildConfig.DEBUG` 注册。通过 `adb` 启动 `MainActivity` 时附加 `--ez demo true`，`DemoSeeder` 会设置演示源、预置书架与阅读记录。它只用于 UI 自动化与截图；正式构建不注册演示源，不会出现在内容源列表。

## 5. 安全与隐私

- 清单声明 `usesCleartextTraffic=false`，仅信任系统证书。
- `allowBackup=false`，数据提取规则排除数据库、偏好和文件。
- 不收集账号、不上传书架/历史。没有分析 SDK。
- 日志仅在 debug 使用 BASIC 级 OkHttp 日志，不记录 header/token。
- 下载路径经过 canonical path 校验，防止目录穿越。

## 6. 已知边界

- 内容源为 MangaDex 用户上传内容；阅读器不保证所有作品有中文翻译，不绕过任何访问限制。
- 第一版没有跨设备同步、通知、CBZ 导入或 Java 源插件。这些被刻意推迟，避免把“更多格式”置于可靠阅读之前。
- MangaDex 分页超过 10k 时受服务端限制；章节列表一次读取最多 5 页（最多 500 话）。
- 暂不接入统计、崩溃收集或广告 SDK。

## 7. 测试与验证

见 [TESTING.md](TESTING.md)。每项关键模块至少有一个独立上下文的复核记录与自动化测试；UI 视觉证据由 GitHub Actions 的 Android Emulator 截取。
