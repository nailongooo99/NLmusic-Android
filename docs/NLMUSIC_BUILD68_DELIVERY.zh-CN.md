# NLmusic 7.3.5 · Build68 专项候选（未完成真机构建验收）

基线：用户上传的 Build67 完整源码。保留 applicationId `com.apple.android.music`、minSdk 33、原 versionCode/versionName、签名配置及 R8 Full Release。Build68 是候选包标识，不是 Android versionCode。未生成 APK。

## 本轮范围与差异

- 曲谱：对照 MD3Music `song_sheet_sheet.dart` 的乐器分类、有效谱目、原调/作者字段、难度映射、65% 初始/40%–90% 高度、独立谱卡及全屏官方 WebView。保留 Glasmio/COUI 控件和 HTTPS 域名约束；头部拖动改变面板高度，尚未实现 MD3 的列表滚动联动缩放。仅调整宣传类视觉元素，不隐藏可能涉及访问权限的弹窗。不声称像素级一致。
- MV：对照 `mv_models.dart`、`kugou_api_client.dart`、Rust `video.rs`，补充扁平 ld/sd/hd/qhd/fhd hash、编码映射和主/备官方地址；保留原账号权限检查、严格 hash 匹配和 CDN 限制。未验证真实账号、网络或解码器，不能保证所有歌曲 MV 可播。
- 岛歌词：设置列表、路由标题、搜索索引追加“（试验性）”，保留 ColorOS 正确拼写；未改变歌词协议。
- 播放页：MiniPlayer 点按与上滑走不同回调，点按使用原刷歌波纹 modifier、2400ms 同曲线和兼容性分支；关闭与原手势路径保留弹簧。未完成图形驱动、手势中断、折叠屏与低性能设备实测。
- 账号同步：各平台状态分行，失败文案红色显示，失败浮层需主动关闭；保留原同步业务和快照逻辑。
- 界面语言：Android 13+ LocaleManager 系统级语言选择、跟随系统以及六个语言资源集（每集 15 个键）。已接入主要底栏和新增/修改的部分设置文案；原项目其余大量硬编码文本尚未全量国际化，非中文搜索、所有对话框和动态状态等未完成。
- 同播共享（试验性）：我的页面新增入口，主控通过 NSD 发布房间，其他设备发现并选择主控，输入随机配对码后使用 HMAC-SHA256 挑战签名验证状态。仅传送歌名、歌手、平台、ID、时间位置、播放状态，不发送音频、账号 Cookie、音源 URL 或本地文件。每个设备独立使用已有授权解析同一 ID；当前为主控快照/接收端定期纠偏，不是统一预缓冲/采样级启动方案。元数据签名但未加密；只在可信局域网使用。暂不支持本地文件同播、不同录音版本精确对齐、后台长期在线或全设备互相广播。音频硬件、蓝牙、缓冲、Wi-Fi 隔离均可影响同步；未达成零延迟指标。
- Android 17/target 37 依据官方文档新增局域网权限运行时申请；Android 13 使用 NSD 与按需 multicast lock。参考：https://developer.android.com/reference/android/net/nsd/NsdManager 和 https://developer.android.com/privacy-and-security/local-network-permission。
- 参考项目：重点核对 md3Music 曲谱、MV，查看 Glasmio/COUI 底部面板结构入口及 NeriPlayer LAN/语言测试、时间调度接口；其他参考包仅做与当前功能相关的目录筛查，未宣称逐文件审阅。

## 实际测试
- `python3 -S tests/check_build68_targeted.py`：通过（exit 0）\n- `bash tests/check_build66_targeted.sh`：通过（exit 0）\n- `bash tests/check_build65_targeted.sh`：通过（exit 0）\n- `bash tests/check_nlmusic_735_targeted.sh`：通过（exit 0）\n- `python3 -S tests/check_nlmusic_735_17.py`：通过（exit 0）\n- `python3 -S tests/check_coui_kit_migration.py`：通过（exit 0）\n- `bash tests/check_build67_targeted.sh`：通过（exit 0）\n
新增 `Build68TargetedTest.kt` Android 仪器测试（尚未执行）；`check_build68_targeted.py` 纳入原 Build workflow。Build67 旧源码断言由“首条 URL 验证”改为“所有备用 URL 都通过官方地址检查且结果非空”，以反映本次实现；保留其原有账号和播放身份校验。

实际尝试 `bash gradlew --offline :app:assembleRelease`，Gradle wrapper 需要下载发行版，当前网络不可达，且容器缺少 Android SDK/NDK，未完成 Kotlin/Android 编译、R8、APK 签名、真机联机验证。不能当作已验收正式版。

## GitHub Actions 操作

1. 解压完整候选包到独立目录，并与当前仓库比对；不要覆盖 `.git`。
2. 保留仓库中已有的原签名 Secrets，使用原 `.github/workflows/build.yml` 和 `release.yml`。Build workflow 增加本轮源码检查。
3. 提交到测试分支，等待 Actions 的编译/测试结果。编译不通过时不要发布。
4. 通过后，在至少两部设备分别测试曲谱四类、MV 清晰度与备用 CDN、双主题动画（点击和上下滑）、各平台同步成功/失败、语言切换、同播加入/切歌/暂停/断网/退出和 Android 17 权限拒绝流程。
5. 重点验证旧版本原签名覆盖安装；正式发行前由项目维护者决定 versionCode/versionName，使用原签名配置构建。

## Git 提交描述

`fix: 对齐曲谱与MV解析、优化播放页点按动画及同步提示，并新增语言切换和试验性局域网同播`

