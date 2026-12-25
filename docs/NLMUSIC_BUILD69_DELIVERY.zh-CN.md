# NLmusic Build69 交付与验收说明

## 版本与范围

基于用户提供的 `NLmusic-7.3.5-Build68-Lint-Fix.zip`，本包为待编译候选源码，不是已经通过真机测试的 Release APK。应用名 NLmusic、包名 `com.apple.android.music`、minSdk 33（Android 13）、versionName 7.3.5、versionCode 8 均保留。未擅自修改发行签名或密钥。原项目版本号不变是为了避免自行制定发版版本；若要覆盖已安装同 versionCode 的应用，请按原项目发版规则确认并递增 versionCode。

## 修改范围

1. 曲谱：对照 MD3Music `lib/modules/sheet/song_sheet_sheet.dart` 的初始高度 65%、40–90% 拖动范围、乐器筛选边距、16dp 卡片圆角、谱名/元信息/徽章布局及 H5 净化脚本。使用 Glasmio 语义颜色，移除多余容器内边距。实际酷狗 H5 仍由官方服务器渲染，无法在离线环境验证完整显示、谱面高度与像素级一致性。
2. 语言：保留 Android LocaleManager 机制，六套 `strings_interface.xml` 均为 83 个同名键（原 15 个，新 68 个），新增控件及部分通用按钮已迁移至资源；其中 17 个通用键利用所供 NeriPlayer 相同中文词条的六语言译文。还有其他页面、动态错误、API 返回内容、网页播放器等未完全翻译，本轮不宣称全覆盖。保留偏好存储键，不把显示语言用于配置判断。
3. 同播共享：主控 NSD 发布 6767 端口，手机和网页使用同一 HTTP 服务、每设备随机令牌、源 IP 绑定及人工批准，不需要输入配对码。服务仅向局域网地址、已批准设备开放状态/当前曲目的音频；批准状态、音频路径和令牌在房间退出时清理。局域网 HTTP 无 TLS，请只在可信网络使用，不要把 6767 映射到公网。主控收到申请时弹出面板。最多 24 个房间记录与 24 个并行处理槽，实际设备上限取决于硬件、路由器与码率。二维码使用 Wi-Fi/Ethernet IPv4 地址；仅 IPv6、热点接口、特殊 VPN 或 AP 隔离环境可能需要进一步适配。
4. 本地/网页：对可读取的 `content://` 文件直接使用 ContentResolver 和 HTTP 单 Range 传输；对主控当前可用的公网渐进式音频执行安全网络访问与中继，不将平台 Cookie/Authorization 或上游 URL 发送给被控端。仅共享有权共享的内容，不绕过平台授权。HLS、DRM、仅缓存音频、需要特殊授权头的流、未知长度的 Range 以及浏览器不支持的音频编码并不保证可用。
5. 延迟控制：100ms 主控状态采样、300ms Android/350ms 网页状态轮询、RTT/2 估算、350ms 以上进度纠偏及小幅变速校正（最高 ±4%），不承诺零延迟或硬件级同步。统计显示 RTT、播放位置误差、150ms 内对齐样本率、状态请求缺失率及传输 KiB/s；状态请求缺失率不是实际 TCP/IP 丢包率，也不等同实际声音到达时间。未完成局域网压力测试、声学测量或设备群同步率验证。
6. 被控播放：拦截主要选歌、播放、队列、跳歌、拖动进度及 MV 入口；系统焦点和蓝牙中断仍受 Android 限制。专用 Media3 会话避免把 LAN 音频地址送入公网音源校验/历史/缓存。退出后恢复此前曲目信息，不自动续播。
7. MV：新增全屏切换按钮，保留同一个 VideoView、进入全屏隐藏系统栏、退出恢复；不强制横屏。
8. 主题：复用项目 GlasmioColorPicker 色卡/色谱/滑块，保留手工 HEX 输入。奶龙黄使用明亮暖黄 `#FFD447`，为近似色，并非官方精确取样值。原 COUI/Glasmio 模块与 R8 配置未改。

## 已实际执行的检查

- Build68 与 Build69 源码契约检查通过。
- Build67、Build66、7.3.5 独立17项及定向、COUI-Kit 完整性、LX 播放管线、Release37、GitHub Release 17 个模拟编排案例通过（源码/纯逻辑或模拟检查，不是 Android 运行）。
- 内置网页 JS：`node --check` 通过。
- 新增 `LanRoomRangeTest.kt`，由 CI 的 `:app:testDebugUnitTest` 执行，本地未执行此 Kotlin 单测。
- 实际尝试 `bash gradlew :app:compileDebugKotlin --offline --console=plain`，Gradle 9.6.0 wrapper 下载因 `UnknownHostException: services.gradle.org` 失败；环境也无 Android SDK。因此 Debug/Release 编译、Lint、R8、APK 签名、安卓界面实测均未完成。

## GitHub Actions 操作（初学者）

1. 解压本 ZIP 到仓库工作目录。先备份或建一个分支，避免覆盖未提交修改。
2. 用 `git status` 和 `git diff` 检查变更；执行 `git add .`，然后提交：
   `git commit -m "feat: 优化曲谱布局、多语言控件、局域网同播审批与音频中继、MV 全屏及主题色选择"`
3. 将分支推到 GitHub，打开 Actions 的 Build，检查源码检查、Kotlin 编译、Debug APK、单元测试与 Lint。
4. Build 通过后在 Actions 选择 Nailong Music Release → Run workflow，已有签名 Secrets 和证书 SHA-256 变量必须仍然正确；手动分支运行只生成 Artifact，不会自动发公开 Release。
5. 下载 `nailong-music-signed-release` 并进行真机测试。已有签名必须与已安装版本相同。正式发版使用未占用且符合现有脚本要求的版本标签；本候选未递增 versionCode、versionName。
6. 真机验收：Android 13 及以上多个品牌；窄屏/横屏/折叠屏曲谱和 MV；六语言切换；局域网主控与两个以上 Android、一个浏览器；先拒绝再重新加入、退出、暂停、跳曲、断网、下载/本地音频、无权限源、蓝牙和系统后台限制。用外部录音或声学测量确认真正的播放延迟；不要仅看 RTT。

## Git 提交描述

`feat: 优化曲谱布局、多语言控件、局域网同播审批与音频中继、MV 全屏及主题色选择`
