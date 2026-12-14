# NLmusic 3.4 · Actions25 专项交付、闪退分析与验收指南

## 1. 基线与交付状态

- 基线：本次上传的 NLmusic-3.4-Actions24-candidate-source.zip。
- 应用身份：NLmusic，com.apple.android.music，Android 13 / API 33 起，versionName 3.4，versionCode 7。
- 保留原 Glasmio / COUI 17 UI 组件、R8 Full、Release 混淆、资源压缩、原签名和发行配置。
- 本轮新增 CI 回归检查；未关闭原有测试。旧默认进度记忆断言随用户要求改为默认关闭。
- 本地离线回归全部通过；Android Gradle 完整编译、JUnit 和真机验收尚未完成。Gradle Wrapper 下载分发包时因 DNS 解析失败而中止，因此没有生成 APK，不能将源码候选称为已验证正式发行版。

## 2. 七项功能要求

| 编号 | 本轮实现 | 兼容说明 |
|---|---|---|
| 1 | rememberProgress 数据类默认值和无保存项时的偏好读取均改为 false。主动关闭时清理旧保存进度；首次恢复时再次检查当前设置。 | 已明确保存的开启/关闭偏好不被强制重置；同一播放会话的错误恢复不受此默认值影响。 |
| 2 | 汽水扫码提示改为“请使用已登录的汽水音乐 App 扫码，并确认汽水音乐授权”。 | 仅改提示，不改平台二维码、扫码轮询、授权协议及凭证处理。 |
| 3 | iOS 液态玻璃（试验性）警告正文改为深色主题 #FF6961、浅色主题 #C62828，并使用半粗字重。 | 原文、启用/取消逻辑及两套原生弹窗不变。 |
| 4/5 | 常规横屏/宽窗口播放页底部移除重复收藏、音源/倍速/下载/睡眠/桌面歌词操作；上部工具栏依次显示音源优选、倍速、下载、睡眠定时、桌面歌词、收藏、歌词设置和纯净歌词，保留原有适用平台音效入口。 | 采用原生图标按钮及语义描述，44dp 触控目标。宽度不足或大字体时在标题下方换行，不强行挤压标题；底部保留播放控制、进度条及播放列表。专用折叠屏书本/桌面姿态布局保留其原有功能分区；书本横向布局去掉重复收藏，未将动作硬移到铰链另一侧。 |
| 6 | 普通歌曲列表、播放页、刷歌、歌单批量、收藏批量及任务失败重试均经统一确认入口。 | 单曲显示歌曲、歌手及音质，批量显示数量和音质，重试使用已有任务信息；取消/返回/离开前台不入队。确认后重新检查请求身份、当前账号会话和状态，并复用原下载任务去重、权限、授权及音质策略。 |
| 7 | COUI 模糊期望开启而暂处兼容材质时，在前台、启动完成、系统支持、无交互且安全标记可写等条件下每隔至少 5 秒尝试恢复。 | 用户主动关闭不重开；保留安全启动与系统着色器能力判断。连续 3 次未正常结束的 COUI 会话触发持久化熔断；可手动重试。正常结束成功启用的会话后清零计数。进程已闪退时不能在进程内继续定时任务，需下次正常启动再恢复。 |

## 3. 四份报告逐份分析

所有时间为 UTC（报告自身使用 Z 时区）。两份崩溃报告的系统版本均为 Android 16 / API 36，设备 vivo V2606A / PD2302，ABI 支持 arm64-v8a、armeabi-v7a、armeabi。报告记录应用版本 3.4 (7)，但不同 R8 map ID 表明不能将两个构建的混淆符号直接用同一份 mapping 还原。

### 3.1 NLmusic-crash-1797217153072.txt（第一次闪退）

- 2026-12-14 02:59:13.047，PID 14678。
- main #2，java.lang.IndexOutOfBoundsException: Index 100 out of bounds for length 100。
- 调用链首先经过 ArrayList.get，继而出现 ki0.a、j4.<init> 和帧回调 doFrame / Choreographer.doFrame。R8 map ID 前缀 418cd570…，需要该次实际 Release 的 mapping.txt。
- Heap free=44,289,032 bytes，total=134,876,520 bytes，max=268,435,456 bytes，约 86.4 MiB Java 堆已用。退出记录 reason=4，RSS=2,230,324 KiB，PSS=0 KiB。
- 直接致命异常是数组索引等于数组长度，而有效索引最大为 99。报告不是 OutOfMemoryError，不能把较高 RSS 当作已经确认的内存溢出。

### 3.2 NLmusic-runtime-1797217175490.txt（第一次运行报告）

- 报告共 8,778 条应用诊断事件，其中对应 PID 14678 的记录 132 条。
- 该进程中可解析的 HTTP 状态记录：200×39、512×1、403×1、404×1；存在 1 条 source.attempt cancelled 记录。该取消属于应用的请求链路事件，不等于进程崩溃。
- 02:59:06.846 记录 playlist.tracks.wy，02:59:06.989 记录 HTTP 200。
- 02:59:07.003 Media3 state=3，02:59:07.019 isPlaying=true；02:59:08.010 记录歌词 lines=57、diskCache=true。
- 最后一条同 PID 事件距闪退约 5.037 秒。02:59:25.826 新 PID 20514 进入前台。报告支持“播放链路在闪退前已经成功进入播放态”，不支持“网络错误必然导致闪退”，也未记录准确的界面点击位置。

### 3.3 NLmusic-crash-1797223251604.txt（第二次闪退）

- 2026-12-14 04:40:51.566，PID 11203。
- main #2，java.lang.IndexOutOfBoundsException: Index 14 out of bounds for length 14。
- 同样由 ArrayList.get 引出，调用链也包含 ki0.a、j4.<init>、doFrame 与 Choreographer.doFrame。R8 map ID 前缀 6f18ae7d…；不是第一份报告的 mapping ID。
- Heap free=40,998,896 bytes，total=147,261,928 bytes，max=268,435,456 bytes，约 101.3 MiB Java 堆已用。退出记录 reason=4，RSS=1,466,928 KiB，PSS=0 KiB。
- 有效索引最大为 13。重复出现 index == size 的越界模式，优先排查列表数量、索引、键值与内容的更新时序。不能确定 14 项具体属于收藏、歌单、推荐还是其他列表。

### 3.4 NLmusic-runtime-1797223277472.txt（第二次运行报告）

- 报告共 746 条诊断事件，其中 PID 11203 对应 644 条。
- 该进程的 HTTP 状态记录：200×73、206×1、404×22、403×5、400×5、500×2、512×1、410×1、401×1。206 是合法部分内容响应，不能算作普通网络失败。
- 该进程记录 8 条包含 cancelled 的事件；Media3 state=2 记录 16 次，state=3 记录 16 次，state=4 记录 1 次。它们只是事件出现次数，不代表 16 次确定的可感知卡顿。
- 04:40:26.686 进入 state=3，04:40:26.690 isPlaying=true。04:40:46.012、04:40:46.846 出现 qishui.scenes 阶段记录，04:40:46.985 HTTP 200，之后约 4.581 秒发生闪退。
- 04:41:01.569 新 PID 17027 回到前台。最后 qishui.scenes 事件不是异常栈位置，不能据此认定汽水接口或模糊着色器为直接原因。

### 3.5 共同故障模型与实际源码风险

确认事实：两次都是主线程 Java ArrayList 索引越界，index 与 size 相等，异常发生于帧回调链；没有看到直接致命的 OOM 或 GPU native crash 证据。

高优先级源码风险（待 mapping 验证）：Compose LazyColumn / Pager 的列表数量、键值和内容可能跨不同数据代读取。尤其 MineScreen 原来直接将 user.recent、user.favorites（SnapshotStateList）交给 lazy items；旧 provider 可能保留之前的数量，而键值或内容访问的是更新后的列表。最近播放恰好以 100 首为上限，重建/删除/恢复时需要同一数据快照；这与第一份报告的数字相符，但不能证明就是该列表。LandscapeCoverFlow 原来直接 items[index]，当封面流数据缩减或刷新而 pager 仍在旧帧测量时也有潜在越界。歌词活动行与播放队列同样需要保证读到当前快照及有效索引。

实际修复：
1. 我的页面 recent/favorite 在 Compose 组合时各取一份稳定列表快照，计数、空状态、批量候选及 lazy items 都使用对应快照。避免 key 闭包直接读可变状态列表。
2. 最近播放清空并重建放在 Snapshot.withMutableSnapshot 原子事务中，避免将中间空列表暴露给其他快照读者。
3. 封面流的 pageCount、key、content 同步读取最新快照；旧索引通过 getOrNull 安全退出；点击切页时按稳定 ID 重新查找目标。
4. 歌单内容采用稳定列表，播放队列采用快照；歌词活动索引、共享时间戳与间奏提示进行边界检查。保留原歌词表现与播放语义。
5. 不添加全局吞掉 IndexOutOfBoundsException 的逻辑，不掩盖异常。保留崩溃报告、运行日志和 R8 映射归档能力。
6. COUI 的恢复策略与上述索引修复分别处理。异常退出标记仅表示会话未正常结束，并非 COUI 是元凶的证明；采用持久化熔断防止自动重试演变为循环闪退。

### 3.6 内存与网络的独立判断

RSS 分别约 2.13 GiB / 1.40 GiB，值得后续在 vivo 设备采样，但 RSS 可能包含映射页面、原生/媒体/GPU 等部分，PSS=0 的报告不能用于可靠的 PSS 比较；Java 堆也未见达到 256 MiB 上限的直接证据。本轮不凭两次 RSS 判定泄漏，不盲目删除渲染效果或清缓存。应收集 `adb shell dumpsys meminfo com.apple.android.music`、Perfetto/FrameMetrics 和相同操作前后的数据。网络状态、授权失败、取消与正常播放态可同时存在；保留 Actions24 的源解析、并发取消和缓冲保护，未因非致命网络事件擅自改动第三方接口。

## 4. 参考项目核对

按本轮实际上传内容检查 Glasmio 的 IosAlerts.kt、COUI 的 OverlayDialog.kt、myMusic 的 CrashReportDialog.kt、LX Mobile 的 download.ts、Coda 的 WholeFileDownload.swift、CurrentMusicX 的 SongDownloadEngine.kt 等相关入口。继续使用 NLmusic 现有 AppAlertDialog / AppIconButton 对两套原生设计的统一适配，下载确认在任务入口之前处理，不替换原授权下载实现。本轮 Coda 实际提供的是 Coda-main.zip，不能确认等同于所写 0.1.6-beta3 标签。

## 5. 实际验证

- 原 GitHub Build 工作流中 20 组已有离线检查全部通过。
- 新 Actions25 组通过：生产 Java COUI 策略 266 项实际执行断言（含全部 256 种安全开关组合）；18 项源码接线断言。
- 合计 21/21 组通过。新增 3 个使用真实 Compose SnapshotStateList API 的 JVM JUnit 测试，覆盖 100、14、清空与重建；已写入项目，由 CI 的 testDebugUnitTest 执行，当前环境没有实际运行它们。
- 本地实际尝试 `bash ./gradlew :app:assembleRelease --console=plain`；Gradle 9.6.0 分发包下载时出现 `java.net.UnknownHostException: services.gradle.org`，未进入 Android 编译、Compose 类型检查、R8 或签名阶段。没有 APK。完整命令输出见 ACTIONS25_TEST_LOG.txt。
- 现有原生 UI 库和 Release 构建脚本保留，未在本地伪造签名或生成占位 APK。

## 6. 真机验收步骤（建议先在测试分支）

1. Android 13/14/15/16、vivo 当前设备以及至少一台其他品牌设备验证启动、主题、横竖屏、分屏、大字体。检查新安装默认记住进度关闭，旧用户主动设置不被覆盖。关闭后重启从头播放；手动打开后再次验证恢复。
2. 普通横屏播放页确认工具栏顺序、窄宽换行、无底部重复收藏；歌词设置、纯净歌词退出、音效、桌面歌词、睡眠定时、进度条、列表均可操作。专用折叠姿态检查铰链安全区域。
3. 搜索/首页歌单/我的收藏/刷歌/全屏播放器点击下载，取消时确认无新增任务；连续双击只出现一次有效确认；确认后检查任务，批量取消保留当前选择；失败重试同样需要确认。切换账号或退出应用后不得提交旧确认。
4. 复现压力场景：最近列表在 99/100 边界持续播放/切换、在收藏 14/15 边界快速增删、滚动中刷新歌单、封面流由多到少或清空、歌词由一首切至另一首、横竖屏快速切换。测试至少 30 分钟，保留对应构建 mapping 和所有异常报告。
5. COUI 开关主动关闭时不得自动开启；开启后如处于兼容材质，前台空闲至少 5 秒且安全条件允许才尝试。测试背景/返回、系统不支持、首屏恢复、持续失败、正常退出及 3 次异常会话后的熔断。熔断后需用户主动重试，避免无限闪退。
6. 同场景测量 Java heap/PSS/RSS、实际帧耗时与 GC，先确认无越界再定位是否存在其他内存/渲染问题。没有这两次报告所对应的原始 mapping.txt 时，不能确认精确故障源码行或保证闪退永久消失。
7. 上传完整源码至 GitHub 测试分支；Build 通过后，再运行原 Nailong Music Release（workflow_dispatch）。Release 使用原签名配置；在 `nailong-music-signed-release` 中下载 APK 和校验文件。对应 mapping.txt 仅在可信私有环境留档；当前原工作流在私有仓库中提供 `nailong-music-r8-mapping` 构建产物。不要公开凭证、签名私钥或原始 Cookie。

## 7. Git 提交描述

`fix: 修复动态列表越界及COUI安全恢复，优化横屏播放工具栏并增加下载确认`
