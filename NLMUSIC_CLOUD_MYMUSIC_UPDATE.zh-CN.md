# NLmusic 本轮定向修订与验收说明

## 1. 交付边界

- 输入：用户本轮上传的 NLmusic、myMusic、CurrentMusicX、lx-music-mobile 四个 ZIP。未从未上传文件推断源码内容。
- 保留包名 `com.apple.android.music`、最低 API 33、versionName 3.4 / versionCode 7、原应用 UI 框架、原签名流程及 `android.enableR8.fullMode=true`、Release minify/shrinkResources。
- 实际修改已有文件 17 个、新增 69 个、其余 1250 个原始文件按字节保留（不含目录条目）。构建脚本和 GitHub Actions 均包含。
- 本次没有成功构建 Android APK，不是通过设备验收的发行包。新增 Kotlin/Compose/Media3 代码未经过实际 Android 编译。上游动画实际画面、性能、不同设备和音频输出兼容性仍需验证。

## 2. 播放链路排查

参考上传的 LX `android/app/src/main/assets/script/user-api-preload.js`、`src/core/init/userApi/index.ts`、`src/core/init/userApi/request.js`、`src/types/user_api.d.ts`，以及 CurrentMusicX `core/media/AudioSourceResolver.kt`、`data/song/MusicRepository.kt` 等源码。复用 NLmusic 原有的平台目录、可用源分组、Media3、失败地址排除和跨平台版本匹配，不另建播放器。

排查的是以下完整链路：

`歌单/搜索结果 → 平台 ID/歌曲字段 → 云端清单 → JS 下载 → 隔离 WebView 加载 → LX inited 能力 → 音质匹配 → musicUrl 回调 → 公网 HTTP(S) 地址 → Media3 请求/解码 → READY 或失败恢复`

从输入 NLmusic 源码直接确认的缺陷：
1. 云端前台解析外层超时仅 12 秒，短于冷脚本下载、WebView 初始化及实际请求允许的总时长。可能在正常源完成前被取消。
2. 脚本和引擎主要按 URL 识别，同一 URL 更新后的 JS 可能继续使用旧内容。清单 URL 列表不变时，原重试逻辑也可能不真正重载。
3. 用户交互节流适合封面等后台资源，不适合作为主动点歌请求的长时间前置阻塞。
4. LX bridge 的能力和错误处理需要兼容原协议的 `inited`、`qualitys`、`musicUrl`、`currentScriptInfo.rawScript`、回调上下文与请求取消；异常不能一概表现为超时。

### 本轮修改

- `SourceResolutionPolicy.kt`：统一时限、规范音质值、严格按照声明的能力匹配（24bit/hires 别名）、拒绝空内容和 HTML 页面、诊断脱敏。
- `RemoteSources.kt` / `SourceTransport.kt`：并发清单刷新合并、限制下载大小与时间、拒绝 HTTPS 降级、保留失败前可用清单、每次成功刷新递增 revision。清单改用与脚本一致的现有传输客户端，遵循其系统代理/VPN 路由及原防护设置。
- `UserApiEngine.kt`：内容 SHA-256、缓存 TTL、清单 revision 共同决定是否重新初始化；按精确请求合并并发；分开报告下载、初始化、能力和播放地址解析阶段；JS 异常和渲染进程退出均进入失败处理。
- `lx-user-api-bridge.js`：补充 rawScript、调用上下文、HTTP 状态和响应 URL、取消幂等及重复回调防护、脚本异常与请求大小处理。
- `MusicRuntime.kt` / `InteractionNetworkGate.kt`：主动解析不受后台交互节流长时间影响；强制刷新即使 URL 列表相同也允许重试；保留原失败地址排除及版本核对。
- `app/proguard-rules.pro`：显式保留 LX JavaScriptInterface 方法，避免 Release 混淆删除/更名。
- 冷启动预算：清单 16 秒，脚本 18 秒，初始化 15 秒，URL 回调 20 秒；分组上限 72 秒、查询上限 150 秒、整次播放解析 210 秒。这是失败上限而非固定等待时长；网络失败或命中时提前返回。重试受总预算限制，不能保证所有候选源都能尝试。

用户给出的 HYWmusic 地址及云端清单在线访问未成功，未取得当时线上 JS 内容、响应码、跳转或授权结果，也未在用户设备上重现。**以上是确认的本地链路缺陷与修复候选，不是对 HYWmusic 具体根因或真实可播放性的确认。** 不新增绕过登录、会员授权、DRM 或服务端限制的逻辑。不要将源码包误当作已修复全部远程源的正式版本。

## 3. myMusic 动画源码移植

用户确认 myMusic 授权；本次基于上传 ZIP 的快照 `e6e6f02af2dd934b9fe0757fe43daa85de07f004`，保留原始许可证、第三方署名和原始文件头。对第三方模组仍须遵守其各自适用许可。

- 注册项 11 个：经典、Rush、AMLL、虹光、52Hz、动感波光、黑胶唱片、跳一跳、MiSide 掉落、巨幕、星潮·银河。
- 38 个原版模式 Kotlin 文件，另有上游舞台、时间轴、配色及律动算法文件和宿主适配器。不是上轮简单形状模拟。
- 经典使用 NLmusic 原逐字列表，其余 10 种选择进入上游渲染器。过小窗口/缺少适用歌词回退到原歌词列表。独立设置 schema 由现有 AppWrappingChoices/AppSlider/AppSwitchPreference/AppTextField 渲染并持久化。
- 接入 Media3 解码 PCM 与原版 RhythmAnalyzer；按实际播放时钟驱动，暂停及退出舞台停止捕获，不申请麦克风。需要真机核验主/预加载播放器切换、低端机、蓝牙、音频直通和高解析音频。
- 采用现有封面缓存/原背景设置，不引入 Coil 的另一套下载栈；保留原 UI 外壳、设置和导航组件。移除与上游宿主绑定的歌词分享选区挂钩；经典样式、其他全局背景/预设库、自动换动画、上游分享及自定义字体等并非完整复制。实际像素、动画帧率和可运行性尚未验证。
- 引入上游所需 MaterialKolor 6.0.0 库。保留用户上轮动画配置和公共元数据设置；新模式使用各自配置。

## 4. 音源移植及授权范围

现有 NLmusic 仍包括 QQ、网易云、酷狗、酷我、咪咕、汽水，以及原有 LX 云端/自定义脚本。此轮修复的是这些已有链路。

上传的 myMusic 原生 provider 快照有 16 项：Apple, Bilibili, Fivesing, Jamendo, Joox, Kugou, Kuwo, MHub, Migu, NetEase, QQ, Qianqian, Soda, Spotify, YouTubeMusic, Yunting。它还有 LX、自有云端、Subsonic 等附属模块。原生 provider 与其 MusicRepository、账号/session、质量/媒体 ID、网络调用及平台授权密切耦合。**本次未完整移植这些新增 provider，也没有将全部上游音源置为默认启用。** 不把上游代码授权当作对音乐内容或第三方接口的访问授权。保留已有 6 个平台和用户的源组设置；不擅自启用未经真实授权测试的第三方接口或凭据。未实现跨平台实际码率竞争。

## 5. 上游版本更新检查

`upstream/myMusic-baseline.json` 固定本轮参考快照的 191 个动画/播放/原生音源/LX/元数据相关源码哈希。`.github/workflows/mymusic-upstream.yml` 可手动运行，且默认分支每周检查一次上游默认分支源码。`scripts/check_mymusic_upstream.py` 报告新增、删除、修改文件，结果在 Actions 摘要和 `mymusic-upstream-review` artifact。

这是**只读差异检测，不是全自动同步或更新发行**。不会执行上游 JS、Gradle 或其他代码，不会自动改本地源、提交或发布。确认授权与兼容性并人工移植后才更新基线哈希。应用本身的云端 LX 列表和脚本通过本轮刷新/TTL 机制更新，两种更新机制不同。

## 6. 实际测试结果

| 检查 | 结果 | 说明 |
|---|---|---|
| LX existing bridge | 通过 | PASS LX standard status-free init, song/quality mapping, signed HTTP+HTTPS URLs, POST callback and binary response |
| LX refresh and callback fixtures | 通过 | PASS LX raw script, new script instance, callback this, cancel/duplicate response, HTTP status, syntax/rejection, oversized request fixtures |
| Release orchestration | 通过 | 17 offline release orchestration cases passed (mocked Gradle/apksigner). |
| Playback clock and QR traces | 通过 | PASS: 42 Qishui diagnostic assertions |
| Signer policy | 通过 | PASS 19 signer policy assertions (no network or real credentials) |
| Authorized Soda SDK | 通过 | PASS 6 exact SDK asset hashes, all JS/HTML script syntax checks, 5 mocked challenge cases |
| Upstream exact snapshot | 通过 | added=0, removed=0, changed=0 |
| Upstream changed/add/remove fixture | 通过 | added=1, removed=1, changed=1 |
| Android Release build attempt | 未通过 | UnknownHostException: services.gradle.org；未进入 Kotlin 编译 |
| check_lx_playback_pipeline.py | 未通过 | 旧断言仍匹配旧 API 文本；后续按新实现修订并重新通过 22 项静态检查 |
| check_player_settings_regressions.py | 通过 | 19 focused source assertions passed. |
| LX updated static playback-chain assertions | 通过 | PASS 22 offline LX playback pipeline checks; live licensed source still required. |
| 新增 SourceResolutionPolicyTest.kt | 待运行 | 已写入 JUnit；需 Android Gradle |
| Android 实机 / HYWmusic / 新增动画 | 未运行 | 环境无 Android SDK、adb 和 Gradle 发行包 |
| 源码 ZIP 完整性 | 打包后检查 | 所有未改动文件原字节比较 |

旧静态测试首次因两处旧 API 字符串断言失败；已将断言更新到等价的新实现路径，并增加内容更新、交互节流、错误处理与时限检查，最终 22 项通过。Node 用虚构 URL 和模拟 native IO；不能证明真实服务或 APK 通过。Gradle Wrapper 实际执行 `bash gradlew :app:assembleRelease --offline --console=plain`，在下载 gradle-9.6.0-bin.zip 时因域名无法解析停止，未进入 Kotlin 编译。未生成 APK、R8 映射或真实安装包验签结果。

## 7. GitHub Actions 使用步骤

1. 下载并解压完整项目 ZIP，合并到你自己的仓库工作树，保留 `.git`、本机签名文件与现有密钥配置。先备份原分支。
2. 执行 `git add -A`，`git commit -m "fix: 修复云端 LX 音源解析链路并接入 myMusic 歌词舞台与上游变更检查"`，`git push`。建议先在测试分支提交。
3. Actions → Build → 查看 LX bridge、新增 22 项静态检查、原发行/SDK检查、Debug 编译、JUnit、Lint。编译错误按完整日志定向修复；不要忽略失败。
4. Actions → Android 13–17 compatibility smoke，查看实际可用矩阵结果。实机分别测试冷启动、同一 URL 更新 JS、断网恢复、快速切歌、暂停/重播、云端与自定义优先策略，以及全部动画和背景切换。
5. Actions → Nailong Music Release → Run workflow。必须沿用原签名证书与仓库密钥配置，详细见 `docs/GITHUB_ACTIONS_RELEASE.zh-CN.md`。原版本号保持 3.4 / 7；手动构建用于测试，不要覆盖已经发布的 v3.4 标签。
6. 构建、R8 映射及验签均成功后下载 `nailong-music-signed-release` artifact；若编译/签名失败，不会生成声称已验收的 APK。
7. Actions → myMusic upstream review → Run workflow，下载源码差异报告后再审查是否移植。

## 8. Git 提交描述

`fix: 修复云端 LX 音源解析链路并接入 myMusic 歌词舞台与上游变更检查`

## 9. 变更文件清单

- `.github/workflows/build.yml`
- `.github/workflows/mymusic-upstream.yml`
- `NLMUSIC_CLOUD_MYMUSIC_UPDATE.zh-CN.md`
- `README.md`
- `app/build.gradle.kts`
- `app/proguard-rules.pro`
- `app/src/main/assets/lx-user-api-bridge.js`
- `app/src/main/java/com/apple/android/music/AudioPlayer.kt`
- `app/src/main/java/com/apple/android/music/DesktopLyricsSettings.kt`
- `app/src/main/java/com/apple/android/music/FullPlayer.kt`
- `app/src/main/java/com/apple/android/music/InteractionNetworkGate.kt`
- `app/src/main/java/com/apple/android/music/LyricAnimation.kt`
- `app/src/main/java/com/apple/android/music/LyricRhythmRenderers.kt`
- `app/src/main/java/com/apple/android/music/LyricStageSettingsCodec.kt`
- `app/src/main/java/com/apple/android/music/MusicModels.kt`
- `app/src/main/java/com/apple/android/music/MusicRuntime.kt`
- `app/src/main/java/com/apple/android/music/RemoteSources.kt`
- `app/src/main/java/com/apple/android/music/SourceResolutionPolicy.kt`
- `app/src/main/java/com/apple/android/music/SourceTransport.kt`
- `app/src/main/java/com/apple/android/music/UpstreamLyricSettings.kt`
- `app/src/main/java/com/apple/android/music/UpstreamLyricStage.kt`
- `app/src/main/java/com/apple/android/music/UserApiEngine.kt`
- `app/src/main/java/com/github/mytv/music/data/StageModel.kt`
- `app/src/main/java/com/github/mytv/music/playback/BeatTracker.kt`
- `app/src/main/java/com/github/mytv/music/playback/PlaybackClock.kt`
- `app/src/main/java/com/github/mytv/music/playback/RhythmAnalysis.kt`
- `app/src/main/java/com/github/mytv/music/playback/RhythmAnalyzer.kt`
- `app/src/main/java/com/github/mytv/music/playback/RhythmTimeline.kt`
- `app/src/main/java/com/github/mytv/music/ui/StageLyricsModels.kt`
- `app/src/main/java/com/github/mytv/music/ui/UnicodeScriptCompat.kt`
- `app/src/main/java/com/github/mytv/music/ui/player/StageFrameGate.kt`
- `app/src/main/java/com/github/mytv/music/ui/player/StageHostAdapters.kt`
- `app/src/main/java/com/github/mytv/music/ui/player/stage/LatentBackground.kt`
- `app/src/main/java/com/github/mytv/music/ui/player/stage/LyricVisualizer.kt`
- `app/src/main/java/com/github/mytv/music/ui/player/stage/LyricVisualizers.kt`
- `app/src/main/java/com/github/mytv/music/ui/player/stage/StageAudioFeed.kt`
- `app/src/main/java/com/github/mytv/music/ui/player/stage/StageBackdropAdapter.kt`
- `app/src/main/java/com/github/mytv/music/ui/player/stage/StageCoverColumn.kt`
- `app/src/main/java/com/github/mytv/music/ui/player/stage/StageDevice.kt`
- `app/src/main/java/com/github/mytv/music/ui/player/stage/StageLayers.kt`
- `app/src/main/java/com/github/mytv/music/ui/player/stage/modes/AmllDots.kt`
- `app/src/main/java/com/github/mytv/music/ui/player/stage/modes/AmllIsolation.kt`
- `app/src/main/java/com/github/mytv/music/ui/player/stage/modes/AmllLayout.kt`
- `app/src/main/java/com/github/mytv/music/ui/player/stage/modes/AmllLine.kt`
- `app/src/main/java/com/github/mytv/music/ui/player/stage/modes/AmllLyrics.kt`
- `app/src/main/java/com/github/mytv/music/ui/player/stage/modes/AmllMesh.kt`
- `app/src/main/java/com/github/mytv/music/ui/player/stage/modes/AmllMotion.kt`
- `app/src/main/java/com/github/mytv/music/ui/player/stage/modes/AmllPalette.kt`
- `app/src/main/java/com/github/mytv/music/ui/player/stage/modes/AmllPixi.kt`
- `app/src/main/java/com/github/mytv/music/ui/player/stage/modes/AmllScene.kt`
- `app/src/main/java/com/github/mytv/music/ui/player/stage/modes/AmllTimeline.kt`
- `app/src/main/java/com/github/mytv/music/ui/player/stage/modes/AmllTitanium.kt`
- `app/src/main/java/com/github/mytv/music/ui/player/stage/modes/AmllVisualizer.kt`
- `app/src/main/java/com/github/mytv/music/ui/player/stage/modes/AuroraVisualizer.kt`
- `app/src/main/java/com/github/mytv/music/ui/player/stage/modes/CineramaProgram.kt`
- `app/src/main/java/com/github/mytv/music/ui/player/stage/modes/CineramaScene.kt`
- `app/src/main/java/com/github/mytv/music/ui/player/stage/modes/CineramaVisualizer.kt`
- `app/src/main/java/com/github/mytv/music/ui/player/stage/modes/JumpCourse.kt`
- `app/src/main/java/com/github/mytv/music/ui/player/stage/modes/JumpDirector.kt`
- `app/src/main/java/com/github/mytv/music/ui/player/stage/modes/JumpGeometry.kt`
- `app/src/main/java/com/github/mytv/music/ui/player/stage/modes/JumpVisualizer.kt`
- `app/src/main/java/com/github/mytv/music/ui/player/stage/modes/MisideDropPhysics.kt`
- `app/src/main/java/com/github/mytv/music/ui/player/stage/modes/MisideDropVisualizer.kt`
- `app/src/main/java/com/github/mytv/music/ui/player/stage/modes/Rings52HzLayout.kt`
- `app/src/main/java/com/github/mytv/music/ui/player/stage/modes/Rings52HzRecord.kt`
- `app/src/main/java/com/github/mytv/music/ui/player/stage/modes/Rings52HzShader.kt`
- `app/src/main/java/com/github/mytv/music/ui/player/stage/modes/Rings52HzVisualizer.kt`
- `app/src/main/java/com/github/mytv/music/ui/player/stage/modes/RushBackgrounds.kt`
- `app/src/main/java/com/github/mytv/music/ui/player/stage/modes/RushLyricList.kt`
- `app/src/main/java/com/github/mytv/music/ui/player/stage/modes/RushMesh.kt`
- `app/src/main/java/com/github/mytv/music/ui/player/stage/modes/RushPalette.kt`
- `app/src/main/java/com/github/mytv/music/ui/player/stage/modes/RushSyllable.kt`
- `app/src/main/java/com/github/mytv/music/ui/player/stage/modes/RushVisualizer.kt`
- `app/src/main/java/com/github/mytv/music/ui/player/stage/modes/StardriftSky.kt`
- `app/src/main/java/com/github/mytv/music/ui/player/stage/modes/StardriftVisualizer.kt`
- `app/src/main/java/com/github/mytv/music/ui/player/stage/modes/VinylDiscVisualizer.kt`
- `app/src/main/java/com/github/mytv/music/ui/player/stage/modes/WaveLightVisualizer.kt`
- `app/src/main/java/com/github/mytv/music/ui/player/stage/modes/WaveVinylKit.kt`
- `app/src/test/java/com/apple/android/music/CommunityMetadataPolicyTest.kt`
- `app/src/test/java/com/apple/android/music/SourceResolutionPolicyTest.kt`
- `licenses/myMusic-LICENSE.txt`
- `licenses/myMusic-THIRD_PARTY_NOTICES.md`
- `scripts/check_mymusic_upstream.py`
- `tests/check_lx_bridge_refresh.js`
- `tests/check_lx_playback_pipeline.py`
- `upstream/myMusic-baseline.json`
