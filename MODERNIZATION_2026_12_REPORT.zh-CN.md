# 奶龙音乐 3.2 Android 现代化升级候选版

日期：2026-12-02。基线：NailongMusic-3.2-RenderPerformance-Fix.zip。
**本包是完整修改后源码候选版，不是已经编译、发布或完成真机兼容性认证的正式版本。**

## 已落实
- AGP 9.4.1、Gradle 9.6.0（IDE 兼容修复版）、Compose BOM 2026.11.01、Lifecycle 2.11.1、Navigation3 1.2.2、NavigationEvent 1.2.0、Core 1.19.1、NDK r30 (30.0.16248370)。保持原 Kotlin Compose 插件 2.4.21、Java 21、Media3 1.11.1、Activity 1.13.0。不使用预发布 AGP。
- 六个 Glasmio 模块和 app 使用统一 Compose BOM；移除旧 Foundation、Material3 的显式覆盖。其他依赖保持现状。
- 实际接入 Activity 级 ViewModel、StateFlow、collectAsStateWithLifecycle：入口加载/版本门控状态；旧版本门控保留同步校验，避免延迟状态绕过。
- 公告已读状态实际迁移至 Jetpack Preferences DataStore 1.3.0；通过 SharedPreferencesMigration 迁移 readHash。迁移成功后旧键可被清理，回退至旧版可能重新提示一次公告。保留其他设置、数据库、备份格式和启动保护。
- AndroidX ServiceCompat.startForeground 在媒体命令前完成前台提升，播放器在 prepare 前发起服务启动。原有双播放器、歌词和通知架构保留；后台音频竞态仍需 Android 17 真机验证。
- Android 13–17 (API 33–37) 保持 min/compile/target SDK 33/37/37；新增五版本 emulator workflow 与 Activity 启动/重建 smoke test。
- 保留原包名、versionName 3.2、versionCode 5，以免现有服务器的严格版本检测立即阻止使用；正式发行请在签名和服务器版本同步后提升 versionCode。安装覆盖仍要求相同签名。
- 原始项目文件、参考代码、许可和服务端均保留；未主动修改功能清单或 UI 风格。

## 尚未完成的关键迁移（不能宣称全部替换）
- 原有业务页面状态仍主要使用 Compose snapshot state；入口以外的全部 ViewModel/UDF、Repository 分层未完成。
- 本地歌单 SQLiteOpenHelper、主 SharedPreferences、备份跨存储事务保留。Room 和全部 DataStore 迁移需要数据库升级、备份恢复、断电与数据一致性测试。不能仅添加依赖就算完成。
- 保留现有框架 MediaSession，而未替换成 Media3 MediaSessionService；双 ExoPlayer 交叉淡入淡出、蓝牙歌词、自动换源和外部控制需完整 Player 代理及回归测试。
- 保留 Glasmio、COUI、Markwon、OkHttp、音源脚本等第三方依赖。Google 并无完全等价且可无损替换的组件。
- 保留原 LX HTTP 媒体兼容策略，不全局禁用 HTTP（否则改变已有音源行为）；需专项网络审计。Android 17 LAN 权限适用于本地网络连接；原项目以公网音源及 SAF 文件为主，LAN 自定义场景必须单独核验。
- 未完成真机 Baseline Profile、Macrobenchmark、JankStats、全量自动化与 16KB ELF / APK 最终验证。

## 当前实际验证
- PASS（静态检查）：应用 Manifest 与全部 XML 资源解析成功
- PASS（静态检查）：Compose BOM TOML 可解析且六个 Glasmio 模块统一使用 2026.11.01
- PASS（静态检查）：应用包名、versionName、versionCode 与原版保持一致
- PASS（静态检查）：Android API 33–37 配置存在
- PASS（静态检查）：原始本地歌单 DB、歌词、渲染器源码保持字节一致
- PASS（静态检查）：NDK 配置、构建工作流与 16KB 对齐参数一致
- PASS（静态检查）：入口 StateFlow 和 lifecycle 收集已接入真实界面
- PASS（静态检查）：公告实际读写 DataStore 并配置旧键迁移
- PASS（静态检查）：媒体服务先前台提升再派发播放命令
- PASS（静态检查）：五系统版本兼容性工作流与启动测试源码已写入
- PASS（静态检查）：原始 ZIP 的 1173 个文件全部保留（无删除）

历史脚本比较：17 项在原版与修改版的并发执行均超出 3 秒上限，未认定为通过；首次串行尝试亦被运行时中断（先完成的 8 项中 2 项成功、6 项失败，均为原版结果）。不要据此推断新版本通过回归。

Gradle 实际启动失败：上次候选版环境无法解析 services.gradle.org（UnknownHostException）。当前环境没有 Android SDK、ADB、模拟器或独立 Gradle 安装。未生成 APK、未运行 Kotlin/Android 编译、lint、instrumentation 或任何真机测试。因此 Android 13–17 仅为配置目标，不是已证实兼容。

## 构建与验收
1. 使用支持 AGP 9.4.1 的 Android Studio、JDK 21、SDK 37、NDK 30.0.16248370、CMake 3.22.1 打开根目录。允许访问 Google Maven、Maven Central、Gradle distributions。
2. `./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug --console=plain`；正式发布还需签名 release。
3. 在 GitHub Actions 手动启动 Android 13–17 compatibility smoke 工作流，或在各版本设备运行 `./gradlew :app:connectedDebugAndroidTest`。若 API 37 的模拟器镜像名称不可用，以 SDK Manager 可用稳定镜像为准，不能跳过该版本验收。
4. 使用原版签名/测试副本检查覆盖安装及原有歌单、收藏、历史、下载、音源、播放队列、设置、备份恢复与公告已读迁移。
5. 各 API 版本分别验证双主题、60/90/120 Hz、歌词滚动、后台/锁屏/蓝牙/焦点、双播放器无缝切歌、下载标签、SAF 本地扫描、悬浮窗、权限、系统返回、横屏和平板；Android 15–17 检验前台服务、Android 17 网络权限行为，16KB 设备验证所有原生库和最终 APK。
6. 全部测试通过前不应替换生产版本。

## 官方文档
- https://developer.android.com/build/releases/agp-9-4-0-release-notes
- https://docs.gradle.org/9.6.0/release-notes.html
- https://developer.android.com/develop/ui/compose/bom
- https://developer.android.com/jetpack/androidx/releases/lifecycle
- https://developer.android.com/jetpack/androidx/releases/navigation3
- https://developer.android.com/jetpack/androidx/releases/navigationevent
- https://developer.android.com/jetpack/androidx/releases/datastore
- https://developer.android.com/topic/architecture/recommendations
- https://developer.android.com/ndk/downloads/
- https://developer.android.com/about/versions/17/changes/bg-audio
- https://developer.android.com/privacy-and-security/local-network-permission
- https://developer.android.com/media/media3/session/background-playback

## 原始文件修改清单
- `.github/workflows/build.yml`
- `.github/workflows/release.yml`
- `app/build.gradle.kts`
- `app/src/main/java/com/apple/android/music/Announcement.kt`
- `app/src/main/java/com/apple/android/music/AudioPlayer.kt`
- `app/src/main/java/com/apple/android/music/MainActivity.kt`
- `app/src/main/java/com/apple/android/music/MediaPlaybackService.kt`
- `build.gradle.kts`
- `glasmio-core/build.gradle.kts`
- `glasmio-glass/build.gradle.kts`
- `glasmio-icons/build.gradle.kts`
- `glasmio-preference/build.gradle.kts`
- `glasmio-scaffold/build.gradle.kts`
- `glasmio-ui/build.gradle.kts`
- `gradle/wrapper/gradle-wrapper.properties`
- `scripts/verify_consumer.py`
- `tools/repair-android-sdk.ps1`

## 新增文件
- `.github/workflows/android-compatibility.yml`
- `app/src/androidTest/java/com/apple/android/music/PlatformCompatibilityTest.kt`
- `app/src/main/java/com/apple/android/music/NailongRootViewModel.kt`
- `gradle/libs.versions.toml`
- `MODERNIZATION_2026_12_REPORT.zh-CN.md`

## Android Studio AGP 兼容修复补记

用户提供的 Android Studio 提示明确限制 AGP 最高版本为 9.4.1。
原日志中的 BUILD SUCCESSFUL 对应 Gradle 模型准备，不能作为 APK 构建成功的证据。
本次将根工程两个 Android 插件以及独立消费者验证脚本统一回退至 9.4.1，
将 Gradle Wrapper 恢复为原工程的 9.6.0（官方最低要求），避免额外的版本组合风险。
保留 Java 21、Kotlin Compose 2.4.21、NDK r30、原有全部 AndroidX 依赖及 API 33–37 设置。
软件 Kotlin、C++、资源、Manifest、服务器代码均保持与上次候选版完全一致。
使用原有安装的 SDK/NDK，打开新解压目录，选择 Gradle Wrapper 与 JDK 21，重新同步。
Windows 命令：`gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug --console=plain`。
官方兼容表：https://developer.android.com/build/releases/about-agp
本次仅做 ZIP 完整性、配置一致性、逐文件内容比对；未进行实际 IDE 同步、APK 编译或真机测试，
尚不能保证新版 AndroidX 依赖的 AAR 元数据要求均与 AGP 9.4.1 兼容。
