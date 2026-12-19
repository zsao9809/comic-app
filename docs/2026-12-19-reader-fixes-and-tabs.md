# 阅读器 P0/P1、下载竞态与根页头统一 — 2026-12-19

| 项 | 值 |
|---|---|
| 状态 | 已实现（待云端构建验证） |
| 范围 | 阅读器点按/切章/进度条/进度写入、下载状态机、JM release 隔离、搜索结果重试、筛选面板高度、书架返回、根页面页头 |
| 数据库 | 无实体/版本变更；仅新增条件 SQL 更新（CAS） |
| 构建 | `verify` 增加 `:app:assembleRelease`，确认 release 源集可编译 |

## 1. 根页面页头方案

- 仅首页保留 `白描` 词标 + 13dp 朱砂印 + 搜索按钮。
- 发现 / 书架 / 我的使用 `TopLevelHeader` 显示 22sp 衬线 `headlineMedium` 标题，共用 `TopLevelHeaderRow`：20dp 水平边距、10dp 顶部、48dp 最小行高、同一左基线，不改内容起始间距。
- 无障碍：三个根标题 `heading()`；首页词标合并为单一 `白描，首页` 标题语义（`clearAndSetSemantics`，装饰印不重复播报），搜索按钮保持独立节点。
- 书架多选模式仍由「已选 N 本 / 取消 / 移除」整行替换；刷新进度继续紧贴标题下方。

## 2. 阅读器修复

- **点按翻页 stale closure（P0）**：`ZoomableReader` 用 `rememberUpdatedState` 读取最新 `onTap`、`onZoomChanged`、`verticalPanEnabled`；左右翻页点击区映射抽成 `readerPagedTapAction`，连续翻页/RTL 不读取首次组合状态。
- **切章窗口同步（P1）**：PagedReader 引入 `syncedWindowVersion`，`windowVersion` 变化时先取消旧 seek、滚到 `currentItemIndex`，完成后才开启位置上报与预加载 snapshotFlow，避免旧 pager 索引按新 `entries` 误报末页已读；纵向模式复用同一同步判断。
- **进度条稳定 seek（P1）**：seek 目标改为 `ReaderSeekDestination(chapterId, pageIndex)`，动画放在 `LaunchedEffect(seekRequest, entries, windowVersion)` 中按目标身份重新解析下标；预加载插入/裁剪条目时自动重定位。`ReaderSeekGeneration` 令牌防止旧 seek 生效；目标移除/窗口失效清 pending；用户手势打断动画（外层仍活跃）清 request + active target，键变化/销毁取消则重抛由新 effect 重试，避免旧请求回放或 pending 卡住。
- **窗口同步取消保护**：`retryReaderScrollSync` 在 `scrollToPage/scrollToItem` 被用户手势/其他 mutator 取消时等待滚动空闲后重试，只有外层键变化/销毁才真正跳出，防止 `syncedWindowVersion` 永久停在未同步。
- **进度不丢（P1）**：新增应用级 `ReaderProgressWriter`（FIFO 链、`isStillCurrent` 二次确认、异常按快照隔离），通过 AppContainer 进程级 IO scope 注入，退出/取消 ViewModel scope 后仍会写完最新进度；保留切页去重与完成粘性。
- 测试：ReaderPresentationTest 10、ReaderSeekBarTest 19、ReaderViewModelTest 增 3 组（含取消 ViewModel 后写入、FIFO/乱序 dispatcher、过期快照跳过）。

## 3. 下载与来源修复

- `DownloadCoordinator`：每章节 attemptLock 串行 Worker、stateLock + attempt token 保护状态/文件/进度；`control` 在拿到锁后于 `NonCancellable` 中完成 token 失效与 DB/IO/调度迁移；取消 Worker 的 token 清理和 limiter 释放均保证执行（外层 finally + `NonCancellable`）。
- DAO 新增条件更新（claimQueued/reclaimDownloading/updateStateIfActive/updateProgressIfDownloading/updateProgressIfState 等），无 schema 变更。
- 下载 HTTP 改为可取消 OkHttp enqueue + `suspendCancellableCoroutine`，取消时 cancel Call、关闭 body；取消后不再长期占用并发许可。
- `DownloadConcurrencyLimiter` 按 `downloads.maxConcurrentChapters` 动态限流，临时调低不提前释放已运行任务；`demo` 本地页使用 `NetworkType.NOT_REQUIRED`。
- 可恢复：按章节目录校验完整页前缀（存在、大小上限、图片魔数、路径安全），暂停/继续复用已验证前缀，失败/终态只保留有效文件；UI 暂停文案改为“继续会从已完成页接着下载”，暂停/失败按钮描述区分“继续下载/重试下载”。
- JM 隔离：`data/source/jmcomic/**` 与 JM 单测分别迁至 `app/src/debug` / `app/src/testDebug`；main 仅保留 `JmComicProvider` 接口，debug 提供真实 clients/source/`jmimg://` fetcher，release 提供空实现——release 无 JM 类、密钥、cookie、client 或 fetcher。`SourceRegistry.get` 未知来源抛 `SourceException.NotFound` 不再回退咚漫；启动时失效 active source 回退咚漫，其余调用方已有异常处理。
- 测试：DownloadCoordinatorTest（含取消/控制原子性回归）、DownloadDaoTransitionsTest、DownloadRepositoryStateTest、SourceRegistryTest。

## 4. 其他 UI 修复

- `SearchResultsScreen` 底部加载更多失败重试改调 `loadMore()`：保留已有结果、总数、hasMore 与滚动位置，仅从当前结果数 offset 再次请求；首屏错误仍走 `retry()`。`SearchResultsViewModelTest` 增回归。
- Explore `FilterSheet`：LazyColumn 使用 `weight(1f, fill=false) + heightIn(max=460.dp)`，底部取消/应用固定，短列表自适应；筛选标签与 testTag 不变。
- Library 增加 `BackHandler`，优先级：移除确认弹窗 → 单本菜单 → 排序菜单 → 多选模式 → 默认返回；提取 `libraryBackAction` 单测覆盖。
