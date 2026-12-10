# 测试与验证 · Baimiao

所有构建、单元测试、Lint、仪器化 UI 测试与截图都在 GitHub Actions 中完成。本地不做 Android 构建。

## 测试金字塔

| 层 | 内容 | 触发 | 产物 |
| --- | --- | --- | --- |
| 纯 JVM 单元测试 | DTO/映射、源请求参数与错误、章节排序、设置持久化、时间/进度判定 | 每次 push | JUnit XML / HTML（失败时上传） |
| Room/JVM 集成测试 | 数据库、事务、历史与书架组合、下载文件列表转换、搜索历史和清理 | 每次 push | Robolectric 单元测试 |
| ViewModel 测试 | 首页加载、错误恢复、阅读记录、发现页搜索/筛选状态 | 每次 push | JUnit |
| 仪器化 Compose 测试 | 演示源导航、详情/阅读器入口、筛选、设置、Onboarding、列表滚动 | 手动或 `[shots]` 提交 | JUnit instrumentation 输出 |
| 视觉 QA | 真机风格 Emulator 截图，浅色/深色/设置/阅读器/Onboarding | 手动或 `[shots]` 提交 | PNG + logcat |

执行命令（仅云构建）：

```bash
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleDebugAndroidTest
```

Emulator 流程：

```bash
bash scripts/run-instrumented-tests.sh apk/app-debug.apk apk/app-debug-androidTest.apk screenshots
bash scripts/capture-screenshots.sh apk/app-debug.apk screenshots
```

## 当前覆盖

- **MangaDex**：中文语言、安全内容分级、查询参数、本地化标题 fallback、简介清洗、封面 URL、章节 readble 过滤、at-home data-saver/回退、429/404/5xx/解析异常、tags 缓存。
- **章节顺序**：小数章节、缺失卷号、无编号短篇恒末位、重复章节选源、双语去重。
- **Room**：书架复合主键、阅读事务、历史排序、统计、批量已读、下载列表 TypeConverter、清空与局部删除、搜索历史截断。
- **设置**：默认值、所有关键设置持久化、区间 clamp、长整型时间戳。
- **ViewModel**：首页数据、网络失败与恢复、继续阅读、追更 rail；发现页初次加载、搜索、空查询、标签筛选。
- **Compose**：演示源全链路、底部导航、详情到阅读器、个人页到设置、Onboarding、列表手势。
- **视觉**：由独立截图脚本生成，不依赖网络图片；演示内容为原创虚构作品。

## 独立复核

按用户要求，测试与实现不能只由实现者自证。以下角色由独立上下文的子代理执行，输出直接作为修复清单：

1. 架构与代码审计
2. UX/视觉与文案审计
3. 测试/CI 审计
4. 阅读器与离线专项审计
5. 最终回归（全新上下文，只依据最后代码与截图）

每次复核发现都会映射到对应测试或修复，并在 README 的记录中关闭。

## Actions 存储策略

- 关闭 setup-gradle 缓存，避免数 GB 的 `.gradle` 缓存计入仓库 quota。
- APK 和截图 artifact 保留 2–3 天；失败报告 2 天。
- `.github/workflows/cleanup.yml` 每天删除超过 2 天的 artifact 和超过 1 天的残留 cache。
- 不提交 `.gradle`、`build/`、AVD snapshot 或视频。
- 当前单次运行预计 artifact 量：APK 约 15–25 MB，androidTest APK 约 5–10 MB，截图 5–10 MB；远低于 0.5 GB 上限。
