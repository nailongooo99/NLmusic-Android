# NLmusic 7.3.6-1 播放专项交付说明

## 版本及范围

- 基线：用户上传的 NLmusic-7.3.6-Build77-Hotfix2。
- applicationId：`com.apple.android.music`；minSdk：33（Android 13）；versionName：`7.3.6-1`；versionCode：7360。
- 版本检测：`https://www.nailong.link/nlmusic/7.3.6-1banbenhao.md`。
- 保留原 Glasmio、COUI-Kit、签名、Gradle Wrapper、CI 工作流和 R8 Full Release 配置；只增改本专项及相应测试、说明。
- 不导入其他项目的 UI、账号凭据、音频、私有签名器或未经现有权限确认的播放端点。参考项目仅用于检查现有实现的缓存、调度、下载和设计边界。

## 真机日志定位

上传日志中共有 20,000 条应用事件；可以看到 840 条 source.inspect、302 条 musicUrl 回调及 20 次 HTTP 429 字样（可能包括重复记录），还有汽水接口空响应记录。播放过程中大量的检测与下载解析并行，说明自动扫描容易与前台竞争。不同歌手和版本的 Dancin 不能凭同名互换。日志中 Dancin (feat. Luvli) (Krono Remix) 出现“没有符合当前播放设置的可用音源”；Ray-X 版则出现 Media3 READY/isPlaying=true 后停止以及持续的后台检测；网易云 Dancin (Krono Remix) 也有 READY/isPlaying=true。因此不能据此断言所有 Dancin 版本均解码失败，也不能仅凭 musicUrl 回调断言播放成功。

## 实现

1. 保留 nlmusic_listen_save_v1 的原 JSON、SharedPreferences、MediaStore URI、created、附属资源；新增精确 platform:id 读取，不以标题模糊匹配。完整缓存和手动下载通过既有质量散列键查找，避免每次全目录扫描。
2. 本地统一查询顺序为手动下载（含显式本地 URI）、边听边存、完整缓存。主动选择音源仍使用独立入口；离线不调用在线解析。历史保存音质以文件头、实际时长及可获得的媒体编码证据为准：不确认的层级标作 unknown。原有数据不会批量重写。
3. 歌曲列表监听归档按键修订及 MediaStore 变更；播放路径再次检查文件实际长度及可读性。可读性不能保证每台手机都能解码，播放器仍通过错误/缓冲看门狗回退。封面、歌词仍由独立可失败的补全步骤处理，音频先提交。
4. 自动归档等待当前播放缓存尽可能完成。只有下载解析明确提供同一 URL、符合既有缓存权限且完整字节已存在时才走无上游 CacheDataSource 复制；如果不同地址、不同音质、受账号限制、缓存不完整或复制失败，仍使用既有下载验证流程。绝不把播放权限当成下载许可，也不将 HLS/试听缓存当作完整可下载音频。
5. 取消每次开始播放就全音源/全音质扫描。主动检测复用现有解析器、短期查询结果与权限范围；前台播放抢占可取消的检测、预加载、自动归档；原手动下载工作不随意丢弃。恢复下载使用独立串行通道。
6. 既有脚本 WebView 池保持有限并发；分配组内尝试预算，动态补位，健康度冷却仅排序不硬排除；单曲/音质失败不计作全源故障。正常播放链接先进行 Media3 静音准备、音轨选择、缓冲及试听长度检查。保留有限的已解析备用候选并重新验证；活跃 Media3 的 isPlaying、错误及 HTTP 状态仍是实际播放结果的重要反馈。
7. 坏地址隔离为 platform:id + URL、短期有效且有界，当前恢复会话仍有独立拒绝集合。下载恢复多次尝试其他明确可下载来源与受限质量、使用已验证同版本候选，限次且遇限流停止。跨平台列表保留未尝试候选，不绕开版本核验。
8. 账号接口空响应提示为临时问题，保留已验证会话；现有汽水、网易云和哔哩哔哩授权边界不扩大，不启用未声明接口或降低 SafeNet/试听限制。未支持的平台源仍不得自动加入私有音源路线。
9. 日志增加请求关联标识、任务、缓存类型、匿名来源/链接标识、媒体 HTTP 状态及组级跳过原因；不记录 Cookie 或原始签名 URL。

## 测试结果与限制

- `docs/NLMUSIC_7361_TEST_LOG.txt` 包含实际运行结果。新增 18 项源码集成断言、Build77/Hotfix2、LX bridge、播放管线、授权及历史架构检查均通过；这些不是 Android 编译。
- 新增 SourceSlotPoolTest 中的 Dancin 模拟失败链接/可用备用候选、连续切歌拒绝集合隔离、MP3 不提升无损等 JVM 回归用例，交由 GitHub Actions 的 `:app:testDebugUnitTest` 执行。
- 本环境没有 Android SDK/Kotlin 编译器，且执行 `./gradlew :app:compileDebugKotlin :app:testDebugUnitTest` 下载 Gradle 9.6.0 时出现 Network is unreachable。未进行 Debug/Release APK 编译、R8 实际运行、真机 MediaStore/解码、真实服务授权或在线成功率测量，不能称为已经真机验证的正式发行版本。
- 静音媒体准备可验证音轨和缓冲数据，但不能保证目标设备长期持续解码；实机实际可播放性仍由真实播放器结果判断。备用候选数量、等待期、组预算及坏地址短期隔离需要设备和真实合规音源回归；慢速源可能达到有界预算，恢复时有重新尝试机会。
- 当前仍是一次专项候选，并非所有平台协议各版本、各厂商、所有网络情况均通过。尤其要实测低内存设备、MediaStore 外部删除/撤销权限、完整缓存竞态、Qishui 授权有效与过期状态、失效链接、429、在线/离线切换，以及同名不同版本。

## GitHub Actions 操作（小白）

1. 备份当前仓库与已有签名 Secret；先解压替换项目源码，确认隐藏的 .github 文件夹也进入仓库。不要把上传日志、密钥库、密码等提交。
2. 提交前本地可运行 `python3 -S tests/check_7361_playback.py`。在中间分支推送后运行 Build 工作流，等待 compileDebugKotlin、testDebugUnitTest、lintDebug 和 assembleDebug 全部通过。
3. 必须用原来的签名证书签发新版，才能覆盖安装保留用户数据。工作流读取原 `ANDROID_KEYSTORE_BASE64`、`ANDROID_KEYSTORE_PASSWORD`、`ANDROID_KEY_ALIAS`、`ANDROID_KEY_PASSWORD` 及证书校验变量 `ANDROID_SIGNING_CERT_SHA256`，不需要把密码写进代码。确认原 Release 设置后才创建标签 `v7.3.6-1` 并推送。
4. Release 工作流先通过 Build，再执行 `scripts/build_signed_release.sh`，签名、缩减资源、R8 Full、校验签名和产物 SHA256；在 Actions 下载 verified artifact / 在 Release 获取 APK。不要在测试未通过时上线版本检测地址。
5. 真机从 7.3.6 (9) 原签名覆盖安装到 7.3.6-1 (7360)。开启飞行模式，从搜索历史、收藏、歌单等已有目录播放旧边听边存歌曲；分别覆盖缓存、手动下载、归档全命中与删除/损坏后回退。开启网络后使用有合法权限的测试音源复查 Dancin 的每个版本、首个链接失效和备用播放、快速点歌和检测竞争，核对真实音质、流量及日志。不要为了通过测试放宽账号或试听限制。

建议 Git 提交描述：fix: 修复边听边存全局索引与完整缓存复用，优化授权音源调度、媒体验证及失败回退，升级 7.3.6-1
