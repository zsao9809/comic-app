# 多 Tab 导航与页面栈 — 设计与实现（2026-12-16）

| 项 | 值 |
|---|---|
| 状态 | 已实现 |
| 影响范围 | `MainNavigation`、`Destinations`、四个顶层页面/ViewModel、详情页作者/标签入口、新增 `SearchResults` 页面 |
| 底栏策略 | 方案 2：仅四个顶层 Tab 根页显示底栏；所有子页与阅读器隐藏 |

---

## 1. 调研结论

参考 Android Material 3 / Navigation 多返回栈、Apple HIG / UITabBarController、YouTube、Google Play、App Store、Threads / Instagram，以及 Mihon、Kotatsu、Suwayomi、Aidoku、BiliPai 等阅读器：

- 四个主 Tab 是同级主入口，运行期间各自保留状态与滚动位置，切回不重建、不重复请求。
- 详情、搜索结果、下载、历史、设置等普通子页按阅读器惯例隐藏底栏（方案 2）；阅读器继续全屏沉浸。
- 详情页点作者/标签/相关作品属于“沿当前内容继续探索”，应把结果页压在详情之上：返回先回结果页，再回详情，而不是清空来源栈跳去另一个 Tab。
- 重复点当前 Tab 应产生明确反馈：滚动回顶部；首页已在顶部时可刷新；发现页有搜索/筛选时先退出搜索回到发现首页。
- 返回优先关闭弹窗/筛选/键盘；发现页有搜索/筛选时先退出搜索回到发现首页，再返回上一页面。

---

## 2. 最终行为契约

### 2.1 四个主 Tab 状态保留

- `HomeViewModel`、`ExploreViewModel`、`LibraryViewModel`、`ProfileViewModel` 以 Activity 为 `ViewModelStoreOwner`，分别使用固定 key（`home_session` / `explore_session` / `library_session` / `profile_session`），懒创建、切 Tab 复用。
- 各 Tab 保存内存中的滚动快照，由新组合恢复：
  - 首页：`LazyListState` index / offset；活动内容源变化时归零。
  - 发现：网格 index / offset + `gridResetVersion`；搜索、筛选、结果等本来就在 ViewModel 内。
  - 书架：网格 index / offset。
  - 我的：`ScrollState` value。
- 内容状态仅在当前 App 进程运行期间保留；进程被杀后从头加载。

### 2.2 重选当前 Tab

| 当前 Tab | 行为 |
|---|---|
| 首页 | 已在列表顶部：刷新（加载中/刷新中不重复触发）；否则回到顶部 |
| 发现 | 先清除搜索焦点并退出搜索/筛选（若有）回到发现首页；滚动到顶部 |
| 书架 | 动画滚动到顶部 |
| 我的 | 动画滚动到顶部 |

`MainNavigation` 为每个 Tab 维护 `reselect` 计数，重选递增并传给对应页面；各页面用本地 `remember` 记录已处理值，旋转/进程恢复不会误触发或漏触发。

### 2.3 发现页返回

- 筛选面板打开时由面板自身处理返回。
- 有搜索焦点、搜索词、已搜索或筛选条件时，`BackHandler` 清除焦点/键盘并调用 `ExploreViewModel.clearQuery()` 退出搜索回到发现首页，不直接弹回首页。
- 发现首页无搜索/筛选时保持默认返回行为（回首页）。

### 2.4 详情页作者/标签搜索

- 路由：`search/{query}/{sourceId}`（`Destinations.SEARCH_RESULTS`），使用 `Uri.encode` 传参。
- `SearchResultsViewModel` 从入口 `SavedStateHandle` 读取 `query` 与 `sourceId`，直接向该内容源调用 `catalogRepository.search`：
  - 不修改全局活动内容源；
  - 清空筛选、按查询选择默认排序（相关度优先）；
  - 初始化时写入搜索历史（空白查询不写）；
  - 支持加载/错误/空态、下拉刷新、重试与自动无限加载（零增长/空页即停止翻页）；
  - 页头右侧提供筛选/排序按钮（复用发现页筛选面板与源能力校验），页头不再显示内容源；筛选/刷新/加载更多保留当前筛选条件（见 `2026-12-17-ui-polish.md`）。
- 页面压在详情之上：`详情 A → 搜索结果 → 详情 B → 返回 → 搜索结果 → 返回 → 详情 A → 返回 → 原来源页`。
- 发现 Tab 自己的搜索词、结果、筛选与滚动不受影响。
- 源不支持作者/标签搜索时继续显示 Snackbar 提示，不跳转。

### 2.5 “去发现”入口

- 首页右上角搜索按钮：切到发现 Tab 并聚焦输入框，保留上次搜索内容（`requestFocusSearch`）。
- 首页空态、书架空态、下载/历史空态的“去发现”：只切到发现 Tab 恢复上次内容，不自动弹键盘。

### 2.6 底栏（方案 2）

- 仅 `route in Destinations.topLevel`（首页 / 发现 / 书架 / 我的）显示。
- 详情、搜索结果、阅读器、下载、历史、设置、阅读设置、内容源、源站测速、关于、隐私全部隐藏。
- 覆盖层底栏与内容视口底部 inset 由同一个过渡进度驱动同步，不再使用 Scaffold 底栏槽位；首个解析到的路由直接 `snapTo` 目标进度，恢复深链/旋转不会闪烁底栏。

---

## 3. 关键文件

- `ui/navigation/Destinations.kt`：新增 `SEARCH_RESULTS`、`ARG_QUERY`、`searchResults()`。
- `ui/navigation/MainNavigation.kt`：Activity 作用域 Tab ViewModel、重选计数、搜索结果路由、详情作者/标签接线、统一“去发现”。
- `ui/navigation/BaimiaoViewModelFactory.kt`：注入 `SearchResultsViewModel`。
- `ui/screens/search/SearchResultsViewModel.kt`、`SearchResultsScreen.kt`：独立搜索结果页与 ViewModel。
- `ui/screens/home/HomeScreen.kt`、`HomeViewModel.kt`：滚动保留、重选刷新/回顶、刷新防重入、切换源重置滚动。
- `ui/screens/explore/ExploreScreen.kt`：重选退出搜索并回顶、`BackHandler`、网格滚动写回守卫。
- `ui/screens/library/LibraryScreen.kt`、`LibraryViewModel.kt`：滚动保留、重选回顶、提示条离屏清理。
- `ui/screens/profile/ProfileScreen.kt`、`ProfileViewModel.kt`：滚动保留、重选回顶。

---

## 4. 验证

- `SearchResultsViewModelTest`：只查指定源且不改活动源、历史记录、默认排序、分页追加/去重/零增长停止/空页停止、初始与翻页失败/重试/竞态取消、无效参数。
- 现有 `ExploreViewModelTest` / `ExploreViewModelHandoffTest` 等保持通过。
- 云端 `verify`：`testDebugUnitTest`、`lintDebug`、`assembleDebug`、`assembleDebugAndroidTest`。
