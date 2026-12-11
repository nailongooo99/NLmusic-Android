# NLmusic 2026-12-11 定向修订与构建指南

**交付状态：完整源码修订候选；离线测试通过，未完成 Android/Compose 类型编译、Lint、R8、签名或真机验收。没有生成新 APK。** 本轮以同一对话的 `NLmusic-完整源码-Lint热修复版.zip` 为基线，保留其两次热修复。用户本轮上传的签名发行 ZIP 是先前 APK 的产物，不能当作本轮新构建。保留应用 ID、最低 API 33、版本 3.4/7、原签名配置、R8 Full、资源压缩、Glasmio/COUI 17。原 README 固定必看提示词原样保留。

## 1. QQ 播放及多音源：分层诊断

- 对照 LX Music Mobile 的 JS preload、原生运行时、`musicSdk/tx` 请求及元数据链路：已有 LX v2 `inited` 能力声明、标准 `musicUrl`、MD5 输入 URL 解码、数字 QQ ID / songmid / strMediaMid 区分、质量映射、HTTP 请求及取消接口继续保留。增加 QQ 元数据 mediaMid 别名。不是通过复制第三方私钥或伪造权限实现播放。
- 原有并发解析任务最终共用一把 WebView mutex，可能在切歌、预加载和多源解析时排队；组超时包含排队时间。因此即使配置正确的单个脚本在 LX 中能工作，多源队列也可能耗尽 NLmusic 的时限。这是源代码中的真实调度缺陷；没有真实 HYW 脚本响应，不能认定为 QQ 全部失败的唯一根因。
- 改为独立 WebView 运行槽，每槽独立初始化、能力、脚本身份、pending callback、HTTP 请求与清理；普通设备最多 2 槽，低内存/内存等级 <=128MB 或无法取得内存等级时 1 槽。保留主线程 WebView API 调用，脚本下载、网络与哈希仍在 IO；非主线程的回调通过所属槽/实例身份验证后派发。不是两个并行播放的播放器。
- 以不超过槽数的波次尝试同一优先组内的脚本，只接受合法的、未被拒绝的公网 HTTP(S) 链接，成功时取消其余尝试；失败则尝试后续候选。云端优先/自定义优先/仅云端/仅自定义仍遵循原设置，不跨组提前竞争。保留下载路径的单源行为、组内优先记忆和 60s 冷却，并按平台隔离；相同解析请求共享 in-flight，最后一个等待者取消后结束。脚本缓存按 URL、修订号和 TTL 校验。排队槽数、单源/组/整体时限仍有上限，不能保证慢源或超量源全部完成，预加载仍共享槽池。阻塞网络调用的取消可能受底层网络超时影响。
- 每个 WebView 遇到 renderer 退出时结束本槽请求并释放，避免一个音源的异常摧毁另一个。错误提示按音源组内序号、初始化/能力/解析阶段提供脱敏信息。保留已有合法来源和用户导入逻辑，未预装未经明确授权的远端付费解析脚本、账号或凭据；公开元数据适配器内置。实际 HYW 链接未取得脚本正文，必须使用用户有权使用的脚本和真实网络验证。

## 2. 搜索：仅整合本轮所需的歌曲元数据接口

参考上传的 LX `musicSdk/tx` 和 `musicSdk/wy`、myMusic 与 Coda 搜索实现。QQ：保留桌面 SearchCgiService 请求并完善字段与结果校验，再尝试客户端搜索 `search_for_qq_cp`，适配旧版/新版歌曲字段、专辑及媒体 MID。网易云：保留 LX 有意使用的 `/eapi/batch` 路径与搜索参数；增加 Coda `/eapi/cloudsearch/pc`、myMusic Linux forward 以及原公开搜索作为有界回退。统一解析 resources/baseInfo/simpleSongData 和 result/songs，区分业务错误、空列表及未知字段。空结果也可触发下一接口，不在收到 HTTP 429 或取消时继续发请求。不会生成虚假歌曲。

本轮没有将三个参考项目全部接口、独立登录流程、播放内核或其他无关功能整包并入；已按“其他地方别动”原则仅整合 QQ/网易云歌曲搜索及本轮相关接口。即使代码项目授权，也不代表音乐平台授予所有账号、受限内容或 API 访问权限。未实测公网接口，可能因平台策略、区域、限流而失败；用户提供的授权脚本需要真实设备验证。

## 3. UI 与玻璃效果

- 全屏播放器横竖屏共用进度条。沿用播放器歌词背景对比决策，前景/Thumb 深浅随当前画面变化，未播放轨道为中性灰，额外使用同设计体系的局部浅/深遮罩提升自绘舞台上的可见度。COUI `IntentSlider` 和 Glasmio `GlasmioSlider` 均保留，不改其他滑块。Glasmio 原两个调用签名保持，新增显式对比度参数重载。
- 刷歌的非经典歌词动画在已稳定选中的页面根节点绘制，测量文字区作为安全区；顶部、底部及两侧可由背景覆盖，而文字仍避让控件。稳定页面只保留一套歌词订阅/舞台。滑动中暂不重复创建歌词舞台，滑动结束恢复；文字空间不足、无歌词等情形仍使用经典显示，背景维持封面。系统栏/导航外壳区域受原布局约束，尚无真机截图。
- iOS 液态玻璃滚动时不再因为页面未 settled 而切换到无模糊样式；保留配置本身、前后台及启动安全判断，复用原背景采集/共享底部栅格。非必要歌词装饰动效仍可降低负载，不强制所有效果满帧。硬件性能、设备 GPU 限制、实际 FPS 与功耗未测，不能保证所有手机持续 60/120 FPS。

## 4. vivo 崩溃诊断

输入报告（版本 3.4/7，vivo V2606A，Android 16/API 36）记录 Java crash(4)，RSS 502956 KiB，PSS 0，未取得异常栈。报告中的 Java heap 是重启后进程采样，而非事故现场。不能把它认定为 OOM，也无法从该文件确定崩溃行。已增加 WebView renderer 退出处理、软件位图读取前的硬件/回收/尺寸守卫，并在 Application 和 Activity 启动/恢复时确认默认未捕获异常处理器仍在；保存主诊断及小型备用文件；异步持久化有限的、非个人数据的阶段日志，按进程/时间匹配系统退出记录。保持本机导出、脱敏和原 Android 异常处理器。不能保证所有 native crash、系统硬杀或极端 OOM 捕获完整堆栈。原事故无法事后补回栈。

如问题复现，导出 NLmusic 新报告；最好同时在电脑安装 Android platform-tools，开启手机开发者选项与 USB 调试，连接后执行 `adb logcat -b crash -d > NLmusic-logcat-crash.txt`。分享前检查隐私；若混淆栈需配合同一次 Release 的 mapping 文件反混淆。

## 5. 实际离线验证

- 新增 `tests/check_source_slots_offline.sh`，实际 Kotlin/JVM 编译并运行 `SourceSlotPool`、`MetadataSearchFallback`：20 个并发租用任务峰值为 2、没有重复占用、warm slot 偏好、取消排队与回收、有效结果优先、竞争失败/成功、失败回退；搜索空/异常回退、真实空结果、HTTP 429 和取消停止均通过。
- 真实执行 Node bridge 标准初始化/请求/取消/二进制/MD5 fixtures，22 项 LX 源码检查及 18 项定向源码检查（最后一次修改后重跑通过），17 项模拟发行脚本检查，原 QQ 元数据/分页/试听/脱敏离线检查，Qishui 播放时钟、签名与 SDK 静态/模拟回归。详见测试日志。
- 修改/新增的 Kotlin 代码通过 Kotlin PSI 语法树解析；语法解析不是 Android/Compose 的类型编译。新增 `SourceSlotPoolTest.kt` 和更新的 `BrushRenderPolicyTest.java` 由原 GitHub `:app:testDebugUnitTest` 执行，未在本地运行 Gradle JVM 单测。源码测试不证明真实网络、画面或设备稳定性。
- `:app:assembleRelease --offline` 在下载 Gradle 9.6.0 wrapper 时出现 `UnknownHostException: services.gradle.org`，此环境也无 Android SDK。未进入编译、Lint、R8 或 APK 签名。未生成 APK，不将上传的旧 APK 当作新版本。

## 6. GitHub Actions（原脚本保留）

1. 在现有仓库工作目录解压 ZIP，保留 `.git` 和原签名密钥，审查变更。Git 提交：`fix: 隔离并发音源解析、修复QQ与网易云搜索回退、优化进度条和刷歌舞台、恢复滑动玻璃并增强崩溃诊断`。
2. Push 后普通验证工作流运行 Debug 编译、单测、Lint；原 `.github/workflows/release.yml` 调用验证工作流并通过 `scripts/build_signed_release.sh` 验签及 R8 Release 构建。不要禁用 Lint 或跳过测试。若现有仓库签名 secrets/证书变量已经正确配置，沿用即可（不要上传或重建密钥）。
3. Actions → Nailong Music Release → Run workflow → 选择新提交所在分支。成功后 Artifacts 下载 `nailong-music-signed-release`。原签名证书一致才可覆盖安装。当前版本号不变，避免覆盖已发行标签；正式发行新版本时经用户确认递增 versionCode/versionName。详见原 `docs/GITHUB_ACTIONS_RELEASE.zh-CN.md`。
4. 验收：单一已授权云端音源与多个来源分别测试 QQ 搜索/榜单/旧收藏、128k/320k；慢/失败/正常音源混合、快速切歌和前后台切换；网易云和 QQ 搜索中文与英文及分页；浅/深封面横竖屏进度条和所有动画、连续刷歌 100 首；iOS 液态玻璃连续滑动时的视觉与帧率；vivo Android 16 复现及新日志导出。若失败提供对应 CI 日志或脱敏真机报告。
