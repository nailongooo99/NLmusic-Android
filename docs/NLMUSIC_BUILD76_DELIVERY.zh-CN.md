# NLmusic 7.3.6 · Build76 定向优化候选

基线：用户提供的 NLmusic 7.3.6 Build75 LyricWrap Fix 完整源码。本轮不更换 UI 框架，不修改 7.3.6 / versionCode 9、com.apple.android.music、minSdk 33、签名证书或 R8 Full Release 规则。

## 1. 歌词与封面

- 按 CurrentMusicX 的 MusicSettingsScreen / OnlineLyricsMatcher / FoliaLyricsMatchPolicy / CurrentMusicLyricsProvider 结构，增加网易云、本地内嵌选项，修复原有原生、LRCLIB 选择被保存逻辑重置的问题。现有“平台原生歌词”和“LRCLIB歌词”选项保留。
- 自动模式优先查找 QQ、网易云、AMLL（公共元数据开关开启时）、酷狗、汽水，再结合其他已有平台和 CurrentMusic / LRCLIB。采用独立歌词匹配评分：参考 45/25/30 标题/歌手/专辑权重、时长惩罚、75 分及版本标签门槛；优先保留已有严格录音匹配。仅用于歌词，不放宽音频版本匹配。
- 采用有界并发查找；对歌词全文覆盖范围实施额外保护，只有真实且文本完整的逐字时间轴可以优先于逐行。旧解析结果缓存版本隔离；逐行回退较短 TTL，不缓存空结果。
- CurrentMusic 解析兼容 normalized lines、真实 w/words、YRC/LRC 双结构与增强端点回退，去除 wSynth 的估算逐字标记；仅平台明确标记纯音乐时展示提示。LRC 增强时间标签、空白、同时间戳与稀疏翻译处理继续兼容；汽水元数据兼容 display_info.lyric_info、KRC/LRC 及简体中文翻译。
- 参考 myMusic 的 CommunityMetadata 多查询策略，在 LRCLIB 结构化请求不命中时尝试组合搜索及省略专辑字段，在 iTunes 封面搜索时尝试不同歌手/标题排列；继续使用严格录音信息和 HTTPS 图片域名校验。公共元数据开关关闭时不自动访问 AMLL/LRCLIB/iTunes；用户主动选择 LRCLIB 来源时仍可请求该来源。本地文件保持离线读取。
- 未伪造无时间轴歌词、歌词正文或逐字时间。没有相应授权、网络连接、可靠录音信息、纯文字歌词无时间轴时，不能保证同步歌词可用。99% 是目标，不是本轮实测覆盖率。

## 2. 刷歌来源

- 增加“我的收藏”，使用 NLmusic 本地收藏的实时快照、按平台+歌曲编号去重，直接使用现有播放队列和竖滑交互。
- 不访问其他平台歌单接口，不读取旧的推荐缓存，不分页；收藏为空时显示状态，收藏新增/移除自动同步。原每日推荐、我的歌单、平台歌单及汽水推荐仍保留。

## 3. 6 秒音源

- 由 Media3 STATE_READY 实际可播放时长检测约 6 秒（5.5–6.5 秒），只在目录时长大于 10 秒的长歌曲上认定截断；真实短歌曲和目录时长未知的歌曲避免误判。
- 复用原 PlaybackRecoverySession 与回调，最多尝试 3 个其他平台的经版本校验、现有授权配置可用的音源。禁止重复平台，保持原队列歌曲身份；成功播放较完整可用版本后停止尝试。
- 若尝试后仍无可用较长版本，回到最初检测到的约 6 秒音频，而不是无休止解析。平台明确标注为试听的音频仍尊重用户已有的“允许试听”开关；普通未标注的六秒截断音源可播放原片段。其他 30/44 秒试听政策保留。不会绕过 DRM、平台权限或下载限制。

## 4. 汽水首页听歌场景

- CurrentMusicX QishuiParsing.scene / QishuiMusicRepository.feedModes / personalFm 与 QishuiRoamingRepository 的场景结构及偏好：默认、熟悉、探索推荐（fresh），服务器动态场景编号、分组与封面。兼容当前 entity.feed_mode.scene_mode 与旧 PC feed_scene_mode。
- 继续使用 NLmusic 原有汽水账号授权与 HTTPS PC 请求通道，不新增签名或凭据机制。歌曲列表根据真实 scene_mode_id 请求，模式选择时间、偏好、请求次数、首次状态随会话更新。识别嵌套 entity.media.track_entity.base_info/related_info 并保留真实歌名、歌手、封面及 ID。首页分组/网格/列表继续使用既有 Glasmio / COUI 组件。
- “驾车”“通勤必听”等由平台实际返回才显示；不编造 ID、场景或歌单。点击场景刷新推荐，歌曲行使用同一响应的队列播放；未登录或未返回场景时显示提示。个性化曲目可能因账号、时间与平台版本变化，无法在未连接用户账号的环境保证与官方 App 每一首、每一次排序完全一致。

## 5. 测试与发版

- 本次新增 tests/check_build76_targeted.py（9 组源码集成契约）并加入既有 Build 工作流。
- 新增 Build76TargetedTest.kt（Kotlin/JUnit）与 Build76ResponseFixtureTest.kt（Android instrumentation，合成响应数据，不调用真实平台）。
- 本地可执行的 CI 前置检查结果见 NLMUSIC_BUILD76_TEST_LOG.txt。Gradle wrapper 尝试下载 9.6.0 时网络不可达；本机没有 Android SDK、Kotlin CLI 或已缓存的 Gradle 发行版，因此不能宣称已编译、Lint、R8 APK、运行 Android 测试或完成真机验收。后续 Actions 必须成功后再发布。
- 在 GitHub 仓库保留 .github/workflows、gradle/wrapper、gradlew、gradlew.bat 和 scripts/build_signed_release.sh；将本压缩包解压至项目根目录（不是只上传 ZIP），审查差异并提交。原签名 Secrets/证书必须继续使用，避免旧版本不可覆盖安装。
- GitHub Actions 的 Build 工作流执行源码检查、Debug 编译、JUnit、Lint；通过后用 Nailong Music Release 的 Run workflow 启动签名 R8 Full APK 发行。已有标签不复用；版本号本轮按用户“其他地方别动”保持不变，必要时另行决定升号。
- 建议真机测试：Android 13、较新 Android、OPPO/一加、vivo、小米、三星；两套 UI 主题；长歌词、逐字/逐行/翻译、实体歌词来源切换后重启；跨平台混合收藏和取消收藏；六秒音频成功切换、三次失败回退、快速换歌；汽水登录/切换账号/场景请求失败/无动态场景。未提供真实帐号与设备，不进行实机或现场服务验证。

Git 提交描述：`feat: 优化多源歌词与公共元数据匹配，新增收藏刷歌、6秒音源回退及汽水真实场景推荐`
