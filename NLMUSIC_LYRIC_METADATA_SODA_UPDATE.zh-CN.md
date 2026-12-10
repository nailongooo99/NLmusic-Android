# NLmusic 定向修订与验证记录

## 1. 范围与版本
- 软件名称 NLmusic；包名 `com.apple.android.music`；最低 Android 13（API 33）；输入项目 `versionName=3.4`、`versionCode=7` 保持不变。
- 基于用户提供的 NLmusic、myMusic、Glasmio、COUI 17 源码。沿用 NLmusic 已有的两套 UI 组件、播放器、媒体会话和设置存储，不替换主题、导航或基础播放器。
- myMusic 根目录采用 AGPL-3.0，NLmusic 根目录采用 Apache-2.0。本轮采取独立实现，不复制 myMusic 歌词舞台源码、不重新许可 NLmusic。已有的授权 SDK 文件保留原字节。不能把这一版称为 myMusic 完整移植。

## 2. 汽水验证（优先）
原 `PassportVerificationActivity` 使用 `loadDataWithBaseURL` 加载本地 HTML；同一 WebViewClient 在 SDK 模式只接受 `https://api.qishui.com/` 主框架地址。部分 WebView 实现可能将内部生成的 `data:text/html;charset=utf-8;base64,...` 请求交给拦截回调，随后本地 403 导致 `ERR_HTTP_RESPONSE_CODE_FAILURE`。这是从源码得到的可能根因，尚未在用户报错的设备复现。

修订为明确加载既有 HTTPS 入口，且仅允许该入口的非重定向 GET 主文档通过已有本地 HTML 响应工厂返回 200；不访问远程根地址获取替代 HTML，不允许任意 data/file 地址，不关闭证书校验。SDK 的脚本资源、CSP、会话隔离、验证码交互、原扫码轮询、服务端账号核对及原 Cookie 策略继续沿用。新增精确主文档策略 Java 断言和不联网的 WebView Android 仪器测试。真实验证码、真实账号授权、服务端可用性仍需测试。

参考 Android 官方文档：
- https://developer.android.com/develop/ui/views/layout/webapps/load-local-content
- https://developer.android.com/reference/android/webkit/WebViewClient

## 3. 歌词与公共元数据
播放页 → 歌词 → 右上角设置 → 歌词动画。八个可选择并持久化的独立实现：经典（原逐字歌词基础）、Rush（强调当前行、弱化模糊、律动背景）、AMLL（聚焦与柔光）、虹光（彩色动态光场）、52Hz（扩散年轮）、动感波光（多层动态波纹）、黑胶唱片（封面唱片、唱臂、播放时钟旋转）、跳一跳（当前行抛物线跳跃）。复用原逐字时间、点击跳转和浏览列表。支持速度 25–200%、强度 0–100%、装饰开关、封面动态背景开关（默认启用）、字体、原有颜色与虚化选项。播放暂停/页面不可见时停止时钟推进；原实时玻璃折射仍优先避免持续更新背景。

注意：52Hz、波光和 Rush 等以播放时间为驱动，不是 myMusic 的实时音频分析；AMLL 网格/流沙等渲染器、Jump 3D 轨道、完整原配置、独立预设管理等未移植。当前速度/强度/装饰为共用偏好，不是每个模式独立配置。没有声称视觉像素级一致。

启用“公共歌词与封面补全”后，原平台优先，缺失时请求 LRCLIB 定时歌词和 iTunes Search 封面。严格比对歌名、歌手、版本标识和时长，优先相同专辑，不使用无时间戳文本伪造歌词；本地文件不外发；公共请求仅发送歌曲元数据、不带账号 Cookie、Token 或音频地址。3 个并发上限、5 秒单次请求超时、2 MiB 响应限制、无自动跳转、封面域名限制、15 分钟封面缓存、已有歌词缓存区分是否启用公共补全。可关闭新公共查询，已显示或已保存的封面不会自动删除。公共服务的实时连通性及地域限制未经验证。

## 4. 音源
原项目已有 QQ、网易云、酷狗、酷我、咪咕、汽水等目录适配、CurrentMusic 网易云连接、云端洛雪脚本索引和用户脚本引擎；保留这些原有链路，不把搜索适配等同于完整播放能力。新的“高音质优先”开关默认启用：按用户选定的请求档位上限逐级尝试（FLAC24bit → FLAC → 320K → 128K），参与前台、预加载、资料库检测；旧模式可关闭该开关。未加入未经确认授权和可用性验证的 myMusic 私有播放端点、默认脚本或绕过平台授权的实现。现有洛雪接口返回 URL 而不保证提供真实码率，故未实现 myMusic 并发跨平台按实际码率竞争；不能承诺所有歌曲/平台均可播放。

## 5. 实际测试
| 检查 | 结果 |
|---|---|
| `bash tests/check_nlmusic_soda_sdk.sh` | PASS：34 项 SDK 会话/来源/设备断言；6 个 SDK 文件原始哈希、JS/HTML 语法、5 个模拟验证场景 |
| `bash tests/check_nlmusic_signer_policy.sh` | PASS：19 项签名策略断言 |
| `bash tests/check_nlmusic_playback_clock.sh` | PASS：播放时钟与 42 项诊断断言 |
| `python3 -S tests/check_github_release.py` | PASS：17 个模拟发行场景，不是真实 APK 构建 |
| `tests/check_player_settings_regressions.py` | PASS：19 项静态源码断言 |
| `tests/check_lyric_display_integration.py` | 原始、修改后均 FAIL：历史脚本寻找已不存在的刷新率 UI 文本 |
| `tests/check_playback_regressions.py` | 原始、修改后均 FAIL：历史脚本横屏布局断言 |
| `tests/check_32_library_high_refresh.py` | 原始、修改后均 FAIL：历史脚本 SAF 文件夹与旧文案/版本断言 |
| `CommunityMetadataPolicyTest.kt` | 已添加，尚未运行：需要 Android Gradle 构建环境 |
| `SodaDocumentWebViewTest.kt` | 已添加，尚未运行：需要 Android 模拟器/真机 |
| `bash gradlew :app:assembleRelease --offline --console=plain` | FAIL：Gradle Wrapper 首次下载 Gradle 9.6.0 时 `UnknownHostException: services.gradle.org`；没有 APK |

当前环境有 Java 21，但没有 Android SDK、adb、apksigner、Gradle 本地分发包，也没有原发行密钥。未编译 Kotlin/Compose；未运行 Android unit/instrumented tests；未测试真实汽水登录、真实平台连接、各品牌设备或动画帧率。请勿将这份源码视为已验证的可发布版本。

## 6. GitHub 构建和真机验证
1. 解压完整项目 ZIP 到原仓库工作目录，覆盖对应文件并保留现有 `.git`。查看 `git status` 和 `git diff`，不要覆盖本地未提交的私人配置。
2. 提交后推送到你的 GitHub 仓库；现有 `.github/workflows/build.yml` 自动跑离线脚本、Debug 编译、单元测试与 Lint。新 Kotlin 单元测试由原 Gradle 测试任务发现。
3. 通过 Actions → Android 13–17 compatibility smoke → Run workflow 运行原 Android 兼容矩阵（API 33–37），其中包括新增 WebView fixture；模拟器不等于所有品牌真机。
4. 原 `.github/workflows/release.yml` 与 `scripts/build_signed_release.sh` 保持不变。确保 Actions secrets 已配置 `ANDROID_KEYSTORE_BASE64`、`ANDROID_KEYSTORE_PASSWORD`、`ANDROID_KEY_ALIAS`、`ANDROID_KEY_PASSWORD`，并在 Variables 配置 `ANDROID_SIGNING_CERT_SHA256`。可选 `NLMUSIC_SODAM_PUBLIC_CLIENT_TOKEN` 只允许发行授权的公共客户端凭据，不能填写私有服务密钥。
5. Actions → Nailong Music Release → Run workflow → 选择当前分支。成功后下载 `nailong-music-signed-release` artifact，内含 R8 Full 签名 APK 和 SHA256SUMS.txt。原脚本验证包名、R8 mapping、APK 签名证书；分支手动构建只上传 artifact，不公开发行。
6. 原发行脚本要求 tag 与实际 versionName 一致；当前仍为 `v3.4`。如该 tag 已存在，不要覆盖旧 tag。正式新发行应另行确认版本号及 versionCode 后再创建新 tag。本轮未修改版本号。
7. 真机重点验证：Android 13+，两套 UI，切换八种动画、暂停/继续、手动滚动、逐字歌词、长间奏、横竖屏、切歌、缺失封面和歌词、离线时回退。汽水先更新系统 WebView，再使用正常授权流程扫码，遇到安全验证时手动完成，确认服务端最终登录成功。若仍失败，仅采集去敏的错误代码和系统 WebView 版本，不分享验证码、Cookie、Token、二维码或账号隐私。

## 7. Git 提交描述

`优化歌词动画与公共元数据补全，增加高音质请求优先并修复汽水 WebView 验证页加载冲突`

## 8. 文件清单

- `NLMUSIC_LYRIC_METADATA_SODA_UPDATE.zh-CN.md`
- `README.md`
- `app/src/androidTest/java/com/apple/android/music/SodaDocumentWebViewTest.kt`
- `app/src/main/java/com/apple/android/music/CommunityMatchPolicy.kt`
- `app/src/main/java/com/apple/android/music/CommunityMetadata.kt`
- `app/src/main/java/com/apple/android/music/DesktopLyricsSettings.kt`
- `app/src/main/java/com/apple/android/music/FullPlayer.kt`
- `app/src/main/java/com/apple/android/music/LibraryRefresh.kt`
- `app/src/main/java/com/apple/android/music/LyricAnimation.kt`
- `app/src/main/java/com/apple/android/music/LyricRepository.kt`
- `app/src/main/java/com/apple/android/music/LyricStageDecoration.kt`
- `app/src/main/java/com/apple/android/music/MediaPlaybackService.kt`
- `app/src/main/java/com/apple/android/music/MusicModels.kt`
- `app/src/main/java/com/apple/android/music/MusicRuntime.kt`
- `app/src/main/java/com/apple/android/music/PassportVerificationActivity.kt`
- `app/src/main/java/com/apple/android/music/PassportVerificationPolicy.java`
- `app/src/main/java/com/apple/android/music/PlaybackRecoverySession.kt`
- `app/src/main/java/com/apple/android/music/Screens.kt`
- `app/src/main/java/com/apple/android/music/SodaVerificationHost.kt`
- `app/src/test/java/com/apple/android/music/CommunityMetadataPolicyTest.kt`
- `app/src/test/java/com/apple/android/music/SodaSdkGateSelfTest.java`
