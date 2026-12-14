# NLmusic Release29 源码候选交付说明

基线：NLmusic-3.4-ImmersiveArtwork-Release28-LintFix-source.zip。
保留 applicationId=com.apple.android.music、minSdk=33、versionName=3.4、versionCode=7，原签名流程及 R8 Full、资源压缩配置。
Release29 是此次源码候选编号，不是应用版本号。

## 变更及待验收范围

1. 设置首页改为分组入口，主题、显示兼容、播放、搜索、数据与软件进入二级页面，原设置控件尽量复用。
2. 歌单、试听/收藏列表及下载列表加入五种查看排序。远程歌单仅对当前已加载歌曲排序，分页继续加载后重新排序；不修改原始歌单及播放队列。
3. iOS 底栏使用 Melox 的独立搜索按钮布局思路、64dp 栏高及 8dp 间距，继续使用 Glasmio 材质而非导入另一整套 UI。尚未真机逐像素比较，不能保证与 Melox 完全一致。
4. 当前完整播放器歌词增加单曲偏移，持久化到曲目身份，支持 ±60000ms、±100ms 调整与归零；其他歌词输出（桌面、蓝牙、刷歌）未全部验证或接入。
5. 音源优选卡片移除检测耗时字段及相关计时展示逻辑。
6. 播放模式简称顺序、随机、列表、单曲。
7. 借鉴 myMusic StagePreview，使用固定时间与实际歌词动画渲染器提供当前选择的静态预览，无需退出设置；不是每个选项同时显示独立截图。
8. 搜索待播胶囊复用相应主题表面材质。
9. 边听边存默认开启，默认 20（按 1024³ 字节计算），在“我的”中设独立入口。沿用已有授权音源、下载和验证流程，不绕过试听/下载限制；使用独立 URI 索引，按保存时间淘汰。进程终止后的续传、极端低存储及不同厂商后台限制待验收；关闭后已有任务可能完成，繁忙时不保证所有曲目都入队。
10–11. 旧无有效目录授权状态执行一次迁移，重置旧状态并启用新默认；有效自定义目录及其显式开关设置保留。默认采用 MediaStore Downloads 保存到 /storage/emulated/0/Download/NLmusic备份/，不申请所有文件权限。重装/更换应用身份时访问旧文件可能仍需 SAF 授权或导入。
12. 搜索新增软件功能分类，支持本地标题包含及字符子序列匹配，跳转相应设置页。不是全功能逐个控件定位，也未完成拼音匹配。
13. 沉浸式更多菜单移除指定三项，其他入口保留。
14. 普通横屏固定纯净歌词，顶部仅保留收起按钮；折叠屏书本/桌面特殊布局仍保留，未做设备级确认。

## 测试

本环境未安装 Android SDK、Gradle 依赖缓存或 Android 模拟器，不能运行完整 Gradle 编译、Lint、APK 安装、UI 截图或真机播放。以下为实际运行的源码集成断言，不代表 Android 编译通过。

### check_actions20_backup_source.py — exit 0

```text
PASS default on with scoped MediaStore or granted custom directory
PASS backup switch JVM setter does not clash with explicit API
PASS no all-files access permission
PASS library prefs and both databases tracked
PASS new file verified before pruning
PASS reinstall gate and pending journal protect previous versions
PASS private checkpoint and explicit rollback
PASS main snapshots, IO serialization, full statistics
PASS UI native components and lifecycle
PASS brush seek and navigation retained
PASS R8 full release
```

### check_actions22_targeted.py — exit 0

```text
PASS per-record search deletion
PASS mode-specific lyric settings persistence
PASS contrast roles and pink favorite
PASS glass dispersion preference
PASS player comments UI removed
PASS landscape mode and restore
PASS downloaded library and index
PASS real UID sampling
PASS early preload
PASS linear queue extension and exit reports
PASS startup cloud refresh and timestamp
PASS search pending play
PASS matching corners
PASS IME material guard
PASS backup grant
PASS login modes
PASS full R8
17 targeted wiring assertions (not Android runtime tests)
```

### check_immersive_player_integration.py — exit 0

```text
PASS all adjustable immersive settings have defaults, read/write, and UI
PASS cover always enabled, old stored preference ignored
PASS no obsolete cover / seek / comment UI path
PASS all windows use same cover
PASS brush cover and full lyrics use same renderer and real track
PASS return to cover, pure lyrics, and back navigation
PASS full window stage and tabletop clock preserved
PASS artwork mask isolated, no stretch, bounded cache
PASS real direct speed and download, no duplicate more entries
PASS removed player share and comments
PASS transparent accessible controls and both icon languages
PASS lyric chrome and seek adapt to background
PASS real lyric clock and safe current lines
PASS guarded source-bound seek and vertical gesture handoff
PASS one import entry and native SAF choices
PASS playback owner / feed / navigation unchanged
PASS no new player or clock
PASS package/min SDK/R8 retained
PASS 18 source integration checks (not Android compilation)
```

### check_actions25_targeted.py — exit 0

```text
PASS remember progress default off (constructor and saved-preference default)
PASS explicit setting honored at first play
PASS QR text updated
PASS warning red in both themes
PASS landscape shares artwork layout and one favorite per pane
PASS direct speed/download and retained source/sleep/desktop
PASS landscape transport and return retained
PASS single download confirmation host
PASS confirmation consumes request before enqueue
PASS single batch and retry confirmation
PASS durable COUI guard before enabling
PASS five-second foreground retry / circuit breaker
PASS preference not overridden in compatibility mode
PASS same immutable recent/favorite snapshots for keys and rows
PASS atomic recent publication
PASS coverflow stale index guarded
PASS lyrics active index guarded
PASS R8 Full kept
PASS 18 Actions25 integration checks (source assertions, not Android runtime tests)
```


原基线的其他源码检查也有未通过或超时的项目；本轮未把它们改写为通过。请以实际 GitHub Actions 构建、测试、Lint 及真机验收为准。

## GitHub 构建与验收

保留 `.github/workflows/build.yml`、`release.yml`、`android-compatibility.yml`、`mymusic-upstream.yml`、Gradle Wrapper 和原发布配置。先推送测试分支并检查 Build 工作流，验证通过后再按仓库现有 tag 发布流程生成 R8 Full Release APK。当前未执行远端 workflow、未生成 APK、未修改仓库标签。版本号 3.4 / 7 保持原值；正式发新版本时按原有发布约定设置更高 versionCode。

重点设备验收：Android 13+；浅色/深色；Glasmio 与 COUI 两套样式；搜索/键盘状态和横竖屏；单曲偏移切歌、重启与重置；备份新装/升级/旧自定义目录/重装恢复；下载重复、空间不足、容量清理及后台限制。

## 文件变更清单

- 修改 `README.md`
- 修改 `app/src/main/java/com/apple/android/music/AudioPlayer.kt`
- 修改 `app/src/main/java/com/apple/android/music/BackupTreeStore.kt`
- 修改 `app/src/main/java/com/apple/android/music/DesktopLyricsSettings.kt`
- 修改 `app/src/main/java/com/apple/android/music/FullPlayer.kt`
- 修改 `app/src/main/java/com/apple/android/music/GlobalBackupSync.kt`
- 修改 `app/src/main/java/com/apple/android/music/MainActivity.kt`
- 修改 `app/src/main/java/com/apple/android/music/MusicModels.kt`
- 修改 `app/src/main/java/com/apple/android/music/MyDownloadsScreen.kt`
- 修改 `app/src/main/java/com/apple/android/music/PageNavigation.kt`
- 修改 `app/src/main/java/com/apple/android/music/Screens.kt`
- 修改 `app/src/main/java/com/apple/android/music/SettingsDetail.kt`
- 修改 `app/src/main/java/com/apple/android/music/SongDownloads.kt`
- 修改 `app/src/main/java/com/apple/android/music/SourceInspector.kt`
- 修改 `app/src/main/java/com/apple/android/music/player/immersive/ImmersivePlayerScreen.kt`
- 修改 `tests/check_actions20_backup_source.py`
- 修改 `tests/check_actions22_targeted.py`
- 修改 `tests/check_actions25_targeted.py`
- 修改 `tests/check_immersive_player_integration.py`
- 新增 `app/src/main/java/com/apple/android/music/ListenSave.kt`
- 新增 `app/src/main/java/com/apple/android/music/LyricAnimationPreview.kt`
- 新增 `app/src/main/java/com/apple/android/music/MeloxBottomChrome.kt`
- 新增 `app/src/main/java/com/apple/android/music/PlaylistSort.kt`
- 新增 `app/src/main/java/com/apple/android/music/QueuedMiniSurface.kt`
- 新增 `app/src/main/java/com/apple/android/music/SettingsSearch.kt`
- 新增 `app/src/main/java/com/apple/android/music/SettingsSections.kt`
- 新增 `app/src/main/java/com/apple/android/music/SongLyricOffset.kt`
- 新增 `docs/NLMUSIC_RELEASE29_DELIVERY.zh-CN.md`

