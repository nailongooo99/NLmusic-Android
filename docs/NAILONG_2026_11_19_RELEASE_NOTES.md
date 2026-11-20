# 奶龙音乐 1.0 · 2026-11-19 定向维护说明、源码验收与新手安装指南

> **交付形式：完整 Android Studio 源码 ZIP，不是已经签名、安装、在所有安卓品牌验收的 APK。** 本轮以用户提供的 `NailongMusic_v1.0_2026_11_18_full_source.zip` 为修改主体，交叉查阅 `Glasmio-main.zip` 和 `lx-music-mobile-master (1).zip`。没有替换原本的 Glasmio 核心组件或 Media3 播放架构。

## 一、最终项目参数

| 项目 | 值 |
| --- | --- |
| 应用名 | 奶龙音乐 |
| Android applicationId / Kotlin namespace | `com.apple.android.music` |
| 版本 | `versionName=1.0`, `versionCode=1` |
| 最低系统 | Android 13 / API 33 |
| 编译目标 | Android SDK 37 / Java 21 / 原项目 Gradle 9.6、Android Gradle Plugin 9.4.1 |
| UI 视觉体系 | 项目内上传来源的 Glasmio `GlassSurface` / `GlasmioAlertDialog` / 分组列表 / 图标 / 液态玻璃材质；**不引入其他页面设计体系** |
| 音频播放 | 原有 Media3 ExoPlayer，使用 Media3 `CacheDataSource` / `SimpleCache` |

**特别注意包名：** `com.apple.android.music` 是你明确指定的最终值，也可能与已安装的 Apple Music Android 应用冲突。Android 不能同时安装相同 `applicationId`、不同签名的应用。**更改包名相当于一个新应用，原 `com.nailong.music` 安装数据不能自动迁移**：先用旧版的“备份管理”导出 JSON，再在本版恢复。请在正式分发前确认包名的使用权限、应用市场要求和旧版用户迁移方案。保留 `1.0` 版本号是根据要求；后续更新应递增 versionCode。

## 二、17 项需求实施对照（按原需求编号）

| 编号 | 改动与源码位置 | 验收重点 |
| --- | --- | --- |
| 1 | `LyricsData.kt`、`LyricRepository.kt`：阻止 JSON 片段、原始时间戳、异常提供者元数据混入可见歌词；按毫秒排序；`FullPlayer.kt`：只有存在真实逐字时间时按逐字渐变并只对活动行做进度计算 | 以截图中异常混排歌词进行模拟；快进、暂停、跳过、逐字/逐行切换 |
| 2 | 删除根项目 `:sample` 模块及其目录；`.github/workflows/build.yml` 和 `release.yml` 只构建/上传奶龙音乐 app APK。保留被 app 使用的 `glasmio-*` 组件库 | 构建输出应没有 Glasmio-demo/sample APK；不会再由发布流水线尝试上传 Glasmio 的 Maven 项目 |
| 3 | `MainActivity.kt`：只有当前页面相关的榜单/歌单/搜索等数据加载；首页“热门歌单”进入可视区后才加载；`MusicRuntime.kt`：App 退后台、非计费网络且未省电时进行有上限的源索引刷新、封面和音频前段预取，返回前台取消任务 | 前台滑动优先，后台预取不保证所有厂商在省电/网络限制下执行 |
| 3.1 | `FullPlayer.kt` 的封面模糊改为小分辨率 CPU 预处理，并复用 `MusicResourceCache` 的 `ui` 分类磁盘缓存；Glasmio 的原始折射、兼容回退和背景采样方案保留 | 低端机是否掉帧、横屏是否一致，必须使用实际机型和 GPU 帧分析验收；这不是完全替换/离线缓存所有玻璃 shader |
| 4 | `MusicResourceCache.kt`: 全部受控资源预算由 5 GiB 改为 **20 GiB**（音频上限约 19.73 GiB、封面 240 MiB、歌词 16 MiB、UI 16 MiB） | `设置→存储空间管理` 展示 20GB；设备剩余容量不足时不强行填满 |
| 5 | `Screens.kt`：蓝牙完整歌词开关被确认窗口阻断；只有点击“仍要启用”才写入 `UserData`；取消/返回不写入 true | **不确认而退出时开关保持关闭**；AVRCP 标准不保证各品牌蓝牙设备显示完整动态歌词 |
| 6 | `MainActivity.kt`：“我的”页顶部“听歌统计”使用 Glasmio `GlassSurface`、`Capsule`、`NavigationGlassMaterial.RegularMedium` | 亮暗模式、触摸面积及页面采样是否匹配 |
| 7、7.1 | `DesktopLyricsOverlay.kt`：移除背景、模糊、边框、阴影；由播放器进度和 `LyricRepository` 实时选择歌词行，并在有逐字时间时增量着色；空歌词返回说明而非一直显示歌名；有限次数重试 | 首次允许“显示在其他应用上层”；实际机型的悬浮窗权限、触摸穿透、锁屏与后台管理策略不同 |
| 8 | `Screens.kt`：歌单、排行榜、收藏入口统一空心/红实心心形图标，未选中颜色来自 Glasmio 当前亮暗主题 | 亮色、暗色、收藏/取消收藏和列表复用 |
| 9 | `app/build.gradle.kts`、`AndroidManifest.xml`、`app/src/main/java/com/apple/android/music/` 等：最终包名/namespace 改为 `com.apple.android.music` | 此包名不能无损覆盖包名不同的旧应用 |
| 10、10.1 | `Announcement.kt`：读取 `https://www.nailong.link/nlmusic/gonggao.md`，使用现有 Markwon Markdown 渲染（支持常用 GFM 扩展）；按 SHA-256 记已读，新内容下次启动再次弹；设置页顶部有公告入口。已读凭据存储在 SharedPreferences 而非可清理缓存 | **2026-11-19 访问该公告 URL 返回 HTTP 404**；部署有效 `.md` 文件前，首启会提示加载失败，可重新加载/稍后再试，不会把 404 当作已读 |
| 11 | `AudioPlayer.kt`、`MusicModels.kt`：只在 Activity `onStop()` 记录离开前当前歌曲的退出进度；下次启动最多恢复一次；切到另一首歌时进度从 0 开始 | 同一首续播、新启动后切歌、切回旧歌都要验收；强制杀死/崩溃时 OS 未必会调用 `onStop()` |
| 12 | `FullPlayer.kt`：队列每行尾部改“×”移除按钮；`AudioPlayer.removeQueueItem` 真正从待播放队列删除，不中断当前播放 | 从队列移除、随机列表顺序、音乐通知继续播放 |
| 13 | `MainActivity.kt`：新的初始音乐平台设为 `Platform.NETEASE` | 首次安装显示网易云音乐；平台切换后仍支持其他平台 |
| 14 | `MusicRuntime.kt`、`MusicModels.kt`、`BackupCodec.kt`：某平台失败后验证其它平台歌名/歌手/时长，待新的音乐进入就绪状态记录优选源；以后优先尝试新平台、重新解析临时 URL；记录写入用户数据并随 **备份版本 3** 导出；清缓存不删除它 | 音源是否真实可播放依赖外部站点、脚本、网络和版权。旧版备份 v1/v2 可继续导入 |
| 15 | 原 Media3 音频缓冲片段在 `SimpleCache` 存盘；后台 `prefetch()` 对可用 HTTPS 音乐最多提前读取前 12 MiB，缓存与播放器共用、可续读；本地 SAF 和 `.m3u8` 不强行预取 | 相同流地址再次播放命中缓存；因临时签名 URL 变化或 Android 清理缓存，不能保证始终命中 |
| 16 | `MusicResourceCache.kt`、`StatisticsAndStorageScreens.kt`：按音频、封面、歌词、UI 四项选择清理；只操作 `cacheDir/nailong_resources`，不会删除 SharedPreferences、SQLite、备份或本地 SAF 音乐 | 勾选任意组合清理，再验证收藏、听歌记录、优选音源均未丢失 |
| 17 | `Screens.kt` 的 `GlasmioLandscapeNavigationRail` 继续使用原始 Glasmio `GlassSurface` + `NavigationGlassMaterial.RegularLarge` + 侧栏背景延展采样；没有改用另一个玻璃 UI 库 | 真机横屏、旋转过程、左/右方向布局、不同 GPU 的视觉一致性需要实机截图验证 |

## 三、源码测试结果（已执行）

- `bash tests/check_lyrics_parser.sh`：14 项真实 Kotlin/JVM 歌词解析用例通过。
- `bash tests/check_playback_retry.sh`：21 项真实 Kotlin/JVM 播放恢复状态机用例通过。
- `bash tests/check_playlist_links.sh`：15 项真实 Kotlin/JVM 歌单链接解析用例通过。
- `bash tests/check_catalog_kotlin.sh`：原有音乐目录 Kotlin/JVM 代码可以离线编译并通过规则用例。
- `node tests/check_qrc_decoder.js` 和 `node tests/check_user_api_bridge.js`：QRC 解码与 LX JS 音源桥离线模拟测试通过。
- `python3 tests/verify_project.py`：XML、目录、manifest、源码基础结构（63 项）通过。
- `python3 tests/check_optimizations.py`、`tests/check_player_settings_regressions.py`、`tests/check_2026_features.py`、`tests/check_playback_regressions.py`：已把 5GiB、备份 v2、实时全屏 blur 等**过期断言**更新为本轮目标后，原有业务相关源码结构检查通过。
- `python3 tests/check_2026_11_19_repair.py`：本轮各项需求专用静态防回归测试。
- 已实际尝试 `./gradlew --offline :app:assembleDebug --console=plain`；**失败于 Gradle Wrapper 不能从 `services.gradle.org` 下载 `gradle-9.6.0-bin.zip`（UnknownHostException）**，不是获得编译成功的证据。本执行环境没有可用的完整 Android SDK、ADB/模拟器，也未能拿到依赖，**无法宣称 APK 已构建、可安装、全部界面视觉和品牌兼容测试通过**。

## 四、零基础构建（Windows/macOS/Linux）

1. 下载 Android Studio，解压 ZIP，找到项目根目录 `NailongMusic-v1.0`（含 `settings.gradle.kts`），**不要仅打开 `app` 文件夹**。
2. 在 Android Studio 选择 **Open** → 上述项目根目录。用 **Settings → Build, Execution, Deployment → Gradle** 设置 Gradle JDK 为 **JDK 21**。
3. 在 **Tools → SDK Manager** 安装 **Android SDK Platform 37**、Android SDK Build-Tools、Android SDK Platform-Tools、NDK `27.1.12297006` 和 CMake `3.22.1`。若 Android Studio 自动提示安装缺失组件，按提示操作；首次下载 Gradle 9.6、AGP 9.4.1、Kotlin 2.4.21、Compose 和 Media3 需要能访问相应仓库。
4. 等待 **Gradle Sync** 成功。选择 **Build → Build Bundle(s) / APK(s) → Build APK(s)** 或在 Terminal 运行 `./gradlew :app:assembleDebug`（Windows 用 `gradlew.bat :app:assembleDebug`）。正常输出：`app/build/outputs/apk/debug/app-debug.apk`。
5. 检查 **Build Output** 是否有 `BUILD SUCCESSFUL`；若出现编译错误，复制**第一处 Kotlin/Gradle error 及其上方 10～20 行**用于精确修复。不要因为某个依赖不可下载而删除 Glasmio 库。
6. 手机上打开 **开发者选项 → USB 调试**，连接电脑后运行 `adb devices` 检查是否授权；执行 `adb install -r app/build/outputs/apk/debug/app-debug.apk`，或在 Android Studio 直接点击 Run。**首次装不同包名时先备份旧应用数据**。
7. 在实际 Android 13、14、15、16（如果设备支持）设备验收音乐播放与权限：通知/锁屏控制、后台音频、悬浮歌词、蓝牙和耳机控制、前后台网络切换、20GB 上限及分类删除。对三星、OPPO/vivo、小米、荣耀等厂商，用户可能需要额外允许“后台运行”与“悬浮窗”，而不能由 app 强制绕过系统策略。
8. 最后在 `https://www.nailong.link/nlmusic/gonggao.md` 部署可访问的 UTF-8 Markdown 正文，然后冷启动 app 复测公告：未读强制确认 → 再启动不弹 → 更新 md 重新弹 → 设置入口随时再看。HTTP 404 时不能测试正常已读流程。

## 五、发布前必须理解的边界

**音乐版权和接口**：本项目沿用已有音乐平台搜索/解析接口及源脚本。不同网站的第三方接口、地区版权、Cookie、403/404 和签名 URL 有时效限制，本轮不会绕过版权限制或保证任意歌曲都能解析。

**蓝牙歌词**：Android MediaSession/AVRCP 标准没有一个跨品牌统一的“同步完整歌词”传输接口。这里将当前歌词写入允许的元数据字段，是否真正显示取决于耳机/车机实现。切勿在驾驶时观看歌词。

**前后台下载**：Android 的省电模式、后台网络限制、用户关闭网络、低空间条件以及厂商策略都可能阻止缓存预取；默认只在非计费网络且非省电模式尝试。`cacheDir` 本质可被系统回收，20 GiB 是**允许使用的上限而非预留容量或系统保证容量**。

**玻璃和性能**：屏幕像素采样、Glasmio shader、厂商 GPU 的差异不能靠源码静态测试证明“完全一致”或“绝不卡顿”。改进只降低不必要的实时背景模糊与资源竞争，保留 Glasmio 源码所提供的兼容回退。

**调试与签名**：GitHub Actions 当前产出 `app-debug.apk`（便于直接安装）和 `app-release-unsigned.apk`（**未签名，不可直接正常安装**）。正式发行应在你的电脑或 CI 设置自己的签名密钥，用官方 Android 构建工具签名发布，不要提交 keystore/密码到 git。新包名和签名均决定覆盖升级兼容性。

**Git 提交描述（单行）：** `feat(android): 修复歌词与桌面歌词、优化Glasmio性能及缓存、完善公告备份与音源优选并移除示例构建`
