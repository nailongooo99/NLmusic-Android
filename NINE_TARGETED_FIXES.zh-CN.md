# 奶龙音乐 3.4 — 九项定向优化交付说明

## 交付状态

本次以用户上传的 `NailongMusic-3.4-targeted-fixes-source.zip` 为基线，保留包名 `com.apple.android.music`、最低 Android 13、原版本号和原签名/构建设置。保留 Release 的 R8 Full 配置。未更换设计体系、未调整无关页面和播放架构。

**这是待编译验证的完整源码，而非已验证的 Release。** 最终 Gradle 构建命令已执行，退出码 1；Gradle Wrapper 下载 9.6.0 时发生 `UnknownHostException: services.gradle.org`，未进入 Kotlin 编译、R8、单元测试或 APK 生成阶段。真实账号、模拟器、各厂商真机测试均未执行。

## 逐项修改与验收

| 项目 | 本次源码修改 | 后续验收 |
|---|---|---|
| 1 登录 | 参考 Coda：汽水已确认扫码状态的 1049 有限重试；QQ 资料查询增加 ID 回退；酷狗解析嵌套响应；删除酷我登录入口、专属实现及旧登录记录迁移，不移除酷我音乐源 | 各平台真实扫码、拒绝、过期、安全挑战、账号资料拉取及旧记录迁移。QQ 0/10000/0 和汽水平台安全策略等仍可能导致失败；未移植完整 Coda 设备会话或验证 SDK，不放宽平台授权检查 |
| 2 下载与本地歌词 | 保留原授权音源及音质校验链路；增加同名 UTF-8 LRC、标签写入之外的离线歌词索引；修复本地 URI 歌词读取及常见编码乱码 | MP3/FLAC 等受支持格式的下载、标签、同名文件碰撞、中文标题/歌词、SAF 导入、重启离线播放。旧文件已损坏的标签无法保证恢复。没有可用歌词时不虚构歌词 |
| 3 明暗外观 | 原主题颜色入口改名为明暗外观 | 跟随系统、浅色、深色以及设置持久化 |
| 4 主题颜色 | Glasmio 与 COUI 原生主题体系中加入默认、奶龙黄、酷安绿、天空蓝、Monet 壁纸/自定义颜色 | 双风格、深浅色、动态颜色、对比度、重启持久化。默认保留原有主题基础色；预设使用可读性优先的近似色值 |
| 5 页面横滑 | 首页、刷歌、我的、设置主页面中部横滑切换，采用横向平移动画；尽量避免与子控件手势冲突 | 左右滑动边界、竖滑、横向列表、进度条、系统返回手势、无障碍 |
| 6 蓝牙歌词 | 仅删除指定的描述文字后缀，不改变原功能与其他安全提醒 | 检查显示蓝牙歌词（完整）的文案 |
| 7 网络用量 | Android NetworkStatsManager 查询本应用 UID 的 Wi-Fi/移动数据用量，支持今日、本月、自定义区间、安装以来 | 各 OEM、日期时区/DST、VPN、系统统计桶、查询失败提示。历史数据受系统留存和权限实现影响，不保证从安装日起全部可追溯；不可用与零流量区分 |
| 8 刷歌模糊 | 模糊强度持久化，保留原默认值 42，支持 0–100 调整 | 滑块、应用、低/高强度、重启和不同设备性能 |
| 9 按钮排版 | 公共按钮/弹窗最小高度与多行排版；分段控件不足宽度时回退到纵向原生按钮 | 双风格、长文案、小屏、大字体、分段控件和弹窗；个别特殊控件仍需真机逐页验证 |

## 实际参考依据

- Coda：`QishuiMusicAPI.swift` 的扫码后有限重试、`QQMusicAPI.swift` 的用户资料 ID 回退、`KugouMusicAPI.swift` 的嵌套状态解析、`LyricsSidecar.swift`、`OfflineMetadataStore.swift`、下载管理机制。
- CurrentMusicX 与 LX 系列：参考歌曲元数据、已有本地音源与歌词格式处理方式；在现有 Android 下载链路上定向修复。
- Glasmio 与 COUI：沿用原有控件和主题实现，参考 COUI 的 ThemeController、颜色及按钮/分段控件代码。
- 本轮没有直接移植参考项目的整个网络层、签名机制、设备模拟或音频解密实现。

## 验证范围

已完成源码文件存在性、指定设置文字、应用包名、R8 配置、变更范围和压缩包 CRC/文件清单核查。上述检查不等同于 Kotlin 编译或运行验证。

新增 `TargetedNineFixesTest.kt` 测试代码，覆盖扫码有限重试、歌词编码及格式往返、日期区间和自定义颜色验证。由于构建环境阻塞，尚未运行。

## 构建方法

使用原项目要求的 JDK 21、Android SDK 及 Gradle Wrapper 配置，不降级构建工具。

```bash
./gradlew :app:testReleaseUnitTest :app:assembleRelease --console=plain
```

Windows PowerShell:

```powershell
.\gradlew.bat :app:testReleaseUnitTest :app:assembleRelease --console=plain
```

APK 在成功构建后位于 `app/build/outputs/apk/release/`。也可以使用原有 GitHub Actions 的 **Nailong Music Release** 工作流。原签名配置保持不变；升级安装必须使用与原安装包一致的签名，遇到签名冲突请先备份数据，不要贸然卸载。

## 变更文件清单

原有文件修改 16 个，新增源码/测试文件 5 个，另新增本说明文件，未删除原归档文件。

- `README.md`
- `app/src/main/java/com/apple/android/music/AdditionalAccountQr.kt`
- `app/src/main/java/com/apple/android/music/ArtistBrushScreens.kt`
- `app/src/main/java/com/apple/android/music/ColorOsUi.kt`
- `app/src/main/java/com/apple/android/music/ColorOsWidgets.kt`
- `app/src/main/java/com/apple/android/music/LocalFolderScanner.kt`
- `app/src/main/java/com/apple/android/music/LyricRepository.kt`
- `app/src/main/java/com/apple/android/music/MainActivity.kt`
- `app/src/main/java/com/apple/android/music/MusicAccounts.kt`
- `app/src/main/java/com/apple/android/music/MusicModels.kt`
- `app/src/main/java/com/apple/android/music/PageNavigation.kt`
- `app/src/main/java/com/apple/android/music/QishuiProvider.kt`
- `app/src/main/java/com/apple/android/music/Screens.kt`
- `app/src/main/java/com/apple/android/music/SongDownloads.kt`
- `glasmio-ui/src/main/java/io/github/neoruaa/glasmio/ui/GlassButtons.kt`
- `glasmio-ui/src/main/java/io/github/neoruaa/glasmio/ui/IosAlerts.kt`
- `app/src/main/java/com/apple/android/music/LocalAudioMetadata.kt`
- `app/src/main/java/com/apple/android/music/NetworkUsage.kt`
- `app/src/main/java/com/apple/android/music/QishuiLoginRetryPolicy.kt`
- `app/src/main/java/com/apple/android/music/ThemeColors.kt`
- `app/src/test/java/com/apple/android/music/TargetedNineFixesTest.kt`

## Git 提交描述

`fix: 优化平台扫码验证、下载歌词与本地编码，新增主题配色、滑动切页、网络流量统计和刷歌模糊调节`
