# 奶龙音乐 v1.0 — 播放页、备份、导航与关于验收记录

## 修改范围与依据

- `FullPlayer.kt`、`Screens.kt`、`MainActivity.kt`：三张播放页参考图的元素顺序；Glasmio 原始 GlassSurface、GlasmioBackdropHost、GlasmioSlider、GlasmioSegmentedControl、浮动搜索、滚动收缩状态、SidebarBackgroundExtensionBackdrop。
- `AudioPlayer.kt`、`MusicModels.kt`：延续现有 Media3 播放器；参照 LX Mobile 的播放器循环模式和播放列表处理。系统音量使用 Android AudioManager。
- `MusicDetailApi.kt`、`LyricsData.kt`、`QrcDecoder.kt`、`lx-qrc-decode.js`：参照随附 LX Mobile `src/utils/musicSdk/{tx,wy,kg,kw,mg}/lyric.js`、`comment.js` 及对应解码器；真实数据缺失时显示错误或逐行歌词。
- `BackupCodec.kt`、`SettingsDetail.kt`：LX 的列表备份概念，结合本应用原数据模型和 Android SAF；关于及协议使用 Glasmio 原有列表组件。
- `app/build.gradle.kts`：增加 Markwon 4.6.2 原生 Markdown 渲染库（Apache-2.0，https://github.com/noties/Markwon）。
- `AndroidManifest.xml`：新增系统媒体音量调整权限，无新增危险存储权限。
- 上游 Glasmio 模块、LX 参考源码及原有授权文本保持原样。

## 本轮实际运行结果

| 检查 | 结果 |
|---|---|
| `python3 tests/verify_project.py` | 56 条静态检查通过 |
| `python3 tests/check_optimizations.py` | 25 条静态检查通过 |
| `python3 tests/check_playback_regressions.py` | 30 条静态检查通过 |
| `python3 tests/check_player_settings_regressions.py` | 17 条静态检查通过 |
| `node tests/check_qrc_decoder.js` | 合成 QRC 测试样例编解码往返及错误输入检查通过 |
| `node tests/check_user_api_bridge.js` | 原 LX UserApi 桥接模拟检查通过 |
| 三个独立 Kotlin shell 测试 | 本环境无 kotlinc，无法执行 |
| `bash gradlew :app:assembleDebug --no-daemon --offline` | 构建未完成：Gradle 9.6.0 未缓存，下载域名 services.gradle.org 无法解析；同时本环境没有 Android SDK/ADB |
| `LyricsParserTest.kt` | 新增合成时间轴单元测试，待 Gradle 环境运行 |
| 真机、模拟器、第三方接口 | 尚未执行 |
| 免责声明 | 本轮访问原网址返回 HTTP 404；应用显示失败及重试，未代写原文 |

合计 128 条静态断言通过，并通过两项 JavaScript 脚本测试。以上不是编译成功或真机运行证明。

## 小白构建步骤

1. 解压 ZIP，用 Android Studio 的 Open 打开 `NailongMusic-v1.0` 根目录（含 `settings.gradle.kts` 和 `gradlew`）。
2. 按 `NAILONG_DEVELOPMENT.md` 与现有 Gradle 配置安装 JDK 21、Android SDK 37，等待 Gradle 同步。最低运行系统仍是 Android 13。
3. 在终端执行 Windows `gradlew.bat :app:assembleDebug :app:testDebugUnitTest`；macOS/Linux `./gradlew :app:assembleDebug :app:testDebugUnitTest`。
4. 构建通过后安装 `app/build/outputs/apk/debug/app-debug.apk`。如失败，保留 Build 输出中第一条错误，不要直接更改 SDK/Gradle 版本。
5. 连接手机并打开开发者选项 USB 调试；在 Android Studio Run 或用 `adb install -r app/build/outputs/apk/debug/app-debug.apk` 安装。
6. 完成下列人工测试后再发布。可用 `adb logcat -s NailongPlayback NailongMusic AndroidRuntime` 查看播放器及启动异常。

## 真机验收清单

- Android 13、14、15 及更新版本：至少各选一款；覆盖小屏、大屏、横屏、刘海与手势导航。
- 点击/上滑迷你播放器，验证展开与回退；横滑不误触上滑；播放页返回不停止音乐。
- 播放有封面、无封面、本地音乐各一首；检查颜色与歌词更新不会串到旧歌；暂停、拖动进度、快速切歌、锁屏及耳机操作。
- 用可合法访问的实际平台歌曲验证歌词/评论：逐字和逐行数据、热门与最新排序、分页、无歌词、超时与断网。
- 四种循环模式：三首队列，测试播放结束、手动上下曲、随机前后、单首队列、最后一首及重启后的模式。
- 备份：先导出；增加/删除一首收藏再导入；检查确认后恢复；取消导入不变；损坏 JSON、错误版本、大文件拒绝；跨设备本地文件授权需重新选择。
- 二级歌单、设置、关于、协议、声明、搜索结果的长列表向上/向下滚动；检查底部收缩、扩展与安全区；软键盘打开时不遮挡输入。
- 横屏侧栏：内容滚动时观察采样折射、边缘高光、分离搜索控件、深浅色与切换方向；检查无采样递归、闪退、遮挡或 GPU 卡顿。Glasmio 兼容模式仍可使用。
- 声明地址恢复 200 后验证原文标题、列表、引用、表格、链接、代码、任务列表、图片。CommonMark/GFM 常见扩展支持；不是任意 Markdown 方言或 HTML 浏览器。
- 检查系统音量变化和蓝牙设备固定音量限制；厂商后台策略、DRM、版权和接口变更不由客户端控制。

## Git

建议提交描述：`feat: 优化播放页与 Glasmio 导航，新增备份管理及关于软件`
