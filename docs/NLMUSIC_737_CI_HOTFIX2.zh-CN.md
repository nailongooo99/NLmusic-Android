# NLmusic 7.3.7 CI Hotfix 2

## GitHub Actions #86

- 命令：`./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug --console=plain`
- 日志：Debug Kotlin 编译、Debug APK 组装及单元测试 Kotlin 编译均已完成。
- 失败任务：`:app:testDebugUnitTest`；143 项测试中 1 项失败（其余 142 项未报告失败）。
- 失败位置：`CommunityMetadataPolicyTest.requestedQualityIsCeiling` 第 36 行。
- 根因：历史测试将所选音质视为可降级上限，期望 FLAC24bit 回退至 FLAC、320k、128k；而 7.3.7 已统一为固定档位严格匹配、仅明确选择最高档位才允许自动尝试。此处旧期望与用户的“不允许未经设置许可自动提升或降级音质”要求冲突。

## 最小修复

仅修改 `app/src/test/java/com/apple/android/music/CommunityMetadataPolicyTest.kt`，并新增此说明。
保留原有歌曲版本匹配和歌词动画相关测试，替换过期的音质回退测试：
- 9 种输入（含 Hi-Res 别名）在 preferHighQuality 的两种取值、失败恢复前后均保持选定档位。
- 明确选择 highest 时验证现有尝试顺序及失败恢复后的结果。
- 未知音质不静默回退至其他档位。
- 验证失败地址记录和失败次数。

未改变音源解析、播放恢复、下载、歌词、UI、账号、版本、Gradle 或 Actions 生产源码；未禁用任何测试。版本 7.3.7、版本代码 7370、Android 13 最低系统及 R8 Full 配置保持不变。若没有其他单元测试数量变化，预期下一轮为 145 项测试（新增两个测试方法），尚未实跑确认。

## 本地真实回归

按现有 build.yml 顺序执行 Android SDK 安装前所有 36 个 run 步骤；使用 JDK21 内置编译器模块充当 javac 并将本地 JVM 临时目录指向工作区，未修改项目构建设置。首次在受限环境中两个 Java 临时文件测试因 /tmp 不可用而失败，调整本地临时目录后重新执行所有步骤，36/36 通过。

```text
PASS 01 (0.0s) NLmusic 7.3.7 local archive and source scheduling contracts
PASS 02 (0.6s) NLmusic 7.3.7 HTTP and LX callback fixtures
PASS 03 (0.5s) Build77 playback and overlay regression checks
PASS 04 (0.0s) Build76 lyrics, favorites, six-second recovery and Qishui scenes
PASS 05 (0.1s) Build75 source and localization contracts (Current QQ removal)
PASS 06 (0.6s) Desktop lyric jump and continue regression
PASS 07 (0.0s) COUI-Kit source integrity and migration checks
PASS 08 (0.6s) NLmusic 7.3.5 targeted regression tests
PASS 09 (0.1s) NLmusic 7.3.5 independent 17-item source regression
PASS 10 (0.5s) NLmusic Build59 download, account, slider and predictive-back regressions
PASS 11 (0.6s) NLmusic Build60 lyric offset, QR, VIP, back and lyric push regressions
PASS 12 (0.5s) Build65 media entrance, OEM lyrics, menus and brush regressions
PASS 13 (0.5s) Build66 song actions, cloud sync, account history, system islands and search memory
PASS 14 (0.5s) Build67 metadata, MV, SMS and player docking regressions
PASS 15 (0.0s) Build68 sheet, MV, account notices, locale and LAN source contracts
PASS 16 (0.7s) NLmusic 7.3.6 timestamped PCM and localized resource checks
PASS 17 (0.0s) Build69 sheet, localization, LAN, MV and color contracts
PASS 18 (0.5s) Build63 playback reporting, lyric and scene contracts
PASS 19 (0.5s) LX JavaScript bridge regression tests
PASS 20 (0.0s) Bilibili and adaptive audio integration checks
PASS 21 (0.7s) Release39 audio representation, health and integration policies
PASS 22 (0.1s) Release37 account, player and library integration checks
PASS 23 (0.5s) NLmusic live material and fold pane policy tests
PASS 24 (0.6s) NLmusic original effects, icon and performance regression tests
PASS 25 (0.7s) NLmusic global backup version and recovery regression tests
PASS 26 (0.6s) Actions22 playback, login crypto and targeted source checks
PASS 27 (0.5s) Actions24 account, playback and UI policy regression checks
PASS 28 (0.5s) Actions25 recovery, download confirmation and list snapshot regression checks
PASS 29 (0.5s) Unified immersive player interaction and integration tests
PASS 30 (0.1s) Gradle Compose plugin resolution retry regression tests
PASS 31 (2.8s) Offline release orchestration regression tests
PASS 32 (0.6s) NLmusic playback and QR trace regression tests
PASS 33 (0.4s) NLmusic signer policy regression tests
PASS 34 (0.6s) NLmusic authorized Soda SDK regression tests
PASS 35 (0.6s) Release32 daily traffic, lyric search, shelf and cover policies
PASS 36 (0.5s) Release33 weekly traffic, NetEase account features and landscape edge layout
RESULT 36/36 steps passed; failed=[]
```

新版 Kotlin 测试与 AudioQualityPolicy / PlaybackRecoverySession 的实现已逐项源码核对；**并未实际执行新版 Kotlin 测试、完整 Gradle JVM 测试集、Lint、R8 Release 或真机测试**。原因为 Gradle 9.6.0 发行包下载报 Network is unreachable，本地无可用 Android SDK。不能将本次检查等同于整个 GitHub Actions 成功。

## 提交及验证

替换仓库中上述 Kotlin 测试文件，可同时提交此文档；不用修改其他文件。重新运行原有 Build 工作流，或优先在具备 Android SDK 的开发环境中执行：

```bash
./gradlew :app:testDebugUnitTest --tests 'com.apple.android.music.CommunityMetadataPolicyTest' --console=plain
./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug --console=plain
```

Git 提交描述：fix(ci): 同步音质恢复单元测试，验证固定档位及显式最高音质策略
