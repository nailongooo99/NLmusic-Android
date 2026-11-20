# 奶龙音乐 v1.0 · 2026-11-18 定向优化与交付验收

> **交付类型：完整可编辑 Android Studio 源码，不含经实机验证的 APK。**
> 本次修改沿用输入 ZIP 的 Kotlin/Compose/Media3 基础，仅在 `app/`、`README.md`、本项目相关 `docs/` 和 `tests/` 定向变更。原始 `glasmio-*` 与 `reference/lx-music-mobile/` 保持原样。

## 项目信息

- 应用：奶龙音乐；`applicationId` / namespace：`com.apple.android.music`
- `versionCode`：1；`versionName`：1.0；`minSdk`：33（Android 13）
- UI：优先使用上传的 **Glasmio** 原组件（`GlasmioGroupedList`、`GlasmioSwitchPreference`、`GlasmioSlider`、`GlasmioAlertDialog`、`GlasmioPinnedPage`、`GlasmioSegmentedControl`、`GlasmioIconButton`）。没有新增 Material You 页面框架。
- LX 移植来源参考：`reference/lx-music-mobile/src/utils/musicSdk/{tx,wy,kg,kw,mg}/lyric.js` 和音乐播放/歌词设置代码，Android 原生实现存放在 `app/src/main/java/com/apple/android/music/`。

## 需求与实现位置

| # | 需求 | 主要文件与行为 |
| --- | --- | --- |
| 1 | 原始歌词 JSON / 时间戳、逐字与行级动画 | `LyricsData.kt` 过滤未经时间标签匹配的原始 JSON / 元数据，解析 LRC、网易云 YRC、QQ QRC、酷狗 KRC、酷我 LRCX、咪咕 MRC；`MusicDetailApi.kt` 获取翻译和罗马音；`FullPlayer.kt` 按真实单词时间段渐变，按行淡入淡出，自动滚动。无逐字时间数据时仅按行显示，不伪造时间轴。 |
| 2 | 播放页新增“词”及桌面歌词弹窗 | `FullPlayer.kt` 四按钮；`DesktopLyricsSettings.kt` Glasmio 调节开关、锁定、切换动画（默认是）、单行、主题色绿、字号130、宽度100%、最多2行、透明度100%、水平居中、垂直居顶；`DesktopLyricsOverlay.kt` Android 13+ 悬浮窗授权、拖动与锁定透传。 |
| 3 | 播放设置：罗马音 | `Screens.kt` 在翻译下方新增“显示歌词罗马音”，默认开；`MusicModels.kt` 保存；`FullPlayer.kt` 与蓝牙歌词读取。音源没提供罗马音时该行不显示。 |
| 4 | 播放设置：蓝牙歌词（完整） | `Screens.kt` 默认关，每次从关到开都必须确认“警惕在驾驶途中观看歌词内容，一定要注意安全，避免出现意外事故！”；`MediaPlaybackService.kt` 选择在 MediaSession/AVRCP 标准标题元数据中发布当前完整歌词行（含可用的罗马音/翻译）。**AVRCP 无通用的同步歌词协议，某些车机/耳机不支持或截断，不能保证所有品牌实现真正的完整歌词显示；行车禁止观看。** |
| 5 | 与其他应用同时播放 | `MusicModels.kt` 默认开；`AudioPlayer.kt` Media3 按设置禁用自身主动获取音频焦点，可和其他应用混音。厂商策略/其他应用仍可能强制暂停；已开启的播放会立即更新。 |
| 6 | 自动缓存歌曲及封面 | `MusicResourceCache.kt` 与 `AudioPlayer.kt` 的 Media3 `SimpleCache`/LRU（最多约4.75GiB），封面约240MiB，歌词约16MiB；合计上限按 **5GiB（5×1024³字节）** 分配。源文件之外不会向共享目录写入；Android 可自动回收应用 cacheDir。 |
| 7 | 设置 → 数据与软件 → 存储空间管理 | `StatisticsAndStorageScreens.kt` 显示内部存储总量/已用、本应用/其他应用/剩余彩色条、本应用大小、缓存大小，可手动清理；明确提示“【不建议删除】软件采用缓存机制以减小二次启动时的加载时长，非必要不建议删除，删除后可能导致下次启动时加载等候时间较长。”清理不删除本地 SAF 音频文件及 SQLite 听歌统计。正在播放时要求先暂停。 |
| 8 | 顶部状态气泡关闭 | `MainActivity.kt` 的 Glasmio 状态气泡增加“×”手动关闭。 |
| 9 | 改造应用图标 | `res/drawable/ic_launcher.xml` 用多层矢量图重画明黄小龙、耳机和音符。 |
| 10 | 评论按钮改“评” | `FullPlayer.kt`。 |
| 11 | 列表的四种模式易辨识 | `MusicModels.kt` `list.number`/`shuffle`/`repeat`/`repeat.1` 四个不同 SF icon；`FullPlayer.kt` 同时显示中文含义。 |
| 12 | 听歌统计 + 备份 | `MainActivity.kt` 的“我的”右上角、“歌单导入”左侧纯文本“听歌统计”；`ListeningStatistics.kt` SQLite 实际播放时长、有效独立歌曲、有效播放次数、最近14日时长/歌数、16周热力日历、TOP10歌曲/歌手、一天时段、连续天数；`StatisticsAndStorageScreens.kt` Glasmio 卡片布局。 `BackupCodec.kt` 新增 `statistics`，备份版本2；仍可导入版本1且不会意外清除旧统计。 |

**有效播放定义**：同一播放会话实际听满30秒，或对小于60秒的短歌曲听满其一半（至少5秒），计为一次；不把拖动进度条、暂停、缓冲当作播放时长。歌曲重新开始播放后重置本次会话计数。跨日数据使用设备当地时区；修改手机时间可能影响日历。

**不同包名迁移注意**：如果手机上原软件的 `applicationId` 为 `com.apple.android.music`，新 `com.apple.android.music` **不是同一个安装身份**，不能直接覆盖，且系统不会自动迁移旧应用数据。需要在旧版可用时导出对应备份（旧版备份v1可导入），在新版“设置 → 数据与软件 → 备份管理”导入；如果旧版无可用导出功能，则不得承诺旧数据自动迁移。原应用签名证书、权限授权不会跨包名迁移。

## 测试与构建结果（按实际可用环境）

已运行并通过：

- `bash tests/check_lyrics_parser.sh`：14项 **真实 Kotlin/JVM 歌词解析单元测试**，包括提供的异常截图对应的 JSON / LRC 内容、逐字对齐。
- `bash tests/check_playback_retry.sh`：21项真实 Kotlin/JVM 播放恢复状态机断言。
- `bash tests/check_playlist_links.sh`：15项 Kotlin 歌单直链解析。
- `bash tests/check_catalog_kotlin.sh`：Kotlin JVM 编译及在线目录离线规则检查。
- `node tests/check_qrc_decoder.js` 和 `node tests/check_user_api_bridge.js`：真实 JS 解码/音源桥离线测试。
- `python3 tests/verify_project.py`：工程 XML、配置、词法和源码结构共62项检查。
- `python3 tests/check_optimizations.py`：原有功能34项检查。
- `python3 tests/check_playback_regressions.py`：播放器相关30项检查。
- `python3 tests/check_player_settings_regressions.py`：播放、关于及备份17项检查。
- `python3 tests/check_2026_features.py`：新增12组需求的18项接口与页面联动检查。

**尚未完成／不能宣称通过：** Android 编译 `./gradlew :app:assembleDebug`；本执行环境没有 Android SDK/ADB/模拟器，Gradle Wrapper 下载 `https://services.gradle.org/distributions/gradle-9.6.0-bin.zip` 时因无网络访问失败。**不能把离线结构检查当作实际 Android APK 编译或真机兼容测试。** 请使用安装好 Gradle 9.6/JDK21、Android SDK 37 的电脑进行下面的端到端检查。

## 零基础 Android Studio 构建及真机验收

1. 解压源码，在 Android Studio 中点击 **Open** 选择 `NailongMusic-v1.0` 文件夹（不是选择 `app`）。
2. 在 **Tools → SDK Manager** 中安装 Android SDK Platform 37 和相应 Build Tools、Platform Tools；安装 JDK 21。保持互联网连接使 Gradle 下载项目声明的 Android 插件、Glasmio 依赖和 Media3 依赖。遇到 Gradle 版本提示以 `gradle/wrapper/gradle-wrapper.properties` 为准。
3. 等待 **Gradle Sync** 完成，然后通过 **Build → Make Project** 编译；通过 **Build → Build Bundle(s) / APK(s) → Build APK(s)** 创建调试包。输出在 `app/build/outputs/apk/debug/app-debug.apk`。
4. 连接 Android 13 或以上设备，打开开发者选项 → USB 调试；在 Android Studio 设备选择器选择手机，点击 Run。或使用 `adb install -r app/build/outputs/apk/debug/app-debug.apk`。如果以前安装了不同包名，不要先删除旧应用，先导出旧数据。
5. 在音乐播放页加载不同格式的歌词，查看是否还出现 `{\"tx\":...}` 或 LRC 时间戳；检查逐行与逐字动画在暂停/快进/切歌时是否正确重定位。
6. 点击“词”，先允许 **显示在其他应用上层**，逐项调整字号、颜色、1～5行、横向宽度、透明度、对齐、锁定，切到桌面检查拖拽及触摸穿透。三星、OPPO、vivo、小米/红米、荣耀等可能额外要求后台允许启动和悬浮窗权限，需在系统应用权限中开启。
7. 在设置页分别开启/关闭罗马音、翻译与蓝牙歌词；确认关闭蓝牙歌词后**下一次再开启仍会弹警告**；耳机或车机应以实际支持为准，不要驾驶时测试歌词。
8. 与另一个合法的播放器同时播放，检查“与其他应用同时播放”是否按预期不抢音频焦点；不同厂商声音混音可能存在差异。
9. 播放歌曲并滚动封面，进入存储管理观察缓存增量与彩色条；暂停后点击清理缓存确认，检查收藏、历史、统计、本地音频均保留。
10. 连续播放不同歌曲超过有效门槛，检查“我的 → 听歌统计”的时间、去重、日期曲线、热力日历、歌曲/歌手榜和连续天数，分别在前台、后台锁屏、蓝牙耳机暂停/播放和网络切歌情况下验证。
11. 在备份管理导出 JSON，检查 `"version": 2` 与 `"statistics"` 内容；在第二台设备上导入，确认统计数据及收藏同步；用已知安全的旧版 v1 JSON 测试向后兼容。
12. 至少在 Pixel/三星 One UI/小米 HyperOS/OPPO ColorOS/vivo OriginOS/荣耀 MagicOS 的 Android 13+ 设备上检查安全区、横屏/折叠屏、媒体通知、系统省电、后台暂停、悬浮窗与系统清理行为。开发者还需联网验证五个平台当前的歌词数据结构和播放版权授权。

## 常见问题

- **APK 编译失败**：先分清是 Gradle 下载/Google Maven 网络问题、Android SDK 未安装、`compileSdk 37` 未找到、还是 Kotlin 源码报错。粘贴 Android Studio **Build Output 首个 error 及上下文**；不要用删除原 Glasmio 模块解决。
- **歌词为空**：对应音乐服务可能不提供该歌曲歌词，UI 将显示“暂无可用歌词”，不会捏造歌词。
- **桌面歌词打不开**：在系统设置授予“显示在其他应用上层”；部分厂商还要求在后台启动、锁屏显示等独立开关；Android 自身的触摸安全策略优先。
- **车载不显示完整歌词**：AVRCP 只定义标准媒体元数据，未定义跨品牌完整歌词协议。此功能是尽可能的元数据兼容方案，不承诺所有设备支持。
- **缓存越用越大？**：本方案 5GiB 是应用受控歌曲/封面/歌词资源的配置预算，不是 APK、数据库、系统存储的严格占用上限，也不保证所有第三方封面一定会缓存。
- **更新失败？**：`versionCode=1` 需要在后续同包名发行版递增，且必须使用原签名；不要把新包名误认为旧包的升级版本。

**建议 Git 提交说明：** `feat: 修复歌词解析与逐字动效，新增桌面歌词、播放设置、5GB缓存、存储管理及听歌统计备份`
