# QA 验证报告 — 奶龙音乐 3.2 五项 P0 性能优化

日期：2026-12-02　QA：严过关（Edward）　验证对象：`D:\agent\WorkBuddy\日常\NailongMusic-3.2-optimized`
基线：`C:\Users\zhx\AppData\Local\Temp\nailong-src-analysis\NailongMusic-3.2`（未改动源码副本）

## 结论先行

- **路由判定：NoOne**。未发现本次改动引入的源码 bug；两份"新增 FAIL"均为测试断言过期，已由 QA 自修并回归通过。
- 第 2 轮回归后，6 个离线脚本在优化版上的 PASS/FAIL 分布与基线**完全一致**（127 PASS / 7 FAIL），剩余 7 个 FAIL 在基线同样存在，属于历史失败，不计入本次改动。
- 逐条不变量审查（文件:行号见第 2 节）未发现锁内 IO、Semaphore 泄漏、WebView 周期漏锁或序列化格式变化；但**并发行为只做了静态推理，未做真机/压测验证**，且发现 3 个低概率残留风险（第 5 节）。
- 本机无 Android SDK，未执行 Gradle 编译、未做真机回归，不能声称"编译通过"或"性能已实测提升"。

---

## 1. Summary

| 项目 | 第 1 轮（原始） | 第 2 轮（回归后） |
| --- | --- | --- |
| 脚本数 | 6 | 6 |
| 断言总数（优化版） | 134 | 134 |
| PASS | 126 | **127** |
| FAIL | 8 | **7** |
| 优化版独有 FAIL | 2 | **0** |
| 基线 PASS / FAIL | 127 / 7 | 127 / 7（基线未改动，无需重跑） |
| 测试轮次 | 第 1 轮：发现 2 个测试 bug，自修 | 第 2 轮：回归通过，按 2 轮上限结束 |
| **Routing Decision** | — | **NoOne** |

> 说明：脚本末行的汇总 `PASS N ...` 被计入 PASS 行，因此计数比脚本内 `checks` 字典条目多 1。

---

## 2. 关键不变量逐条审查（文件:行号）

### 2.1 P0-1 `UserApiEngine.kt`

| 不变量 | 证据（优化版文件:行号） | 结论 |
| --- | --- | --- |
| `resolve()` 主体在 IO | `UserApiEngine.kt:141` `withContext(Dispatchers.IO)`；网络/筛选/解析在 143–147、162–230 | PASS |
| 主线程只保留短段 | `onMain` 定义 133–134；短段 150–161（map 读）、189–193（payload + eval）、199–202、211–214、220–223；`initialize` 的 WebView 构建/页面加载 246–282；`inited` 等待在 IO（284） | PASS，无长段主线程阻塞 |
| Semaphore 所有路径释放 | 108 `Semaphore(3)`；122 `resolvePermits.withPermit { doResolve(...) }`，由 `withPermit` 的 finally 统一释放，涵盖正常返回、超时、取消、异常全部路径 | PASS |
| in-flight key 语义 | 117 `platform|id|quality|downloadOnly|rejectedUrls.hashCode()`；`quality`、`downloadOnly`、`rejectedUrls` 均入 key；Set.hashCode 与顺序无关；120–124 注册、128 按身份移除 | PASS（残留风险见 5.1） |
| webMutex 覆盖完整 WebView 周期 | 111 声明；171 加锁；覆盖 173 `initialize` → 174–179 支持集判定 → 184–185 pending 注册 → 189–193 `evaluateJavascript` → 195 `await` → 203 成功返回；206 catch 前释放；脚本下载 `prepareScript` 在 167（锁外） | PASS，已用源码位置顺序校验 |
| 取消/关闭仍清理 WebView | 136–138 `disposeWebViewLocked`；206–215 超时、216–218 取消、219–228 异常三类 catch 均调用；290–301 `disposeWebView()` 取消 `initialization`/`pending`/`httpTasks` 并 `destroy()`；303–309 `close()` 带主线程保护 | PASS |
| JS 回调并发安全 | 65 `pending` 改为 `ConcurrentHashMap`；Bridge 回调 369–375 在主线程 complete | PASS |
| 行为保留 | 12 条候选上限 159、60 秒冷却 212/221、flac24bit→hires 175–177、18s/8s 超时 173/195/268/284、`rejectedUrls` 拒旧链 198、payload 拼接 190–193 与基线 139–141 逐字一致 | PASS |

### 2.2 P0-2 / P0-5 `QrcDecoder.kt`

| 不变量 | 证据 | 结论 |
| --- | --- | --- |
| JS 文本缓存线程安全 | 25 `@Volatile cachedScript` + 26 `scriptLock` + 27–33 双检锁 | PASS |
| 单例 WebView 状态机 | 37 `webGate`、38 `web`、39 `pageReady`；41–61 `ensureWeb()` 首次建页、52–56 `onPageFinished` 完成 ready；80–103 全部 WebView 访问在 Main + `webGate` 内 | PASS |
| 并发不重复 dispose | 所有 `web`/`pageReady` 读写与 `resetWeb()`（64–69）都在同一 `webGate` 临界区内；`resetWeb` 只在 95–100 的 catch 中调用 | PASS，未发现双重销毁路径 |
| 失败/超时自愈 | 83 `withTimeout(15_000)`；95–97 取消、98–100 异常 → `resetWeb()` 置空，下次 `ensureWeb` 重建 | PASS（静态推理，未跑真机 WebView） |
| 结果解析在 IO | 77 脚本读取、104–114 JSON/hex/inflate 解包 | PASS |
| quote/脚本缓存 | `UserApiEngine.kt:314–331`：`bridgeScriptText` 双检锁；`quotedScripts` 访问序 LRU 上限 12，`synchronized` 保护；本地源 link 为内容哈希（`LocalSourceScripts.kt:16,31`），URL 不变则内容不变 | PASS |

### 2.3 P0-3 `AudioPlayer.kt` / `MusicModels.kt`

| 不变量 | 证据 | 结论 |
| --- | --- | --- |
| 6 秒 debounce | `AudioPlayer.kt:51` `QUEUE_PERSIST_DELAY_MS = 6_000L`；90–95 置脏 + `postDelayed`；73–77 revision 机制 | PASS |
| 主线程不再全量 toJson | 98–103 主线程仅 `queue.toList()` 等轻量快照；104–111 `library.savePlaybackQueue(...)` 在 IO scope 执行 | PASS；主线程仍有 O(n) 浅拷贝，非完全零成本 |
| release() 最终落盘覆盖正常停止路径 | 963–967 `release()` → `persistExitProgress()` → `flushQueuePersist(final = true)`；`MediaPlaybackService.kt:274–281` `onDestroy()` → `player.release()` | PASS（"最终写"为 fire-and-forget，见 5.2） |
| 所有队列变更都置脏 | `markQueueChanged()` 调用点 118、204、227、241、454、515、550、781，覆盖 extend/setMode/remove/move/播放切换/setQueue/replaceQueueTrack/播放源变更 | PASS |
| 序列化格式兼容 | `MusicModels.kt:814–822` 与基线 811–819 方法体逐字相同；仅新增 811–813 注释；`playableUri` 清空、1 万/500 上限、`restoredQueue()/restoredQueueCurrent()`（824–829）未变 | PASS |

### 2.4 P0-4 `LyricRepository.kt`

| 不变量 | 证据 | 结论 |
| --- | --- | --- |
| 锁内无网络/磁盘 IO | 34 `registryMutex`；58–70 临界区仅 map 查询/注册/创建 LAZY `async`；磁盘读/TTL/JSON 84–106、`fetchBest` 108、JSON 编码+磁盘写 110–121 全在 `loadMatch` 内 | PASS（已用文本扫描确认锁体内无 `MusicResourceCache`/`fetchBest`/`JSONObject`/`JSONArray` 调用） |
| IO 调度等价性 | 33 `CoroutineScope(SupervisorJob() + Dispatchers.IO)` + 63 `scope.async(LAZY)`，工作协程继承 IO；等价于基线 42 的 `withContext(Dispatchers.IO)` | PASS；原测试只认文本标记，属测试过期 |
| per-key 单飞区分 | 39 key 含 `complete-v4` + platform/id/duration/source；58–69 同 key 共享 Deferred，75 按身份移除；`knownAlternates` 不入 key（风险见 5.3） | PASS（source 区分正确） |
| 20 秒总超时与子超时取消传播 | 29 `TOTAL_TIMEOUT_MS = 20_000L`；64–66 `withTimeoutOrNull` 包裹 `loadMatch`，超时取消子协程并返回 `Match(emptyList())`；139 12s、142 8s、173 22s 子超时；177–183 `loadLyrics` 显式重抛 `CancellationException` | PASS（静态推理） |
| TTL / 60 条 / 写入条件未变 | 26 TTL 7 天；42、87 TTL 校验；30 `LinkedHashMap`、`125` 仅 `match.lines.isNotEmpty()` 时写内存、`126` `while (memory.size > 60)`；与基线 20/27/48/85/86 一致 | PASS |
| 公共 API | 44 `cached()`、46 `get()`、51 `check()`、185 `clearMemory()` 签名与行为未变 | PASS |

---

## 3. 离线脚本结果与基线对比

运行方式：两个目录各运行**自身的**脚本副本（`Path(__file__).resolve().parents[1]` 决定源码根目录），因此基线结果读的是未改动源码。Python 3.13.14，Node v22 可用；无 Android SDK，未跑 Gradle。

| 脚本 | 优化版 R1 | 优化版 R2 | 基线 | 判定 |
| --- | --- | --- | --- | --- |
| `tests/check_optimizations.py` | 31 PASS / 3 FAIL | 31 PASS / 3 FAIL | 31 PASS / 3 FAIL | 3 FAIL 全部历史存在，非本次引入 |
| `tests/check_performance_refactor.py` | 19 PASS / 4 FAIL | 20 PASS / 3 FAIL | 20 PASS / 3 FAIL | 新增的 1 FAIL 是过期断言，已自修；余 3 FAIL 历史存在 |
| `tests/check_playback_regressions.py` | 30 PASS / 1 FAIL | 31 PASS / 0 FAIL | 31 PASS / 0 FAIL | 新增 FAIL 是过期断言，已自修后回归通过 |
| `tests/check_lyric_display_integration.py` | 12 PASS / 0 FAIL | 12 PASS / 0 FAIL | 12 PASS / 0 FAIL | 全通过 |
| `tests/check_32_library_high_refresh.py` | 16 PASS / 0 FAIL | 16 PASS / 0 FAIL | 16 PASS / 0 FAIL | 全通过 |
| `tests/check_lx_playback_pipeline.py` | 17 PASS / 1 FAIL | 17 PASS / 1 FAIL | 17 PASS / 1 FAIL | 1 FAIL 历史存在 |
| **合计** | **126 / 8** | **127 / 7** | **127 / 7** | **优化版与基线持平，无新增源码失败** |

---

## 4. Failed Tests

### 4.1 本次改动引入、已自修的测试 bug（Round 1 → Round 2）

1. `check_playback_regressions.py` — `JS engine serializes overlapping initialization`
   - R1 期望源码含 `resolveMutex.withLock`，实际不含。该全局锁正是 P0-1 要求移除的对象；断言本身过期，源码行为正确。
   - 自修为断言新不变量：`webMutex.withLock` + `Semaphore(3)` + `resolvePermits.withPermit` + `inFlight` + `disposeWebView()`；R2 PASS。
2. `check_performance_refactor.py` — `artwork single-flight and budget tracking keep cache work off the UI lock`
   - 该复合断言末尾要求 `withContext(Dispatchers.IO) in lyric_repo`；P0-4 改用 IO scope 的 `async` 后该文本消失，但工作协程仍继承 IO，语义等价。
   - 自修为断言 `CoroutineScope(SupervisorJob() + Dispatchers.IO)` + `registryMutex.withLock` + `withTimeoutOrNull(TOTAL_TIMEOUT_MS)`；R2 PASS。

两处修改仅涉及测试脚本断言，未改任何 Kotlin 源码；原始 R1 输出已保留在本报告第 3 节。

### 4.2 既有失败（基线同样 FAIL，不属于本次改动）

| 脚本 | 失败项 | 根因（子条件定位） |
| --- | --- | --- |
| `check_optimizations.py` | `image requests bounded and cached` | `Screens.kt` 缺 `Semaphore(4)`；基线相同 |
| `check_optimizations.py` | `saved playlist details and chart songs are pageable` | 页面分页相关旧断言；基线相同 |
| `check_optimizations.py` | `active lyric and word progress use animation` | `FullPlayer.kt` 旧断言；基线相同 |
| `check_performance_refactor.py` | `full-screen lyrics read the local engine clock only while visible and playing` | `FullPlayer.kt` 旧断言；基线相同 |
| `check_performance_refactor.py` | `only active lyric rows read local clock and cache exact word timings` | `FullPlayer.kt`/`LyricsData.kt` 旧断言；基线相同 |
| `check_performance_refactor.py` | `settings choice rows use Glasmio cascading menus` | `Screens.kt` 旧断言；基线相同 |
| `check_lx_playback_pipeline.py` | `HTTPS-only source JS downloads` | 断言寻找不存在的 `SafeNet.read(link` 字面量（基线亦无）；实际 HTTPS 校验在 `SourceTransport.kt:73` 且该文件与基线逐字相同，功能未被改动 |

涉及文件 `Screens.kt`、`FullPlayer.kt`、`SettingsDetail.kt`、`LyricsData.kt`、`SourceTransport.kt` 本次均未修改。

---

## 5. Known Issues / 未验证项

### 5.1 低概率残留风险（源码未改，仅记录）
- **in-flight key 未包含 track 元数据**：`UserApiEngine.kt:117` 仅用 platform/id/quality/downloadOnly/rejectedUrls，而 `toLxInfo()`（562–586）会把 `extra/title/artist/cover/duration` 注入 JS payload。同平台同 id 但元数据不同的并发请求会被合并，理论上可能复用旧元数据的解析结果。现有调用点（`MusicRuntime.kt:214,306,339,433`、`LibraryRefresh.kt:211`、`SongDownloads.kt:111`）均传 `copy(playableUri = "")`，同一 songs id 通常元数据一致，未构造出实际失败场景；未定为 bug。
- **`rejectedUrls.hashCode()` 碰撞**：Set 哈希碰撞概率极低，但非零；如需严格可用排序后内容串做 key。

### 5.2 队列最终落盘不是"硬保证"
- `AudioPlayer.kt:104–111` 的 IO 写是 fire-and-forget，`release()`（963–967）不 await；若进程在 `onDestroy()` 返回后立即被杀，最后这次写可能未完成。
- 若 flush 的 IO 写仍在飞行中又触发 `release()`，两个 `queuePersistScope.launch` 可并发写同一 `SharedPreferences`，旧快照理论上可能后写覆盖新快照（内容通常相同，风险窗口窄）。
- `persistExitProgress()`（944–948）仍在主线程做 `library.saveExitProgress()` 同步 SP 写，属于既有行为，不在本次优化范围。

### 5.3 歌词单飞未纳入 alternates
- `LyricRepository.kt:39` 的 key 不含 `knownAlternates`/`alternatives`。同 key 并发调用时，后来的调用方会拿到首个调用方的 alternate 结果；基线在首轮返回空时会为第二个调用方重新 fetch。实际调用方差异有限，未观察到失败，但语义与基线不完全一致。

### 5.4 本机无法验证
- **无 Android SDK**：未执行 Gradle 编译、未做 lint、未生成 APK。Kotlin 语法/协程 API（如 `Semaphore.withPermit`、`return@withContext` 在 inline `withLock` 中的展开）只做静态审查，需下游编译确认。
- **无真机/模拟器**：未验证切歌、逐字歌词、换源、歌词加载的实际 FPS/卡顿；WebView 复用、15s/18s/20s 超时行为、进程被杀时队列恢复均未实测。
- **单 WebView 串行化**：`webMutex` 使 JS 解析仍串行，`Semaphore(3)` 只并发脚本下载；P0-1 的吞吐收益需真机 profile 确认。
- **`QrcDecoder` WebView 常驻**：进程内不主动 `destroy()`，内存占用上升；页面永久卡住时靠下次 15s 超时自愈，未经真机验证。

---

## 6. 测试改动清单（仅限测试断言）

| 文件 | 改动 |
| --- | --- |
| `tests/check_playback_regressions.py` | 将 `resolveMutex.withLock` 断言替换为新并发模型的等价断言（第 22 行附近） |
| `tests/check_performance_refactor.py` | 将 `withContext(Dispatchers.IO) in lyric_repo` 文本断言替换为 IO scope + registryMutex + 总超时的等价断言（第 113 行附近） |

未修改任何 Kotlin 源文件、Gradle 配置或基线目录内容。

**最终路由：NoOne**（2 轮测试上限已用完，剩余问题按 Known Issues 交付，不再进入第 3 轮）。
