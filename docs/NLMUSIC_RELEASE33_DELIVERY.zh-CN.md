# NLmusic 3.4 · Release33 定向源码候选交付说明

## 基线与构建

以当前上传的 `NLmusic-3.4-Release32-source-candidate.zip` 为基线。保留 `com.apple.android.music`、minSdk 33、versionName 3.4、versionCode 7、Glasmio / COUI 17、原签名流程、Release R8 Full 和资源压缩。未提升 versionCode，发行编号 Release33 仅为源码迭代标识。

## 五项改动

1. 网络用量统计新增“本周”：以设备当地自然周周一零点至当前时刻为范围。原今天、本月、安装以来、指定区间和系统 Wi-Fi/移动数据统计保留。
2. 日趋势独立为含今天的最近七个当地自然日。默认柱状图，仍可切换折线图、点按查看发送/接收。未采样仍不等于零；本地 UID 增量与系统历史统计不相加。跨日计量仍遵守原 ledger 语义，不能追溯安装此采样机制以前的数据。
3. 账号设置的网易云音乐分组新增“网易云任务”。使用已登录且启用的账号凭证，参照 CurrentMusicX 的 WEAPI 签到及真实任务查询端点；四类任务分别手动签到、查询进度和选择自动签到。自动签到按 UID、任务分别默认关闭，只有应用在前台且已授权时执行，按北京时间去重，失败间隔至少 30 分钟（当前进程），成功记录持久保存。会员/音乐人资格、服务拒绝、网络超时等均不能假定成功。不模拟播放、伪造任务进度或自动领取奖励。查询与签到账户隔离；切换/停用账号时丢弃旧响应，已到达服务端的请求无法撤回。
4. “我的”新增网易云音乐云盘入口；常规账号同步查询云盘数量，点击进入专用云盘列表，分页读取真实歌曲 ID、名称、作者、专辑、文件名与已知时长，支持刷新、加载更多和失败重试。仅显示当前已启用账号的私有云盘元数据；未将私人 ID、文件名混入普通歌单缓存、公开搜索或第三方音源。本轮按“展示”范围实现只读列表，未接入云盘专属授权播放、上传、删除或下载能力。
5. 普通非分隔铰链横屏：顶部收起/小封面/歌曲名/快捷操作，底部并列进度与播放控制，中间歌词按实际剩余空间扩展。窄窗口快捷操作可横向滚动，安全区、原 3 秒自动隐藏、唤醒、拖动、弹窗和无障碍行为保留。分隔铰链及桌面折叠姿态仍走原折叠屏专用布局；竖屏播放器保持原逻辑。尚未进行像素级真机比对。

## 参考项目与授权

以实际上传的 CurrentMusicX `NeteaseTaskRepository.kt`、`NeteaseTaskAutomation.kt`、`NeteaseTaskPreferences.kt`、`NeteaseTransport.kt`、`NeteaseGateway.kt`、`NeteaseCloudSong.kt`、`NeteaseLibraryRepository.kt` 为协议参考。界面复用 NLmusic 已接入 Glasmio/COUI 的 `AppGroupedList`、`AppListRow`、`AppSwitchPreference`、`AppPreferenceGroupTitle`、`AppButton` 以及现有播放器组件，不导入其他设计体系。已核对当前提供的 Glasmio、COUI、myMusic、Coda、LX 压缩包的可读取情况和相关文件路径。Melox 未在本轮可访问上传文件中，不声称参考过其源码。CurrentMusicX GPL-3.0 文本与引用说明保留；按用户声明的授权使用，发布前须确认分发授权范围。

## 已运行验证与阻断

- `bash tests/check_release33_targeted.sh`：380 个 Java 日期/云盘分页断言、11 项静态源代码集成检查，通过。
- `bash tests/check_release32_targeted.sh`：28 个原有 Java 断言和源代码集成检查，通过。
- `bash tests/check_immersive_player_unified.sh`：27 个 Java 断言和 18 项源代码集成检查，通过。
- `bash ./gradlew :app:assembleDebug --console=plain`：尝试失败。Gradle 9.6.0 下载阶段 `UnknownHostException: services.gradle.org`，没有进入 Android 编译；本环境无可用 Android SDK。未生成已验证 APK。
- 新增 `Release33NeteaseParserTest.kt`：真实 Android `org.json` 解析器合成数据测试，尚未运行。需 Android 设备或模拟器执行 `./gradlew :app:connectedDebugAndroidTest`。
- 没有真实网易云账号凭证，不能完成四类签到、云盘接口实时验证，不能保证平台当前未变更接口。没有真机，不能证明不同 OEM 兼容性和渲染效果。不要将上述离线测试视为编译/真机验收。

## GitHub Actions 发行（小白步骤）

1. 解压完整 ZIP，保留原仓库 `.git` 和签名密钥；覆盖项目文件，包括 `.github` 隐藏目录。建议创建测试分支 `release33-test`。
2. `git add -A`，提交并推送；打开仓库 Actions → Build，查看新增 Release33 专项检查、Debug 编译、单元测试及 Lint。
3. Build 通过后，在 Android 13+ 设备上进行下方真机验收。不要先覆盖正式用户版本。
4. 继续使用既有 `Nailong Music Release` 工作流和原签名 Secrets，构建 R8 Full Release；最终以实际 Actions 结果为准。若正式渠道需要递增 versionCode，请按既有版本管理规则进行，不在本轮擅自修改。

## 真机验收清单

- 流量：周一、周日、跨月跨年日期边界；切换统计范围七日趋势不改变；无采样日不显示为零；Wi-Fi、移动网络不可读取有提示。
- 账号：未登录/禁用不可进入任务；四类签到分别试用有资格和无资格账号；成功、重复、拒绝、超时结果；自动签到开关默认关闭、开启后在前台触发、后台不再新发签到；北京时间跨日；多账号切换不会串数据。
- 云盘：空、单页、超过 100 首；文件名/时长缺失；加载更多、重试、切换/注销账号后不显示旧账号内容；横竖屏入口都可见。
- 横屏：不同屏幕比例、系统导航模式、缺口/折叠屏、字体放大；顶部操作、底部进度/音质/播放队列都可用；歌词区域没有半屏控件遮挡；3 秒自动隐藏及首次点击唤醒；拖动时不隐藏；开启 TalkBack 时不自动隐藏。

Git 提交：`feat: 新增本周流量与七日柱状趋势，接入网易云任务和云盘展示，优化横屏沉浸播放器`
