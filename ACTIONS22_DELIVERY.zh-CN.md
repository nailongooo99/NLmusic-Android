# NLmusic 3.4 · Actions22 源码交付与验收说明

## 交付性质

基线：NLmusic-3.4-Actions21-backup-jvm-hotfix-source.zip。保持包名 `com.apple.android.music`、最低 Android 13、原版 versionName/versionCode、原 Glasmio / COUI 17 原生 Compose UI、既有 R8 Full、签名校验与 Actions Release 流程。Actions22 是本次候选源码的批次名称，不是已发布的新版本号。

**本次没有生成 APK。** 已执行 `bash ./gradlew :app:assembleRelease --console=plain`，Gradle Wrapper 下载 Gradle 9.6.0 时遇到 `java.net.UnknownHostException: services.gradle.org`；当前执行环境也没有可用 Android SDK、Gradle 缓存和真机。因此不能声称 Kotlin/Android 完整编译通过，更不能声称所有厂商真机或真实账号已验证。请先通过 Actions 的 Build 工作流，再使用原 Release 工作流。

## 按需求编号说明

| 编号 | 候选源码中的改动及验收边界 |
|---|---|
| 1 | 最近搜索行新增独立删除，更新原有搜索记录持久化，不影响清空全部。 |
| 2 | 每种歌词动画独立保存已播放/未播放颜色；升级时仅当前模式继承原全局颜色，其他模式保留 auto 默认；刷歌选择其他动画时读取对应颜色。渲染器原有只呈现当前句、渐变或强调层的绘制逻辑仍需逐模式真机确认，不能断言每个绘制层已完全覆盖。 |
| 3 | 复用 Glasmio/COUI 控件，引入基于画面采样亮度的半透明白色角色、局部深色保护层、亮粉收藏色、微弱粉色光晕底层。为保障最差背景反差，原生按钮优先使用安全材质而非强制实时折射；并非 CSS 实现，计算测试不等于屏幕实测或全面 WCAG 合规认证。 |
| 4 | iOS 液态玻璃设置中增加默认开启的色散配置，主要 Lens 和形变着色器读取该开关。 |
| 5 | 删除播放页评论入口、面板及其调用分支；未为了删除入口而删去无关平台数据代码。 |
| 6 | 普通横屏全屏播放页隐藏状态栏，离开时按原状态恢复，中央歌词、上方封面/信息/设置、下方播放/进度/列表；纯净歌词通过 Android 返回键退出。保留折叠屏专用布局；宽度不足时扩展音效/定时行不显示，需真机检查极端宽高比。状态栏处理范围限于播放页。 |
| 7 / 7.1 | 我的下载入口及已提交音频索引；旧下载通过原索引身份和文件名补充显示，不扫描或猜测未被本应用索引的任意文件。保留原本地优先解析，失效或撤销授权的记录不展示。 |
| 8 | 原 NetworkStats 历史统计旁增加 TrafficStats 自身 UID 收发增量账本，应用进程存活时每 15 秒采样，手动刷新即时采样；不重复相加。不追溯首次采样前数据，也不把 UID 合计冒称为准确 Wi-Fi/移动数据分项。 |
| 9 | 当前曲播放、解析门解除后立即开始下一首预解析，保留原流量策略及末段兜底；不改变用户关闭预解析的选择。 |
| 10 | 队列增量去重采用哈希集合；歌单导入解析移到 IO，增加异常提示和诊断阶段，扩大可识别的异常退出类型。Android 未保存的系统杀进程无法保证有报告，超大歌单仍需压力测试。原 10000 首本地歌单保护及平台分页限制保留。 |
| 11 | 每进程启动时强制刷新奶龙音源清单、启用其返回项，显示最近成功读取时间；失败保留上次可用清单，不伪造成功时间。 |
| 12 | 测速完成一个平台便更新一个结果，不必等待所有平台。 |
| 13 | 搜索另一首时保留正在播放的 A，增加 B 的待播槽位，立即播放或自然结束优先切换；状态条使用 2:1 宽度及进入动画。没有实现真正从搜索结果封面飞入待播卡的共享元素路径，动画和小屏触控仍需验收。 |
| 14 | 歌单/排行榜封面与收藏按钮使用同样的 12dp 圆角，保留其他按钮原默认形状。 |
| 15 | iOS 音频状态条进度轨加内边距，避免触及胶囊边沿。 |
| 16 | 针对截图中的键盘弹起后采样层截断，在搜索状态条切换到不采样的均匀安全材质；离开键盘恢复原玻璃。未在同型号手机重现截图，其他原因尚需真机排查。 |
| 17 | 全局实时备份默认关闭，无持久读写授权不允许开启，运行期间发现权限失效时关闭；保留原版本化备份。 |
| 18 | 播放设置新增桌面歌词入口，复用原播放器的设置弹窗。 |
| 19 | 参考 CurrentMusicX 的 QQ 手机短信 RPC 与酷狗短信/密码协议，新增原生登录弹窗、60 秒发送冷却、酷狗手机号多账号选择、成功后资料验证并复用 Keystore；密码/验证码不持久化、不发送至第三方中转。未使用真实手机号/账号或网络联调。只支持中国大陆短信号码；遇平台风控或不兼容时提示走官方 App/既有扫码，不绕过安全验证。未实现内嵌人机验证或酷狗密码多账号二次选择。 |

## 实际验证

- 构建工作流配置的 18 组原离线检查及新增一组 Actions22 检查全部执行：19/19 通过。
- 新增 Java 测试：20,480 组背景采样与实际 alpha 合成的对比度计算（图标、粉色心形、进度轨道至少 3:1）；5 项合成数据的酷狗协议密码学检查。
- 17 项专项源码接线断言。
- 为新默认关闭备份规则更新了旧测试中的“默认开启”断言，保留其他备份测试。
- 完整输出见 `ACTIONS22_TEST_LOG.txt`。离线检查包含源码文本断言、纯 JVM、JavaScript/WASM 和模拟发行流程，不代表 APK 安装运行、设备性能或平台服务可用性。

## GitHub 操作（初学者）

1. 先备份现有仓库，或创建 `actions22-candidate` 分支。解压完整源码，覆盖对应仓库目录；不要提交自己的签名私钥、密码或用户账号。
2. 检查 `git diff --stat` 和 `git diff`，确认改动范围；提交并推送候选分支。
3. GitHub 仓库打开 Actions → Build，运行该分支的构建；等全部步骤通过，再下载 Debug artifact 安装到测试机。
4. 按上面的编号逐条测试。特别验证 iOS/COUI 的浅深封面、弹键盘、歌词模式切换、暂停/切歌、下载离线播放、备份目录撤销、超大歌单与真实平台账号。
5. 完成真机验收后，按原仓库 Release 工作流的既有标签、版本及签名 Secrets 规则构建正式 APK。不要随意修改原证书，否则无法覆盖安装。版本号如需提升，按原发行规则另行确认后修改。

Git 提交描述：
`feat: 优化搜索待播、独立歌词配色、横屏播放及本地下载，完善流量统计、备份权限和账号登录适配`

## 参考与决策

使用用户提供的 NLmusic 基线、myMusic 歌词舞台、Glasmio / COUI 17 原生组件、CurrentMusicX 登录协议与已有 Coda / LX 集成路线。上传的 Coda 是 Coda-main.zip，并非用户文字中指定的 Coda-0.1.6-beta3.zip，无法核验该特定版本差异。采用 Kotlin / Jetpack Compose 的语义角色及 Java 纯逻辑，而不是把原生项目改成 CSS/Tailwind；保留原发行版本号以避免未经授权的版本变更。

## 本轮变更清单

- `.github/workflows/build.yml`
- `ACTIONS22_DELIVERY.zh-CN.md`
- `ACTIONS22_TEST_LOG.txt`
- `README.md`
- `app/src/main/java/com/apple/android/music/AdditionalAccountQr.kt`
- `app/src/main/java/com/apple/android/music/AppVisualRoles.kt`
- `app/src/main/java/com/apple/android/music/ArtistBrushScreens.kt`
- `app/src/main/java/com/apple/android/music/AudioPlayer.kt`
- `app/src/main/java/com/apple/android/music/BrushArtworkContrast.kt`
- `app/src/main/java/com/apple/android/music/BrushContrastPolicy.java`
- `app/src/main/java/com/apple/android/music/BrushLyrics.kt`
- `app/src/main/java/com/apple/android/music/ColorOsWidgets.kt`
- `app/src/main/java/com/apple/android/music/CrashReportStore.kt`
- `app/src/main/java/com/apple/android/music/DesktopLyricsSettings.kt`
- `app/src/main/java/com/apple/android/music/DownloadedAudioIndex.kt`
- `app/src/main/java/com/apple/android/music/FullPlayer.kt`
- `app/src/main/java/com/apple/android/music/GlobalBackupSync.kt`
- `app/src/main/java/com/apple/android/music/KugouCredentialLogin.kt`
- `app/src/main/java/com/apple/android/music/KugouLoginCrypto.java`
- `app/src/main/java/com/apple/android/music/MainActivity.kt`
- `app/src/main/java/com/apple/android/music/MusicAccounts.kt`
- `app/src/main/java/com/apple/android/music/MusicApi.kt`
- `app/src/main/java/com/apple/android/music/MusicModels.kt`
- `app/src/main/java/com/apple/android/music/MusicRuntime.kt`
- `app/src/main/java/com/apple/android/music/MyDownloadsScreen.kt`
- `app/src/main/java/com/apple/android/music/NetworkTrafficLedger.kt`
- `app/src/main/java/com/apple/android/music/NetworkUsage.kt`
- `app/src/main/java/com/apple/android/music/PhoneCredentialDialog.kt`
- `app/src/main/java/com/apple/android/music/RemoteSources.kt`
- `app/src/main/java/com/apple/android/music/Screens.kt`
- `app/src/main/java/com/apple/android/music/SettingsDetail.kt`
- `glasmio-core/src/main/java/io/github/neoruaa/glasmio/core/GlassTokens.kt`
- `glasmio-glass/src/main/java/io/github/neoruaa/glasmio/glass/GlassMorphRenderer.kt`
- `glasmio-glass/src/main/java/io/github/neoruaa/glasmio/glass/GlassSurface.kt`
- `glasmio-ui/src/main/java/io/github/neoruaa/glasmio/ui/GlassButtons.kt`
- `tests/Actions22PolicySelfTest.java`
- `tests/check_actions20_backup_source.py`
- `tests/check_actions22_targeted.py`
- `tests/check_actions22_targeted.sh`
