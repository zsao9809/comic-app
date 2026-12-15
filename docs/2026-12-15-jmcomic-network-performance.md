# JMComic 网络与加载性能优化 — 修改方案

| 项 | 值 |
|---|---|
| 状态 | **待评审**（仅方案，尚未修改代码） |
| 日期 | 2026-12-15 |
| 目标版本 | 预计 `1.0.0-preview.69`（当前最新 CI run 为 68；最终以实际 `run_number` 为准） |
| 影响范围 | 仅 Debug 的 JMComic 内容源、`AppContainer` 装配、对应单测与文档 |
| 不修改 | 其他内容源、`ComicSource` 接口、数据库/设置项模型、阅读器/发现/首页 UI 与交互文案 |

---

## 1. 背景与根因摘要

结合上一轮源码排查与业界方案调研（Mihon、Neko、PicaComic-Api-Java、MangaBox、Media3/ExoPlayer、SimpleLive、JMComic-Crawler-Python 等），当前 JM 链路有 8 个明确问题：

1. **API、域名发现、`/setting`、封面、阅读页图片全部共用 `jmOkHttpClient` 上的全局 `ApiRateLimiter(maxRequestsPerWindow = 2)`**（`AppContainer.kt:81-97`、`AppContainer.kt:189`）：一切请求最多 2 次/秒，阅读页图片被硬性限速；限流等待用 `Thread.sleep`，不可取消。
2. **首次请求同步执行域名发现 + `/setting`**（`JmApi.kt:71-84`）：发现 3 个 URL 顺序尝试、`/setting` 最多 3 次域名尝试，每次 `callTimeout=45s`，期间 `warmUpMutex` 阻塞首屏列表。
3. **域名健康模型反向激励坏域名**：未测量/失败后清空延迟样本的主机按 `0ms` 排序，排在已测量的健康主机之前（`JmDomainManager.kt:63-64, 185-195`）；失败窗口仅 60 秒（`JmConstants.kt:103`），60 秒后坏主机重新排到队首。
4. **健康只在内存中**：进程重启即丢失所有失败/延迟数据，每次冷启动重新踩坑。
5. **重试无总预算**：单请求最多 3 次域名尝试、每次 45s，最坏 135s；若 3 个坏主机排在前面，会耗尽尝试次数而从未到达健康主机；`execute()` 同步阻塞，不响应协程取消。
6. **图床 URL 在 `pages()`/列表映射时就把主机写死**，且 `imageHostsFor()` 无条件把 URL 原主机放第一位（即使刚失败）；图片请求同样是阻塞且串行 4 次尝试（`JmImageFetcher.kt:62-86`）。
7. **图床从未记录延迟**：`recordLatency` 只在 `JmApi.execute` 调用；图床排序实际只有失败次数 + 固定种子顺序；慢但可用的图床永远不会被降级。
8. **详情页并发重复请求**：`manga()` 与 `chapters()` 同时调用 `album(mangaId)`，`albumCache` 无 in-flight 去重，首次会发两次相同 `/album`。

---

## 2. 设计目标与原则

1. **控制面与数据面分离**：API 元数据一个 OkHttpClient + 独立限流；图片（封面/页图）另一个 OkHttpClient + 独立并发/速率限制；图片 client 不带 Cookie。
2. **用户请求优先、后台不阻塞首屏**：域名发现、API 主机复测都放到后台，带短超时和缓存兜底；首屏只做有限等待（`/setting` 最多约 4 秒）。
3. **粘性最优 + 冷却退避**：已知健康主机按 EWMA 延迟排序；未知/失败过的主机排在健康主机之后；失败主机进入指数退避冷却（60s 起，上限 10 分钟），冷却太短不会反复回弹。
4. **健康数据持久化**：API 与图床健康分分别写入 SharedPreferences，重启后暖启动。
5. **全链路可取消**：所有 JM HTTP 调用改为 `suspend` + OkHttp `enqueue`，协程取消时 `call.cancel()`；限流等待用 `delay`，不阻塞线程。
6. **总预算有界**：每个操作有总超时与最大尝试次数；API 单次总预算 30 秒，图片单次总预算 30 秒（含换图床）。
7. **图床按请求时健康状态动态选路**：`jmimg://` URL 不再带主机；图片请求时才按当前健康排序依次尝试，原主机不再有无条件优先权。
8. **可测试、低风险**：不引入新依赖；只改 JM debug 源；所有行为有纯 JVM / MockWebServer 单测覆盖。

---

## 3. 总体架构

```
                     ┌────────────────────────────────────────────┐
                     │             AppContainer (singleton)       │
                     │  baseOkHttpClient（其他源，保持原样）       │
                     └───────────────┬────────────────────────────┘
                                     │ newBuilder()
             ┌───────────────────────┴────────────────────────┐
             ▼                                                ▼
  ┌─────────────────────┐                        ┌──────────────────────┐
  │ jmApiClient          │  connect 6s/read 12s   │ jmImageClient         │ connect 6s/read 15s
  │ cookieJar(JmCookieJar)│  call 15s             │ 无 Cookie             │ call 20s
  │ 统一 JM 头拦截器      │                        │ 统一 JM 头拦截器       │
  └─────────┬───────────┘                        └──────────┬───────────┘
            │                                               │
   ┌────────▼─────────┐   ┌───────────────────┐   ┌──────────▼──────────┐
   │ JmApi             │   │ JmDomainManager    │   │ JmImageDownloader    │
   │ - 后台发现/探测    │◄─►│ - api/image 健康分 │◄─►│ - 并发 4 + 8 次/秒    │
   │ - API 限流 2 次/秒 │   │ - 冷却/退避/持久化 │   │ - 动态图床选路       │
   │ - API 并发 3       │   │ - 域名列表持久化   │   │ - 失败切换/延迟回写   │
   │ - 总预算 30s       │   └───────────────────┘   └──────────┬──────────┘
   └───────────────────┘                                      │
                                                     ┌────────▼──────────┐
                                                     │ JmImageFetcher     │
                                                     │ Coil 缓存(解码后写) │
                                                     │ Default 线程解码    │
                                                     └───────────────────┘
```

- `JmRateLimiter`（新）：纯 suspend 滑动窗口限流器，供 API 与图片各自实例化。
- `JmHttp`（新）：可取消的 `Call.awaitText()` / `Call.awaitBytes()`。
- `JmDomainManager`：保留域名列表持久化；健康分升级为独立 API/图床两张表 + 持久化。
- `JmcomicSource`：不再在映射时选图床；`album()` 加互斥单飞。

---

## 4. 详细改动

### 4.1 `JmConstants.kt`：常量调整

删除/替换旧常量：

| 旧常量 | 处理 |
|---|---|
| `MAX_DOMAIN_ATTEMPTS = 3` | 替换为 `API_MAX_ATTEMPTS = 3`、`IMAGE_MAX_ATTEMPTS = 3` |
| `MAX_IMAGE_ATTEMPTS = 4` | 替换为 `IMAGE_MAX_ATTEMPTS = 3` |
| `FAILURE_WINDOW_MS = 60_000` | 删除，改为指数退避冷却 |
| `LATENCY_TTL_MS = 10 分钟` | 删除；EWMA 持续保留，不再把过期样本当 0ms |
| `LATENCY_EWMA_ALPHA = 0.3` | 保留 |

新增常量（初值可在实测后只改 `JmConstants` 调整）：

```kotlin
// 限流
const val RATE_WINDOW_MS = 1_000L
const val API_PERMITS_PER_WINDOW = 2
const val API_CONCURRENT_REQUESTS = 3
const val IMAGE_PERMITS_PER_WINDOW = 8
const val IMAGE_CONCURRENT_REQUESTS = 4

// API 超时与重试
const val API_CONNECT_TIMEOUT_MS = 6_000L
const val API_READ_TIMEOUT_MS = 12_000L
const val API_WRITE_TIMEOUT_MS = 12_000L
const val API_CALL_TIMEOUT_MS = 15_000L
const val API_TOTAL_TIMEOUT_MS = 30_000L
const val API_MAX_ATTEMPTS = 3

// 预热（/setting）
const val SETTING_TOTAL_TIMEOUT_MS = 4_000L
const val WARM_RETRY_COOLDOWN_MS = 5L * 60L * 1_000L

// 图片下载
const val IMAGE_CONNECT_TIMEOUT_MS = 6_000L
const val IMAGE_READ_TIMEOUT_MS = 15_000L
const val IMAGE_WRITE_TIMEOUT_MS = 15_000L
const val IMAGE_CALL_TIMEOUT_MS = 20_000L
const val IMAGE_TOTAL_TIMEOUT_MS = 30_000L
const val IMAGE_MAX_ATTEMPTS = 3

// 健康/冷却
const val FAILURE_COOLDOWN_BASE_MS = 60_000L
const val FAILURE_COOLDOWN_MAX_MS = 10L * 60L * 1_000L
const val RETRY_AFTER_MAX_MS = 5L * 60L * 1_000L
const val HEALTH_RETENTION_MS = 7L * 24L * 60L * 60L * 1_000L

// 域名发现（后台）与 API 主机探测（后台）
const val DISCOVERY_REQUEST_TIMEOUT_MS = 6_000L
const val API_PROBE_INTERVAL_MS = 6L * 60L * 60L * 1_000L
const val API_PROBE_TIMEOUT_MS = 3_000L
const val API_PROBE_CONCURRENCY = 4
```

保留不变：`API_PAGE_SIZE = 80`、`DISCOVERY_TTL_MS = 24h`、`PREF_NAME`、`KEY_API_DOMAINS`、`KEY_IMAGE_DOMAINS`、`KEY_DISCOVERED_AT`、`DOMAIN_SERVER_URLS`、`API_DOMAINS`、`IMAGE_DOMAINS`、排序/分类/加解密常量。

新增 SharedPreferences key：

```kotlin
const val KEY_API_HEALTH = "api_health"
const val KEY_IMAGE_HEALTH = "image_health"
const val KEY_API_PROBED_AT = "api_probed_at"
```

---

### 4.2 新增 `JmRateLimiter.kt`（纯 suspend 滑动窗口）

```kotlin
internal class JmRateLimiter(
    private val permits: Int,
    private val windowMillis: Long = JmConstants.RATE_WINDOW_MS,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000L }, // 单调时钟，便于测试
) {
    private val mutex = Mutex()
    private val starts = ArrayDeque<Long>()

    suspend fun acquire() {
        while (true) {
            val waitMillis = mutex.withLock {
                val now = clock()
                while (starts.isNotEmpty() && now - starts.first() >= windowMillis) starts.removeFirst()
                if (starts.size < permits) {
                    starts.addLast(now)
                    0L
                } else {
                    (starts.first() + windowMillis - now).coerceAtLeast(1L)
                }
            }
            if (waitMillis == 0L) return
            delay(waitMillis)   // 可取消
        }
    }
}
```

要点：
- 只记录“开始时间”，不关心请求耗时；与现有 `ApiRateLimiter` 语义一致。
- `delay` 可被协程取消，取消的请求不占用名额（若在 `delay` 期间取消，循环退出）。
- 与 `kotlinx.coroutines.sync.Semaphore` 配合限制并发：图片先拿并发许可，再拿速率许可，避免占着速率名额等并发。

---

### 4.3 新增 `JmHttp.kt`（可取消 HTTP 等待）

```kotlin
internal data class JmTextResponse(
    val code: Int,
    val body: String,
    val retryAfterMs: Long?,
)
internal data class JmBytesResponse(
    val code: Int,
    val contentType: String?,
    val bytes: ByteArray,
    val retryAfterMs: Long?,
)

internal suspend fun Call.awaitText(): JmTextResponse
internal suspend fun Call.awaitBytes(): JmBytesResponse
```

实现约束：
- 用 `suspendCancellableCoroutine` + `enqueue`，`invokeOnCancellation { cancel() }`；回调线程内读取 body 并 `response.use { ... }`，读完再 `resume`；这样读取响应体期间取消也会通过 `call.cancel()` 中止。
- 取消后 `onFailure` 不得再 `resume`（检查 `continuation.isCancelled` 或 catch `IllegalStateException`）。
- 非 2xx 不抛异常，统一返回 `code`/`body`/`headers`，让调用方按矩阵分类；空 body 保留为 `""`。
- `retryAfterMs`：解析 `Retry-After` 头（整数秒；无法解析返回 null），供 429 冷却使用。
- 所有阻塞 I/O 都在 OkHttp 回调线程，不占用调用方线程；协程取消可立即释放排队/进行中的请求。

---

### 4.4 `AppContainer.kt`：拆分客户端与限流

删除：`jmOkHttpClient`（含 `ApiRateLimiter(maxRequestsPerWindow = 2)`）。

新增：

```kotlin
private val jmCookieJar = JmCookieJar()
private val jmScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

private val jmHeadersInterceptor = Interceptor { chain ->
    val original = chain.request()
    val request = original.newBuilder()
        .header("user-agent", JmConstants.USER_AGENT)
        .apply {
            if (original.url.encodedPath.startsWith("/media/")) {
                header("x-requested-with", JmConstants.X_REQUESTED_WITH)
                header("referer", JmConstants.DEFAULT_REFERER)
            }
        }
        .build()
    chain.proceed(request)
}

private val jmApiClient: OkHttpClient = baseOkHttpClient.newBuilder()
    .cookieJar(jmCookieJar)
    .connectTimeout(JmConstants.API_CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
    .readTimeout(JmConstants.API_READ_TIMEOUT_MS, TimeUnit.MILLISECONDS)
    .writeTimeout(JmConstants.API_WRITE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
    .callTimeout(JmConstants.API_CALL_TIMEOUT_MS, TimeUnit.MILLISECONDS)
    .addInterceptor(jmHeadersInterceptor)
    .build()

private val jmImageClient: OkHttpClient = baseOkHttpClient.newBuilder()
    .connectTimeout(JmConstants.IMAGE_CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
    .readTimeout(JmConstants.IMAGE_READ_TIMEOUT_MS, TimeUnit.MILLISECONDS)
    .writeTimeout(JmConstants.IMAGE_WRITE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
    .callTimeout(JmConstants.IMAGE_CALL_TIMEOUT_MS, TimeUnit.MILLISECONDS)
    .addInterceptor(jmHeadersInterceptor)
    .build()

private val jmDomains by lazy {
    JmDomainManager(
        client = jmApiClient,
        prefs = appContext.getSharedPreferences(JmConstants.PREF_NAME, Context.MODE_PRIVATE),
    )
}
private val jmApi by lazy { JmApi(client = jmApiClient, domains = jmDomains, backgroundScope = jmScope) }
private val jmImageDownloader by lazy { JmImageDownloader(client = jmImageClient, domains = jmDomains) }
```

- `ImageLoader` 组件改为 `add(JmImageFetcher(downloader = jmImageDownloader))`。
- `baseOkHttpClient`、MangaDex 的 `apiOkHttpClient`、其他源使用的 client 均保持不变。
- 图片 client 不挂 `JmCookieJar`、不带 API token/签名；仅保留统一 UA 与 `/media/` 需要的 Referer / `X-Requested-With`。
- `jmScope` 只在 `BuildConfig.DEBUG` 下有实际工作（release 不创建 `JmcomicSource`，但 `jmScope` 为空闲 scope 无副作用；也可把 `jmDomains` 等保持 `by lazy` 避免 release 初始化）。

---

### 4.5 `JmDomainManager.kt`：健康模型重写

#### 4.5.1 数据结构

```kotlin
@Serializable
internal data class HostHealth(
    val failures: Int = 0,          // 连续失败次数
    val cooldownUntil: Long = 0L,   // 冷却截止时间（wall clock ms）
    val latencyEwmaMs: Double = 0.0,
    val latencySamples: Int = 0,
    val lastSuccessAt: Long = 0L,
    val lastFailureAt: Long = 0L,
)
```

- 内存：`apiHealth: HashMap<String, HostHealth>`、`imageHealth: HashMap<String, HostHealth>`（各自 `healthLock` 保护）。
- 构造参数保持 `client`、`prefs`、`clock`，新增可选 `urlFor` 不放在这里（探测 URL 由 `JmApi` 负责）。
- 初始化时从 prefs 读取 `api_health` / `image_health`（`Json { ignoreUnknownKeys = true }`），损坏则忽略；顺手清理超过 `HEALTH_RETENTION_MS` 未更新或不在当前候选列表中的条目。
- 变更后 `persistHealth()`：`prefs.edit().putString(...).apply()`（异步落盘；主机数量最多十几个，编码成本可忽略）。

#### 4.5.2 排序分档

对给定候选列表（按存储顺序）与 `exclude` 集合，先过滤 `exclude`，再按以下三档排序后拼接：

| 档位 | 条件（`now = clock()`） | 排序键 | 说明 |
|---|---|---|---|
| **Tier 0 健康** | `cooldownUntil <= now` 且 `failures == 0` 且 `lastSuccessAt > 0` | `latencyEwmaMs` 升序 → 存储顺序 | 首选；延迟越低越靠前 |
| **Tier 1 试探/未知** | `cooldownUntil <= now` 的其他主机 | 从未尝试过（`lastSuccessAt == 0 && lastFailureAt == 0`）在前（按存储顺序）；其余按 `failures` 升序 → `lastFailureAt` 升序 → 存储顺序 | 仅在无 Tier 0 时被使用；冷却刚结束的失败主机排在从未尝试主机之后 |
| **Tier 2 冷却中** | `cooldownUntil > now` | `cooldownUntil` 升序 → 存储顺序 | 仅在 Tier 0/1 都为空（例如全部排除或全部冷却）时兜底 |

关键行为（与旧实现对比）：

- **失败不再清空延迟**；`markFailure` 只增加 `failures`、设置 `cooldownUntil`、更新 `lastFailureAt`。
- **未知主机不再排到健康主机前面**；新注册/discovered 主机追加到列表前部只影响它在 Tier 1/Tier 2 中的顺序，不影响 Tier 0 健康主机。
- 冷却到期的失败主机不会回到 Tier 0（因为 `failures > 0`），仍留在 Tier 1，不会抢占当前健康主机；只有试探成功后才清零失败并回到 Tier 0。
- 所有主机都在冷却时仍会按 Tier 2 挑冷却最早结束的主机尝试；若成功立即恢复健康（`failures = 0`），避免“全灭后永远不可用”。

#### 4.5.3 失败冷却与成功

```kotlin
fun markSuccess(kind, host, latencyMs)  // 对应 markApiSuccess / markImageSuccess
fun markFailure(kind, host, retryAfterMs: Long = 0L) // 对应 markApiFailure / markImageFailure
```

- 成功：`failures = 0`、`cooldownUntil = 0`、`lastSuccessAt = now`、更新 EWMA：
  `ewma = if (samples == 0) sample else ALPHA * sample + (1 - ALPHA) * ewma`，`samples++`。`latencyMs <= 0` 时不更新 EWMA，但仍记为成功。
- 失败：`failures++`；`cooldown = min(BASE * 2^(failures - 1), MAX)`，即 60s → 120s → 240s → 480s → 600s；若传入 `retryAfterMs > 0`（429），`cooldown = max(cooldown, min(retryAfterMs, RETRY_AFTER_MAX_MS))`；`cooldownUntil = now + cooldown`；`latencyEwmaMs/latencySamples/lastSuccessAt` 保留。
- 延迟测量（调用方）只统计拿到限流/并发许可之后、从发起请求到响应体读完的时间，不含限流等待。
- 不设额外“半开锁”：并发度受 API 信号量（3）和图片信号量（4）限制，最坏同时几个试探请求，规模可控。

#### 4.5.4 对外方法（替换旧 API）

```kotlin
fun apiCandidates(): List<String>              // 保留
fun imageCandidates(): List<String>            // 保留

fun orderedApiHosts(exclude: Set<String> = emptySet()): List<String>
fun orderedImageHosts(exclude: Set<String> = emptySet()): List<String>
fun nextApiDomain(exclude: Set<String> = emptySet()): String?   // 全部被 exclude 时返回 null
fun nextImageHost(exclude: Set<String> = emptySet()): String?

fun markApiSuccess(host: String, latencyMs: Long)
fun markApiFailure(host: String, retryAfterMs: Long = 0L)
fun markImageSuccess(host: String, latencyMs: Long)
fun markImageFailure(host: String, retryAfterMs: Long = 0L)

fun isCoolingApi(host: String): Boolean          // 后台探测跳过冷却中的主机
fun apiProbeDue(now: Long = clock()): Boolean
fun markApiProbed(now: Long = clock())

fun registerApiDomain(raw: String?)             // 保留（prepend + persist，不再改变健康排序）
fun registerImageDomain(raw: String?)           // 保留
fun ensureFreshAsync(scope: CoroutineScope)     // 后台刷新，不阻塞调用方
suspend fun ensureFresh()                       // 保留 suspend 版本，供后台任务与测试直接调用
fun resetImageHealth()                          // 保留：清空图床发现 + 图床健康（含持久化），不动 API
```

删除：`nextImageDomain()`（不再在映射时选图床）、`recordLatency()`（并入 `mark*Success`）、`imageHostsFor(url)`（由 `nextImageHost(exclude)` + 调用方拼 URL 取代）。

#### 4.5.5 域名发现（后台）

- `discover()` 改为使用 `JmHttp.awaitText()`，每个域名服务器 URL 包一层 `withTimeoutOrNull(DISCOVERY_REQUEST_TIMEOUT_MS)`；3 个 URL 顺序尝试但每个最多 6 秒，整体在后台。
- `ensureFresh()` 保持 24 小时 TTL 与 `discoveryMutex` 双检；成功发现后 `(discovered + apiDomains).distinct()` 并持久化，不重置已有健康分；`discoveredAt` 无论成功失败都更新（保持旧行为，避免每次请求重试发现）。
- `ensureFreshAsync(scope)`：检查 TTL → 若 `refreshJob?.isActive == true` 直接返回 → `scope.launch { ensureFresh() }`。不占用户 API 限流配额（发现使用原始 `client` 调用，不经过 `JmApi` 的限流器），每天最多 1 轮、只运行在后台。

#### 4.5.6 `resetImageHealth()`

- 清空 `imageHealth` 中所有条目（并持久化 `image_health`）、`imageDomains = JmConstants.IMAGE_DOMAINS`、持久化 `image_domains`；`apiDomains`/`apiHealth`/`api_probed_at` 不受影响。
- 冷启动后重置同样生效（因为健康已持久化）。

---

### 4.6 `JmApi.kt`：可取消、有界重试、预热不阻塞

#### 4.6.1 构造与测试缝

```kotlin
internal class JmApi(
    private val client: OkHttpClient,
    private val domains: JmDomainManager,
    private val backgroundScope: CoroutineScope? = null, // 生产传 AppContainer 的 jmScope；单测传 null 关闭后台任务
    private val apiLimiter: JmRateLimiter = JmRateLimiter(JmConstants.API_PERMITS_PER_WINDOW),
    private val apiConcurrency: Semaphore = Semaphore(JmConstants.API_CONCURRENT_REQUESTS),
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val urlFor: (host: String, path: String) -> String = { host, path -> "https://$host$path" },
)
```

`urlFor` 默认值即生产行为，单测用 MockWebServer 把候选域名映射到本地服务器 URL。

#### 4.6.2 `ensureWarm()`（每进程一次，最多阻塞约 4 秒）

```kotlin
private suspend fun ensureWarm() {
    if (warmedUp) return
    warmUpMutex.withLock {
        if (warmedUp) return
        // 1) 域名发现：后台，不等待
        backgroundScope?.let { domains.ensureFreshAsync(it) }

        // 2) /setting：只做一次尝试，总超时 4s，不写健康（超时不代表主机坏）
        val now = clock()
        if (lastWarmAttemptAt == 0L || now - lastWarmAttemptAt >= WARM_RETRY_COOLDOWN_MS) {
            lastWarmAttemptAt = now
            runCatching {
                requestObject(
                    path = "/setting",
                    alreadyWarm = true,
                    totalTimeoutMs = JmConstants.SETTING_TOTAL_TIMEOUT_MS,
                    maxAttempts = 1,
                    reportHealth = false,
                )?.let { setting ->
                    domains.registerApiDomain(setting.jmText("base_url"))
                    domains.registerImageDomain(setting.jmText("img_host"))
                }
            }
        }
        warmedUp = true

        // 3) API 主机后台探测（最多每 6 小时一次）
        if (backgroundScope != null && domains.apiProbeDue(now) && probeJob?.isActive != true) {
            probeJob = backgroundScope.launch { runCatching { probeApiHosts() } }
        }
    }
}
```

- `/setting` 失败不抛错（保持旧行为），首次列表请求最多多等 4 秒；`lastWarmAttemptAt` 控制失败后 5 分钟内不重复尝试。
- `reportHealth = false`：`/setting` 的短超时可能是我们主动截断，不据此冷却主机。
- 域名发现完全不参与首屏等待。

#### 4.6.3 `execute()` 公共重试执行器

```kotlin
private suspend fun <T> execute(
    path: String,
    secret: String,
    totalTimeoutMs: Long = JmConstants.API_TOTAL_TIMEOUT_MS,
    maxAttempts: Int = JmConstants.API_MAX_ATTEMPTS,
    reportHealth: Boolean = true,
    parser: (RawText) -> T,
): T
```

流程：

1. `withTimeoutOrNull(totalTimeoutMs) { ... }` 包住整个重试循环；超时返回 null 时抛 `SourceException.Timeout()`（若已有更具体错误则抛该错误映射）。外层协程取消仍抛 `CancellationException`（`withTimeoutOrNull` 不吞外部取消）。
2. 循环最多 `maxAttempts` 次：
   - `val host = domains.nextApiDomain(exclude = tried) ?: break`；`tried += host`。
   - `apiConcurrency.withPermit { apiLimiter.acquire(); ... }`（先占并发许可，再取速率名额；均可取消）。
   - 生成 token（`ts = nowSeconds()`），`urlFor(host, path)` 构造请求；`startedAt = clock()`；
   - `val response = client.newCall(request).awaitText()`；捕获 `CancellationException` 直接抛出；捕获 `IOException` 等传输异常 → `reportHealth` 时 `domains.markApiFailure(host)`，记录 `lastError`，进入下一次尝试。
   - `elapsed = clock() - startedAt`。
   - 按 §6 矩阵分类响应：
     - 成功 2xx → 调用 `parser(RawText(body, ts))`：
       - 解析成功 → `reportHealth` 时 `domains.markApiSuccess(host, elapsed)`，返回结果；
       - 抛出非 `SourceException.Http` 的解析失败（空 body、非法 JSON、AES 解密失败、被劫持 HTML，即 `SourceException.Parse` 等）→ 视为该主机返回异常内容：`markApiFailure(host)`，记录错误，继续下一主机；
       - 抛出 `SourceException.Http`（2xx 但 JSON 信封 `code != 200` 的业务错误）→ 直接抛出，**不换主机、不写健康**（主机可达）；
     - 可切换的 HTTP 状态（403/408/429/5xx）→ `markApiFailure(host, retryAfterMs)`，记录 `SourceException`，继续；
     - 不可切换的 HTTP 状态（404 → `NotFound`，其他 4xx/3xx → `Http`）→ 直接抛出，不写健康（内容/鉴权错误不归咎于主机）。
3. 循环结束：若 `lastError != null` 抛 `asSourceError(lastError)`，否则抛 `SourceException.Timeout()`/`Unknown()`。

`requestObject` 调整为：

```kotlin
private suspend fun requestObject(
    path: String,
    alreadyWarm: Boolean,
    totalTimeoutMs: Long = JmConstants.API_TOTAL_TIMEOUT_MS,
    maxAttempts: Int = JmConstants.API_MAX_ATTEMPTS,
    reportHealth: Boolean = true,
): JsonObject? {
    if (!alreadyWarm) ensureWarm()
    return execute(path, JmConstants.TOKEN_SECRET, totalTimeoutMs, maxAttempts, reportHealth) { raw ->
        val envelope = parseObject(raw.text)
        val code = envelope.jmInt("code") ?: 200
        if (code != 200) throw SourceException.Http(code, envelope.jmText("errorMsg")?.take(200))
        when (val data = envelope["data"]) {
            null, is JsonArray -> null
            is JsonObject -> data
            is JsonPrimitive -> parseObject(JmCrypto.decryptApiData(data.content, raw.ts))
            else -> null
        }
    }
}
```

好处：被拦截/被墙域名返回 200 HTML 或损坏数据时也会切换下一主机，而不是直接抛 Parse 给用户；`/setting` 的 200 响应同样在循环内解析。

`scrambleId(chapterId)` 用同一 `execute`，parser 提取 `scramble_id`（无匹配返回 null，视为成功，沿用 `SCRAMBLE_220980` 兜底）；其余 `album/chapter/search/categories` 保持不变签名，内部走 `requestObject`。

注意：`album()` 等调用 `ensureWarm()` 后再 `requestObject(..., alreadyWarm = true)`，避免在 `warmUpMutex` 内重入。

#### 4.6.4 后台 API 主机探测

```kotlin
private suspend fun probeApiHosts() {
    val hosts = domains.apiCandidates()
    coroutineScope {
        val gate = Semaphore(JmConstants.API_PROBE_CONCURRENCY)
        hosts.map { host ->
            async {
                gate.withPermit {
                    if (domains.isCoolingApi(host)) return@withPermit
                    val ts = nowSeconds()
                    val (token, param) = JmCrypto.token(ts, JmConstants.TOKEN_SECRET)
                    val request = Request.Builder()
                        .url(urlFor(host, "/setting"))
                        .header("user-agent", JmConstants.USER_AGENT)
                        .header("token", token)
                        .header("tokenparam", param)
                        .header("accept", "*/*")
                        .build()
                    val startedAt = clock()
                    val ok = runCatching {
                        withTimeoutOrNull(JmConstants.API_PROBE_TIMEOUT_MS) {
                            client.newCall(request).awaitText()
                        }?.let { it.code in 200..299 && it.body.isNotBlank() } ?: false
                    }.getOrDefault(false)
                    if (ok) domains.markApiSuccess(host, clock() - startedAt)
                    else domains.markApiFailure(host)
                }
            }
        }.awaitAll()
    }
    domains.markApiProbed(clock())
}
```

- 不占用户 API 限流器；并发上限 4、单主机 3 秒超时、每 6 小时最多一轮、每进程最多一个 job。
- 不注册探测返回的 `base_url`/`img_host`（避免探测改变列表）；只记录健康/延迟。
- 目的：解决“粘性最优主机如果偏慢，其他主机永远不会被测到”的问题；探测完成后下次请求即按真实延迟选最快主机。
- 若设备离线导致探测失败，主机只会进入普通冷却；所有主机冷却时 Tier 2 仍会尝试，网络恢复后首个成功请求即重置失败计数（见 §4.5.2）。

---

### 4.7 `JmImageUrl.kt`：URL 去主机化 + 稳定缓存 key

新格式（不再包含图床域名）：

```
jmimg://img/{photoId}/{stripCount}/{fileName}?path=%2Fmedia%2Fphotos%2F{chapterId}%2F{fileName}
jmimg://img/{albumId}/0/{albumId}_3x4.jpg?path=%2Fmedia%2Falbums%2F{albumId}_3x4.jpg
```

```kotlin
internal data class JmImageRequest(
    val path: String,          // 以 "/" 开头，主机无关
    val photoId: Long,
    val stripCount: Int,
    val fileName: String,
) {
    val isGif: Boolean get() = fileName.endsWith(".gif", ignoreCase = true)
}

internal object JmImageUrl {
    const val SCHEME = "jmimg"

    fun build(photoId: Long, stripCount: Int, fileName: String, path: String): String =
        "$SCHEME://img/$photoId/$stripCount/${Uri.encode(fileName)}?path=${Uri.encode(path)}"

    fun buildCover(albumId: String): String = build(
        photoId = albumId.toLongOrNull() ?: 0L,
        stripCount = 0,
        fileName = "${albumId}_3x4.jpg",
        path = "/media/albums/${albumId}_3x4.jpg",
    )

    /** Coil 磁盘缓存 key：与图床域名无关，换图床后同一页仍命中缓存。 */
    fun cacheKey(request: JmImageRequest): String =
        "$SCHEME://cache/${request.photoId}/${request.stripCount}/${Uri.encode(request.fileName)}"

    fun parse(raw: String): JmImageRequest? {
        val uri = runCatching { Uri.parse(raw) }.getOrNull() ?: return null
        if (!SCHEME.equals(uri.scheme, ignoreCase = true)) return null
        val segments = uri.pathSegments
        if (segments.size < 3) return null
        val photoId = segments[0].toLongOrNull() ?: return null
        val stripCount = segments[1].toIntOrNull() ?: return null
        val fileName = segments[2]
        val path = uri.getQueryParameter("path")
            ?: uri.getQueryParameter("url")?.let { legacy ->
                runCatching { Uri.parse(legacy).path }.getOrNull()
            }
            ?: return null
        if (!path.startsWith("/")) return null
        return JmImageRequest(path = path, photoId = photoId, stripCount = stripCount, fileName = fileName)
    }
}
```

- **向后兼容**：仍能解析旧格式 `?url=https://host/media/...`（取其中的 path）；新代码只生成 `?path=` 格式。旧 Coil 磁盘缓存条目因 key 变化一次性失效，属可接受的一次性缓存未命中。
- `build`/`buildCover` 不再接收 `imageDomain` 参数。

---

### 4.8 新增 `JmImageDownloader.kt` + 重写 `JmImageFetcher.kt`

#### 4.8.1 拆分原因

把“图床选路 + 下载 + 失败切换 + 健康回写”从 Coil/Bitmap/缓存逻辑中拆出到 `JmImageDownloader`，便于用 MockWebServer 做纯 JVM 单测；`JmImageFetcher` 只负责 Coil 适配、磁盘缓存、解码。

```kotlin
internal class JmImageDownloader(
    private val client: OkHttpClient,
    private val domains: JmDomainManager,
    private val limiter: JmRateLimiter = JmRateLimiter(JmConstants.IMAGE_PERMITS_PER_WINDOW),
    private val concurrency: Semaphore = Semaphore(JmConstants.IMAGE_CONCURRENT_REQUESTS),
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val urlFor: (host: String, path: String) -> String = { host, path -> "https://$host$path" },
) {
    suspend fun download(target: JmImageRequest): ByteArray?
}
```

#### 4.8.2 `download()` 流程

1. `withTimeoutOrNull(IMAGE_TOTAL_TIMEOUT_MS) { ... }` 包住全部图床尝试；超时返回 null。
2. 最多 `IMAGE_MAX_ATTEMPTS = 3` 次：
   - `val host = domains.nextImageHost(exclude = tried) ?: break`；`tried += host`。
   - 候选顺序来自 `orderedImageHosts()`：健康主机按延迟升序；没有健康主机时从未尝试的种子/新主机按顺序；冷却中的主机只在没有其他候选时兜底。**原 URL 主机不再强制第一位**。
   - `concurrency.withPermit { limiter.acquire(); val call = client.newCall(request); startedAt = clock(); outcome = call.awaitBytes() }`，捕获 `CancellationException` 直接抛出；`IOException` 记为传输失败。
   - 分类：
     - `2xx` 且 body 非空且 `JmImageCodec.looksLikeImage(bytes)` 为真 → `domains.markImageSuccess(host, elapsed)`，返回 bytes。
     - `404` → 停止尝试，返回 null，**不写健康**（可能只是该路径缺失）。
     - `403 / 408 / 429 / 5xx` → `domains.markImageFailure(host, retryAfterMs)`，继续下一主机。
     - `2xx` 但空 body 或不是图片（如被劫持返回 HTML）→ `domains.markImageFailure(host)`，继续下一主机。
     - 其他状态码（400/401 等）→ 停止，不写健康。
3. 全部尝试失败/超时返回 null（Coil 显示错误态，可手动重试）。

图片请求头保持现有集合：`user-agent`、`x-requested-with`、`referer`、`accept: image/avif,image/webp,image/apng,image/*,*/*;q=0.8`。请求 URL 由 `urlFor(host, target.path)` 生成，删除 `rewriteHost`（不再需要拼接/替换完整 URL）。

#### 4.8.3 `JmImageCodec.looksLikeImage(bytes)`

新增轻量魔数校验（不额外解码，不改变 `decode`）：

- JPEG `FF D8 FF`；PNG `89 50 4E 47 0D 0A 1A 0A`；GIF `GIF87a` / `GIF89a`；WebP `RIFF....WEBP`；AVIF 等 `....ftyp`（偏移 4 为 `ftyp`）。
- 至少 12 字节；空 body 或 HTML/JSON 直接判否，避免把错误页当图片写入缓存。

#### 4.8.4 `JmImageFetcher` 重写

```kotlin
internal class JmImageFetcher(
    private val downloader: JmImageDownloader,
) : Fetcher.Factory<Uri> {
    override fun create(data: Uri, options: Options, imageLoader: ImageLoader): Fetcher? {
        val target = JmImageUrl.parse(data.toString()) ?: return null
        return object : Fetcher {
            override suspend fun fetch(): FetchResult? { ... }
        }
    }
}
```

`fetch()` 流程（不再整个包 `withContext(Dispatchers.IO)`）：

1. `val cache = imageLoader.diskCache`；`val key = JmImageUrl.cacheKey(target)`。
2. `val cached = withContext(Dispatchers.IO) { readCache(cache, key) }`。
3. 命中缓存的 bytes 直接进入解码/返回；未命中则 `val bytes = downloader.download(target) ?: return null`。
4. GIF：先 `withContext(Dispatchers.IO) { writeCache(cache, key, bytes) }`（仅网络下载时），返回 `SourceFetchResult(...)`。
5. 非 GIF：`val bitmap = withContext(Dispatchers.Default) { JmImageCodec.decode(bytes, target.stripCount) } ?: return null`；**解码成功后才写缓存**（修复目前先写缓存后解码、损坏数据永久污染缓存的问题）；返回 `ImageFetchResult(bitmap.asImage(), isSampled = false, dataSource = if (cached) DataSource.DISK else DataSource.NETWORK)`。
6. 解码放在 `Dispatchers.Default`，磁盘读写放在 `Dispatchers.IO`，网络等待走 OkHttp 回调，不占线程。

缓存 key 稳定后，图床主机变动不会导致封面/页图重复下载；封面/页图共享现有 256MB Coil 磁盘缓存。

---

### 4.9 `JmMapper.kt` / `JmcomicSource.kt`

#### 4.9.1 `JmMapper.kt`

移除所有 `imageDomain` 参数：

```kotlin
fun mangaFromAlbum(album: JsonObject): Manga            // coverUrl = coverUrl(id)
fun mangaFromListItem(item: JsonObject): Manga          // coverUrl = coverUrl(id)
fun pagesFromChapter(chapter: JsonObject, chapterId: String, scrambleId: Long): List<ComicPage>
fun coverUrl(albumId: String): String = JmImageUrl.buildCover(albumId)
```

- 页面 URL：`JmImageUrl.build(photoId, stripCount, fileName, path = "/media/photos/$chapterId/$fileName")`。
- 封面：`JmImageUrl.buildCover(albumId)`（path `/media/albums/${albumId}_3x4.jpg`）。
- 其余字段映射不变。

#### 4.9.2 `JmcomicSource.kt`

- 删除 `manga()`、`pages()`、`toListPage()` 中的 `domains.nextImageDomain()` 调用，按新签名调用 mapper。
- 列表/搜索/排序/pageSize 逻辑不变。
- `album()` 加互斥单飞（详情页 `manga()` 与 `chapters()` 并发时只发一次 `/album`）：

```kotlin
private val albumMutex = Mutex()

private suspend fun album(albumId: String): JsonObject? {
    synchronized(albumCache) { albumCache[albumId] }?.let { return it }
    return albumMutex.withLock {
        synchronized(albumCache) { albumCache[albumId] }?.let { return@withLock it }
        api.album(albumId)?.also { loaded -> synchronized(albumCache) { albumCache[albumId] = loaded } }
    }
}
```

说明：代价是不同作品的并发详情加载会串行；本应用同一时刻只打开一个详情页，影响可忽略，且取消安全（持锁协程取消即释放，等待者自行重试）。缓存仍为 8 条 LRU。

- `pages()` 仍并发请求 `/chapter` 与 `/chapter_view_template`（共享 API 限流/并发许可）；`resetNetworkState()` 仍只调用 `domains.resetImageHealth()`。

---

## 5. 关键时序

### 5.1 冷启动首屏列表（首页/发现）

```
HomeViewModel 并发 latest() + popular()
  └─ JmApi.categories → ensureWarm()
       ├─ domains.ensureFreshAsync(jmScope)   // 后台，不等待；不占用户限流
       ├─ /setting：1 次尝试，总超时 4s；失败忽略、不写健康（5 分钟内不重复）
       ├─ launch { ensureFresh() }（若 24h 过期）
       └─ launch { probeApiHosts() }（若 6h 未探测；后台并发 ≤4，3s/主机）
  └─ execute("/categories/filter?...")：
       ├─ 先取并发许可(3) 再取 API 速率名额(2/s)
       ├─ 从持久化健康中选最优可用主机（冷启动无健康数据时按存储顺序，先种子 0）
       ├─ 15s callTimeout / 30s 总预算 / 最多 3 个不同主机
       └─ 成功：记录延迟→健康分落盘；2xx 响应解析失败或 5xx/超时 → 冷却该主机并换下一主机
```

最坏新增首屏等待由“发现 135s + setting 135s + 请求 135s”降为“`/setting` ≤4s + 单次请求 ≤30s（通常单主机数百毫秒到几秒）”；后续进程启动直接复用已持久化的健康分。

### 5.2 打开章节 / 阅读页图片

```
ReaderViewModel / ReaderScreen
  ├─ pages(chapterId)：并发 /chapter + /chapter_view_template（API 通道，2 次请求共享 2/s）
  │    └─ 返回 jmimg://...?path=... 列表（URL 不含图床主机）
  └─ Coil AsyncImage（当前页 ± preloadPages，默认最多 5 页并发进入）
       └─ JmImageFetcher.fetch()
            ├─ 按稳定 cacheKey 查 Coil 磁盘缓存 → 命中直接解码
            └─ 未命中 → JmImageDownloader.download()
                 ├─ 图片并发信号量(4) + 图片限流(8 次/秒)，与 API 限流完全隔离
                 ├─ domains.nextImageHost() 动态取当前最优图床（原主机无优先权）
                 ├─ 失败：仅对可重试错误冷却该图床并换下一主机（单图总预算 30s、最多 3 个主机）
                 └─ 成功：记录图床延迟 → 下次请求自然优先该图床（粘性最优）
```

相对现状：5 张图 + 2 个 API 请求不再共用 2 次/秒；`/setting`、列表 API 不再被封面请求阻塞；离屏/取消的图片请求立即释放并发与速率名额。

### 5.3 主机失败与恢复状态机

```
          成功（含探测成功）
   ┌──────────────────────────────┐
   ▼                              │
Tier 0 健康 ──失败──► 冷却中(Tier 2) ──冷却到期──► Tier 1 试探/未知 ──成功──► Tier 0 健康
   ▲                    ▲                              │
   │                    └──────────失败（failures++，冷却时间翻倍，封顶 10 分钟）──┘
   └── 从未失败；或后台探测/真实请求成功
```

- 失败一次：60s 内不再被优先选中；连续失败：2m → 4m → 8m → 10m 封顶。
- 冷却期间如果还有其他健康/未知主机，不会选择它；只有所有主机都处于冷却（或已被本次请求排除）时才按冷却最早结束的顺序兜底。
- 成功后 `failures=0`、冷却清零，EWMA 延续（不会因一次恢复就丢失历史延迟）。

---

## 6. 错误分类与重试矩阵

### API（`JmApi.execute`）

| 情况 | 是否换主机 | 写健康 | 备注 |
|---|---|---|---|
| `IOException` / `SocketTimeoutException` / 连接重置 | 是 | `markApiFailure` | 不含 `CancellationException` |
| HTTP 403 / 408 | 是 | `markApiFailure` | 403 视为被拦截 |
| HTTP 429 | 是 | `markApiFailure(retryAfterMs)` | 冷却 ≥ `Retry-After`（上限 5 分钟） |
| HTTP 5xx | 是 | `markApiFailure` | |
| HTTP 404 | 否 | 不写 | 抛 `SourceException.NotFound` |
| 其他非 2xx（400/401/3xx） | 否 | 不写 | 抛 `SourceException.Http` |
| 2xx 但 body 空白 / JSON 解析失败 / AES 解密失败 / 被劫持 HTML | 是 | `markApiFailure` | 视为该主机返回异常内容 |
| 2xx 且 JSON 信封 `code != 200` | 否 | 不写 | 主机可达，业务错误；抛 `SourceException.Http(code, errorMsg)` |
| 整体 30s 预算耗尽 | — | 已失败的尝试已写 | 抛 `SourceException.Timeout`（已有更具体错误则抛该错误） |
| 协程取消（切页/换源/重试搜索） | 立即停止 | 不写 | `call.cancel()`，不触发 fallback |

### 图片（`JmImageDownloader`）

| 情况 | 是否换图床 | 写健康 | 缓存 |
|---|---|---|---|
| `IOException` / 超时 | 是 | `markImageFailure` | 不写 |
| HTTP 403 / 408 / 429 / 5xx | 是 | `markImageFailure(retryAfterMs)` | 不写 |
| HTTP 404 | 否 | 不写 | 不写 |
| 2xx + 空 body / `looksLikeImage == false` | 是 | `markImageFailure` | 不写 |
| 其他 4xx（400/401 等） | 否 | 不写 | 不写 |
| 2xx + 合法图片字节 | — | `markImageSuccess(host, elapsed)` 并返回 | 解码成功后写 |
| 解码失败（合法魔数但内容损坏） | 否（返回 null） | 不写 | 不写（避免污染缓存） |
| 协程取消 | 立即停止 | 不写 | 不写 |
| 整体 30s 预算耗尽 | — | 已失败尝试已写 | 返回 null |

---

## 7. 文件改动清单

### 新增（main）

| 文件 | 内容 |
|---|---|
| `app/src/main/java/com/baimiao/reader/data/source/jmcomic/JmRateLimiter.kt` | suspend 滑动窗口限流器 |
| `app/src/main/java/com/baimiao/reader/data/source/jmcomic/JmHttp.kt` | `Call.awaitText/awaitBytes`、`retryAfterMs` 解析 |
| `app/src/main/java/com/baimiao/reader/data/source/jmcomic/JmImageDownloader.kt` | 图床选路、下载、失败切换、健康回写 |

### 修改（main）

| 文件 | 内容 |
|---|---|
| `.../data/source/jmcomic/JmConstants.kt` | 新常量、健康/探测/限流/超时参数；删除旧窗口/TTL 常量 |
| `.../data/source/jmcomic/JmDomainManager.kt` | 双层健康表、三档排序、指数冷却、持久化、后台发现、探测状态、`next*Host` API |
| `.../data/source/jmcomic/JmApi.kt` | 可取消执行、有界总预算、解析级 failover、异步发现/探测、有界预热 |
| `.../data/source/jmcomic/JmImageUrl.kt` | 去主机化 `?path=` URL、稳定 `cacheKey`、兼容旧 `?url=` |
| `.../data/source/jmcomic/JmImageFetcher.kt` | 改用 `JmImageDownloader`；解码后再写缓存；线程调度调整 |
| `.../data/source/jmcomic/JmImageCodec.kt` | 新增 `looksLikeImage(bytes)` 魔数校验 |
| `.../data/source/jmcomic/JmMapper.kt` | 移除 `imageDomain` 参数，改用 path 形式 URL |
| `.../data/source/jmcomic/JmcomicSource.kt` | 移除映射期选图床；`album()` 互斥单飞 |
| `.../AppContainer.kt` | 拆分 `jmApiClient`/`jmImageClient`、`jmScope`、新构造注入；移除 JM 全局阻塞限流 |

### 文档

| 文件 | 内容 |
|---|---|
| `CHANGELOG.md` | `### Fixed` 下新增 JM 网络/图片性能修复条目 |
| `docs/ARCHITECTURE.md` | 更新 JM 段描述（拆分客户端、健康持久化、冷却、path 形式 URL、后台发现/探测） |
| `docs/2026-12-15-jmcomic-network-performance.md` | 本方案文档入库（与工作区根目录副本保持一致） |

### 测试

| 文件 | 类型 | 覆盖点 |
|---|---|---|
| `.../jmcomic/JmDomainManagerTest.kt` | 重写 | 分档排序、粘性健康主机、EWMA 多主机排序、未知不抢占健康、未知主机排序、失败冷却与指数退避、冷却到期不抢健康主机、全冷却兜底、429 `Retry-After`、失败保留延迟样本、持久化读写与清理、新注册主机不抢占健康、`exclude` 语义、`resetImageHealth` 只清图床、探测状态 TTL |
| `.../jmcomic/JmRateLimiterTest.kt` | 新增 | 窗口内许可数、等待至窗口滑动、取消等待不占名额、并发调用公平性 |
| `.../jmcomic/JmApiTest.kt` | 新增 | MockWebServer（通过 `urlFor`）：`/setting` 有界且失败不阻塞/不写健康、后台发现不阻塞、传输失败/403/5xx/429 换主机、404 不换且不写健康、200 HTML/坏 JSON 换主机、429 `Retry-After`、总超时映射 `SourceException.Timeout`、取消取消 Call 且不写健康、延迟记录 |
| `.../jmcomic/JmImageUrlTest.kt` | 新增 | 新 `?path=` 构建/解析、旧 `?url=` 兼容、`cacheKey` 与主机无关、封面/GIF/非法输入 |
| `.../jmcomic/JmImageDownloaderTest.kt` | 新增 | MockWebServer：原主机失败→切换并冷却、下次跳过冷却主机、成功后延迟回写并提升排序、404 不惩罚、429、非图片字节 failover、全部失败/总超时返回 null、取消释放并发/限流名额 |
| `.../jmcomic/JmMapperTest.kt` | 修改 | 新签名（无 `imageDomain`）、断言 `path`/`cacheKey` 相关字段而非带主机 `realUrl` |
| `.../jmcomic/JmcomicSourceTest.kt` | 新增 | MockWebServer：`manga()` + `chapters()` 并发只发 1 次 `/album`；`pages()` 并发请求两个端点生成 path 形式 URL |

- 测试依赖：现有 JUnit、Robolectric、`kotlinx-coroutines-test`、MockWebServer 已具备，无需新增依赖。
- 约束：**不在本地跑 Gradle**（用户要求）；所有编译与测试依赖 CI 的 `verify` job 验证。

---

## 8. 文档与 CHANGELOG

`CHANGELOG.md` 的 `### Fixed` 新增：

- JM 列表 / 搜索 / 详情首屏不再被域名发现与 `/setting` 预热长时间阻塞；预热失败有 5 分钟冷却
- JM 的 API 与图片下载拆分独立通道与限流；阅读页图片独立并发（默认 4 并发 / 8 次每秒），取消离屏加载立即释放名额
- JM API 域名与图床健康分持久化；失败主机按 60 秒至 10 分钟指数冷却，按延迟优先使用健康主机
- JM 图床改为下载时动态选路并按实际延迟排序；不再固定先试 URL 中的原图床，失败图床会被跳过
- JM 图片仅在解码成功后写入磁盘缓存，避免错误页污染缓存
- 详情页并发加载详情与章节时合并为一次 `/album` 请求

`docs/ARCHITECTURE.md` 更新 JM 段落，替换旧的“单一客户端 2 次/秒、60 秒失败窗口、10 分钟延迟失效、映射时选图床”等描述。

---

## 9. 实施顺序与发布

1. **步骤 1**：`JmConstants` + `JmRateLimiter` + `JmHttp` 及对应测试。
2. **步骤 2**：`JmDomainManager` 重写与 `JmDomainManagerTest`。
3. **步骤 3**：`JmApi` 重写与 `JmApiTest`。
4. **步骤 4**：`JmImageUrl`、`JmMapper`、`JmImageCodec`、`JmImageDownloader`、`JmImageFetcher`、`JmcomicSource` 及对应测试。
5. **步骤 5**：`AppContainer` 装配、`CHANGELOG.md`、`ARCHITECTURE.md`、方案文档入库；全量 diff 自查（import、@OptIn、括号、未用参数、测试命名）。
6. **步骤 6（发布）**：
   - 目标版本预计 `1.0.0-preview.69`（当前最新 run 68）；最终以 CI 实际 `run_number` 为准。
   - 所有改动合并为**一次** `main` 推送，commit message 含 `[release]`，例如：
     `perf(jmcomic): 拆分 API/图片通道并重构域名健康与图床选路 [release]`
   - 不推送临时分支/PR，避免多消耗构建号；不依赖 Actions artifacts（配额受限），发布 job 自行重建 APK。
   - 推送后监控 `verify` 与 `Publish technical preview`；确认 Release `VERSION.txt` 的 `versionName/versionCode` 与 run_number 一致；若中途失败导致 run_number 顺延，只更新文档中的预览号（`**.md` 不触发 CI）。
   - 源文档（工作区根目录）与 `repo/docs/` 副本保持 SHA-256 一致。

---

## 10. 验收清单

**自动化（CI verify）**
- [ ] `JmDomainManagerTest`、`JmRateLimiterTest`、`JmApiTest`、`JmImageUrlTest`、`JmImageDownloaderTest`、`JmcomicSourceTest`、`JmMapperTest` 全部通过
- [ ] 现有 `ExploreViewModelTest`、`DetailsViewModelTest`、`ReaderViewModelTest` 等无回归
- [ ] `:app:lintDebug` 无新增 error；`:app:assembleDebug`、`:app:assembleDebugAndroidTest` 成功

**功能/性能（人工验收）**
- [ ] 冷启动后首次进入 JM 首页/发现：不再出现“长时间无响应”；`/setting` 失败时列表仍能正常发起
- [ ] 阅读页打开章节：图片不再被 2 次/秒限制；快速滑动/退出阅读页后后台不再持续占用下载名额
- [ ] 断开某台图床（抓包/DNS 屏蔽）：失败一次后后续图片不再先试该图床；全部恢复后能自动回到健康图床
- [ ] 断开某台 API 域名：失败一次后 60 秒内不再被优先选择，并且重启 App 后仍保持（持久化）
- [ ] 所有 API 域名都失败时能正常显示错误态并可重试；恢复网络后下一次请求成功
- [ ] 详情页首次打开只出现 1 次 `/album` 请求（日志/抓包）
- [ ] `设置 → 内容源 → 重置图床与健康` 后：图床列表恢复内置种子、图床健康清空、API 健康不受影响
- [ ] 封面在切换图床后仍能命中磁盘缓存（不再因域名变化重复下载）
- [ ] 其他内容源（MangaDex/咚漫/拷贝/漫画社/再漫画）行为无变化

---

## 11. 风险、边界与非目标

| 风险/边界 | 处理 |
|---|---|
| 首次 `/setting` 最长等待 4s（网络慢时） | 已从两分钟级降为 4s 上限；超时后继续正常请求；若失败，5 分钟内不重复 |
| 图片并发/速率提高（4 并发、8 次/秒）可能触发图床限流 | 常量集中可调；429 会按 `Retry-After` 冷却该图床；必要时可下调为 2 并发 / 4 次每秒 |
| 粘性健康主机可能不是全球最快 | 通过每 6 小时后台 API 探测（`/setting`，3s 超时，并发 4）持续更新 EWMA；图床采用失败切换（与 MangaBox 等一致） |
| 离线时后台探测可能把主机记失败 | 失败进入冷却但所有主机冷却时 Tier 2 仍会尝试；恢复联网后首个成功请求即清零失败计数 |
| 旧 `jmimg://...url=` 格式兼容 | `parse` 兼容读取旧格式；新生成只用 `?path=`；旧缓存 key 失效一次 |
| 行为变化范围 | 仅 Debug JM 源与 `AppContainer` 装配；`baseOkHttpClient`、其他源与 `ComicSource` 接口不变 |
| 非目标 | 不改 `API_PAGE_SIZE`（80）与列表接口分页策略；不改 UI/文案；不改 `JmStripRules`/`JmCrypto` 算法；不改下载功能（JM 无离线下载）；不引入图片代理服务 |

## 12. 回滚

- 无数据模型/数据库迁移；新增的是 SharedPreferences key（`api_health`/`image_health`/`api_probed_at`），旧版本读取时会忽略。
- 若线上（预览）出现不可接受的速度退化或兼容问题，`git revert` 对应提交并重新发版即可；JM 仅 Debug 源，不影响 release 构建功能。
