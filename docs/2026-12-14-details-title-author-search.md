# 详情页：长标题展开 + 作者搜索 — 实施方案

| 项 | 值 |
|---|---|
| 状态 | **已评审，实现中**（目标 preview.68） |
| 目标版本 | `1.0.0-preview.68` |
| 影响范围 | 详情页 UI、发现页传参、导航辅助；**不改数据模型、无数据库迁移** |
| 修改日期 | 2026-12-14 |

---

## 变更记录

- **2026-12-16**：导航与回退行为已按成熟多 Tab 导航模型调整（见 [2026-12-16-navigation-backstack.md](2026-12-16-navigation-backstack.md)）：详情页作者/标签改为压在详情之上的独立「搜索结果」页，默认按该详情作品的内容源查询且不切换全局活动源；返回回到详情，发现页 Tab 状态不受影响。下文中 §4.4 的“按当前活动源”、§4.5 的“清栈跳发现/返回回首页”与对应验收项已不再适用；长标题展开、作者/标签可点与源能力校验仍有效。
- **2026-12-14**：多作者搜索由“取第一个作者”改为“搜索完整作者串”（如 `A / B` → 搜索 `A / B`）。

---

## 1. 背景

详情页（`DetailsScreen`，带封面/简介/章节列表的页面）目前有两个体验问题：

1. 标题固定最多 2 行、超出显示省略号，用户无法看到完整标题；
2. 作者只是纯文本，无法快速"以作者为关键词"找到同作者作品。

本方案只做这两件事，不改变详情页其他布局与交互。

---

## 2. 需求对齐结论（已确认）

| # | 需求 | 结论 |
|---|---|---|
| 1 | 标题最多 2 行，点击被截断的标题可展开 | ✅ |
| 2 | 展开是**原位覆盖**，前两行与原标题完全重合，无省略号，向下继续换行 | ✅ |
| 3 | 浮层要有"叠在屏幕上"的视觉区分（背景微差、不同色边框、阴影） | ✅ |
| 4 | 展开时页面其他内容不动 | ✅ |
| 5 | 点浮层外 / 返回键 / 页面滚动 → 收起，恢复原样 | ✅ |
| 6 | 未截断的标题点击无反应 | ✅ |
| 7 | 超长标题（>5 行）浮层内部滚动 | ✅ |
| 8 | 作者非空才可点，视觉**只提亮**，无下划线、无图标 | ✅ |
| 9 | 多作者直接搜索完整作者串（如 `A / B` → 搜索 `A / B`），不取第一个 | ✅ |
| 10 | 搜索前清空已有筛选，相关度排序，按当前活动内容源搜索 | ✅ |
| 11 | 跳转发现页并显示搜索结果，底部"发现"Tab 高亮 | ✅ |
| 12 | **清空详情页之前的回退栈**：返回键回首页，不回详情页 | ✅ |
| 13 | 旋转/进程恢复不重复触发搜索 | ✅ |

---

## 3. 功能一：长标题点击原位展开

### 3.1 交互规格

| 场景 | 行为 |
|---|---|
| 标题未被截断（`hasVisualOverflow == false`） | 不可点击，无任何反馈 |
| 标题被截断 | 点击后在**原位置覆盖**弹出完整标题卡片；卡片向下延伸，页面布局不变 |
| 再次点击标题 | 收起 |
| 点击浮层以外区域 | 收起（`Popup(focusable = true)` 的 outside tap） |
| 按返回键 | 收起（浮层消费返回，不发生页面返回） |
| 详情页列表开始滚动 | 自动收起，避免浮层悬空 |
| 标题内容变化（如切换页面） | 重置展开状态 |
| 旋转屏幕 | 收起（`remember` 状态随 Activity 重建重置） |

### 3.2 视觉设计（"浮在屏幕上"）

| 属性 | 设计 |
|---|---|
| 背景色 | 头部面板 `#263A57` 提亮一档 → `#2E4363`（不透明） |
| 文字 | 与标题一致：`displaySmall`、`#F7F3E9`、相同行高 |
| 边框 | 1dp，暖白 `#F4F1E8` @ 35% 或靛蓝强调色（二选一，实现时按实际观感微调） |
| 阴影 | elevation 6dp + 圆角 6dp |
| 出现/消失 | 轻微 fade + scale（可选，实现成本低） |

**前两行逐像素重合的关键**：

```
原卡片外扩 padding（例如 12dp）
┌──────────────────────────────┐  ← 背景/边框/阴影从这里开始
│  ┌────────────────────────┐  │
│  │ 标题文字（内缩 12dp）    │  │  ← 文字起点 = 原标题文字起点
│  │ 前两行与原标题完全重合    │  │
│  │ 第 3 行起继续换行……      │  │
│  └────────────────────────┘  │
└──────────────────────────────┘
```

- 浮层内容区的**文字原点**必须等于原 `Text` 的文字原点；
- 实现：卡片锚点 = `标题矩形 - padding`，卡片内部 `padding(padding)`，两边抵消 → 文字逐像素对齐；
- 宽度 = 标题宽度，所以换行位置也一致（前两行内容一致，仅省略号处不同）。

### 3.3 实现要点

新增 `app/src/main/java/com/baimiao/reader/ui/components/ExpandableTitle.kt`：

```kotlin
@Composable
fun ExpandableTitleText(
    text: String,
    style: TextStyle,
    color: Color,
    maxLines: Int = 2,
    collapseSignal: Boolean,          // 列表滚动时传 true → 自动收起
    modifier: Modifier = Modifier,
)
```

内部逻辑：

1. `Box` 包住原 `Text`；`Text` 保持 `maxLines + Ellipsis`，`onTextLayout = { truncated = it.hasVisualOverflow }`；
2. 仅 `truncated` 时给 `Text` 加 `clickable { expanded = true }`，并加 `semantics { role = Role.Button }`；
3. 展开时在 `Box` 内放 `Popup`：
   - `PopupProperties(focusable = true)` → 外部点击/返回键自动 `onDismissRequest`；
   - 自定义 `PopupPositionProvider`：锚定标题矩形，宽 = 标题宽 + 2×padding，高 = `min(内容高, 窗口高 45%)`，限制在窗口内；
   - 内容 `Column(verticalScroll)` + 卡片样式（背景/边框/阴影/圆角）；
   - `Popup` 内文字样式 = 传入的 `style`（与原标题一致）。
4. 收起来源：`onDismissRequest`、再次点击、`collapseSignal` 变 true、`text` 变化；
5. 坐标换算：`onGloballyPositioned` 拿到标题 `boundsInWindow()`，`LocalDensity` 转 px；`PopupPositionProvider` 返回 `IntOffset(anchor.left - padPx, anchor.top - padPx)`。

`DetailsScreen.kt` 改动：

- `DetailsScreen` 已有 `listState`，新增：
  ```kotlin
  val isListScrolling by remember { derivedStateOf { listState.isScrollInProgress } }
  ```
- `MangaHero` 增加 `collapseTitleExpansion: Boolean` 参数；
- 把标题 `Text`（当前 `DetailsScreen.kt` L530-536）替换为 `ExpandableTitleText`，`collapseSignal = collapseTitleExpansion`；
- 其余布局（封面、作者行、简介、章节列表）不动。

### 3.4 边界情况

| 情况 | 处理 |
|---|---|
| 标题极长（10+ 行） | 卡片最大高度 45% 窗口，内部滚动 |
| 标题很短未截断 | 不可点、无浮层 |
| 横屏/小窗/分屏 | 优先向下，空间不足时向上翻并夹在窗口内 |
| 点击浮层下方内容 | 视为 outside tap，先收起浮层（不穿透触发下层点击，`focusable` 保证） |
| 深色详情头部 vs 浅色 App 主题 | 浮层使用固定深蓝底 + 白字，两种主题下对比一致 |
| 无障碍 | 截断标题带 button 语义；浮层文字可读 |

### 3.5 验收清单

- [ ] 长标题（2 行截断）点击 → 原位出现覆盖卡片，前两行与原标题重合
- [ ] 卡片明显"浮起"（背景色差 + 边框 + 阴影）
- [ ] 完整标题全部可读；超长时卡片内可滚动
- [ ] 点空白处 / 返回键 / 滚动页面 → 收起，标题恢复原样
- [ ] 未截断的标题点击无反应
- [ ] 展开期间页面其他元素位置完全不变
- [ ] 详情页返回/进入阅读页后返回，标题状态正常

---

## 4. 功能二：点击作者跳转发现页搜索

### 4.1 作者展示与视觉

现状（`DetailsScreen.kt` L538-547）：标题下方一行小字 = `作者  ·  更新至…`。

改动：

- 该行改为 `AnnotatedString`：
  - 作者段：可点击链接（`LinkAnnotation.Clickable`），颜色从 76% 提亮到 **95%**，**无下划线、无图标**；
  - 分隔符与"更新至…"保持原样（76%）；
- 作者为空时整行保持现状（纯文本，不可点）；
- 点击作者触发 `onSearchAuthor(规范化后的作者名)`。

### 4.2 作者名规范化

`Manga.author` 是多作者拼接串，各源分隔符不同（下表仅为展示格式，搜索时不再拆分）：

| 内容源 | 显示格式 |
|---|---|
| JMComic | `夜行星 / 柚子` |
| CopyManga | `ちび丸, 笹本祐一` |
| Manhuashe / 再漫画 / MangaDex | `A, B`（逗号+空格） |
| 冬漫 | 通常单作者 |
| 演示源 | 单作者 |

新增 `app/src/main/java/com/baimiao/reader/core/AuthorSearch.kt`：

```kotlin
object AuthorSearch {
    /** 空白返回 null；否则返回 trim 后的完整作者串，保留源站分隔符。 */
    fun query(author: String?): String? =
        author?.trim()?.takeIf { it.isNotBlank() }
}
```

2026-12-14 产品需求变更，多作者不再拆分，点击作者即搜索数据源返回的完整作者串。

### 4.3 各内容源作者搜索能力（已实测）

| 内容源 | 支持 | 实测证据 |
|---|---|---|
| **JMComic** | ✅ | 搜 `夜行星` → total=4，目标本子 `1493891` 在结果中；`over.J` → total=5 命中；`CTY` → total=3 命中 |
| **CopyManga** | ✅ | 搜 `ちび丸` → total=61 命中目标；搜完整串 `ちび丸, 笹本祐一` → total=1 精准命中 |
| **Manhuashe** | ✅ | 搜作者 `尾田荣一郎` → 41 条结果，目标作品在结果中 |
| **MangaDex** | ❌ 当前实现不支持 | 代码仅传 `title=`（标题筛选），无作者字段；需 `/author?name=` 查 id 再按 `author=` 过滤，未实现 |
| **Zaimanhua** | 未验证 | 接口域名当前网络超时，无法实测（站点关键词搜索，是否匹配作者未知） |
| **Dongman** | 未验证 | 搜索接口返回解析不到结果（疑似风控/结构变化），无法实测 |

**查询策略结论：统一使用完整作者串。**

- 按产品要求，保留数据源返回的完整作者串（`trim` 后）直接搜索；
- JMComic 对完整串可能模糊匹配噪声较大（实测 `夜行星 / 柚子` → total=10000，目标虽在结果里但被淹没），但这是已确认的产品行为，后续按真实反馈调整；
- CopyManga 完整串实测精准（`ちび丸, 笹本祐一` → total=1 命中目标）；
- 2026-12-14 产品需求变更：多作者不再拆分。

### 4.4 搜索行为

点击作者后（在发现页）：

1. 清空已有筛选条件（`filters = SearchFilters()` 语义）；
2. 关键词 = `AuthorSearch.query(manga.author)`（完整作者串，trim；空白返回 null）；
3. 排序 = `MangaSort.RELEVANCE`；
4. 按**当前活动内容源**执行全新搜索；
5. 照常写入搜索历史（沿用 `search(reset = true)` 现有逻辑）。

### 4.5 导航与回退栈

采用 **SavedStateHandle 传参** 方案（不改路由、不动底部栏判定）。

时序：

```
详情页点击作者
  │
  ├─ navController.navigate("explore") {
  │      popUpTo("home") {
  │          inclusive = false
  │          saveState = false
  │      }                                      // 清掉 details（以及中间的 explore/library）
  │      launchSingleTop = true
  │      restoreState = false
  │  }
  │
  ├─ navController.getBackStackEntry("explore")
  │      .savedStateHandle["author_query"] = "夜行星"
  │
  ▼
ExploreViewModel 创建（目的地作用域）
  ├─ 读取并清空 savedStateHandle 中的 author_query（消费一次）
  ├─ 等 settings 首次发射（确定活动源、内部 reset + loadInitial）
  └─ searchAuthor("夜行星") → search(reset = true)
  │
  ▼
回退栈：[home, explore]
  → 返回键 → home（不会回到详情页）
  → 底部栏显示，"发现"Tab 高亮
```

**顶级页面切换**：底部栏四个 Tab（首页/发现/书架/我的）以及首页搜索、各页“去发现”入口都走同一套顶级切换逻辑：回到 `home` 且 `saveState = false`、`restoreState = false`，并清除旧保存栈。因此任何 Tab 切换都不会恢复详情页、阅读器或此前压入的发现搜索页。

**为什么不用路由可选参数**（`explore?author=...`）：

- 需要给 `EXPLORE` 路由加参数 → `Destinations.topLevel` 判定、底部栏 `currentRoute == tab.route` 高亮、`showBottomBar` 都要改；
- SavedStateHandle 方案只增加一个字符串参数，改动面小且不改变导航语义。

### 4.6 源能力标志

**方案 A 已确认**（见 §8）：

- `ComicSource` 新增：
  ```kotlin
  /** 当前搜索接口是否支持按作者名检索。默认 true。 */
  val supportsAuthorSearch: Boolean get() = true
  ```
- `MangaDexSource` 覆写为 `false`；
- `JmcomicSource` / `CopyMangaSource` / `ManhuasheSource` 保持默认 `true`；
- Zaimanhua / Dongman 暂按 `true`（未验证，后续可调整）；
- 详情页：
  - `true`：作者可点 → 跳转搜索；
  - `false`：作者仍显示并提亮，但点击弹出 Snackbar「该内容源暂不支持按作者搜索」，不跳转。

### 4.7 边界情况

| 情况 | 处理 |
|---|---|
| 作者为空/空白 | 不显示链接，仅"更新至…"文本 |
| 多作者 | 直接搜索完整作者串（如 `A / B`） |
| 从书架/历史进入的其他源详情 | 按当前活动源搜索（现有 Explore 行为）；不自动切换内容源 |
| 发现页已在回退栈 | `popUpTo(home)` 销毁重建，新 ViewModel 读取一次性参数，行为一致 |
| 旋转/进程恢复 | `savedStateHandle` 参数消费后置空，不会重复触发搜索 |
| 网络失败 | 发现页正常错误态 + 重试按钮 |
| MangaDex 等不支持的源 | 点击提示，不跳转（方案 A） |

### 4.8 验收清单

- [ ] 点击作者 → 跳到发现页，显示该作者的搜索结果
- [ ] 底部"发现"Tab 高亮、底部栏正常显示
- [ ] 返回键 → 首页（不回详情页）
- [ ] 多作者作品点击后搜索完整作者串（如 `A / B`）
- [ ] 搜索前已有的筛选条件被清空
- [ ] 作者为空时不可点
- [ ] MangaDex 若按方案 A：点击作者提示不支持
- [ ] 旋转屏幕后不重复触发搜索
- [ ] 从详情页返回后，再点其他作者正常

---

## 5. 改动清单

| 文件 | 改动 | 风险 |
|---|---|---|
| `ui/components/ExpandableTitle.kt` | **新增**标题原位展开组件（Popup + 定位 + 收起） | 中（Popup 定位/焦点需实测） |
| `ui/screens/details/DetailsScreen.kt` | 标题替换、作者链接、滚动收起信号、回调参数 | 低 |
| `core/AuthorSearch.kt` | **新增**作者搜索关键词规范化（trim，保留完整作者串） | 低 |
| `data/source/ComicSource.kt` | 新增 `supportsAuthorSearch` 默认实现 | 低 |
| `data/source/mangadex/MangaDexSource.kt` | 覆写 `supportsAuthorSearch = false` | 低 |
| `ui/screens/explore/ExploreViewModel.kt` | `savedStateHandle` 参数、一次性外部查询消费、`searchAuthor()` | 中（初始化时序） |
| `ui/navigation/BaimiaoViewModelFactory.kt` | 给 ExploreViewModel 传 `SavedStateHandle` | 低 |
| `ui/navigation/MainNavigation.kt` | 作者点击回调、导航 + 清栈 + 传参 | 中（返回栈语义） |
| `ui/navigation/Destinations.kt` | 新增 `ARG_AUTHOR_QUERY` 常量 | 低 |
| 测试 | `AuthorSearchTest`、`ExploreViewModelTest` 新增用例 | 低 |
| 文档 | 本方案文档入库；`ARCHITECTURE.md` 增补导航/交互说明（可选） | 低 |

---

## 6. 测试计划

### 6.1 单元测试

| 测试 | 用例 |
|---|---|
| `AuthorSearchTest` | null / 空白 / 单作者 / `A / B` / `A, B` / `A、B` / `A;B` / 全角分隔符；断言完整串原样返回 |
| `ExploreViewModelTest` | 构造 `SavedStateHandle(mapOf("author_query" to "A / B"))` → 首次 settings 发射后：`hasSearched=true`、`activeQuery="A / B"`（完整串）、`filters` 已清空、`savedStateHandle` 参数已置空；再次发射不会重复搜索 |

### 6.2 手动验收

- 功能一验收清单（§3.5）
- 功能二验收清单（§4.8）
- 回归：详情页正常打开/返回、章节列表、阅读跳转、发现页原有搜索/筛选/下拉刷新

### 6.3 CI

- push 到 `main`（commit message 含 `[release]`）触发：
  - `Assemble · test · lint`（单测 + lint + assembleDebug）
  - `Publish technical preview`（发布 APK 到 `v1.0.0-preview`，versionCode 递增）

---

## 7. 发布计划

| 项 | 内容 |
|---|---|
| 版本 | `1.0.0-preview.68`（versionCode 68） |
| 提交 | `feat(details): 长标题原位展开与作者搜索 [release]` |
| 验证 | CI verify ✅ + Publish ✅，`VERSION.txt` versionCode=68 |
| Release | https://github.com/zsao9809/comic-app/releases/tag/v1.0.0-preview |

---

## 8. 待确认事项

| # | 事项 | 选项 | 推荐 |
|---|---|---|---|
| 1 | MangaDex（及未验证的 Zaimanhua/Dongman）作者搜索处理 | A. 加 `supportsAuthorSearch` 标志，不支持源点击提示<br>B. 不区分，全部跳转（搜不到就空结果）<br>C. 只对实测支持的 3 个源启用可点 | **A（已确认采用方案 A）** |
| 2 | 浮层边框用暖白还是靛蓝强调色 | 实现后给两张截图对比 | 暖白更克制（实现选择） |

> 其余需求点已在 §2 对齐，无待确认项。

---

## 9. 风险与回滚

| 风险 | 说明 | 缓解 |
|---|---|---|
| Popup 在 LazyColumn 中的定位/焦点异常 | 不同 Compose 版本行为差异 | 模拟器/真机手动验证；失败则退化为 `DropdownMenu` 方案 |
| 展开浮层遮挡下方内容 | 属预期交互（overlay） | 点外部/滚动即收起 |
| 作者搜索对未验证源返回空结果 | Zaimanhua/Dongman 未实测 | 先按方案 A 默认开启；收到反馈后按源关闭 |
| 清栈导航影响用户预期 | 返回从"详情"变"首页" | 需求已确认；README/更新说明中注明 |
| 无编译/真机环境 | 本地无 Android SDK，只能靠 CI 编译 | 依赖 CI verify；发布前在模拟器人工回归 |

回滚方式：两个功能均无数据变更，回滚对应提交并重新发布即可。

---

*本文档已评审，作为 preview.68 的实现依据；实现完成后随代码一并提交入库。*
