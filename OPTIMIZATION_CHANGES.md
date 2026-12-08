# 奶龙音乐 3.2 — P0 性能优化变更记录

本文件记录对 `NailongMusic-3.2-optimized` 源码副本实施的五项 P0 性能优化（其中 P0-5 与 P0-2 合并实现）。
所有改动均为源码级最小修改：未改 UI、未新增第三方依赖、未触碰 `reference/lx-music-mobile`、未新增独立优化文件。
本机无 Android SDK，按要求未执行 Gradle 构建；编译/真机验证需在下游环境完成。

---

## 一、修改文件清单

| 文件 | 涉及优化项 | 修改性质 |
| --- | --- | --- |
| `app/src/main/java/com/apple/android/music/UserApiEngine.kt` | P0-1、P0-2、P0-5 | 重写 `resolve()` 调度与并发模型；`initialize()` 增加 IO 准备参数并限制主线程作用域；新增进程级 JS/quote 缓存与 `close()` 主线程保护 |
| `app/src/main/java/com/apple/android/music/QrcDecoder.kt` | P0-2、P0-5 | 全文件重写：解码脚本进程内缓存；单例可复用隐藏 WebView + 状态机 + `Mutex` 串行化 |
| `app/src/main/java/com/apple/android/music/AudioPlayer.kt` | P0-3 | 队列持久化改为脏标记 + 主线程节流 debounce + IO 后台写入；`release()` 增加最终落盘 |
| `app/src/main/java/com/apple/android/music/MusicModels.kt` | P0-3 | `savePlaybackQueue()` 上方补充调用线程约束说明（序列化格式未改，保持恢复正确性） |
| `app/src/main/java/com/apple/android/music/LyricRepository.kt` | P0-4 | 全文件重写：分片锁改为注册表 `Mutex` + 按 key 的 `Deferred` 单飞；磁盘/网络/JSON 全部移到锁外；统一总超时预算 |

未新增 Kotlin 源文件；未修改任何 Gradle 配置。

---

## 二、每项实现方式（一句话）

- **P0-1 音源解析主线程 + 全局锁**：`resolve()` 主体移到 `Dispatchers.IO`，仅 `evaluateJavascript`、`WebView` 初始化/销毁与极短的共享状态读写通过 `onMain { }` 回到主线程；原全局 `resolveMutex` 替换为“请求 key → `Deferred`”的 in-flight 合并 + `Semaphore(3)` 有界并发，`registryMutex` 只保护注册表 map，另设 `webMutex` 串行化单 WebView 的 init→eval→await 完整周期（防止并发换源时取消彼此的 JS 回调），网络与脚本准备始终在锁外。
- **P0-2 JS/WebView 资源重复加载**：`lx-user-api-bridge.js` 文本与 `lx-qrc-decode.js` 文本进程内缓存，用户脚本的 `JSONObject.quote(js)` 结果按 URL 做有界 LRU 缓存，脚本下载/转义全部在 IO 且不在 WebView 锁内执行。
- **P0-3 播放队列主线程全量序列化**：所有队列变更仅递增 `queueRevision`，`persistQueueIfChanged()` 只投递一个 6 秒 debounce；到点后在主线程捕获轻量快照，`savePlaybackQueue()` 的完整 JSON 序列化与 SP 写入在 `Dispatchers.IO` 上执行；`release()`（onStop/onDestroy 链路）取消 debounce 并做最终一次 IO 写入。
- **P0-4 歌词仓库锁内网络/磁盘 IO**：16 个分片锁移除，改为 `registryMutex` 保护内存缓存与 per-key `Deferred` 注册；磁盘读、网络 `fetchBest`、JSON 编解码与磁盘写全部在 `Dispatchers.IO` 的 `loadMatch()` 中、锁外执行；统一 20 秒总超时预算，TTL（7 天）、60 条内存上限与缓存写入条件保持不变。
- **P0-5 WebView 池化**：与 P0-2 一并实现——`QrcDecoder` 使用带 `pageReady` 状态机的单例复用 WebView（失败/超时才重建），`UserApiEngine` 保留原有同脚本复用语义并补充 quote 缓存，避免逐次新建+销毁。

---

## 三、逐文件修改点明细

### 3.1 `UserApiEngine.kt`

1. 新增 import：`Deferred`、`async`、`Semaphore`/`withPermit`、`ConcurrentHashMap`。
2. `pending` 从 `mutableMapOf` 改为 `ConcurrentHashMap`：JS 回调在主线程完成 deferred，解析协程在 IO 注册/移除，避免并发 map 破坏。
3. 删除 `resolveMutex`，新增 `inFlight`/`registryMutex`/`resolvePermits`/`webMutex` 四个字段。
4. `resolve()`：按 `(platform, id, quality, downloadOnly, rejectedUrls.hashCode())` 组装 key；相同 key 并发调用共享同一个 `Deferred<MusicTrack?>`；`Semaphore(3)` 限制同时进行的解析数；`registryMutex.withLock` 内仅做 map 注册/移除。
5. 新增 `onMain()`（仅用于 WebView 与共享状态）、`disposeWebViewLocked()`（持 `webMutex` 并在主线程销毁 WebView）。
6. 新增 `doResolve()`：原循环体移到 IO；`InteractionNetworkGate.awaitIdle()`、链接筛选、`availableQualities` 判定、URI 校验、结果解析全部在 IO；`preferred`/`failureCooldown` 的读写放入极短 `onMain` 块；脚本下载在 `webMutex` 之外；JS 回调等待 `withTimeout(18_000) { deferred.await() }` 在 IO；失败重试、60 秒 cooldown、`preferred` 回退、Timeout/Cancellation/Exception 三类 catch 与 WebView 释放语义均保留。
7. `evaluate()` 调用点改为 `webMutex.withLock { onMain { ... } }`，payload 构造逻辑与原先逐字一致。
8. 新增 `ScriptBundle` 与 `prepareScript()`：脚本读取、`scriptInfo()`、bridge 脚本读取、`JSONObject.quote(js)` 在 IO 完成并缓存。
9. `initialize(link, bundle)`：WebView 创建/设置/页面加载/JS 注入 confined 到 `onMain`；`initialization.await()` 回到 IO；`withTimeout(8_000)`、空 `supported` 抛错等判定不变。
10. `close()`：`scope.cancel()` 后按当前线程决定直接或通过主线程 `Handler.post` 执行 `disposeWebView()`，保证 `destroy()` 在主线程。
11. 新增 `companion object`：`bridgeScriptText`（`@Volatile` + 双检锁）与 `quotedScripts`（访问序 `LinkedHashMap`，上限 12 条）。

### 3.2 `QrcDecoder.kt`

1. `cachedScript` + `scriptLock` 双检锁缓存 `lx-qrc-decode.js` 文本。
2. `web`/`pageReady` 单例状态 + `webGate` `Mutex`；`ensureWeb()` 首次加载空白页，`onPageFinished` 完成 `pageReady`，后续调用直接复用。
3. `decode()`：脚本读取与结果解析在 IO；`evaluateJavascript` 在主线程且持有 `webGate`；仍沿用原 IIFE 注入方式（每次调用重新定义 `decodeQrcBytes`，语义不变）；15 秒超时、hex 校验与 `inflateText` 解包逻辑不变。
4. `resetWeb()`：仅在异常/超时/取消时销毁并置空，下次调用重建，避免“卡死页面”永久复用。

### 3.3 `AudioPlayer.kt`

1. 新增文件级常量 `QUEUE_PERSIST_DELAY_MS = 6_000L`。
2. 新增 `QueueSnapshot` 数据类、`queuePersistHandler`/`queuePersistRunnable`/`queuePersistScheduled`/`queuePersistScope`。
3. `persistQueueIfChanged()`：由“立即同步写”改为“置脏 + 投递 6 秒 debounce”。
4. 新增 `flushQueuePersist(final)`：主线程捕获快照，`queuePersistScope`（IO）执行 `library.savePlaybackQueue(...)`；成功后回主线程更新 `persistedQueueRevision`。
5. `release()`：`persistExitProgress()` 之后调用 `flushQueuePersist(final = true)`，确保 `MediaPlaybackService.onStop()` → `onDestroy()` 链路最终落盘。

### 3.4 `MusicModels.kt`

1. `savePlaybackQueue()` 上方新增 `[PERF-P0-3]` 注释，明确该方法仅由后台 worker 或最终 flush 调用；序列化格式（含 `playableUri` 清空、1 万条上限、500 条历史）保持不变。

### 3.5 `LyricRepository.kt`

1. 删除 `locks` 16 分片锁；新增 IO `scope`、`registryMutex`、`inFlight`、`TOTAL_TIMEOUT_MS = 20_000L`。
2. `check()`：先查内存缓存；注册阶段仅在 `registryMutex` 内做 map 注册/查重并创建 LAZY `async`；同 key 并发调用 await 同一个 `Deferred`；`finally` 中按身份移除注册。
3. 新增 `loadMatch()`：磁盘读取 + TTL 校验 + JSON 解析 + `fetchBest()` + JSON 编码 + 磁盘写 + 内存 map 更新，全部在 IO 且无分片锁；内存更新仍用 `synchronized(this@LyricRepository)` 与 60 条 LRU 裁剪。
4. `fetchBest()` 内部原有 12s/8s/22s 嵌套超时保留，外层再包一层 20s 总预算，截断原“alternates 循环最长约 96s”的累积等待。
5. `cached()`/`get()`/`clearMemory()`/`validated()`/`loadLyrics()` 公共 API 与行为不变。

---

## 四、行为不变性说明

- **音源解析**：候选脚本顺序、优先级、12 条上限、downloadOnly 单源策略、音质降级（flac24bit → hires）、`SafeNet` 校验、`rejectedUrls` 拒旧链、60 秒失败冷却、18s/8s 超时、超时/取消/异常三类处理、失败后 WebView 释放与 `preferred` 回退均保留；仅调度线程与并发模型变化。
- **QRC 解码**：输入 hex 校验、IIFE 注入方式、15s 超时、输出 `JSONArray` 解包与 `inflateText` 逻辑完全一致；差异仅在 WebView 生命周期（由“每次新建”改为“复用，失败才重建”）。
- **播放队列**：保存的字段、清空在线 `playableUri`、1 万/500 条上限、`restoredQueue()`/`restoredQueueCurrent()` 的读取路径完全不变；仅写入时机由同步改为合并延迟写入 + 退出最终写入。
- **歌词仓库**：`key()` 版本前缀 `complete-v4`、7 天 TTL、磁盘 JSON 结构、60 条内存上限、`verifiedVersionMatch` 校验、alternates 尝试顺序与上限均未改；仅锁粒度与单飞机制变化。
- **公共 API**：`resolve()`、`decode()`、`check()`/`get()`/`cached()`、`play()`/`refreshProgress()`/`release()`、`savePlaybackQueue()` 等签名均未改变，调用方无需修改。

---

## 五、遗留风险

1. **未构建/未真机验证**：本机无 Android SDK，所有改动仅经静态一致性审查；需在下游环境完成编译与真机回归（尤其切歌、逐字歌词、音源换源、歌词加载）。
2. **单 WebView 串行化**：`UserApiEngine` 只有一个 WebView 实例，`webMutex` 使不同脚本的 init→eval→await 整段串行（网络下载仍在锁外并发）；`Semaphore(3)` 的有界并发主要体现在脚本下载/准备阶段，不会同时跑多份 JS。
3. **in-flight 共享语义变化**：同一 key 的并发请求现在共享结果，且单个调用方取消不会取消共享后台任务（任务会自行清理 WebView）；这是对原“调用方取消即终止”语义的有意调整，用于避免重复请求。
4. **QRC WebView 常驻**：复用 WebView 常驻内存，进程生命周期内不会主动 `destroy()`（仅在失败/超时重建）；空页面加载若永久卡住，下一次解码会超时后重建自愈。
5. **并发解码串行**：`QrcDecoder` 用单个 `Mutex` 串行化，多个歌词页同时解码时吞吐略低于原“每请求一个 WebView”，但避免了实例爆炸；若真机发现瓶颈，可扩展为 2 实例小池。
6. **队列落盘延迟**：常态落盘最多延迟 6 秒；若进程被系统直接杀死且未走 `onStop/onDestroy`，最多丢失最后 6 秒内的队列变更（原实现同样使用 `apply()` 异步写，进程被杀也存在丢失窗口）。
7. **队列序列化格式未压缩**：为满足“恢复播放队列正确性”，仍保存完整字段（最多 1 万首）；长队列的 O(n) 序列化成本仍在，只是已从主线程移到 IO。
8. **歌词总超时收紧**：统一 20 秒预算会截断原 alternates 链路的极端长尾尝试（原本最长约 96 秒），极慢网络下可能少尝试几个备用歌词源；换来的是切歌后歌词不会长时间空白。
9. **quote/脚本缓存内存**：`quotedScripts` 上限 12 条，若每条 ~1 MB，最坏常驻约 12 MB 字符串；已通过访问序 LRU 限制，属于可控的“以内存换 CPU”。
10. **SharedPreferences 并发写**：队列 IO worker 与 `saveExitProgress()` 等主线程 SP 写入仍共用默认 `prefs`；`apply()` 本身线程安全，但大量写入仍会让 disk 写排队（未改动，属既有行为）。

---

## 六、全局一致性审查

审查范围：本次涉及的 5 个文件的 import、引用、协程调度器、线程约束与接口契约。

- **import / 引用**：新增 `Deferred`/`async`/`Semaphore`/`withPermit`/`ConcurrentHashMap`（UserApiEngine）、`Mutex`/`withLock`（QrcDecoder）、`CoroutineScope`/`SupervisorJob`/`CoroutineStart`/`Deferred`/`async`/`Mutex`/`withLock`/`withTimeoutOrNull`（LyricRepository）均在对应文件中使用；无残留 `resolveMutex`、无残留单参数 `initialize(link)` 调用；`onMain` 定义为 `suspend (suspend CoroutineScope.() -> T) -> T`，与 `withContext(Dispatchers.Main.immediate, block)` 签名匹配。
- **协程调度器**：`UserApiEngine.doResolve` = IO；`prepareScript` = IO（无 WebView 锁）；`evaluate`/`initialize` WebView 段 = Main.immediate；JS 等待 = IO；`QrcDecoder` 的 IO 读取/解析 + Main WebView；`LyricRepository` 的 `scope` = IO 且 `loadMatch` 全程在锁外；`AudioPlayer.queuePersistScope` = IO，主线程仅捕获快照与更新 revision。
- **线程约束**：所有 `WebView` 构造/设置/`evaluateJavascript`/`destroy` 均在主线程；`pending` 为并发 map；`preferred`/`failureCooldown`/`web`/`activeScript`/`supported` 的访问被限制在 `onMain` 块或 `webMutex` 临界区（后者提供 happens-before）；`supported`/`explicitlyDeclared` 在 `CompletableDeferred.await()` 之后读取（有 happens-before）；Bridge 回调仍在 Main scope。
- **契约与数据流**：`ScriptBundle.info` 等价于原 `scriptInfo(js).toString()`；`__nailongMusicUrl(...)` 的 payload 拼接逐字保留；`savePlaybackQueue` 四个参数语义与顺序未变；`LyricRepository.check()` 返回值与 `Match` 结构未变；`Deferred` 单飞在 `finally` 中按身份移除，避免误删后来注册者。
- **重复实现**：未新增与现有同职能的工具类；JS 缓存分别位于各自文件（两个脚本用途不同），无重复实现。

**审查轮次**：第 1 轮发现 1 处并发正确性问题——原方案在 JS 回调等待期间释放 `webMutex`，并发换源时另一请求的 `initialize()` 会 `disposeWebView()` 并取消正在等待的 `pending` deferred。已修复为“持有 `webMutex` 覆盖 init→eval→await 完整周期，脚本下载仍在锁外”，并将 quality 不支持分支改为 `return@withLock` 继续下一候选。第 2 轮复审未发现新问题。

**IS_PASS: YES**

（说明：由于本机无 Android SDK，未执行 Gradle 编译；上述结论为静态审查结论，仍需下游客观构建与真机回归确认。）
