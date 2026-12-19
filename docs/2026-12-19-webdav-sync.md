# Android 跨端同步（WebDAV · baimiao-sync v1）— 2026-12-19

| 项 | 值 |
|---|---|
| 状态 | 已实现并通过云端验证（run `50483671205`，发布 `1.0.0-preview.107`） |
| 协议 | 桌面端 `docs/SYNC_PROTOCOL.md`（`baimiao-sync` v1；含 §10 Android 对齐结论与 §11 验收清单） |
| 范围 | 仅 `library`（`bookshelf`）、`history`、`chapter_progress`（`chapterProgress`）三张表 |
| 不同步 | 搜索历史、设置 / 主题 / 默认源 / 成人确认、下载、图片缓存、`comic_cache`、WebDAV 配置与凭据 |
| 数据库 | 无实体 / 版本 / 迁移变更；`Daos.kt` 仅新增 `clear()` 与 `all()` 查询 |
| 依赖 | 无新增依赖（OkHttp、Room、Compose / SAF、Android Keystore） |
| 测试 | 新增同步相关 JVM / Robolectric 测试 133 个（后端 98 + UI / ViewModel / 文件名 / URI 35）；全树 570 个单元 / Robolectric + 6 个仪器化测试 |

## 1. 文件与分层

- 核心契约与模型：`data/sync/SyncContract.kt`、`SyncModels.kt`。
  对外接口为 `SyncCoordinator`（`loadSavedConfig / saveConfig / testConnection / synchronize / upload / downloadMerge / exportBackup / importMerge / overwriteImport / clearLocalSyncData`），由 `AppContainer.syncManager` 提供；UI 只依赖此接口。
- 严格编解码：`SyncCodec.kt`、`SyncValidator.kt`。
  手工解析 `JsonElement` 以区分缺失、`null`、错误类型与越界整数，不依赖宽松的 `@Serializable` 默认值。
- 本地三表读写：`SyncRepository.kt`（Room `withTransaction`）。
- WebDAV 网络与配置：`WebDavClient.kt`、`WebDavConfigValidator.kt`、`WebDavConfigStore.kt`。
- 恢复快照与 SAF 文件：`SyncRecoveryStore.kt`、`SyncDocumentStore.kt`、`SyncDocumentStreams.kt`。
- 流程编排：`SyncManager.kt`。
- UI / 导航：`ui/screens/settings/SyncScreen.kt`、`SyncViewModel.kt`；设置页新增「跨端同步（WebDAV）」入口，路由 `settings/sync`（`Destinations.SYNC`），`BaimiaoViewModelFactory` 注入 `container.syncManager`。

## 2. baimiao-sync v1 校验与导出

- 固定 `format="baimiao-sync"`、`formatVersion=1`；未知版本给出可读提示（版本过新）。`source` 导出写 `"android"`，读取接受任意非空字符串；`exportedAt` 允许缺失，存在时必须是非负 JSON 整数，写入端始终输出。
- 原始 UTF-8 JSON 上限 **32 MiB**（导出与 SAF / WebDAV 读取同样限制）；超限在解码前拒绝。
- `tables` 必须是 JSON 对象；缺失表按空数组；存在的表必须是数组，逐项必须是对象；`summary` 与未知字段忽略。未知 `status` / `contentRating` 枚举整包拒绝，不静默降级。
- 整数、布尔、字符串、数组逐字段严格校验：时间戳必须是非负 JSON 整数（拒绝字符串、小数、负数、布尔）；`pageCount > 0` 要求 `pageIndex < pageCount`，`pageCount == 0` 要求 `pageIndex == 0`。
- 三表必填 / 可选字段按协议 §3.3–§3.6；`chapterProgress.mangaTitle/chapterTitle` 必填但允许 `""`。
- 先校验全部记录，再对同表重复主键按出现顺序后者覆盖前者；写入端与导出结果禁止重复主键。导出按主键升序（Unicode 码点比较）稳定排序。
- Android 字段映射：
  - `bookshelf.comic.id → library.mangaId`；Android 缺失的 `followedCount` / `comic.updatedAt` 导出为 `null`，导入忽略（Android 胜出时桌面端回退这些字段差异）。
  - `history.mangaTitle → comicTitle`、`coverUrl → comicCoverUrl`；缺失作者、简介、状态、标签、章节序号、纵向偏移按协议默认值导出（`null` / `"unknown"` / `[]` / `0`），导入忽略 Android 存储不了的桌面字段。
  - `chapter_progress` 导出 `verticalOffset=0`、`markedRead=false`；导入忽略两者，`completed` 与 `markedRead` 不互转。
- 导出始终包含三张表 **全部**记录；历史页的 60 条仅是展示查询上限，不会裁剪同步数据。

## 3. LWW 合并与本地事务

`SyncRepository.mergePackage` 在单个 `withTransaction` 中按三张表各自主键合并：

| 场景 | 行为 |
|---|---|
| 本地不存在 | 插入来源记录 |
| 来源 `updatedAt` 严格大于本地 | 整条记录覆盖（不做字段级合并） |
| 来源 `updatedAt` 等于或小于本地 | 保留本地 |
| 来源数据非法 | 解码 / 校验阶段整包拒绝，数据库不写入 |

- `updatedAt` 均为来源记录自带时间戳，不使用本地当前时间。
- 覆盖导入 `overwritePackage` 在同一事务内清空三表再按原主键、原时间戳导入；事务异常由 Room 回滚。
- `clearLocalSyncData` 只清三张表，不触碰 `downloads`、`search_history`、DataStore、配置、恢复快照、缓存或云端。

## 4. WebDAV、凭据与安全

- **仅 HTTPS**：`serverUrl` 必须 `https://`，`http://` 硬拒绝；拒绝 query / fragment / userinfo / 反斜杠 / 任意 ISO 控制字符；保留路径前缀并补尾 `/`。`remoteDir` 去首尾 `/`、缺省 `Baimiao`，拒绝空段 / `.` / `..` / `\` / 控制字符；`fileName` 缺省 `baimiao-sync.json`，拒绝空、`.`、`..`、路径分隔符、控制字符。路径段以 UTF-8 URL 编码后拼接。
- **客户端**：专用 `syncOkHttpClient`（connect 15s / read 30s / write 60s，`followRedirects(false)`、`followSslRedirects(false)`）；每次请求独立 Basic Auth，无请求日志、不转发到其他主机。
- **测试连接**：规范化地址上 `OPTIONS`；`405/501` 时回退 `PROPFIND Depth: 0`；`2xx/207` 成功；不发送 `MKCOL`、不创建目录、不保存配置。
- **读取**：`GET` 仅接受 `200`；`404` 视为云端尚无文件；其他状态映射为可读中文错误（认证 / 权限 / 地址 / 服务端 / 网络 / 格式）；响应流与 `Content-Length` 均受 32 MiB 上限约束；协程取消会取消 OkHttp `Call` 并关闭响应流。
- **写入**：`PUT` 成功码 `200/201/204`；`Content-Type: application/json; charset=utf-8`；写前递归 `MKCOL`（`201` 成功、`405` 已存在、`409` 先建父目录再重试，带深度保护）；v1 不发送 `ETag` / `If-Match`，没有 `DELETE`。
- **凭据**：保存于独立私有 `SharedPreferences`（`baimiao_webdav_config`，不进入设置 DataStore）；密码使用 Android Keystore AES-GCM（`AES/GCM/NoPadding`，随机 IV）加密，密文与 IV 分开存放；`load/save` 有互斥锁，密钥创建串行化。保存时若密码框留空则复用已保存密码（不裁剪输入密码，允许空格）；提供新密码可直接覆盖损坏的旧密码条目；配置校验要求非空用户名与非空密码。密码不写入同步包、导出文件、日志、错误消息或 `SyncUiState`。

## 5. 操作语义（协议 §6 / §7）

| 操作 | 流程与失败语义 |
|---|---|
| 双向同步 `synchronize` | `GET`（`404` 按空包并标记新建）→ 整包解码校验 → 单事务 LWW 合并 → 导出全量本地包 → `MKCOL` → `PUT`。`GET` / 校验 / 合并失败不改本地也不 `PUT`。合并提交后若导出或上传失败不回滚本地，提示「本地已合并，但上传云端失败：原因。可重试“上传云端”或再次同步。」 |
| 上传云端 `upload` | 直接导出本地全量三表并 `PUT` 覆盖云端，不先 `GET`；云端独有的旧记录会消失（UI 二次确认明确说明）。 |
| 下载合并 `downloadMerge` | `GET` → 校验 → LWW 合并；`404` 或格式错误不改本地，不 `PUT`。 |
| 导出备份 `exportBackup` | 通过 SAF `CreateDocument("application/json")` 写出同一 `baimiao-sync` v1 JSON；默认文件名 `baimiao-sync-YYYYMMDD-HHmm.json`。 |
| 导入合并 `importMerge` | SAF 读取（32 MiB 上限）→ 整包校验 → LWW 合并；不写云端；失败不改本地。 |
| 覆盖导入 `overwriteImport` | SAF 读取并整包校验 → 写恢复快照 → 单事务清空三表并原样导入；任一步失败中止且不改当前数据库。UI 二次确认说明清空三表与恢复快照位置。 |
| 清空本地同步数据 `clearLocalSyncData` | 独立入口 + 二次确认，仅清三张同步表；不删除配置、云端、恢复快照、搜索、下载或缓存。 |
| 测试连接 `testConnection` | 仅探测规范化 `serverUrl`，不创建目录、不保存配置。 |

### 恢复快照与原子轮换

- 目录 `filesDir/recovery/`，同一 `baimiao-sync` v1 格式：新快照写 `latest.json`，旧 `latest.json` 轮转为 `previous.json`。
- 写入前先把「新 `latest` 临时文件、旧 `latest` 的轮转副本、旧 `previous` 的备份（若存在）」全部落盘并 flush；先提交 `previous.json`，再原子替换 `latest.json`。
- 若 `latest.json` 提交失败而 `previous.json` 已变化：旧 `previous` 存在则从备份恢复原始字节，不存在则删除新建的 `previous`；若回滚本身也失败，返回明确的「旧快照回滚失败，已中止覆盖导入，本地数据库未改动」错误并保留 suppressed cause。首份快照失败时不会创建 `previous.json`；临时文件在成功、失败、取消路径均清理。
- 恢复快照成功之后才进入数据库覆盖事务；恢复阶段失败不会清空任何本地数据。

## 6. UI / 导航

- 入口：设置页「数据与隐私」区域新增「跨端同步（WebDAV）」行 → `settings/sync`，子页标题「跨端同步」+ 返回。
- 配置卡：WebDAV 地址、用户名、密码（掩码 + 显示/隐藏切换，留空复用已保存凭据）、远程目录（默认 `Baimiao`）、同步文件名（默认 `baimiao-sync.json`）；「保存配置」「测试连接」。已保存密码不进入 `SyncUiState`，只保存在 ViewModel 私有字段；慢速初始加载不会覆盖用户已编辑字段。错误只展示 `SyncException` 的可读中文消息（经过密码 / Authorization 脱敏），其他异常使用操作级兜底文案。
- 操作区：双向同步、上传云端（二次确认：整文件覆盖、云端独有记录会消失、无并发锁）、下载合并、导出备份、导入合并、覆盖导入（二次确认：清空三表、写恢复快照）、清空本地同步数据（二次确认：仅三表 + v1 删除不传播说明）。
- 页面底部提示 v1 边界：无墓碑（一端删除不会传播到另一端，旧记录可能重新出现）、无 ETag / 并发锁、不做自动后台同步。进行中显示固定进度行并禁用字段 / 按钮，提示保持网络并停留在本页；`isBusy` / `isTesting` 锁防止重入。
- 主要 testTag：`settings_sync`、`sync_screen`、`sync_progress`、`sync_server_url`、`sync_username`、`sync_password`、`sync_remote_dir`、`sync_file_name`、`sync_save_config`、`sync_test_connection`、`sync_synchronize`、`sync_download_merge`、`sync_upload`、`sync_export`、`sync_import_merge`、`sync_overwrite_import`、`sync_clear_local`。

## 7. 独立复核与边界

独立复核（fresh-context，无本地 Gradle 构建）按协议 §11 分三路执行：同步包 / 合并 / 恢复、WebDAV / 凭据 / 操作语义、UI / 导航 / DI；发现并修复的阻塞项与重要边界：

1. **恢复快照轮换非原子**：`latest.json` 提交失败时 `previous.json` 已被覆盖或创建。现已改为预读 / 备份旧 `previous` + 失败回滚 + 临时文件清理，并在 `SyncRecoveryStoreTest`、`SyncManagerTest` 补失败注入测试（包括首次轮换、已有 previous、备份写失败、回滚失败诚实报错）。
2. **`serverUrl` 控制字符 / 反斜杠绕过**：现在解析前拒绝任意 ISO 控制字符与 `\`；补充公开 `WebDavClient` 入口拒绝测试。
3. **空白凭据与配置边界**：校验器要求非空用户名 / 非空原始密码（允许空格密码）；配置存储支持留空复用、错误类型旧条目覆盖、互斥访问；`SyncViewModel` 不再裁剪密码，非 `SyncException` 错误使用可读兜底。
4. **请求取消**：OkHttp 响应与正文读取纳入可取消协程回调，取消会关闭流；补充响应体阻塞取消测试。
- 终检又修正 `SyncRepositoryTest` 一处合并计数断言（2 条来源记录中 1 条插入、1 条替换），并把 `remoteDir` 控制字符校验提前到 `trim()` 之前。

已知边界：

- v1 无墓碑、无 ETag / `If-Match`、无并发锁与自动后台同步；删除不会传播，旧记录可能在另一端重新出现；桌面端独有字段在 Android 胜出后按协议回退为默认值 / `null`。
- 真实 Android Keystore 行为与 Rom / 设备差异依赖 Robolectric 与 CI 构建验证；桌面端 ↔ Android 真机往返仍需在两端构建后按 §11 做一次人工互操作验收。
- 已保存配置暂无独立「清除配置」按钮；覆盖保存可更新地址 / 凭据，彻底移除需清除应用数据或卸载（隐私说明已注明）。
- 操作进行中仍可返回上一页；返回会清理本页 ViewModel 并取消正在进行的请求（进度行已提示停留在本页）。

## 8. 测试

| 测试类 | 数量 | 覆盖 |
|---|---:|---|
| `SyncCodecTest` | 14 | 严格字段 / 枚举 / 整数 / 页码 / 版本、排序、32 MiB、Android 默认值与往返 |
| `SyncRepositoryTest` | 10 | Robolectric + 内存 Room：LWW 插入 / 严格大于覆盖 / 平局保留、整条覆盖、覆盖导入、清空三表 |
| `SyncRecoveryStoreTest` | 12 | 首份快照、existing previous 轮换、各提交 / 备份失败回滚、回滚失败、临时文件清理 |
| `SyncManagerTest` | 19 | 各操作成功 / 失败 / 404 / 部分失败 / 未改动本地 / 清空三表 / 配置校验 / 进度计数 |
| `WebDavClientTest` | 19 | MockWebServer：OPTIONS / PROPFIND 回退、GET / 404 / 上限、PUT 状态码、递归 MKCOL 409、无重定向、认证头数量、取消、不泄露凭据 |
| `WebDavConfigValidatorTest` | 6 | HTTPS / URL 规范化 / 路径规则 / 控制字符 / 反斜杠 / 凭据 |
| `WebDavConfigStoreTest` | 11 | 加密存取、留空复用、空格密码、损坏 / 错误类型条目、覆盖恢复、并发边界 |
| `SyncDocumentStoreTest` | 7 | SAF 读取上限、精确边界、错误与写入关闭流 |
| `SyncViewModelTest` | 28 | 加载 / 保存 / 复用密码 / 空格密码 / 防止慢加载覆盖 / 锁与重入 / 脱敏 / 兜底错误 |
| `SyncViewModelUriTest` | 5 | Robolectric `Uri` 文件操作路径 |
| `SyncExportFileNameTest` | 2 | 导出文件名格式与补零 |

共 **133** 个同步相关测试；全树 JVM / Robolectric 测试 **570** 个（`app/src/test` 488 + `app/src/testDebug` 82，75 个测试类）与仪器化 **6** 个。CI 见 `.github/workflows/android.yml` 的 `verify`（`testDebugUnitTest` 包含主源集与 `testDebug` 源集、Lint、debug / release APK、androidTest APK）。2026-12-19 云端 run `50483671205` 的 `verify` 与 `Publish technical preview` 均通过，发布 `1.0.0-preview.107`（`versionCode=107`）；本次未运行 Emulator Compose QA。
