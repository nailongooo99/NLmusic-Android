# NLmusic 7.3.5 Build67 定向修复候选

## 基线及范围

基于 NLmusic-7.3.5-Build66-Actions68-CI-Hotfix.zip。Build67 是本次源码候选标识，未修改 Android versionName/versionCode、包名、minSdk、签名配置或其他功能。原 README 固定必看提示词保持原文，原项目所有未改动文件原样保留。

本次附件实际含六个参考项目：Glasmio、coui、myMusic、kgka、lx-music-mobile、NeriPlayer；未收到 md3Music-6.5.0.zip、CurrentMusicX-1.3.8-ci.377.zip。因此现有 MD3Music/CurrentMusicX 移植代码作为基线，不宣称严格复刻其未提供源码。UI 继续使用现有 AppAlertDialog/AppButton/AppWrappingChoices 和 Glasmio/COUI 主题。COUI OverlayDialog 的受限布局及 NeriPlayer NowPlayingMorphLifecycleTest 的过渡生命周期是可核对的辅助参考。

## 修复说明

1. **酷狗附加资料匹配**：独立匹配策略，NFKC 全半角、大小写、空白及标点归一化，去除少量明确展示后缀；搜索“歌名+歌手”和“歌名”；歌手交集及接近时长提高排序，不再以时长偏差作为绝对拒绝条件。不同明确歌手及不同版本标签仍避免误匹配。只影响 MV、成绩单、曲谱，不影响播放换源与收藏。
2. **曲谱**：保留内置 WebView，增加适应窗口高度、双指缩放、视口适配、主框架 HTTP 错误反馈，保持文件/内容访问禁止、混合内容禁止及官方 HTTPS 主框架导航约束。未验证 MD3Music 一致布局或在线返回。
3. **MV**：支持嵌套视频列表及清晰度对象/数组、常见字段别名；候选 hash 去重，地址字段支持字符串/数组，保留原账号授权和官方地址检查；重试及清晰度切换清理旧播放 URL，降低异步竞态。未取得真实服务返回样本或完成在线观看验收。
4. **手机号登录**：对多种错误码字段统一识别 20028，重新发送短信时清空旧验证码及发送状态，保留原 60 秒节流、平台验证及账号加密保存。不绕过平台安全验证；若真实返回 20028，需官方安全验证或扫码登录。未改变未经验证的协议参数，也不能保证服务端放行。
5. **播放器闪退**：两份日志均为 Android 16 vivo V2606A，主线程 IllegalArgumentException，脱敏分类 index-page-range，堆栈在 Choreographer 帧回调中。原 FullPlayerSheet 使用上一帧记录的 dock/full Rect 判断宽高，却使用当前 graphicsLayer size 作为 coerceIn(1f, size.width/height) 上界。当前宽高为 0 或不足 1 像素时构成非法区间，且异常类别与原 Build65Policy.argumentKind 的 range 识别相符。新增有限值、实际图层尺寸及边界校验，安全退化为原平移路径，清理残留变换；保留原动画。因为两个 R8 map ID 不同且均无对应 mapping.txt，不能确认混淆栈的确切源码行，也不能排除其他 Compose 布局错误。需要两份原 mapping 反混淆及真机复现。
6. **运行日志**：20,000 条应用事件主要为音源脚本解析、HTTP、账号同步、媒体播放。存在连接失败、SSL 读取异常、超时、HTTP 500、音质降级及音源配置加载失败；并不能证明这些网络异常直接导致主线程 IllegalArgumentException。本次未改动音源策略。

## 本地测试

以下为本次真实执行结果；仅为离线 JVM、脚本、模拟发布及源码约束测试，非 Android 编译或真机测试。

- `bash tests/check_build67_targeted.sh`：通过
- `bash tests/check_build65_targeted.sh`：通过
- `bash tests/check_build66_targeted.sh`：通过
- `bash tests/check_immersive_player_unified.sh`：通过
- `bash tests/check_actions22_targeted.sh`：通过
- `python3 -S tests/check_github_release.py`：通过
- `python3 -S tests/check_coui_kit_migration.py`：通过

新增 Build67MvMetadataTest Android instrumentation 用例覆盖模拟 MV JSON 嵌套结构、视频标识隔离、官方地址筛选，但未执行：当前无 Android SDK、Gradle 缓存或设备。原 Actions Release 工作流及签名脚本保留，build.yml 增加离线回归检查。实际编译及安装测试必须在 GitHub Actions 和安卓设备中完成。

## 验收建议

- Actions Build 通过后，再执行 Release 手动构建，保持原发行签名，下载 APK artifact。
- vivo Android 16 快速反复展开/收起播放器、返回手势取消、自动切歌与切换同时发生、横竖屏变化；再在 Android 13/14/15 及其他品牌设备验证。
- 用同名歌、多歌手、带 MV 后缀及不同现场版本验证匹配；测试曲谱缩放、翻页和无网络；测试 MV 清晰度切换、退出/重开、账号切换和未授权提示。
- 用本人账号测试短信、过期验证码和扫码；若仍返回 20028，保存脱敏错误码及发生阶段，不反复发送短信。
- 如仍闪退，保留与具体 APK 一致的 R8 mapping.txt 和完整脱敏日志。

Git 提交描述：`fix: 放宽酷狗附加资料匹配并加固曲谱、MV、短信登录与播放器过渡边界`
