# 奶龙音乐 3.1 下载与 UI 专项修改验证记录

## 基线及修改边界

- 基线：用户上传的 `NailongMusic-3.1-UI-Lyrics-Fix.zip`。
- 保留应用名称、包名 `com.apple.android.music`、minSdk 33（Android 13）、原版本号及 Glasmio / COUI 双 UI 风格。
- 下载流程参照上传的 Pride-lee/lx-music-mobile 的下载任务、音质声明、文件命名、歌词合并和 AWLRC 规则；使用 Kotlin/Android 原生方式对接现有音源桥接层与 MediaStore，不直接复制 React Native 运行时。
- 元数据写入参考 CurrentMusicX 的 Android 原生 Jaudiotagger 实现。高音质是否可用取决于用户所配置的音源与授权，不自动跨源或降级，不提供 DRM 或付费限制绕过功能。
- 下载路径默认 `/storage/emulated/0/Download/NLmusic`，可在 Download 目录及其子目录内修改。没有申请全盘存储权限；任务进程内执行，不承诺杀进程后恢复下载。
- 唱片墙仅使用实际解码成功的封面；有效封面数量不足时重复使用有效封面填充原网格，无有效封面时不显示空网格、不允许导出。
- “hires·21bit”按用户要求显示，实际请求标识沿用参考项目的 `flac24bit` / `hires`，不代表独立验证了 21-bit 音频。
- 活动记录地址已写入构建配置，保留原有隐私说明和开关；没有向指定服务器发送测试记录。

## 已实际执行

- 项目 Python 源码/回归脚本：19/19 通过（含本次新增的 14 项源码断言及 6 种宽度的最终紧凑态布局检查）。
- 项目 JavaScript 音源桥接及歌词 QRC 检查：2/2 通过。
- 原始 Pride-lee 下载模块测试：22/22 通过。这些测试验证原参考项目，不等同于新 Kotlin 下载链路的端到端测试。
- 尝试执行 `bash gradlew --offline :app:compileDebugKotlin :app:testDebugUnitTest`，Gradle Wrapper 下载在 `services.gradle.org` DNS/网络阶段失败（UnknownHostException），当前环境也没有 Android SDK。未完成 Kotlin 编译、JUnit、APK 构建、真实网络下载、真机 UI 测试、厂商后台策略测试、埋点服务端测试。
- 新增 Kotlin JUnit 测试 `SongDownloadConfigTest.kt` 随源码交付，须在具备 Android SDK 与 Gradle 的环境执行。

## 本地验证步骤

1. 解压整个 ZIP，以 Android Studio 打开 `NailongMusic-3.1` 根目录。使用 JDK 21，安装项目配置所需 Android SDK（compileSdk 37），允许 Gradle 下载依赖。
2. Windows 执行 `gradlew.bat :app:assembleDebug :app:testDebugUnitTest`；macOS/Linux 执行 `./gradlew :app:assembleDebug :app:testDebugUnitTest`。
3. 安装 `app/build/outputs/apk/debug/app-debug.apk`，分别在 iOS 液态玻璃和 COUI 风格下确认导入图标、统计页刷新、无封面歌曲、浅/深色搜索按钮及底栏滚动过程。
4. 配置有权下载的音源。检查七档音质的支持/拒绝情况、默认音质、文件名模板、自定义路径、重复下载、取消任务、网络中断、存储不足、标签/歌词选项及文件可播放性。
5. 在 Android 13 及更新版本、不同厂商系统上检查 MediaStore 存储、后台策略和界面缩放。
6. 在明确知情并开启统计的测试设备上核验指定服务端是否接收预期记录，关闭统计后核验不再上报；核对隐私政策和开源许可义务。

## Git 提交建议

`feat(android): 优化液态玻璃底栏与唱片墙，新增七档音质下载设置及任务链路并配置活动上报地址`

本报告为离线验证记录，不能替代编译、设备测试和正式发布前验收。
