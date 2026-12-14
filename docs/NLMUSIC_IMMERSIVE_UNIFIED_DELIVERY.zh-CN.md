# NLmusic 3.4 — Immersive Artwork 统一播放器候选版交付报告

## 范围与实现

基线：用户上传的 `NLmusic-3.4-ImmersiveArtwork-candidate-source.zip`。设计参考：本次上传的 CurrentMusicX、Glasmio 和 COUI 17 源码。保留原有 Glasmio / COUI 17 组件体系、应用包名、Android 13 最低版本、版本号及发行签名配置，不引入新设计框架或播放内核。

- 主播放器封面、刷歌页封面、横屏与折叠布局共用 ImmersiveCoverLayout、原有独立合成封面蒙版、动态配色和光束进度条。删除经典封面分支、旧刷歌封面卡片/模糊背景切换及旧进度条。
- 完整歌词页、纯净歌词页和刷歌完整歌词页保留高级歌词渲染、逐字同步、翻译/罗马音，并提供返回沉浸封面的入口；折叠屏时钟保留在歌词页辅助入口。窄屏和大字体时提供滚动布局，横屏和折叠屏采用适配分栏。
- 主播放器快捷栏原评论入口替换为倍速，右上分享入口替换为下载；更多播放选项中不再重复出现倍速或下载。删除本播放器专属评论 Dialog 和分享 Intent，不删除其它页面可能依赖的全局音乐详情接口。真实倍速调用 AudioPlayer，下载仍走原确认与可下载检查。
- 沉浸封面设置为始终开启的只读开关，旧关闭偏好不再生效；高对比度构造默认值与读取默认值均为 true，已主动保存的高对比度选择不被强制覆盖。完整歌词控件按实际背景计算明暗，封面顶部沿用局部对比度保护。
- “导入本地音频”使用现有 AppAlertDialog，询问单曲或整个文件夹；沿用系统 OpenDocument / OpenDocumentTree、原授权和导入实现，导入时避开已有扫描/重复项审查。
- 刷歌页继续由原 VerticalPager、队列、自动下一曲、分页与预加载逻辑驱动；Seek 增加曲目/实际音源/时长/就绪状态校验，避免拖动跨曲目误提交，竖向滑动交还刷歌切歌手势。
- README.md 写入用户指定的完整固定必看提示词，并记录本轮交付。
- 原 Release 工作流和签名脚本保留，Build 工作流仅新增本轮回归测试；对既有源码检查中已废弃布局名称和入口位置的断言做对应更新，保留其它断言。

## 实际执行的验证

22 组 GitHub Actions 离线检查全部返回 0。其中本轮新增 Java 交互策略测试 27 项可执行断言，源码接线检查 18 项。此结果不是 Android UI、Kotlin/Compose 编译或真机验证。

| 检查 | 退出码 | 结果 |
|---|---:|---|
| `check_user_api_bridge` | 0 | 通过 |
| `check_lx_bridge_refresh` | 0 | 通过 |
| `check_targeted_reliability` | 0 | 通过 |
| `check_lx_playback_pipeline` | 0 | 通过 |
| `check_targeted_update` | 0 | 通过 |
| `check_runtime_diagnostics` | 0 | 通过 |
| `check_source_refactor` | 0 | 通过 |
| `check_actions14_candidate` | 0 | 通过 |
| `check_song_recognition_wasm` | 0 | 通过 |
| `check_actions15_candidate` | 0 | 通过 |
| `check_actions16_policies` | 0 | 通过 |
| `check_actions17_policies` | 0 | 通过 |
| `check_actions17_candidate` | 0 | 通过 |
| `check_actions20_backup` | 0 | 通过 |
| `check_actions22_targeted` | 0 | 通过 |
| `check_actions24_targeted` | 0 | 通过 |
| `check_actions25_targeted` | 0 | 通过 |
| `check_immersive_player_unified` | 0 | 通过 |
| `check_github_release` | 0 | 通过 |
| `check_nlmusic_playback_clock` | 0 | 通过 |
| `check_nlmusic_signer_policy` | 0 | 通过 |
| `check_nlmusic_soda_sdk` | 0 | 通过 |
| `assemble_debug_release` | 1 | 环境阻塞：Gradle Wrapper 下载失败 |

原始命令与输出见 `docs/immersive-unified-validation/`。

实际构建尝试：
```bash
bash ./gradlew --offline :app:assembleDebug :app:assembleRelease --console=plain
```
Gradle Wrapper 缓存缺失，尝试下载项目指定的 Gradle 9.6.0 时发生 `java.net.UnknownHostException: services.gradle.org`。当前环境亦未发现 Android SDK。构建没有进入 Android Kotlin/Compose 编译阶段，未生成 APK。没有执行真机安装、截图、帧率、功耗或各厂商系统实测；不得将离线通过视为发布验证完成。

## GitHub Actions 构建

原工程包含 `.github/workflows/build.yml`、`.github/workflows/release.yml`、`scripts/build_signed_release.sh`、Gradle Wrapper、ProGuard/R8 配置等。`minSdk=33`、`applicationId=com.apple.android.music`、`android.enableR8.fullMode=true`、Release minify/shrinkResources 保持原值。签名 Secrets 继续使用仓库既有配置；不在源码包中新增私钥或签名密码。

1. 先备份现有仓库，建议建立独立测试分支。
2. 将 ZIP 解压后的项目内容同步到仓库根目录，保留原 `.git`。如果采用覆盖复制，务必删除下方“已删除文件”列出的旧文件。
3. 提交并推送，先查看 Build 的实际 Android 编译、单测和 Lint 是否全部成功。
4. Build 成功后按原流程手动运行 Release，或推送新的、尚未使用的 `v*` 标签触发发行。保留原签名 Secrets，避免与已安装版本签名不一致。
5. 真机验证竖屏/横屏、不同宽度、分屏/折叠、大小字体、两种 UI 风格、浅色/深色及明暗封面；检查完整/纯净歌词返回、刷歌连续切换、拖动时切歌/切源、后台播放、倍速、下载和两类文件导入。验证后再发布。

Git 提交描述：
`feat: 统一沉浸式播放器与刷歌页，优化歌词返回、倍速下载入口及本地音频导入`

## 文件范围

### 已修改的基线文件

- `.github/workflows/build.yml`
- `README.md`
- `app/src/main/java/com/apple/android/music/ArtistBrushScreens.kt`
- `app/src/main/java/com/apple/android/music/BrushArtworkContrast.kt`
- `app/src/main/java/com/apple/android/music/BrushLyrics.kt`
- `app/src/main/java/com/apple/android/music/FullPlayer.kt`
- `app/src/main/java/com/apple/android/music/MainActivity.kt`
- `app/src/main/java/com/apple/android/music/MusicModels.kt`
- `app/src/main/java/com/apple/android/music/PlayerDownloadAction.kt`
- `app/src/main/java/com/apple/android/music/PlayerSourceSpeedRow.kt`
- `app/src/main/java/com/apple/android/music/Screens.kt`
- `app/src/main/java/com/apple/android/music/player/immersive/ImmersivePlayerOverlays.kt`
- `app/src/main/java/com/apple/android/music/player/immersive/ImmersivePlayerScreen.kt`
- `app/src/main/java/com/apple/android/music/player/immersive/ImmersiveSeekBar.kt`
- `tests/check_actions15_candidate.py`
- `tests/check_actions20_backup_source.py`
- `tests/check_actions24_targeted.py`
- `tests/check_actions25_targeted.py`
- `tests/check_immersive_player_integration.py`
- `tests/check_source_refactor.py`
- `tests/check_targeted_update.py`

### 已删除文件

- `app/src/main/java/com/apple/android/music/BrushSeekBar.kt`

### 新增源码和测试

- `app/src/main/java/com/apple/android/music/player/immersive/ImmersiveInteractionPolicy.java`
- `tests/ImmersiveInteractionPolicyTest.java`
- `tests/check_immersive_player_unified.sh`

此外附交付报告及 23 份验证日志。原 ZIP 中其余 1562 个文件按字节保持不变。
