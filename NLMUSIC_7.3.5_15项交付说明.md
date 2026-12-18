# NLmusic 7.3.5 · 15 项定向优化源码候选

## 交付边界
- 基线：NLmusic-7.3.5-source-fixed.zip。保留 `com.apple.android.music`、minSdk 33、原版本号及远程版本地址；未自行修改版本号或签名。
- 本轮对照 CurrentMusicX 的睡眠定时、识曲采集、歌词时钟、账号会员和艺人页面，参考 myMusic 的 update_time 字段，沿用项目已有 Glasmio / COUI 控件。系统悬浮窗暂用 Android WindowManager 原生小面板，尚未完全复刻参考项目样式。
- 所有修改均为源码候选。离线脚本 29/29 个命令通过（含 JVM 计数与 PCM 测试、已有回归和静态接线检查）；不是 Android 编译成功或真机验收结论。
- Gradle Wrapper 下载 Gradle 9.6.0 时 `UnknownHostException: services.gradle.org`；当前环境没有可用 Android SDK/Gradle 缓存。未执行 Kotlin/Android 编译、lint、Android 单元测试或 R8 APK 构建。
- 平台账号、CDN、识曲服务及各品牌设备均未实际联机/真机验证。无法保证全部歌曲下载成功。

## 15 项实现与验收
| 项目 | 源码处理 | 真机重点 |
|---|---|---|
| 1 延迟更新 | 按已安装版本和目标版本保存次数；每次冷启动允许主动跳过一次，累计三次后无跳过按钮 | 模拟远程版本变化、离线重启、安装新版本；不把前后台切换算新启动 |
| 2 歌词偏移 | 修复旧键类型错误覆盖新值；统一主播放器、刷歌、桌面及蓝牙歌词偏移，保留原始缓存；正值延后 | 同曲 +2000/-2000ms、逐字、拖动、切歌、重启 |
| 3 预测性返回 | 默认开启、持久化，主页面进度缩放，播放器、搜索及艺人百科接入完成/取消回调 | Android 13/14/15/16 手势取消、IME、弹窗、折叠屏；并非所有独立弹窗都有自定义预览动画 |
| 4 听歌识曲 | Visualizer(0) 系统混音、MediaProjection 授权采集、用户点击桌面悬浮窗开始识曲；保留麦克风及文件识曲 | 允许/拒绝/撤销授权、静音、禁止捕获的来源、后台限制、悬浮窗；桌面模式为一次识曲，非参考项目全部连续识曲功能 |
| 5 会员显示 | 网易云 VIP/SVIP、等级及到期，QQ 已返回权益标识，酷狗类型码/已返回有效期，汽水已返回状态，哔哩哔哩大会员标签及到期 | 各平台普通/会员/到期/接口失败账号；未知等级明确标注，不编造 |
| 6 MV | 移除播放器入口、专用播放组件和 B 站视频 MV 解析，保留独立音轨解析 | 播放、歌词、横屏、B 站音频 |
| 7 睡眠定时 | 自定义 1–1440 分钟，延长到当前曲结束，避免到期后自动下一首，临近到期抑制交叉淡入淡出 | 暂停、单曲循环、切歌、后台、缓冲、交叉淡入淡出 |
| 8 歌手页 | 歌曲/音乐分栏切换、艺人百科二级页面、独立滚动位置 | 长专辑列表、分页、返回及横屏 |
| 9 边听边存 | 新音频文件使用 .NLmusicYinyue、octet-stream；记录原始格式，播放时恢复 MIME 并通过 content URI 解析；不在共享目录改回扩展名，不额外复制整首；旧音频不批量迁移 | MediaStore、文件管理器、离线播放、删除；原封面专用后缀保留 |
| 10 更新时间 | 展示实际本地成功获取/缓存时间；未知时显示暂无，不冒充平台官方发布时间 | 网络失败、缓存、不同平台及分页 |
| 11 入口头像 | 单行入口，点击弹出选择器 | 多账号、退出回退 |
| 12 下载 | 排除失败 URL 重试、B 站统一 UA 与 Range、仅接受完整 206、增加容器识别及音轨校验；不绕过授权、不保存试听/视频/错误页 | 404、短链、CDN 分段、不同音质、B 站音轨；分段下载拼接未实现 |
| 13 背景 | 自定义背景时默认透明，开关持久化；现有 AppButton/AppIconButton/AppGroupedList 适配 | 两套主题、暗色、对比度、部分独立控件仍需视觉检查 |
| 14 缩放 | 恢复默认 90% 并即时保存 | 60–120%、重启、横屏 |
| 15 刷歌 | 进入及滑动不改变播放队列，只有手动播放才设置队列和请求曲目 | 正在播放其他队列时进入、滑动、退出、手动播放 |

## GitHub Actions
1. 解压 ZIP 到原仓库根目录（保留 `.git`，不要删除仓库历史）。
2. 建议创建测试分支 `fix/nlmusic-735-15-items`。提交后运行 Build 工作流，检查 assembleDebug、testDebugUnitTest、lintDebug。
3. 真机验收通过后再使用现有 Release 工作流。签名需原仓库已有 `ANDROID_KEYSTORE_BASE64`、`ANDROID_KEYSTORE_PASSWORD`、`ANDROID_KEY_ALIAS`、`ANDROID_KEY_PASSWORD` Secrets，以及 `ANDROID_SIGNING_CERT_SHA256` Variable；不要把私钥提交到 Git。
4. 发行脚本仍为 `.github/workflows/release.yml` 和 `scripts/build_signed_release.sh`，`gradle.properties` 保留 `android.enableR8.fullMode=true`。新专项测试已接入 `.github/workflows/build.yml`。
5. 未更改远程版本接口、版本号或 tag；正式发行前请根据实际版本策略更新版本号与服务端元数据，避免覆盖已发布的 7.3.5 标签。

Git 提交描述：`feat: 完善NLmusic更新延迟、歌词同步、返回手势、识曲与下载体验并移除MV播放`

## 参考说明
本轮参考用户上传的 CurrentMusicX 1.3.8-ci.367、myMusic 1.1.167、Glasmio、COUI 等源码。CurrentMusicX 为 GPL-3.0；本轮系统混音 PCM 累积器采用独立 Java 实现（滚动指纹验证重叠和分数加权降采样），未直接保留其 GPL 实现。保留原项目已有授权及许可证文件。
