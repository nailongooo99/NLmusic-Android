# NLmusic 3.4 (7) 专项修复与验证报告

## 基线与边界

使用用户上传的 NLmusic 完整源码；包名 `com.apple.android.music`，minSdk 33，
现有 compileSdk/targetSdk、依赖、R8 Full、签名流程、服务端配置和版本号不变。
保留 README 中用户的完整固定提示词。所有 UI 修改使用项目中已有 Glasmio/COUI 组件。
未导入其他设计语言或改写未要求的业务。Coda ZIP 是 macOS `.app` 分发包而非可直接构建的源码，
因此仅依靠 NLmusic 现有 Coda 备用链路，未声称移植其全部实现。
本次比较 LX 上传项目中的 `src/core/player/player.ts`、`src/utils/musicSdk/kw/lyric.js`、
`decodeLyric.js`、`pic.js` 与已有 LX UserApi 桥接测试；
Glasmio、COUI 的弹窗和现有图标体系保持为 UI 基准。

## 日志分析（2026-12-11，UTC）

| 时间/原始记录 | 定位 | 本次处理与限度 |
|---|---|---|
| 11:59:05 `VerifyError`，Application.onCreate，R8 map id | ART 启动字节码验证失败；缺完整 verifier 原因及对应 mapping | 独立诊断安装边界，保留启动类和 install 方法，R8 Full 不关闭。必须用真实 Release APK 验证 |
| 12:23:25 / 12:23:39 进程 PID 更换 | 与重启相符，但日志未给此次进程退出原因 | 不将所有重启归因为上述单次异常 |
| 12:23:57 HTTP 512 | 服务响应异常 | 保留状态码错误处理；未虚构接口成功 |
| 12:27:06 `EOFException` | 汽水平台 HTTP 连接提前关闭 | 保留既有试听/授权回退；没有响应正文，不能确定服务器原因 |
| 12:27:45 / 12:27:55 LX 网易云 decode IOException，Coda 成功 | 上游解析链异常后备用链路工作 | 保留 Coda 备用机制 |
| 12:27:47 汽水歌词 lines=0，12:27:57 alternate=true lines=83 | 某些歌曲原生歌词不可用；替代链可成功 | 改善有界歌词回退、字节解码、缓存版本及取消 |
| 12:28:27–35 奶龙脚本连接 8000ms 超时 | 脚本下载故障而非平台解析测速 | 将脚本读取与真实地址解析计时分离；服务端故障仍需要网络/服务器修复 |
| 12:29:02 / 05 HTTP 403 | 请求拒绝；无正文无法判定限流或权限 | 保留授权与失败处理，不绕过权限 |
| 12:29:16–17 tx/kw/mg 每平台多音质，source.http elapsed=0–2ms，fetchScriptRequest:679 | 本地 URL 语法/安全过滤拒绝，而非平台慢 | 兼容 URL-like 对象、协议相对地址、合法公共 IP、大小写；不修改签名参数，不放开本机/私有字面地址；可选 DNS 防护不被关闭。日志不含原 URL，无法保证本音源线上已修好 |
| 多次 Media3 state=2 → 3 | 重缓冲，不等于崩溃 | 不修改网络缓冲参数；最新选择取消旧播放请求 |
| 12:30:54 汽水账号验证 `SocketTimeoutException` | 上游响应超时 | 保持失败提示与授权边界；需要真实网络验证 |
| 用户报告批量导入闪退、玻璃卡顿 | 没有 OOM、ANR、帧时间或对应堆栈 | 对可识别的源码热点降压，非已复现或根因证实 |

## 实施说明与验收

1. 启动：`CrashReportStore.kt`、R8 保留规则；真实 API 33–37 Release 冷启动验证仍需 Actions。
2. 刷歌弹窗：共享固定顶部标题/完成操作，正文独立滚动；桌面歌词两处设置复用固定标题能力。其他含确认/取消的弹窗维持原操作语义。
3. 歌词缺失：Kuwo LRCX 失败时请求普通 LRC，保留同曲匹配、社区元数据开关；网易云补充同平台备用；无合法歌词时仍明确提示。
4. 默认动画 WAVE：仅新设置/未知设置使用新默认，原有显式 CLASSIC 等仍保留。
5. 播放：120ms 连点合并，重复同曲提示，取消上一个 Job/预加载/过渡，代次校验，手动暂停取消解析；最多等待旧任务清理 1.5s。不能保证所有第三方阻塞 I/O 立即停止。
6. 音源测速：逐平台目录搜索“晴天”，使用返回的第一首测试歌曲与所选已启用音源；计时从实际 JS 地址解析调用到返回校验成功。无测试曲/不支持/失败/超时分开显示，不将服务器脚本读取耗时冒充平台速度。该测试不检测最终 CDN 首包或可播放性，也不证明歌曲授权。建议真机用授权目录及源测试。
7. URL 策略：兼容合法地址形式，保留私有/本地字面地址拒绝、凭据过滤、重定向与 HTTPS 降级防护，不承诺被屏蔽的实际脚本 URL 一定可用。
8. 酷我：负数时间标签去除并防止无效逐字时长污染；原生封面相对路径及详情备用链路。备用接口与真实图片可访问性待真机验证。
9. 图标：自适应启动图标、明暗颜色、Android 13 monochrome、单色通知图标；保留所有 Glasmio/COUI 应用内语义图标。OEM 桌面是否启用主题图标由系统决定。
10. 编码：严格 UTF-8、带 BOM UTF-16、歌词时间戳起始的无 BOM UTF-16、中文旧 GB18030；不对合法 Unicode 强制重编码。未知编码、上游已损坏的字符串不保证能逆转。
11. 批量导入：在线歌单后台按 key 逐页累加、本地合并移至 Default、最多 10000 首、封面优先预热 32 首，SQLite 事务保留。没有真机万首导入的内存/性能测量。
12. 液态玻璃：复用原 220ms 空闲门控，滚动/转场暂停实时折射并回退为 Glasmio 非采样材质，静止后恢复；保存主题不变。视觉与帧率仍须真机测量。
13. LX 链路：保留已有本地/缓存/授权/启用源/试听顺序、版本匹配、有限恢复机制；补全桥接输入形式、确定性失败快速退出、任务取消与独立解析测速。没有更换第三方接口鉴权，不承诺所有源可用。

## 测试结果

实际执行的 Node、Python、JDK 结果如下（Python 既有脚本主要为源码断言，模拟构建校验不等于 APK 编译）。

- `node tests/check_user_api_bridge.js`：通过。
- `node tests/check_lx_bridge_refresh.js`：通过。
- `node tests/check_qrc_decoder.js`：通过。
- `node tests/check_nlmusic_soda_sdk.js`：通过。
- `python3 -S tests/check_lx_playback_pipeline.py`：通过。
- `python3 -S tests/check_targeted_update.py`：通过。
- `python3 -S tests/check_runtime_diagnostics.py`：通过。
- `python3 -S tests/check_source_refactor.py`：通过。
- `python3 -S tests/check_github_release.py`：通过。
- `python3 -S tests/check_performance_refactor.py`：失败（历史断言）。
- `python3 -S tests/check_35_requested_changes.py`：失败（历史断言）。
- `python3 -S tests/check_34_requested_changes.py`：失败（历史断言）。
- `python3 -S tests/check_player_settings_regressions.py`：通过。
- `bash tests/check_lyrics_parser.sh`：环境不可执行。
- `bash ./gradlew --version`：环境不可执行。
- `node tests/check_targeted_reliability.js`：通过。
- `bash -n scripts/check_release_startup.sh`：通过。
- 新增实际 Java `GlassRenderPolicy` 八组布尔组合测试：通过。
- 所有本次修改的 XML、YAML 文件可解析，启动测试 shell 语法检查通过。
- 额外执行的三个历史检查 `check_performance_refactor.py`、`check_35_requested_changes.py`、
  `check_34_requested_changes.py` 在原上传基线中已失败；未为通过这些历史断言而修改无关功能。
  性能检查的旧歌词时钟断言与基线有所不同，仍有设置行旧断言失败。
- 新增 JUnit `TargetedReliabilityTest`（负数歌词标签、UTF-8/UTF-16/GB18030、URL 安全边界）
  与现有两项预期更新已写入源码，但本地未执行 JVM/Kotlin Gradle 测试。
- 本地 `./gradlew --version` 下载 Gradle 9.6.0 时失败：
  `java.net.UnknownHostException: services.gradle.org`。本地无 Android SDK、adb、kotlinc，
  无法真实编译、运行 Android 仿真器、验证 R8 DEX 或签名安装包。
- 没有原始签名密钥，不能生成能够覆盖旧安装的正式 APK，也不提供伪造 APK。

## GitHub Actions 操作

1. 先在原 Git 仓库建立分支备份，将此压缩包中的文件覆盖到仓库根目录。
   不删除 `.git`，不提交本地密钥库、`local.properties` 或构建缓存。
2. `git add -A`，执行 `git commit -m "fix: stabilize playback resolution, lyrics, dialogs, imports and glass rendering"`，
   推送到测试分支。`Build` 流程自动执行新增桥接测试及 Debug 单元测试和 lint。
3. 在 Actions 选择 `Android 13–17 compatibility smoke` 手动运行。新增 R8 Release
   启动冒烟脚本将在模拟器上运行临时测试签名的 Release，随后运行原 Debug instrumentation。
   该烟测并非所有 OEM 机型认证。
4. 在 Actions 选择 `Nailong Music Release` → `Run workflow` → 选择该分支。
   保持原仓库 Secrets `ANDROID_KEYSTORE_BASE64`、`ANDROID_KEYSTORE_PASSWORD`、
   `ANDROID_KEY_ALIAS`、`ANDROID_KEY_PASSWORD` 和 Variable `ANDROID_SIGNING_CERT_SHA256`。
   这些必须与已有安装的原始证书一致，不要发送私钥给任何人。
5. 成功后下载 Artifact `nailong-music-signed-release`，其中包含真实 APK 与 SHA256SUMS。
   私有仓库另有 `nailong-music-r8-mapping`。若仍有启动闪退，收集该构建的 mapping.txt
   和 `adb logcat -b crash -d`，用于还原 VerifyError 的完整原因。
6. 版本号仍为 3.4 (7)。手动运行分支构建用于验收。若正式发布新版本，
   由维护者确认新 versionName/versionCode 后再创建与 versionName 一致的新 `v...` 标签；
   避免覆盖已发布标签。原签名校验未修改。

## 建议真机验收

- Android 13、14、15、16（优先原 vivo V2606A）及 Android 17 可用环境：安装与冷启动、后台重进、升级保留数据。
- iOS 液态玻璃/ColorOS 流体，浅色/深色、横屏、大字号：刷歌模式长列表顶部完成始终可见。
- 连点 A/B/C、同一首 10 次、解析中暂停、自动切歌、后台服务播放：最终选择不被旧响应覆盖。
- 使用拥有播放授权的音源逐平台测速，确认实际脚本返回的地址与测速结果；检查 403、超时和取消提示。
- 酷我负时长标签、日语/韩语/俄语/英文歌词、无逐字歌词、无封面、未授权/无歌词曲目。
- 1000/5000/10000 首导入和液态玻璃滚动，收集内存和帧耗时，不只看是否闪退。

## 修改文件清单

- `.github/workflows/android-compatibility.yml`
- `.github/workflows/build.yml`
- `README.md`
- `app/proguard-rules.pro`
- `app/src/main/AndroidManifest.xml`
- `app/src/main/assets/lx-user-api-bridge.js`
- `app/src/main/java/com/apple/android/music/ArtistBrushScreens.kt`
- `app/src/main/java/com/apple/android/music/AudioPlayer.kt`
- `app/src/main/java/com/apple/android/music/ColorOsWidgets.kt`
- `app/src/main/java/com/apple/android/music/CrashReportStore.kt`
- `app/src/main/java/com/apple/android/music/DesktopLyricsSettings.kt`
- `app/src/main/java/com/apple/android/music/GlassRenderPolicy.java`
- `app/src/main/java/com/apple/android/music/LocalFolderScanner.kt`
- `app/src/main/java/com/apple/android/music/LyricAnimation.kt`
- `app/src/main/java/com/apple/android/music/LyricByteDecoder.kt`
- `app/src/main/java/com/apple/android/music/LyricRepository.kt`
- `app/src/main/java/com/apple/android/music/LyricsData.kt`
- `app/src/main/java/com/apple/android/music/MainActivity.kt`
- `app/src/main/java/com/apple/android/music/MediaPlaybackService.kt`
- `app/src/main/java/com/apple/android/music/MusicCatalogAdapters.kt`
- `app/src/main/java/com/apple/android/music/MusicDetailApi.kt`
- `app/src/main/java/com/apple/android/music/MusicModels.kt`
- `app/src/main/java/com/apple/android/music/MusicRuntime.kt`
- `app/src/main/java/com/apple/android/music/PageRenderScope.kt`
- `app/src/main/java/com/apple/android/music/Screens.kt`
- `app/src/main/java/com/apple/android/music/SourceUrlPolicy.kt`
- `app/src/main/java/com/apple/android/music/UpdateManager.kt`
- `app/src/main/java/com/apple/android/music/UserApiEngine.kt`
- `app/src/main/res/drawable/ic_launcher.xml`
- `app/src/main/res/drawable/ic_launcher_foreground.xml`
- `app/src/main/res/drawable/ic_launcher_monochrome.xml`
- `app/src/main/res/drawable/ic_music_notification.xml`
- `app/src/main/res/mipmap-anydpi-v33/ic_launcher.xml`
- `app/src/main/res/mipmap-anydpi/ic_launcher.xml`
- `app/src/main/res/values-night/nlmusic_icon_colors.xml`
- `app/src/main/res/values/nlmusic_icon_colors.xml`
- `app/src/test/java/com/apple/android/music/BrushRenderPolicyTest.java`
- `app/src/test/java/com/apple/android/music/CommunityMetadataPolicyTest.kt`
- `app/src/test/java/com/apple/android/music/TargetedReliabilityTest.kt`
- `docs/NLMUSIC_2026_12_RELIABILITY_REPORT.zh-CN.md`
- `glasmio-ui/src/main/java/io/github/neoruaa/glasmio/ui/IosAlerts.kt`
- `scripts/check_release_startup.sh`
- `tests/check_targeted_reliability.js`
