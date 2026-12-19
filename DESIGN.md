# 白描 · Design System

> 纸、墨、朱砂，以及一条折页线。A quiet editorial reading room for comics.

本文只记录当前树里真实存在的 token 与模式，路径相对 `app/src/main/java/com/baimiao/reader/`。未实现的条目集中列在第 9 节，不写成“已完成”。

## 1. 视觉方向 / World

白描的界面像一张纸，不像一套 Material 模板：

- **纸色是底，不是卡片墙。** `paper` 承担页面背景，`paperRaised` 主要用于输入框、来源卡、浮层和少量印面文字。大部分分区靠 0.5–0.8dp 的 `rule` 细线和留白，不靠阴影、玻璃或大圆角。
- **靛蓝是主要的深色编辑面。** 首页主卡和详情头图使用 `indigo`，上面用米白字；其他区域保持纸色。深色主题里的靛蓝变成浅蓝 `#AFC2D8`，不是把整页翻成蓝黑。
- **朱砂只做“此刻重要”的标记。** 品牌印、底部导航选中线、已读标记、破坏性操作、下载失败、搜索光标使用 `seal`。它不是大面积背景色。
- **封面提供颜色。** 封面是 2:3 的印刷比例，默认 3dp 圆角、0.5dp 墨色描边、无投影；图片未到时显示按标题生成的色块、几何线和首字，而不是全屏 spinner。
- **编辑标题用衬线，界面控件用系统 Sans。** 首页词标、Hero、SectionHeader 和页面大标题使用衬线；SubpageHeader、设置行和列表控件使用 Sans。Baimiao Serif 只有 Normal 一个字重；不要假设可以排粗体衬线。

**记忆点（当前实现）：** 首页词标是 22sp 衬线“白描”加一枚 13dp 朱砂方印，只在首页作为品牌锚点；发现/书架/我的使用同字号同基线的页面标题（`ui/components/Brand.kt:145-169`）。继续阅读卡是 `#263A57` 靛蓝面板，带半调圆点/大圆纹理和 2dp 进度线，不是玻璃渐变卡（`ui/components/Hero.kt:91-128`）。

**克制条款：** 不用玻璃拟态、彩色渐变标题、霓虹、铺满屏幕的阴影、SaaS 同质卡片、圆角胶囊导航。详情头图有一层垂直暗梯度，用途是保证压在图上的白字可读，不是装饰。

**当前页面性格：**

- **首页** 是目录页：品牌与日期、继续阅读/今日精选、书架横向 rail、最近更新与热门分区；分区在 3 列网格与横向 rail 之间交替（`ui/screens/home/HomeScreen.kt:68-230`）。
- **详情页** 是封面页：固定 380dp 高的靛蓝头图，封面图以 32% 透明度铺底，112×168dp 封面压在左下，下面才是纸色内容（`ui/screens/details/DetailsScreen.kt:412-460`）。
- **阅读器** 是另一套绝对色板：不跟随 App 的浅色/深色主题，只跟随阅读背景设置（`ui/screens/reader/ReaderPalette.kt:21-40`）。

## 2. Color tokens

Source of truth：`ui/theme/Color.kt:8-63`。`ui/theme/Theme.kt:40-98` 把这些 token 映射到 Material 3：`primary=indigo`、`secondary=seal`、`tertiary=success`、`background/surface=paper`、`outline=rule`、`error=seal`。通过 `BaimiaoTheme.colors` 读取（`Theme.kt:124-127`）。

| Token | Light | Dark | 实际用途 |
| --- | --- | --- | --- |
| `paper` | `#F2F1EA` | `#0F1110` | 页面背景、导航栏背景 |
| `paperRaised` | `#FBFAF5` | `#181B18` | 输入框、来源卡、浮层、印面文字 |
| `ink` | `#171816` | `#EFEBE2` | 主文字、主图标、Wordmark |
| `inkMuted` | `#555750` | `#B7B4AA` | 次级文字、说明 |
| `inkFaint` | `#686A63` | `#9A9C93` | 元数据、时间、弱图标、禁用文字 |
| `rule` | `#DAD9D0` | `#2C2F2B` | 0.6dp 细线、输入框/卡片边框 |
| `indigo` | `#263A57` | `#AFC2D8` | 主按钮、首页编辑面板、链接、选中态 |
| `indigoSoft` | `#DCE3EA` | `#1E2B3A` | 选中底、离线条、提示条、骨架 |
| `onIndigo` | `#F6F2E8` | `#101822` | 靛蓝底上的文字/图标 |
| `seal` | `#A8342A` | `#E4765D` | 品牌印、选中线、已读标记、破坏性/错误、光标 |
| `sealSoft` | `#F0DDD8` | `#3A201C` | 错误浅底、首页 inline error 底 |
| `night` | `#0D0E0D` | `#090A09` | App 层深中性色；目前只作少量叠色，不用于阅读器 |
| `onNight` | `#EAE7DD` | `#EDE9DF` | 预留；当前没有直接引用 |
| `scrim` | `#11120F` | `#000000` | 部分 ModalBottomSheet 遮罩（如发现筛选） |
| `success` | `#3C6B57` | `#8BB8A1` | 仅映射到 Material `tertiary`；当前没有直接 UI 用法 |

注意：

- `night` **不是**阅读器背景。阅读器有独立 `ReaderPalette`，同名 `night` 只是 App 主题里的深色中性 token。
- 没有动态取色 / Material You；品牌色不会随壁纸改变。
- `error` 与 `secondary` 都映射到 `seal`，所以错误与品牌强调共用同一色相。

按上表 hex 与 WCAG 相对亮度计算的实心 token 对比度（供评审参考，不代表所有 alpha 文本都达标）：

| Pair | Light | Dark |
| --- | --- | --- |
| `ink / paper` | 15.7:1 | 15.9:1 |
| `inkMuted / paper` | 6.5:1 | 9.1:1 |
| `inkFaint / paper` | 4.8:1 | 6.8:1 |
| `indigo / paper` | 10.2:1 | 10.4:1 |
| `seal / paper` | 5.8:1 | 6.4:1 |

界面大量使用带 alpha 的 `ink`（约 0.24–0.8 区间）做次级文字和阅读器半透明 chrome，这些组合未逐一计算；不能因为 token 达标就宣称整页通过 WCAG。

### 阅读器色板（绝对色，不受 App 主题影响）

Source：`ui/screens/reader/ReaderPalette.kt:21-40`。默认 `ReaderBackground.NIGHT`（`core/model/UserSettings.kt:31-40`）。

| 背景 | `canvas` | `ink` | `sheet` | `accent` |
| --- | --- | --- | --- | --- |
| 纸色 `PAPER` | `#F2F1EA` | `#171816` | `#FBFAF5` | `#A8342A` |
| 夜色 `NIGHT` | `#0D0E0D` | `#EDE9DF` | `#161816` | `#EF775F` |
| 纯黑 `BLACK` | `#000000` | `#EDE9DF` | `#121311` | `#EF775F` |

阅读器状态栏/导航栏图标只根据 `PAPER` 与其它两种背景切换明暗（`ReaderScreen.kt:113-119`）；不要从 App 的 `isDark` 推导阅读器颜色。

## 3. Type

Source：`ui/theme/Type.kt:11-111`。数字格式为 size / line-height / weight，单位 sp。`BaimiaoSerif` 只打包了 `baimiao_serif.otf` 的 Normal 字重；`Sans` 是 `FontFamily.SansSerif`（系统默认中文字体，不随包分发）。

| Role | Family | Size / Line | Weight | 当前用途示例 |
| --- | --- | --- | --- | --- |
| `displayLarge` | Serif | 42 / 52 | 400 | 基本未用；大数字/封面首字可扩展 |
| `displayMedium` | Serif | 34 / 43 | 400 | 启动页“白描”、Onboarding 大标题 |
| `displaySmall` | Serif | 28 / 37 | 400 | 详情页/Onboarding 等大标题；阅读器加载页另有显式 28sp |
| `headlineLarge` | Serif | 25 / 34 | 400 | 少用 |
| `headlineMedium` | Serif | 22 / 30 | 400 | 首页「白描」词标、发现/书架/我的根页面标题（共用同一字号与基线） |
| `headlineSmall` | Serif | 20 / 28 | 400 | SectionHeader、Hero 标题、空态标题 |
| `titleLarge` | Sans | 18 / 25 | 600 | 来源名、列表主标题 |
| `titleMedium` | Sans | 16 / 23 | 500 | 页面内小标题 |
| `titleSmall` | Sans | 14 / 20 | 600 | MangaTile 标题 |
| `bodyLarge` | Sans | 15 / 24 | 400 | 设置行、目录章节名 |
| `bodyMedium` | Sans | 14 / 22 | 400 | 简介、说明段落 |
| `bodySmall` | Sans | 13 / 19 | 400 | 次级说明、章节元数据 |
| `labelLarge` | Sans | 14 / 19 | 600 | 主按钮、文字按钮 |
| `labelMedium` | Sans | 12 / 17 | 500 | 小标签、主题选项 |
| `labelSmall` | Sans | 11 / 15 | 500 | 角标、页码、日期、页脚 |

补充：

- `displayLarge/Medium/Small` 有负 letter-spacing（-0.6 / -0.4 / -0.2sp）；`labelSmall` 为 +0.2sp；其余未设置。
- 衬线用于品牌、编辑标题、页面大标题、封面首字、章节结束页“本话完”；SubpageHeader、设置行和列表控件使用 Sans。正文与控件全部 Sans；没有“衬线正文”。
- 没有启用 tabular figures，也没有为数字单独配字体。新增文本请使用本表的 Material 3 role 命名。
- 只有一个衬线字重；如果对衬线 role 指定 600/700，系统会合成伪粗体，不应这样做。

## 4. Shape、Spacing、Layout

### Shape

`ui/theme/Theme.kt:20-26` 定义 Material 3 shapes：

| Token | Radius |
| --- | --- |
| `extraSmall` | 2dp |
| `small` | 4dp |
| `medium` | 8dp |
| `large` | 24dp |
| `extraLarge` | 28dp |

实际界面更多使用显式小圆角：封面默认 3dp（hero 封面 2dp，`Cover.kt:40-55`）、封面印 1.5dp、继续阅读卡 5dp、按钮/输入框/来源卡 4dp、小型选中态 3dp。`medium/large/extraLarge` 主要由 Material 组件（如 bottom sheet）继承，当前没有“大圆角卡片”语言。

### Spacing

`ui/theme/Spacing.kt:5-13`：

| Token | Value | 现状 |
| --- | --- | --- |
| `page` | 20dp | 页面水平主边距，广泛使用 |
| `pageLarge` | 28dp | 已声明；页面里多直接写 28dp，未引用 token |
| `sectionGap` | 32dp | 已声明；多为字面值 30/32/36dp |
| `rowGap` | 16dp | 已声明；多为字面值 |
| `tight` | 8dp | 已声明；多为字面值 |
| `hairline` | 0.6dp | `Hairline` 使用（`ui/components/Common.kt:79-88`） |
| `touch` | 48dp | 已声明；当前没有直接引用 |
| `bottomBar` | 64dp | 底部导航高度（`ui/navigation/BottomBar.kt:75`） |

Gap：token 与屏幕字面值并存，`pageLarge/sectionGap/rowGap/tight/touch` 实际未被引用。新组件应优先用 `BaimiaoSpacing`，不要继续扩散 12/14/18/22dp 等裸值。

### Layout

- 顶层页面内容最大宽度 760dp 并居中（`ui/navigation/MainNavigation.kt:264-280`）；详情、阅读器、设置等子页不套这个宽度，阅读器全屏。
- 底部导航只出现在 首页/发现/书架/我的 四个 route；进入详情、阅读器、设置等自动隐藏（`MainNavigation.kt:62-87`）。高度 64dp + navigation bar inset，纸色背景，顶部 0.6dp 细线；选中项是 3dp 朱砂短线 + 墨色图标，不做胶囊底（`BottomBar.kt:61-135`）。
- 封面固定 2:3。首页书架 rail 宽 92dp，普通横向 rail 宽 126dp，网格 3 列；发现页网格 3 列，≥600dp 变 5 列（`ExploreScreen.kt:108-112`）；书架 3 列，≥600dp 变 4 列，≥840dp 变 6 列（`LibraryScreen.kt:82-88`）。
- 根页面页头：共享 `TopLevelHeaderRow` 结构（20dp 水平内边距、10dp 顶部、最小 48dp 高、左对齐基线一致）。首页保留「白描」词标 + 朱砂印 + 搜索；发现/书架/我的分别显示 22sp 衬线标题「发现」「书架」「我的」，不重复品牌词标（`ui/components/Brand.kt`）。
- 首页结构：Header（词标 + 搜索）→ ContinueReading / TodayPick → 书架 rail → 最近更新/热门分区。`latest` 最多 6 本、`popular` 最多 9 本（`HomeViewModel.kt:95-115`）；继续阅读只取最近 1 条历史。继续阅读卡保留「继续阅读」小字；封面点击进入作品详情（不加额外小字/徽标，读屏描述「《作品名》封面，查看作品详情」），卡片其余区域点击继续阅读；今天精选卡保留「最近上架」。
- 详情页：380dp 固定头图，112×168dp 封面，主按钮 52dp，收藏是独立的 52dp 方形 toggle；章节行式列表默认倒序，首次 100 话，“加载更多章节”每次再取 100（`DetailsViewModel.kt:124-238`）。
- 我的页「同步与备份」：WebDAV 行右侧显示已配置 / 未配置；配置后在行下显示正常三等分紧凑按钮（间距 8dp；可视高 34dp、圆角 4dp、13sp，外层 48dp 触控热区；双向同步浅靛蓝底 + 靛蓝 SemiBold，上传云端 / 下载合并纸色底 + 0.8dp 浅墨描边；无图标）。同步分组单独布局：WebDAV 行保留 48dp 点击区但内容靠下、文字底部距行底约 3dp，按钮紧接其下（文字到按钮可视间距约 10dp），避免复用通用列表行 13dp 内边距造成脱节；进行中在下方显示进度行，未配置显示一行提示。同步详情页（`profile/sync`）：页头仅返回 + 标题；状态卡片用 `paperRaised` 底、1dp `rule` 描边、4dp 圆角、14dp 内边距，整块可点进入配置；配置后为「云端」「本地」两个扁平分组（`labelMedium` 标题、行高 ≥56dp、18dp chevron、行间 `Hairline`），说明最多一行；覆盖导入 / 清空本地同步数据用朱砂色标题并保留确认弹窗；无整宽主按钮、无底部弹层。WebDAV 配置子页（`profile/sync/config`）：配置加载完成前不渲染表单；静态标签在 48dp 圆角描边输入框上方（聚焦靛蓝边框、朱砂光标），密码已保存时框内占位「已保存，留空保持不变」；远程目录与文件名折叠为一行展开项；底部并排紧凑 48dp 按钮（测试连接描边在左、保存配置靛蓝在右，间隔 10dp），无冗长脚注；保存后返回详情页并刷新状态。
- 阅读器：上下两条半透明渐变 chrome 覆盖在页面上，3.2 秒后自动隐藏（`ReaderScreen.kt:126-131`）；顶栏返回、目录、设置，底栏页码 + Slider + 上一页/下一页。左右分页模式点击页面左/右 32% 翻页、中间切换 chrome，并按阅读方向镜像；纵向模式点击任意位置切换 chrome（`ReaderScreen.kt:455-470`、`:592-593`）。
- 触控目标：主按钮 52dp（同步配置页与我的页同步操作条采用 48dp 紧凑触控高度）、搜索/筛选 50dp、图标按钮走 Material 最小触控区；`touch=48dp` 目前仍只是 token。没有自动化触控目标检查。

## 5. Components（当前实现）

- **Wordmark / SealMark / TopLevelHeader**：`白描` 用 `headlineMedium` 22sp 衬线，右侧 13dp 朱砂方印，印内用 `paperRaised` 写“白”；仅首页显示。发现/书架/我的用共享 `TopLevelHeader` 显示同名页面标题，保持与词标相同的 22sp 衬线、边距和 48dp 行高（`ui/components/Brand.kt:54-169`）。没有英文图形标。
- **ContinueReadingCard / TodayPickCard**：靛蓝 `#263A57`、5dp 圆角、84dp 2:3 封面、2dp 进度线、34dp 圆形前进按钮；整卡点击继续阅读，ContinueReadingCard 的封面另有独立 84×126dp 点击区进入作品详情（无叠加文字，读屏「《标题》封面，查看作品详情」）；TodayPickCard 整卡进入详情；两张卡保留「继续阅读」/「最近上架」小字（`ui/components/Hero.kt`）。Hero 没有竖向折线；折线用于空态、个人页和关于页。
- **MangaCover / MangaTile**：封面 2:3、默认 3dp、0.5dp 墨色描边、无阴影；占位为按标题生成的色块 + 大首字。Tile 标题 14sp/600，副标题 11sp（`ui/components/Cover.kt:40-104`、`MangaTile.kt:21-63`）。
- **SectionHeader**：20sp 衬线标题 + 可选 13sp 副标题 + 右侧 14sp 靛蓝文字动作；没有胶囊“全部”（`ui/components/Common.kt:91-126`）。
- **搜索框** 是发现页局部组件，不是全局面板：`paperRaised` 底、0.8dp 墨色 32% 边框、4dp 圆角、最小 50dp、朱砂光标（`ExploreScreen.kt:386-417`）。
- **主按钮**：靛蓝填充、最小 52dp、4dp 圆角、0 阴影、labelLarge；按下缩放到 0.98/90ms（`ui/components/Common.kt:131-172`）。没有触觉反馈；触觉只用于详情收藏和 Onboarding 步骤切换。
- **Tag**：不存在独立 Tag/Chip 组件。详情页题材是 11sp `#tag` 纯文字，最多 8 个；筛选面板用 3dp 圆角描边文字选项。
- **ReaderChrome / ReaderPage**：绝对色板；目录和设置是 ModalBottomSheet；页码 Slider 可拖动；页面图片加载失败时页内显示“重新加载”，会重建图片请求并调用 `refreshPages()` 重新取 URL（`ReaderPage.kt:187-205`、`ReaderViewModel.kt:196-238`）。页内重试只重取当前章节 URL，不重载其他章节。
- **Downloads**：按作品分组的行式列表，状态文字 + 1.5dp 进度线 + 暂停/继续/重试/删除图标，不用彩色大卡（`DownloadsScreen.kt:308-437`）。
- **EmptyState / ErrorState**：空态是 76dp 折线 + 标题 + 一句说明 + 可选主按钮；错误态是标题 + 说明 + 重试，没有“技术细节折叠”（`Common.kt:195-275`）。

## 6. Motion

只列当前存在的 Compose tween，避免把未实现的动效写成规范。

- 根 onboarding/主界面切换：`Crossfade(tween(360))`（`ui/BaimiaoApp.kt:54-58`）。
- NavHost 前进/退出：fade 180/140ms；pop 160/140ms（`MainNavigation.kt:94-102`）。
- 底部导航出现/隐藏：竖向 slide + fade，180/160ms（`MainNavigation.kt:69-73`）。
- 阅读器 chrome：fade 160/130ms，显示后 3.2s 自动隐藏；切章时重新显示（`ReaderScreen.kt:126-135`、`:204-208`）。
- 主按钮按下：0.98，90ms（`Common.kt:140-145`）。
- 详情顶栏背景/图标：180/160ms 颜色过渡（`DetailsScreen.kt:313-326`）。
- 阅读器用 `animateScrollToPage` / `animateScrollToItem` 响应按钮和 slider；手指翻页保持 1:1，不做 3D 翻页伪效果。没有统一 reduced-motion 分支；Compose 动画受系统动画缩放设置影响，但未做专门的“关闭动画”视觉验收。

## 7. States

| 场景 | 当前设计 |
| --- | --- |
| 首页首次加载 | Hero skeleton + 分区骨架（3 列封面块 + 文字线），不用全屏 spinner（`HomeScreen.kt:359-425`） |
| 首页刷新 | Material `PullToRefreshBox` 默认指示器；没有自定义细线靛蓝指示器 |
| 首页有内容但请求失败 | 顶部 inline error + 重试；内容继续显示（`HomeScreen.kt:81-89`） |
| 首页无内容 | `EmptyState`：今天还没有更新 + 去发现 |
| 离线 | 发现/书架/详情显示 `OfflineBanner`；首页没有全局离线条，本地内容仍可进入 |
| 搜索无结果 | “没有找到这部作品”，按查询/筛选提供清除动作；搜索失败可重试 |
| 详情章节加载失败 | 首屏错误态；已加载章节后的更多章节失败显示底部行内重试 |
| 阅读器初次加载 | 28sp 衬线“正在翻开” + 22dp 细 spinner（`ReaderScreen.kt:620-660`） |
| 章节切换 | 半透明遮罩 + “正在翻开下一话”；失败保留原页面，顶部“章节切换失败，当前进度已保留”+ 重试 |
| 单页图片失败 | 页内“这一页没有加载出来”+ 重新加载；同时重新请求本章页面 URL |
| 下载 | 排队/下载中/已暂停/失败/已完成五种状态，行内进度与对应动作 |
| 空书架/空下载 | 折线空态 + 明确动作；下载空态引导去发现 |

## 8. Accessibility & performance（当前证据）

- 已实现：封面 content description“《标题》封面”；阅读页“第 x 页，共 y 页”；主要交互图标有中文描述；目录/设置/翻页有 `CustomAccessibilityAction`；选择控件用 `selectable`/`toggleable` + role；页面容器可获焦；根页面标题使用 `heading()`，首页词标合并为单一无障碍标题「白描，首页」，各根页只有一条 H1。
- 未验证：没有提交 TalkBack 手动走查记录；没有 200% 字体缩放的截图或测试；截图脚本把 `font_scale` 固定为 1.0；没有系统高对比度专项。
- 图片性能：Coil 3 单例，磁盘缓存 256MB（`cacheDir/baimiao_images`），crossfade 150ms（`AppContainer.kt:107-119`）；设置里可清内存 + 磁盘图片缓存。没有配置 RGB_565、内存缓存百分比或按屏宽采样。
- 深色截图目前只有首页、详情、阅读器三张；设置、发现、书架、下载、Onboarding 的深色状态没有截图证据。

## 9. 实现差距 / 不要写成已完成

1. `night`、`onNight` 与阅读器色板重复但不共用；`onNight` 当前未引用，阅读器颜色硬编码在 `ReaderPalette.kt`。
2. `pageLarge/sectionGap/rowGap/tight/touch` 声明后未被引用，屏幕仍有大量裸 dp；大屏只有 760dp 上限和网格列数，没有平板双栏或 foldable 专用布局。
3. 详情头图、Hero、Onboarding、阅读器错误页仍有硬编码颜色（如 `#263A57/#F6F2E8/#F4F1E8/#F3EFE5`），未全部 token 化。
4. 详情头图固定 380dp、封面宽度固定 112dp；大字体/小屏下可能挤压文字，未做动态类型验收。
5. 深色模式截图只覆盖首页/详情/阅读器；18 张截图已提交在 `docs/screenshots/`，完整 CI artifact 保留 1 天。
6. 页内重试已实现但没有独立自动化测试；TalkBack、200% 字体、RTL 阅读 UI 都缺少证据。
7. 没有动态色、没有 Material You 开关；`success` 只映射到 tertiary，没有实际界面语义。

## 10. Direction contract

内容永远比装饰重要；朱砂只用于“此刻重要”的一件事；细线表达结构，留白表达层级；每个界面只保留一个视觉主角。新增组件先问：它是否帮助用户更快开始阅读，或更安心地继续阅读？
