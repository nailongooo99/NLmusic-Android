# NLmusic 3.4 · Actions14 专项升级候选说明

本轮以用户上传的 `NLmusic-3.4-Actions13-专项可靠性修复-完整源码.zip` 为基线修改实际源码。
这是**完整项目源码候选包，不是已通过 Android 编译及真机验收的发布版**。版本仍为 3.4 / versionCode 7，包名 `com.apple.android.music`，最低 Android 13（API 33），保留原 Glasmio / COUI 17 界面组件、依赖与 R8 Full Release、原发行签名流程。没有生成 APK，不将未完成的项目伪装成已实现。

## 一、崩溃定位

上传的报告记录 `java.lang.VerifyError`，调用位置 `NLmusicApplication.installRuntimeDiagnostics()`，从 `NLmusicApplication.onCreate()` 进入。设备在启动时进行 ART 字节码验证，主 Activity 尚未进入，因此仅在 MainActivity 内捕获无法可靠应对这类问题。旧 Application 直接依赖 Kotlin RuntimeLog 和 CrashReportStore，启动阶段耦合较多。

日志可以定位失败的方法，但没有完整 verifier 详细诊断、实际 APK、DEX、同版本 mapping.txt，不能认定具体 R8 变换或 Kotlin 指令是根因。应先隔离启动、保留关键诊断类、让恢复页脱离播放器/UI 库，然后验证实际 minified Release 的启动。

本轮删除原 Kotlin Application 定义，换成独立 Java Application；`EmergencyCrashCollector` 在 attachBaseContext 安装捕获器，`RecoveryActivity` 是独立原生恢复入口。记录 Java 崩溃、原因链、suppressed、线程栈、设备/API/ABI/进程/堆内存、应用阶段及已保存运行日志尾部；原子写入和最小报告作为降级路径。启动时读取系统 ApplicationExitInfo 的本应用历史退出信息，保留错误类型、时间、PID、PSS、RSS 等。故障恢复页面刻意不依赖 Glasmio/COUI/Compose/Media3，这是为了崩溃时仍有最小可运行界面而做的唯一额外设计例外。其余改动仍使用原项目组件。

注意：Java 崩溃、系统退出信息均只能尽力记录；进程在 handler 安装前死亡、操作系统强杀、存储不可用、部分 native 崩溃、OOM 等情形无法保证得到完整日志。恢复页保留每进程最近报告与系统退出信息，不是无限历史；系统未提供 Java 栈时如实显示。Crash 日志从来没有关闭开关。

## 二、22 项需求逐条交付状态

“已写入”仅表示实际源码接入，不代表已运行通过 Android 编译、真机、平台接口或 OEM 适配测试。

| 编号 | 源码状态 | 实际工作及剩余验证 |
|---|---|---|
| 1 | 已写入针对性修复 | Java 最小启动边界、R8 keep、独立恢复页；原 VerifyError 是否彻底消失需 Release 真机复现。 |
| 2 | 已写入 | Crash 始终开启，系统退出补充；运行日志默认关闭，异步队列、脱敏、导出、清空、双进程。最多 20,000 条内存记录，单进程磁盘日志 8 MiB，5 秒写入节流；高峰超过队列上限时标记丢弃数。 |
| 3 | 已写入针对性修复 | PROFILE_OK 后区分本地保存开始/失败与签名器延后；可选签名器异常不应阻塞账号保存。无法确认原故障是 Keystore、签名配置还是其他异常，需真实扫码。 |
| 4 | 已写入 | 移除原全局运行日志“最近1000条……”说明。 |
| 5 | 已写入 | 移除原“记录播放、音源调度……全系统Logcat。”说明。 |
| 6 | 已写入 | 移除音源设置入口的指定说明文字。 |
| 7 | 已写入 | 移除播放优先级、测速解释说明。 |
| 8 | 已写入 | 云端音源卡片显示服务器音源1、服务器音源2……，URL 内部仍保持。 |
| 9 | 已写入 | 解析测速逐平台分行，解析失败、无测试歌曲、超时等标红。 |
| 10 | 已写入 | 移除歌词来源指定说明。 |
| 11 | 部分 | 运行日志默认关闭、队列/脱敏/磁盘工作下沉、日志页面降低刷新频率，减少 UI 热路径竞争；未做设备 Perfetto 或 FrameMetrics 测量，不能确认全部卡顿已解决。 |
| 12 | 已写入 | 未配置首页布局时默认为宫格，原默认列数为3；尊重既有用户明确保存的选项。 |
| 13 | 已写入 | Current 与云端奶龙音源解析用非 VPN Network 选路，指定 DNS/socketFactory 或 Network.openConnection + NO_PROXY。保留用户自定义音源原网络策略。VPN 锁定、企业策略或 OEM 禁止直连时无法保证成功。 |
| 14 | 部分 | 沿用账号授权签名取流链路，为未签名 web track_v2 空响应加 5 分钟冷却，签名链路不受冷却影响。没有完成 myMusic 全量 VIP 直达、全部取流协议与试听/加密格式兼容，不绕过平台授权。 |
| 15 | 部分 | 网易云与 QQ Cookie 登录，先真实账号资料验证，再复用现有加密账号库。酷狗扫码/Cookie 尚未接入。 |
| 16 | 已写入 | Android PackageInstaller Session，写入、fsync、commit、非导出状态广播、请求 USER_ACTION_NOT_REQUIRED，保留系统确认与其他打开方式。不能保证静默安装。 |
| 17 | 未实现 | myMusic 双平台识曲及麦克风/文件双输入需要独立迁移、音频指纹适配及平台/真机验证；未新增假识曲入口。 |
| 18 | 未实现 | 未接入 Jetpack WindowManager 全局折痕布局/Normal、Flat、Book、Tabletop 及桌面三样式；未宣称 1:1 参考布局。 |
| 19 | 已写入 | 音源优选右侧倍速图标，0.5/0.75/1/1.25/1.5/2x，内存记忆，当前/备用/交叠播放器同步。 |
| 20 | 未实现 | 7 次版本点击、浮窗调试系统、帧率与 UI 调参、折屏模拟、隧道监控没有接入。 |
| 21 | 未实现 | CurrentMusicX 已提供 arm64 原生效果相关库和桥接文件，但本轮未迁移其 JNI 生命周期、PCM AudioProcessor、音效参数、其他 ABI 及故障隔离。未以普通 EQ 冒充原版引擎。 |
| 22 | 部分 | 随机列表提前稳定选择下一首，先本地/缓存，在线 URL 做有限音频头探测，失败排除地址再解析，最后10秒复核并把可信候选交给切歌链路。遵守用户预加载/计费网络设置；汽水私有 URL 不做推测性保留，非所有媒体格式可被头部探测证明有效。 |

### 汽水登录日志说明

用户提供的轮询 `SCANNED → CONFIRMED → PROFILE_OK → LOCAL_FAILURE`，同时 `profileVerified=true`，说明远端确认与资料验证已完成，本地保存/签名器初始化等环节是排查重点，而不是二维码接口失败。新增 trace 中 LOCAL_SAVE_STARTED、LOCAL_SAVE_FAILED（1=加密/密钥相关，2=非法参数，3=状态错误，4=IO，9=其他）、SIGNER_DEFERRED、SAVED，保存失败保持具体终态。可选签名器准备失败时保留已验证账户，并提示签名配置延后。

### 隐私、网络与安装限制

- 记录可获取且适合持久化的诊断信息，不记录 Cookie、token、授权头、密码、原始网络载荷等凭证；Android 普通应用不能读取其他应用的全系统 Logcat。导出日志仍可能含设备、时间及使用行为等信息，请仅发给可信开发者。
- “直连”采用 Android 允许的可用非 VPN 网络能力，不绑定整个进程、不停用 VPN、不绕过系统的 VPN 锁定与管理策略。
- “免用户确认”是请求系统处理的安装策略，不是强制静默安装。Android 安装器最终检查 APK、签名、版本、安装来源与权限；OEM 或系统策略可要求确认。
- 新增 Cookie 登录只能用于本人合法账号，既有平台授权不自动扩展为其他平台授权。
- 本轮参考了上传的 myMusic、CurrentMusicX、lx-music-mobile 及基线内现有 Glasmio/COUI 代码，Coda 压缩包为已编译应用，不能视为完整 Android 源码。未完成模块没有复制无验证实现。

## 三、实际检查

离线 Java 自测、Node JS 回归、Python 源码约束检查均已实际运行。另新增对本地保存错误终态与可选签名器延后的 Java 回归断言，以及 Actions14 静态接线检查。
完整结果见 `docs/ACTIONS14_TEST_RESULTS.txt`。静态断言通过不等于 Kotlin/Android 编译成功。
本环境没有 Android SDK、ADB/模拟器、可用 Gradle 缓存。尝试 `bash ./gradlew --version` 时，Gradle wrapper 下载 9.6.0 因 `UnknownHostException: services.gradle.org` 失败。因此没有执行 Android 编译、lint、R8、模拟器或真机测试，未产出 APK。

## 四、GitHub 构建及验证

保留 `.github/workflows/build.yml`、`release.yml`、`android-compatibility.yml`、原 Gradle Wrapper、`scripts/build_signed_release.sh`。新增静态检查纳入 Build；更新 `scripts/check_release_startup.sh`，实际 Release 模拟器先检测 RecoveryActivity 历史页，再检测正常转入 MainActivity。

1. 先在仓库新分支覆盖对应文件，提交完整差异。不要先打发行标签，不要覆盖原签名或在 Git 中提交密码。
2. GitHub → Actions → Build：确认 Debug 编译、单元测试、lint 和既有库验证均成功。
3. Actions → Android 13–17 compatibility smoke → Run workflow：检查各 API 环境、真实 R8 Release 启动及 Android instrumentation；个别预览 API 镜像 availability 取决于 CI。
4. 通过后，Actions → Nailong Music Release → Run workflow，使用原签名 Secrets/变量。手动分支构建产物 `nailong-music-signed-release` 中下载 APK 和 SHA256SUMS.txt。私有仓库另有 `nailong-music-r8-mapping`；公开仓库请自行安全归档 mapping。
5. 真机重点：同一设备覆盖升级与原闪退复现、恢复页导出，运行日志默认关闭/开启/清空，汽水扫码 PROFILE_OK 后的保存、网易云/QQ Cookie（有效/过期/非法），VPN 开关/锁定模式，音源测速换行，倍速/切歌/交叠，随机及缓存预判，更新确认与安装失败回调。
6. 保持 3.4 / 7 是为了不擅自修改服务端版本策略。正式发行前按原项目版本规则同时提升 versionName/versionCode，核对服务器版本文件、更新渠道及 APK 哈希，再打新 tag。原版本同 code 不应视为符合应用内更新门槛。

Git 提交描述：`fix: 加固启动崩溃诊断与日志隐私，优化汽水登录、音源直连、播放预判及更新安装`

## 五、发布阻断事项

本轮没有完成需求 17、18、20、21 以及酷狗登录；14、11、22 仍有部分限制。这些都是明确的待完成工作，不能称为 22 项全部验收通过。没有通过 CI 的正式构建前，请勿在生产用户设备上发布本候选。
