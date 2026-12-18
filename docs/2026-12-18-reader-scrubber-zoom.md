# 阅读器进度条吸附与双击缩放动画 — 2026-12-18

| 项 | 值 |
|---|---|
| 状态 | 已实现 |
| 范围 | 阅读器底部进度条、双击放大/还原动画、相关触感与测试 |
| 兼容性 | 不新增依赖、不改数据库/设置项、不改变双击 300ms 判定窗口与松手提交模型 |

---

## 1. 进度条拖动预览与逐页吸附

- **交互模型**：拖动只更新 `ReaderChrome` 本地的 `ReaderSeekBarDraft`（当前章节 0-based 页索引），不移动 Pager/LazyColumn、不写阅读进度、不加载目标页图片；松手仍调用既有 `controls.onSeek(target)`，沿用左右翻页的 `animateScrollToPage` 与纵向滚动的 `animateScrollToItem`。
- **实时页码**：拖动中可见标签“第 N 页 / 共 M 页”和无障碍 `stateDescription` 使用吸附后的预览页；松手后保留待提交目标直到真实 `controls.currentPage` 到达或状态失效，避免原动画期间闪回旧页；最终话末页稳定后仍显示“本话完”。
- **逐页吸附**：
  - `totalPages >= 3` 使用 Material3 `Slider(steps = totalPages - 2)`，整数页之间硬吸附；
  - `totalPages == 2` 退化为 `steps = 0`，回调/受控值手动 `roundToInt()` 吸附；`totalPages <= 1` 保持静态分隔线；
  - 通过自定义 `track = SliderDefaults.Track(..., drawTick = { _, _ -> })` 隐藏默认的密集逐页刻度点，保留原前景色/轨道色与默认滑块；M3 对密集 stop indicator 的警示与成熟阅读器做法（Mihon 系 `steps` 离散吸附）一致。
- **触感**：跨过一页边界（吸附页索引变化）触发一次，不因同页内移动/重复回调重复震动，无松手震动；首次按住当前页不震动。触感经 `LocalView.current.performHapticFeedback` 触发：API 27+ `TEXT_HANDLE_MOVE`（对齐 Mihon 系），API 26 `CLOCK_TICK` 兜底；不申请 `VIBRATE` 权限，遵循系统触感开关。
- **待提交目标与打断保护**：`ReaderControls` 增加 `activeSeekTarget`；左右翻页/纵向模式的下一个 `onSeek` 动画用代次协程任务跟踪，并在 `finally` 只清除自己拥有的目标。外部滑动、点按翻页、章节切换或销毁会取消动画/失效目标，预览页码与滑块不再卡在旧目标；`ReaderSeekBar` 仅在 `pendingTarget == activeSeekTarget` 时保留 pending。
- **生命周期**：拖动开始时 `onScrubbingChanged(true)` + `onInteraction()`（抑制 chrome 自动隐藏并重启计时），结束时配对 `onScrubbingChanged(false)`；章节/总页数变化或组合销毁时清理活动拖动。
- **文件**：`ReaderSeekBar.kt`、`ReaderChrome.kt`、`ReaderPalette.kt`、`ReaderScreen.kt`；纯状态/吸附/标签/触感去重/打断回归测试见 `ReaderSeekBarTest.kt`（18 个）。

## 2. 双击放大 / 还原动画

- **时长**：放大与还原统一 200ms，`FastOutSlowInEasing`；Compose `tween` 自动遵循系统动画时长缩放。
- **焦点与边界**：保持原目标：未放大（`scale <= 1.01f`）双击到 `2.5f`，以双击位置计算焦点偏移并 `clampReaderZoomOffset`；已放大双击回到 `1f / Offset.Zero`。缩放与偏移由同一动画进度线性插值，焦点不漂移、中间帧不越界，完成时显式落到精确目标值。
- **手势中断与复位**：
  - 动画期间新手势按下即取消动画，从当前动画值接管；再次双击以当前值重新定向，双指/拖动直接按当前 `scale/offset` 继续；
  - 翻页、切章、进度条跳页、模式/方向切换、重建等 `resetKey` 变化仍立即取消动画并复位，不播放还原动画；
  - 缩放范围 `1f..5f`、`>1.01f` 放大态阈值、`onZoomChanged` 对 chrome 点击区域的通知、300ms 双击判定与 RTL 逻辑均不变。
- **性能**：`graphicsLayer {}` lambda 直接读取动画状态，只更新图层不重组合页面内容；`onZoomChanged` 由 `derivedStateOf` 仅在越过缩放阈值时通知。
- **文件**：`ReaderZoom.kt`、`ReaderScreen.kt`（`ZoomableReader`）；数学/焦点/边界测试见 `ReaderZoomTest.kt`（5 个）。

## 3. 调研依据

- 开源漫画阅读器中 Mihon / TachiyomiSY / Komikku / TachiyomiJ2K / Yokai / Rokku / Kotatsu / Komelia 均使用逐页离散滑杆；提交分为拖动即切页（Mihon 系）与仅预览、松手提交（Kotatsu / Komelia），本项目采用后者以保留拖动期间页面不变；
- Mihon 系在拖动页码变化时使用 `TextHandleMove` 触感，PhotoView 默认缩放动画 200ms、Mihon 快速模式 250ms、Kotatsu 约 300ms；扩展调研的 60+ 个 Android/跨平台阅读器与图片查看实现均让放大/还原共用同一时长，故本项目统一取 200ms；
- Android / Compose / Flutter 双击窗口标准均为 300ms，成熟阅读器保持不改判定窗口；本次仅新增动画，不改双击识别时长。
