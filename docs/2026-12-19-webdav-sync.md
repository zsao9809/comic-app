# Android 跨端同步（WebDAV · baimiao-sync v1）— 2026-12-19

| 项 | 值 |
|---|---|
| 状态 | 已实现并通过云端验证（同步核心 run `50483671205` / `preview.107`；UI 改版 run `50493573218` / `preview.108`；UI 简化 run `50503095849` / `preview.109`；快捷按钮紧凑化与首页卡片调整 run `50510431731` / `preview.110`） |
| 协议 | 桌面端 `docs/SYNC_PROTOCOL.md`（`baimiao-sync` v1；含 §10 Android 对齐结论与 §11 验收清单） |
| 范围 | 仅 `library`（`bookshelf`）、`history`、`chapter_progress`（`chapterProgress`）三张表 |
| 不同步 | 搜索历史、设置 / 主题 / 默认源 / 成人确认、下载、图片缓存、`comic_cache`、WebDAV 配置与凭据 |
| 数据库 | 无实体 / 版本 / 迁移变更；`Daos.kt` 仅新增 `clear()` 与 `all()` 查询 |
| 依赖 | 无新增依赖（OkHttp、Room、Compose / SAF、Android Keystore） |
| 测试 | 同步相关 JVM / Robolectric 测试 156 个（后端 98 + UI / ViewModel / 文件名 / URI 58）；全树 593 个单元 / Robolectric + 6 个仪器化测试 |

## 1. 文件与分层

- 核心契约与模型：`data/sync/SyncContract.kt`、`SyncModels.kt`。
  对外接口为 `SyncCoordinator`（`loadSavedConfig / saveConfig / testConnection / synchronize / upload / downloadMerge / exportBackup / importMerge / overwriteImport / clearLocalSyncData`），由 `AppContainer.syncManager` 提供；UI 只依赖此接口。
- 严格编解码：`SyncCodec.kt`、`SyncValidator.kt`。
  手工解析 `JsonElement` 以区分缺失、`null`、错误类型与越界整数，不依赖宽松的 `@Serializable` 默认值。
- 本地三表读写：`SyncRepository.kt`（Room `withTransaction`）。
- WebDAV 网络与配置：`WebDavClient.kt`、`WebDavConfigValidator.kt`、`WebDavConfigStore.kt`。
- 恢复快照与 SAF 文件：`SyncRecoveryStore.kt`、`SyncDocumentStore.kt`、`SyncDocumentStreams.kt`。
- 流程编排：`SyncManager.kt`。
- UI / 导航：`ui/screens/settings/SyncScreen.kt`、`SyncViewModel.kt`（共享摘要 / 操作会话）、`SyncConfigScreen.kt`、`SyncConfigViewModel.kt`（配置表单）、`ui/screens/profile/ProfileScreen.kt`（我的 → 同步与备份快捷区）；路由 `profile/sync` 与 `profile/sync/config`（`Destinations.SYNC` / `SYNC_CONFIG`），`BaimiaoViewModelFactory` 注入 `container.syncManager`；设置页不再保留同步入口。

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
- **凭据**：保存于独立私有 `SharedPreferences`（`baimiao_webdav_config`，不进入设置 DataStore）；密码使用 Android Keystore AES-GCM（`AES/GCM/NoPadding`，随机 IV）加密，密文与 IV 分开存放；`load/save` 有互斥锁，密钥创建串行化。保存时若密码框留空则复用已保存密码（不裁剪输入密码，允许空格）；提供新密码可直接覆盖损坏的旧密码条目；配置校验要求非空用户名与非空密码。已保存密码不写入同步包、导出文件、日志、错误消息或 `SyncUiState` / `SyncConfigUiState`；配置页仅在路由作用域 `SyncConfigUiState.passwordInput` 暂存当前输入，保存成功后清空。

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

## 6. UI / 导航（2026-12-19 改版，含最终简化）

- **我的页入口**：`ProfileScreen` 在「阅读」与「偏好与设置」之间新增「同步与备份」分组。`WebDAV` 行右侧显示 `已配置` / `未配置`（加载中留空避免闪烁），整行可点进入详情页；该行使用独立布局：保留 48dp 点击区但内容靠下、文字底部距行底约 3dp（不直接复用通用列表行的 13dp 上下内边距）。配置后在行下显示**正常三等分紧凑按钮**（无图标，间距 8dp，可视高 34dp、圆角 4dp、13sp，最多两行，外层 48dp 触控热区）：`双向同步` 为 `indigoSoft` 底 + 靛蓝 SemiBold，`上传云端` / `下载合并` 为 `paperRaised` 底 + 0.8dp 浅墨描边 + 墨色字；文字到按钮可视间距约 10dp。三个快捷操作与详情页共享同一把操作锁，进行中禁用并在下方显示进度行（`profile_sync_progress`，间距 6dp），结果通过我的页底部 snackbar 提示。未配置时隐藏三个按钮，显示「配置 WebDAV 后可在这里直接同步」提示（顶部 4dp）。快捷上传 / 下载经用户确认不弹二次确认；共享 Activity 作用域 `SyncViewModel` + 路由 `profile/sync`。
- **同步详情页 `profile/sync`**：`SubpageHeader("跨端同步")` 仅保留返回 + 标题（右上「配置」与「更多操作」弹层均已移除）。加载中只显示带边框状态卡的紧凑「正在读取配置…」；已配置显示 `WebDAV` + `已配置` + chevron、服务器 host 与单行同步文件路径；未配置显示 `WebDAV` + `未配置` + chevron 与「点击填写服务器地址与账号」。整块状态卡可点进入配置页，视觉为 `paperRaised` 底、1dp `rule` 描边、4dp 圆角、14dp 内边距，无灰底紧贴文字。
  - 配置后显示「云端」组：`双向同步`（indigo SemiBold，说明「下载合并后上传最新数据」）、`上传云端`（「用本机数据覆盖云端」，保留覆盖确认）、`下载合并`（「只下载合并，不上传」）。
  - 始终显示「本地」组：`导出备份`（「导出三张同步表为 JSON」）、`导入合并`（「合并到本机，较旧记录不覆盖」）、`覆盖导入`（「清空本地后按备份导入」，朱砂色标题 + 选择文件后确认）、`清空本地同步数据`（「仅清空三张同步表」，朱砂色标题 + 确认）。
  - 所有操作均为扁平列表行（行高 ≥56dp、标题 bodyLarge、说明 bodySmall 单行 `maxLines = 1` 省略、右侧 18dp chevron、行间 `Hairline`），不再有整宽主按钮或底部弹层；状态卡到第一组 14dp、两组之间 18dp；页尾仅一行「仅同步书架、历史、进度；删除不传播，不自动同步」。进行中在页头下固定显示进度行并禁用操作。
- **配置子页 `profile/sync/config`**：独立「WebDAV 配置」页，`SyncConfigViewModel` 为路由作用域。**配置加载完成前不组合表单**（只显示页头下固定进度行「正在读取配置…」），数据到位后字段带值首次出现；输入框改用**静态标签 + `BasicTextField` 自绘 48dp 紧凑框**（`paperRaised` 底、0.8dp 边框、4dp 圆角，聚焦靛蓝、朱砂光标），彻底去掉浮动 label 动画与标签背景色块。字段：`服务器地址`、`用户名`、`密码`（已保存时框内占位「已保存，留空保持不变」；输入新密码后显示圆点与显示/隐藏图标）。**远程目录与文件名**作为一个可展开行（摘要 `Baimiao / baimiao-sync.json`，无独立「服务器 / 高级」分组标题）。底部并排紧凑按钮：`测试连接`（描边在左）与 `保存配置`（靛蓝在右），各最小 48dp、间隔 10dp；不再显示 HTTPS / Keystore 长段脚注、密码重复说明或测试连接说明（安全说明保留在隐私政策）。保存 / 测试期间固定进度行、禁用字段并拦截系统返回与标题栏返回；加载配置期间可返回。保存成功 `configSavedCounter` 触发单次 `onSaved()` 刷新共享 `SyncViewModel`（`showSavedMessage = true`）并返回详情页，显示「WebDAV 配置已保存」。已保存密码不进入任何 UI 状态，仅当前密码输入暂存于 `SyncConfigUiState.passwordInput` 并在保存成功后清空；错误只显示脱敏后的可读 `SyncException` 消息。
- **设置页**：原「跨端同步」分组与 `onSync` 参数已移除，避免双入口。
- **主要 testTag**：我的页 `profile_sync`、`profile_sync_synchronize`、`profile_sync_upload`、`profile_sync_download`、`profile_sync_progress`、`profile_sync_hint`；详情页 `sync_screen`、`sync_status`、`sync_status_loading`、`sync_configure_empty`（未配置卡片内说明文字 tag，整卡入口为 `sync_status`）、`sync_progress`、`sync_synchronize`、`sync_upload`、`sync_download_merge`、`sync_export`、`sync_import_merge`、`sync_overwrite_import`、`sync_clear_local`、`sync_v1_note` 及既有确认弹窗 tags；配置页 `sync_config_screen`、`sync_config_progress`、`sync_server_url`、`sync_username`、`sync_password`、`sync_advanced_toggle`、`sync_remote_dir`、`sync_file_name`、`sync_save_config`、`sync_test_connection`。已移除 `sync_config_entry`、`sync_more_actions`、`sync_more_sheet`。

## 7. 独立复核与边界

独立复核（fresh-context，无本地 Gradle 构建）按协议 §11 分三路执行：同步包 / 合并 / 恢复、WebDAV / 凭据 / 操作语义、UI / 导航 / DI；发现并修复的阻塞项与重要边界：

1. **恢复快照轮换非原子**：`latest.json` 提交失败时 `previous.json` 已被覆盖或创建。现已改为预读 / 备份旧 `previous` + 失败回滚 + 临时文件清理，并在 `SyncRecoveryStoreTest`、`SyncManagerTest` 补失败注入测试（包括首次轮换、已有 previous、备份写失败、回滚失败诚实报错）。
2. **`serverUrl` 控制字符 / 反斜杠绕过**：现在解析前拒绝任意 ISO 控制字符与 `\`；补充公开 `WebDavClient` 入口拒绝测试。
3. **空白凭据与配置边界**：校验器要求非空用户名 / 非空原始密码（允许空格密码）；配置存储支持留空复用、错误类型旧条目覆盖、互斥访问；配置表单 ViewModel 不再裁剪密码，非 `SyncException` 错误使用可读兜底。
4. **请求取消**：OkHttp 响应与正文读取纳入可取消协程回调，取消会关闭流；补充响应体阻塞取消测试。
- 终检又修正 `SyncRepositoryTest` 一处合并计数断言（2 条来源记录中 1 条插入、1 条替换），并把 `remoteDir` 控制字符校验提前到 `trim()` 之前。

已知边界：

- v1 无墓碑、无 ETag / `If-Match`、无并发锁与自动后台同步；删除不会传播，旧记录可能在另一端重新出现；桌面端独有字段在 Android 胜出后按协议回退为默认值 / `null`。
- 真实 Android Keystore 行为与 Rom / 设备差异依赖 Robolectric 与 CI 构建验证；桌面端 ↔ Android 真机往返仍需在两端构建后按 §11 做一次人工互操作验收。
- 已保存配置暂无独立「清除配置」按钮；覆盖保存可更新地址 / 凭据，彻底移除需清除应用数据或卸载（隐私说明已注明）。
- 我的页与详情页共享 Activity 作用域 `SyncViewModel`：进行中的同步 / 文件操作切换页面后继续运行并共享锁与进度，进程结束才会丢失；配置页保存 / 测试期间阻止返回，配置加载期间可正常返回；保存成功后返回详情页并提示「WebDAV 配置已保存」。
- 我的页快捷按钮中的上传云端 / 下载合并经用户确认不弹二次确认直接执行；详情页上传云端仍保留覆盖确认，覆盖导入与清空本地三表仍保留确认弹窗。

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
| `SyncViewModelTest` | 25 | 共享配置摘要、刷新 / 保存后提示、同步 / 上传 / 下载 / 文件操作、进度 / 锁、取消与脱敏 |
| `SyncConfigViewModelTest` | 25 | 配置表单加载、慢加载保护、保存 / 复用密码 / 空格密码、测试连接不保存、锁与脱敏 |
| `SyncViewModelUriTest` | 6 | Robolectric `Uri` 文件操作路径 |
| `SyncExportFileNameTest` | 2 | 导出文件名格式与补零 |

共 **156** 个同步相关测试；全树 JVM / Robolectric 测试 **593** 个（`app/src/test` 511 + `app/src/testDebug` 82，76 个测试类）与仪器化 **6** 个。CI 见 `.github/workflows/android.yml` 的 `verify`（`testDebugUnitTest` 包含主源集与 `testDebug` 源集、Lint、debug / release APK、androidTest APK）。2026-12-19 云端 run `50483671205`（同步核心，570 个测试）、run `50493573218`（UI 改版，593 个测试）与 run `50503095849`（UI 最终简化，593 个测试）的 `verify` 与 `Publish technical preview` 均通过，分别发布 `1.0.0-preview.107`（`versionCode=107`）、`1.0.0-preview.108`（`versionCode=108`）与 `1.0.0-preview.109`（`versionCode=109`）；2026-12-20 云端 run `50510431731`（我的页三等分紧凑按钮 + 首页封面详情入口，593 个测试）通过并发布 `1.0.0-preview.110`（`versionCode=110`）；均未运行 Emulator Compose QA。
