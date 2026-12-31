# NLmusic 7.3.7 源码候选 · 专项交付及验证边界

## 基线、版本与构建

基线为用户上传的 NLmusic-7.3.6-1-Source.zip（实际基线 versionCode=7360，而不是 9），两份日志为分析依据。应用 ID、minSdk=33、原签名、原 Glasmio/COUI 主题与 R8 Full Release 保持。新版本 7.3.7 / 7370，地址 https://www.nailong.link/nlmusic/7.3.7banbenhao.md。版号文档为用户指定的地址，未实际访问或修改服务器。

## 日志根因与参考边界

- 日志中多次出现 Too many pending requests，源码达到 6 个待完成 HTTP 即拒绝；已改为 6 个活跃请求、每 WebView 32 个待完成请求，队列与请求使用同一截止时间。
- 旧代码将 45 秒组预算除以 7 个工作波次，得到约 7 秒/源。新设 index=10s、script=12s、init=10s、URL=18s、slot=30s、media=12s、group=75s、lookup=150s、主解析=165s。每个启动的候选不再按音源数切分预算；组截止时间仍可取消未启动或较慢候选，特别是低内存单槽位设备，不保证 13 条线路在所有都慢时全部跑完。备用平台每次另限 25s，既有下载恢复另有限时；主解析与后续下载恢复尚未完全合并为单一绝对截止时间。
- 原先云端清单/脚本有强制非 VPN 路径，现统一默认网络，按网络 handle/代理/VPN 变更隔离缓存，源传输始终使用公网 DNS 策略。系统代理和 VPN 的受信边界未改变，不关闭 TLS 验证。
- 两份日志包含 Dancin (feat. Luvli) (Krono Remix) 的下载恢复失败和 R8 混淆异常 ni1。上传未包含对应构建的 mapping.txt，因此不能准确反混淆 ni1；不能凭堆栈猜测异常类型。本次改进独立日志、错误分类与完整响应验证，未获取该受版权保护录音作为测试。
- 参考项目抽查：LX Mobile 的 UserApi v2 request/cancel/response 结构、CurrentMusicX 歌词仓库/匹配、myMusic 网络与歌词路径、NeriPlayer 下载完整性测试、kgka 的逐字歌词转换、md3Music 的歌词飞行任务批处理和 Glasmio/COUI 的既有样式。未移植各参考项目所有模块或修改原有视觉框架。

## 变更范围与尚待完善

| 任务 | 本次源码实现/限制 |
|---|---|
| 1 HTTP 并发 | 全局六活跃、单槽32待完成、绝对截止、槽位/回调释放。JS 的 12 请求及溢出/重复/取消测试通过；原生 Kotlin 并发测试已加入待运行。 |
| 2 网络 | 去除强制直连、公共 DNS 校验、标准 TLS/代理/VPN，路由变化隔离；不同服务器、VPN 和运营商真机需测。代理作为可信解析边界；不宣称能够控制系统代理服务器的内部 DNS。 |
| 3 预算 | 去除每波次除法；各阶段独立，组与前台预算有限。下载恢复仍有独立期限，所有候选最慢时不保证遍历。 |
| 4 LX v2 | GET/HEAD/POST/PUT/PATCH/DELETE/OPTIONS、已有 form/multipart 文本字段/二进制、JSON/空/文本、稳定回调 ID、防重复/超限/取消。与任意第三方脚本完整兼容仍需授权样本。未开放文件、CONNECT、TRACE。 |
| 5 元数据 | QQ 已完整/补全成功/部分/失败/缺 ID 状态和有界合并缓存；各平台基础标识检查，不伪造 songId/quality。非 QQ 暂未增加新元数据授权补全接口。 |
| 6 能力 | null 未知、空集合不支持，声明仅筛选；不自动探测不支持平台或档位。歌曲级无音质与权限错误的全面类型化仍待更多样本。 |
| 7 优选 | 当前音质优先、其他质量显式展开，短有效期、重新解析验证与取消；保持原 Glasmio/COUI 控件。 |
| 8 媒体验证 | 静音 Media3 READY、选中的音轨、缓存/缓冲、已知目录时长和试听校验；不同失败分类及实际音质仍视设备/格式而定，不伪造。 |
| 9 下载失败 | HTTP 200/206、Content-Range/Length、实际字节、容器/音轨/时长、Hi-Res 位深验证，阶段日志和恢复计数。真实 Dancin 故障与 ni1 需原映射/合法测试环境，未复现原曲。 |
| 10 竞争 | 播放/下载均需媒体准备通过才胜出；后续最多2个已验证备用候选、播放和下载缓存隔离，失败后排除旧地址。 |
| 11 地址/缓存 | 类型化短期隔离，网络和账号范围、云端清单与 script digest/TTL 校验；主动清单/源设置变化清理隔离。 |
| 12 音质 | 请求、声明、证据分离；指定档位严格尝试、最高为显式自动策略，未知不映射 HIGH。历史损坏的下载偏好保守回到 STANDARD；未知运行时质量不加入恢复。Atmos/master 未有可靠证据即不标为实际音质。 |
| 13 恢复 | 保持本地优先、完整缓存、在线、备用、合法下载；播放请求代际与有限重试，实际持续播放才增加健康统计。所有跨链路计时/取消真机待验证。 |
| 14 匹配 | 至多3个并行平台搜索，首批最多40项，严守纪要原版/歌手/时长/版本标记/ISRC；最多三平台恢复。 |
| 15 清单 | 启动/刷新不覆盖用户停用，成功刷新增 revision，缓存状态和原因显示。 |
| 16 账号 | 不新增授权或签名，私有账号播放不能当下载 grant。没有已核验下载授权的私有线路明确拒绝；汽水空响应/账号授权行为依赖现有实现，未接真实接口验证或完成服务端级重构。 |
| 17 HTTP | 400/401/403/404/405/410/429/500/502/503分类，Retry-After 退避；网络错误不降源健康，无无限重试，不记录主动取消为连接失败。所有外部服务退避策略未穷尽。 |
| 18 日志 | build/version/commit/process session、sourceId、attemptId、httpId 与分项计数；稳定业务码，禁止完整签名 URL/Token/Cookie；会话计数非每歌曲精确累计，旧日志映射仍需用户提供。 |
| 19 健康 | 有真实媒体准备的候选计分、持续播放再反馈，网络/超时/竞争不惩罚，冷却仅排序。更细粒度在线服务长期统计待实测。 |
| 20 回归 | 已运行下列本地 Java/JS/源码检查，添加未运行的 Kotlin/Android 测试；未完成 Android 13–16 真机及 R8 发行验证。 |

逐字歌词：最多按统一45s预算查询原生、QQ/网易云/酷狗/汽水/酷我/咪咕、CurrentMusic、允许的 AMLL/LRCLIB 和有限其它匹配录音。显式来源没有真实逐字时继续搜索；行歌词不提前终止，短期缓存并保留行歌词。Bilibili 与本地文件保持独立本地/本平台边界；纯音乐、无数据、无权限、服务故障不能保证逐字歌词覆盖 99%，不合成假时间轴。试听时长 6、24、30、44 秒只针对较长的目录记录；真实短曲不误判。最多2–3个其他合法匹配平台（截止可能更早结束）；仅在用户允许试听时才回放原公开试听，不尝试绕过付费或认证。

## 实测记录

- `bash tests/check_737_http.sh`：31 个实际 JVM Java 规则断言，通过；包含 HTTP 状态分类、Retry-After 秒/date、DNS/TLS/reset/timeout 的异常分类模拟、200 JSON/HTML/音频类型、206 完整/部分/错误长度、实际字节数。
- 同脚本 `node tests/check_737_bridge.js`：12 个并行桥接请求、唯一 ID、取消、重复、数组、空响应、429、32 上限，通过。Native HTTP 通过 mock 回调测试，并非真实 Java/Kotlin WebView 网络测试。
- CI 中可直接运行的 Python/Node 25 个脚本通过。含保留的旧项目回归源码断言；对明确变化的旧版号、超时、网络策略、音质和 TTL 断言按新需求更新，非删除测试。
- 新增 `Release737SourceTest.kt`（真实调度器：12请求6槽、取消/超时、13源混合场景、24秒和音质），待 Gradle 执行。
- 新增 `Release737MediaFixtureTest.kt`（Android Media3、本地自有静音 WAV 6/24/44s 与真实短曲），待 Android 设备执行。
- Gradle 尝试：`./gradlew --offline --version`，失败：需要 Gradle 9.6.0，而当前环境无法访问外网（Network is unreachable）。无 SDK、ADB/真机或可用 Kotlin 构建工具。未运行 Android 编译、testDebugUnitTest、lint、assembleRelease、真实网络换路、在线授权下载、OEM/Android 13–16 真机或签名校验。
- 不提供 APK；不报告未实际执行的项目为通过。

## 发布及真机操作（新手）

1. 先备份原 Git 项目和签名密钥，解压源码至仓库；不要上传 keystore、密码、原始日志或 Cookie。确认 Git diff 和本说明；提交前先走新分支。
2. GitHub Actions 的 Build 工作流已增加本次 Java/JS fixture，仍执行项目原有 debug 编译/JVM 测试/lint。首次运行务必检查每个步骤。现有 SDK/Gradle/NDK 版本随原项目保持。
3. Android compatibility 工作流手动运行 API 33/34/35/36/37 模拟器；对应 Android 13–16 真机需要用户提供设备、合法测试音频和授权账号，逐条验证。先执行完整构建，再跑 `./gradlew :app:testDebugUnitTest :app:assembleRelease --console=plain` 与 `./gradlew :app:connectedDebugAndroidTest --console=plain`。
4. 保留原 Release secrets 与签名证书指纹，运行项目既有 `release.yml`，确认 R8 Full 生成映射、APK 通过签名及启动检查，再打 `v7.3.7` 标签发布。实际签名不得使用随机新密钥覆盖现有安装。
5. 在真实授权/自有音频下执行 17 项验收：13源混合、8+HTTP、慢源、DNS/TLS/reset/网络切换、200错误页/正常音频、206完整/不完整、429、URL返回后准备失败、优选TTL、首候选失败备用成功、快速切歌/后台/取消、账号权限和试听、音质证据、同名/Remix、旧下载/边听边存/离线缓存、Android13–16 真机与 R8。下载恢复故障须记录 build/commit/session/request/source/attempt/httpId 和脱敏业务码。不要使用未授权媒体作为测试。 
6. ni1 反混淆需要**生成原日志 APK 的相同构建** mapping.txt。新构建 mapping 无法还原旧构建 ni1。原 release workflow 在私有仓库上传 mapping，公有仓库请自行保存本地私有副本，不公开上传。
