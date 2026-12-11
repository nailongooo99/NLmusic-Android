# NLmusic｜播放、刷歌、统计与崩溃诊断定向修订

**交付状态：源码修订候选；通过下列离线测试与 Kotlin 语法树解析，尚未通过 Android 编译、真实音源和真机验收。没有生成 APK。**

本轮以用户提供的 NLmusic 完整源码 ZIP 为基线，仅处理所列需求。保留应用名称 NLmusic、包名 `com.apple.android.music`、最低 Android 13（API 33）、原 `versionName=3.4` / `versionCode=7`、现有 Glasmio/COUI 17 组件、原有账号与授权边界、R8 Full、资源压缩、签名及发行工作流。未替换依赖版本、签名证书或上游工程。原 README 固定必看提示词逐字保留。

## 一、QQ 音乐：分层排查

### 第一轮：LX UserApi v2 协议

对照上传的 `lx-music-mobile-master/android/app/src/main/assets/script/user-api-preload.js` 和原生 QuickJS Java 桥接。LX JavaScript 的 MD5 入口先 `encodeURIComponent`，原生侧 URL 解码后才对原始 UTF-8 内容求摘要。基线 NLmusic 的原生侧此前直接对百分号编码文本求摘要，是可以离线复现的确定性兼容缺陷。新 `LxProtocol` 修复此差异；中文、空格、加号测试独立通过。已有 `inited`、musicUrl action、平台与音质声明、实际 HTTP/HTTPS 地址校验和脚本缓存刷新行为保留。

### 第二轮：QQ 歌曲元数据

对照 LX `src/utils/musicSdk/tx/musicInfo.js`，QQ `songmid` 是歌曲 MID，`songId` 是数字 ID，`strMediaMid` 是独立的媒体 MID，不能用专辑 ID 或任意 ID 替代。处理旧记录及榜单稀疏字段、数字类型和 LX `B/KiB/MiB/GiB/TiB` 音质大小格式。确有缺失且存在合法 MID 时，尝试同一歌曲的 QQ 公开详情元数据补齐；核对返回的 MID，补齐失败仍使用原始记录，不能伪造播放权限。仅此新增前台元数据请求使用较短网络超时，避免交互网络门阻塞播放。没有复制第三方脚本的密钥或构造未经授权的音乐链接。

### 第三轮：桥接请求与实际运行边界

保持原有 bounded GET/POST、JSON、表单、多部分、二进制回调、重定向和取消行为。请求取消既可作为函数调用，也兼容 `.abort()`；添加幂等、取消后响应不再回调、中文编码与回调签名测试。保留脚本沙箱、公网地址检查、音源组与音质上限。该层仍须使用真实已授权脚本验证。用户给出的 HYWmusic URL 在本环境没有取得脚本正文；因此不能宣称已定位其所有特定错误，更不能宣称 QQ 实际已恢复播放。

## 二、播放器与刷歌

- 播放页亮/暗封面取色，按实际封面亮度选择深/浅文字并对动画底图加对比度保护；横屏、竖屏共用。自绘背景舞台使用上游自身深色配色，避免与宿主文字相反。用户明确指定的歌词自定义颜色保留，不强制覆盖。未进行逐帧真机对比度测量。
- 刷歌未保存动画偏好时使用 `LyricAnimation.CINERAMA`。源码与 myMusic 中对应名称是“巨幕”，没有名为“剧目”的枚举，按用户要求理解为该模式，保留已保存的个人选择。
- 对照 Coda `QishuiMusicAPI.swift` 的 `trackEntity`、`song`、`imageURL`。兼容 `entity.track_wrapper.track`、`entity.track`、专辑及歌曲封面、wrapper、URL 列表和 URI 模板。个性化推荐与其他汽水刷歌来源过滤无法识别封面条目。不把纯视频对象伪装成歌曲。不保证网络图像一定成功下载解码。
- 试听片段：沿用平台授权的播放行为，仅在实际播放器时长与明确的 `playable_range.start/duration`（毫秒）匹配时将完整歌词裁剪到相应区间并重新归零，逐字歌词同时裁剪。不明起点、长度不一致时显示无可验证同步歌词，不猜测起点；不解锁或延长试听音频。全屏及刷歌歌词都使用这条策略。
- 分页：用稳定歌曲 ID 和安全索引访问动态 Pager；分页异常不直接抛到 UI；按近末尾触发，允许空/重复页后重试。每个汽水会话独立 Mutex、请求计数、最近 512 个 ID 去重；保留当前歌曲及最近历史的滑动窗口，正常刷歌时超过 128 条开始裁剪，避免持续增长。保留用户当前播放；未获得原设备闪退栈，不能把具体崩溃原因说成已经证实。

## 三、汽水全部场景与搜索

参考 Coda `Sources/Coda/Core/API/QishuiListeningScenes.swift`，采用当前账号授权的 `POST /luna/pc/feed/mode` 读取 `feed_mode_block -> feed_mode -> entity.feed_scene_mode`。基础三种模式继续提供，场景选择使用 `scene_mode_id`，基础熟悉/新鲜模式继续使用 `preference_mode`。不维护臆造的场景 ID；以服务端返回的有效场景为准。首页排行榜附近新增汽水听歌场景卡片，选择更新首页每日推荐；刷歌模式选择同步使用场景列表。真实返回的封面优先，未返回时用现有视觉体系的本地渐变/标题封面占位。Coda 的前三个已知公开榜单封面 URI 用于相应排行榜。未直接复制 Coda 上游 SodaM 图标资源（第三方许可不完全明确），没有引入新的 UI 库。

汽水搜索按 Coda 的 `/luna/pc/search/track`、`/luna/pc/search/playlist` 请求参数及游标结构处理，使用当前已验证的账号和原有经同意的签名通道（若配置）。增加 HTTP、空响应、非 JSON、错误结构和账号变化识别，不再直接抛出 `End of input at character 0 of`。如果服务端拒绝匿名/未授权签名请求，将提示真实限制；没有引入未获授权的服务凭证。服务端签名器是否允许新增端点仍需联调。

## 四、听歌统计

播放线程统一以实际播放器时长计算试听等短音频的有效收听阈值；新会话、重复播放与恢复重试分别处理。统计页前台每 5 秒读已落盘及待写本地记录，单次快照复用查询结果；失败保留上一成功快照。平台已登录账号在统计页每 30 秒尝试同步，其他既有页面维持 60 秒；远端权限、服务端同步延迟、请求失败仍可能影响更新。不伪造平台记录，不声称服务器秒级同步。原统计库与用户收藏不迁移不清除。

## 五、闪退报告

在 Application 初始化时注册默认未捕获异常处理器，保留 Android 原处理器。私有目录原子写入上次报告；记录版本、系统/设备、ABI、进程/线程、堆内存、异常类型、调用栈、嵌套原因、近期固定诊断阶段和有限结构性 JVM 错误信息。下次进入主界面前显示报告，使用系统文件选择器导出 UTF-8 TXT 或确认继续启动。补充 `ApplicationExitInfo` 的 native crash/ANR/低内存退出原因与内存信息（由 Android 是否保留决定）。无自动上传。省略原始请求/响应及任意异常消息，URL、Cookie、Token 等模式脱敏；导出前仍建议用户检查隐私。R8 混淆栈要配合同一次 Release 的 mapping 分析，原生/ANR 全量 OS trace 未自动导出。极端 OOM、进程被硬杀、系统不保留记录的情形无法保证报告。

## 六、测试与明确限制

| 检查 | 实际结果 |
|---|---|
| `tests/check_targeted_player_offline.sh` | PASS：MD5、QQ ID/大小、场景键、连续 100 次分页窗口、试听时间轴、日志脱敏 |
| `node tests/check_user_api_bridge.js` | PASS：桥接初始化、请求、二进制及 MD5 编码 |
| `node tests/check_lx_bridge_refresh.js` | PASS：脚本刷新、错误、取消函数/abort、重复响应 |
| `python3 -S tests/check_lx_playback_pipeline.py` | PASS：22 项源码级检查 |
| `python3 -S tests/check_targeted_update.py` | PASS：18 项源码级检查 |
| `python3 -S tests/check_github_release.py` | PASS：17 项模拟发行检查 |
| `bash tests/check_nlmusic_playback_clock.sh` | PASS：播放时间及诊断检查 |
| `bash tests/check_nlmusic_signer_policy.sh` | PASS：19 项 |
| `bash tests/check_nlmusic_soda_sdk.sh` | PASS：SDK、资源哈希、模拟挑战 |
| `bash tests/check_lyrics_parser.sh` | PASS：39 项 Kotlin 歌词解析检查 |
| Kotlin 编译器 PSI | PASS：23 个修改/新增 Kotlin 文件语法树解析；没有 Android/Compose 类型解析 |
| `bash tests/check_playback_retry.sh` | FAIL：原测试第 28 行期望 `adoptAlternative` 清空 rejectedUrls，但基线实现保留它。实现、测试、stub、脚本与输入 ZIP 逐字节相同；本轮保留该遗留行为，未用修改测试掩盖失败。 |
| `bash ./gradlew :app:assembleRelease --offline --console=plain` | FAIL：Gradle 9.6.0 wrapper 下载阶段 `UnknownHostException: services.gradle.org`，且环境无 Android SDK。未开始 Android 编译、R8、签名或 APK 验证。 |

离线测试证明的是相应局部逻辑或源码约束，不能代替完整 Android 编译与真机测试。新增 `app/src/test/java/com/apple/android/music/TargetedPlayerRegressionTest.kt` 已纳入原工作流现有的 `:app:testDebugUnitTest` 命令，但该 Gradle 测试任务在本环境未实际执行。详见 `docs/NLMUSIC_TARGETED_TEST_LOG.txt` 的原始输出。未获得 QQ 云端脚本正文、真实汽水账号/签名器响应或原崩溃日志，也没有各品牌真机，不能承诺所有故障已消除。

## 七、GitHub Actions 构建说明

1. 将 ZIP 解压到现有仓库工作目录；先备份原源码、提交历史和密钥。不要覆盖或上传自己的 `.jks` 密钥库，也不要删除 `.git`。仓库根目录应直接包含 `app/`、`gradlew`、`.github/workflows/` 等。
2. 审查 `git status` 和 `git diff`，提交本轮修改。原 `.github/workflows/build.yml` 运行 Node 回归、Android Debug 构建、JVM 单测、Lint 等；原 `.github/workflows/release.yml` 先调用验证工作流，再执行 `scripts/build_signed_release.sh`。
3. 如未配置，进入仓库 Settings → Secrets and variables → Actions：Secrets 中配置 `ANDROID_KEYSTORE_BASE64`、`ANDROID_KEYSTORE_PASSWORD`、`ANDROID_KEY_ALIAS`、`ANDROID_KEY_PASSWORD`；Variables 中配置同一原签名证书的 `ANDROID_SIGNING_CERT_SHA256`。可选 `NLMUSIC_SODAM_PUBLIC_CLIENT_TOKEN` 只允许填写获授权可公开随 APK 分发的客户端凭据，不能填私密服务密钥。不要把密钥或密码发给聊天。
4. Actions → `Nailong Music Release` → Run workflow → 选提交所在分支 → Run workflow。成功后在该次运行的 Artifacts 下载 `nailong-music-signed-release`，里面是 APK 与 SHA256SUMS。此流程由原签名脚本检查应用 ID、签名证书、版本及 R8 Release 配置。失败时先查看对应 job 的日志。
5. 原版本号 3.4 / 7 不改。若 `v3.4` 已经存在，不要强制覆盖历史标签或 Release；先使用手动 workflow 构建候选 APK。正式发布新的版本时，再按原教程有意递增 `versionName`/`versionCode`，创建匹配的新标签。私有仓库原工作流保留同次 R8 mapping Artifact；公开仓库需在受控环境保留 mapping。
6. 详细签名发行指引仍见 `docs/GITHUB_ACTIONS_RELEASE.zh-CN.md`。

## 八、真机验收顺序

1. QQ：配置用户合法使用的音源，确认初始化声明，分别播放搜索、排行榜、旧收藏中的多首不同歌曲；测试 128k/320k、网络切换、快速滑动与换歌。记录最终失败阶段、音源响应状态和脱敏日志。
2. 汽水：有效授权账号下检查场景全列表和封面；未登录、授权过期、签名拒绝分别检查真实提示。搜索歌曲/歌单并翻页。
3. 刷歌：连续刷至少 100 首，期间横竖屏切换、前后台切换、快速滑动、连续播放至自动下一首；检查无封面歌曲跳过、试听歌词偏移、队列与当前歌一致。
4. 播放页：各动画及亮/暗封面、两种 UI 风格、横/竖屏、自定义颜色，逐项确认文字与动态背景对比度。
5. 统计：试听、完整歌曲、暂停、重复播放、刷歌、切换音源，确认本地时长及平台数据同步；留意远端可能延迟。
6. 崩溃诊断：在可控 Debug 环境触发 Java 异常、测试低内存及可获取的系统退出记录，再启动、导出 TXT，确认无账号凭据。真机覆盖 Android 13 起及至少小米、OPPO/vivo、三星等系统的后台服务与文件选择器行为。

Git 提交描述：`fix: 修复 LX 音源兼容、汽水刷歌与场景分页、歌词对比及试听同步、听歌统计并新增崩溃报告`
