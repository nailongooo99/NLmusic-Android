# NLmusic 7.3.7 · 音源解析、歌词与媒体恢复专项

**软件所有代码由 ChatGPT 辅助生成。**

## 固定必看提示词

请严格按照我的要求进行生成/修复，软件的所有ui等设计风格/语言都必须参考我给你上传的Glasmio-main.zip、coui-2.3.0.zip文件中的样式为准，禁止使用其他设计语言！启用经过 R8 Full 优化的 Release 发布版本！如有疑问请先提出，如无疑问，请将优化后的最终完整项目文件zip打包发我，其他地方别动，禁止修改其他任何代码！注意细节部分处理。所写代码注并且我要提交git，请给我一句话概括git提交时的描述。注意必须要满足先前所有对话的逻辑要求。自己先测试一下代码是否正确运行，有没有逻辑漏洞等问题。注意适配所有品牌不同设备系统限制等。我是一个小白，请完整、详细的帮助我完成开发！

## 7.3.7 · 音源解析、歌词与媒体恢复专项

- 应用 ID：`com.apple.android.music`；最低 Android 13（API 33）；版本名 7.3.7，版本代码 7370。
- LX HTTP 采用全局 6 个活跃租约、每脚本运行时 32 个待完成请求的有界调度；请求时限从进入队列算起。
- 系统默认网络、VPN 与代理；保留公网 DNS 防护、TLS 与安全重定向；429 依据 Retry-After 退避。
- 完整媒体与试听结果分开，保留 6/30/44 秒规则并增加 24 秒；最多三个匹配的其他平台尝试，只有允许试听时才播放原合法试听片段。
- 网络音质明确选择时只尝试该档位（“最高”仍为自动选择策略）；下载降级仍由下载设置控制。音源优选按需检测其它档位，不以 HTTP 200 或地址响应作为成功。
- 逐字歌词缺失时继续检查可用来源和匹配录音；未找到真实逐字歌词时保留行歌词。尊重本地-only 与公开元数据设置。
- 本次保留现有 Glasmio/COUI 布局语言、R8 Full Release 配置、应用包名、签名流程及历史音频索引。
- **验证状态：**本地 JVM HTTP 规则测试、JS 回调测试与 Python/Node 源码检查已执行；当前环境无法下载 Gradle、无 Android SDK/真机，完整 Android 编译、R8、设备媒体与账号授权回归未执行。不得视为已验证发行版本。详见 [专项测试与交付说明](docs/NLMUSIC_737_SOURCE_RECOVERY.zh-CN.md)。

Git 提交描述：`fix: 优化音源有界调度与统一网络、歌词回退、媒体校验及播放下载恢复，升级至 7.3.7`

## 7.3.6-1 · 播放与边听边存专项

- 版本代码 7360；Android 13+，应用 ID、Glasmio / COUI 设计、签名与 R8 Full Release 保持不变。
- 本地索引接入边听边存、按平台和歌曲 ID 精确匹配；旧索引不清空、不重写音频和附属资源。
- 默认手动下载 → 边听边存 → 完整播放缓存 → 合法在线解析；保留主动选择音源入口和现有授权限制。
- 取消播放后的全源全音质自动扫描；按需检测、媒体准备验证、短期坏地址隔离和有限回退。
- 构建脚本及测试说明见 [本次专项说明](docs/NLMUSIC_7361_PLAYBACK.zh-CN.md)。

Git 提交描述：`fix: 修复边听边存全局索引与完整缓存复用，优化授权音源调度、媒体验证及失败回退，升级 7.3.6-1`

## Build77 Hotfix2：桌面歌词、清理保护、播放恢复与多语言

- 桌面歌词截图保护默认关闭；启用后仅使用安全 Surface 绘制歌词，不为整个悬浮窗设置安全窗口标志。
- 边听边存按月清理增加独立二次确认；确认时使用第一步选定的月份。
- 播放失败时尝试同歌曲的授权下载链路，完整文件经媒体准备检测后用于临时播放；不建立公开下载记录。
- 歌词控件自动隐藏时默认保留封面、歌名、歌手及专辑信息；点击底部状态条展开与关闭共用原波纹过渡。
- 六种语言的资源键统一为 746 项，新增 200 项资源、迁移 189 处原有静态界面调用；仍存在未资源化的动态提示和其他调用形式，未宣称全量翻译完成。
- 保持应用 ID、Android 13+、版本号及 R8 Full Release 配置；GitHub Actions 增加本轮回归检查。

详见 [Hotfix2 交付与验证说明](docs/NLMUSIC_BUILD77_HOTFIX2.zh-CN.md) 和 [测试日志](docs/NLMUSIC_BUILD77_HOTFIX2_TEST_LOG.txt)。本机未完成 Android 编译和真机验证。

Git 提交描述：`fix: 隔离桌面歌词截屏保护并默认关闭，增加清理二次确认与下载播放兜底，完善多语言、歌词信息保留及双向过渡动画`

## Build77 Hotfix1：歌曲匹配单元测试异常修复

修复 ISRC 可选元数据读取在 JSON 异常时意外逃逸的问题，保留原有版本匹配条件及测试，并新增异常元数据回归用例。参见 [Hotfix1 交付说明](docs/NLMUSIC_BUILD77_HOTFIX1.zh-CN.md)。Android 13+、版本号、R8 Full、签名及构建工作流均不变。

## Build77 定向更新：桌面歌词、边听边存与播放稳定性

本次源码候选包含桌面歌词截图保护、按月清理、音质上限、音源实际播放反馈、有限失败恢复、缓存隔离及汽水场景对比度。保留原有 Android 13+、签名、版本号及 R8 Full 配置。完整范围与未完成项见 [Build77 交付说明](docs/NLMUSIC_BUILD77_DELIVERY.zh-CN.md)，验证见 [测试日志](docs/NLMUSIC_BUILD77_TEST_LOG.txt)。尚未执行 Android 编译与真机测试。

Git 提交描述：`feat: 增加桌面歌词截图保护与按月清理，优化音源排序、音质回退及播放缓存稳定性`

## Build76 定向优化：多源歌词、我的收藏刷歌、六秒音源与汽水场景

- 按 CurrentMusicX 的歌词来源与自动匹配流程，接入真实逐字优先、逐行回退、网易云及本地内嵌选项；修复歌词来源设置保存，支持 AMLL、CurrentMusic、汽水 KRC/LRC 与 myMusic 公共元数据多查询补全。
- 刷歌来源增加“我的收藏”，使用本地实时歌单快照，复用原播放队列和现有双主题界面。
- 检测实际约 6 秒的长歌曲截断音源，最多尝试三个其他已配置平台；找不到更长的可用版本时回退到原片段，明确标注试听的音频仍尊重原开关。
- 汽水首页按平台返回的真实场景编号、分组和歌曲数据提供推荐，包括探索，以及服务器实际返回的驾车、通勤等场景，不伪造列表。
- Android 13+、applicationId、版本号、签名与 R8 Full Release 配置不变。源码/离线回归记录与尚待验证项见交付文档；未完成本机 Android 编译、R8 APK、真机及线上账号测试。

详见 [Build76 交付说明](docs/NLMUSIC_BUILD76_DELIVERY.zh-CN.md) 和 [本地前置检查日志](docs/NLMUSIC_BUILD76_TEST_LOG.txt)。

Git 提交描述：`feat: 优化多源歌词与公共元数据匹配，新增收藏刷歌、6秒音源回退及汽水真实场景推荐`

## Build75 定向修复：Current QQ 授权移除与桌面歌词换行

- 移除 Current 服务器 QQ 音乐令牌填写入口、会话验证、播放解析及对应多语言资源；保留既有 QQ 原生账号、音源解析及网易云 Current 路线，不增加新的播放权限。
- 桌面歌词新增“歌词换行机制”：跳跃（默认）保持当前句在首句；延续采用上下句交替高亮，第二句播放时首句提前展示下一句。单行或最大行数为 1 时保持单句行为。
- 延续模式的逐字高亮从实际当前句字符区间绘制，翻译与其他句不进入高亮范围；偏好保存及个性化备份同步支持。保留 Glasmio / COUI 主题组件、悬浮窗权限及锁定穿透规则。
- 本地新增 52,520 个 JVM 索引、行数、模式和进度定位组合检查；Build 工作流安装 Android SDK 前的 32 个检查步骤全部通过。未在本环境完成 Android Gradle 编译、Lint、R8 APK 或真机测试。
- Android 13+、包名、versionCode、versionName、发行签名及 R8 Full 配置保持原样。

详见 [本轮修改及验收说明](docs/NLMUSIC_BUILD75_LYRIC_WRAP_FIX.zh-CN.md)。

Git 提交描述：`fix: 移除 Current QQ 授权连接并新增桌面歌词跳跃与延续换行机制`

## Actions #73 构建热修复

- 修复 Glasmio / COUI 迷你播放器手势代码的 `SuspiciousIndentation`：明确方向判定控制块，使位移更新和事件消费始终在同一层级。
- 保留原有动作与阈值；新增针对双主题手势的源码契约测试。禁用 Lint 不是本轮修复方式。
- 完整 Android Lint / Release 构建仍需 Actions 重新验证。详见 [Actions73 热修复说明](docs/NLMUSIC_ACTIONS73_LINT_HOTFIX.zh-CN.md)。

## Build75 本轮定向候选

- 历史：Current QQ 授权连接（已由上方定向修复移除）、汽水同账号同会员状态的最高音质缓存、官方曲谱完整 WebView 视口。
- 六语言共用 552 个界面资源键；未完成全应用 100% 翻译。
- COUI 2.3.0 滚动物理隔离移植，既有 2.1.0 二进制依赖统一管理；尚未完成全部组件升级。
- 改进嵌套滚动、迷你播放手势、页面请求、封面、列表、刷歌、歌词触摸和状态保留。
- 本地离线回归通过；**尚未 Android 编译、R8 产物验证及真机测试**。原签名发布机制不变。

完整 19 项状态、验证边界与验收步骤：[Build75 交付说明](docs/NLMUSIC_BUILD75_DELIVERY.zh-CN.md)。

Git 提交描述：`feat: 增加 Current QQ 授权音源并优化曲谱、汽水权益缓存、多语言和 COUI 滚动交互`

## 7.3.6 候选版本

- Android 13+（minSdk 33），applicationId 不变；versionCode 9；版本检测地址更新至 7.3.6banbenhao.md。
- 曲谱按 md3Music 的列表和官方 H5 渲染结构，保留 Glasmio/COUI 应用组件，修复 WebView 布局与过宽的隐藏规则。
- 同播协议 v2：WebSocket、四时间戳、16 位 PCM、主控及 Android AudioTrack／网页 Web Audio 时间戳播放、动态缓冲。同播与旧版不互通。
- 六份语言资源增加主要设置、菜单等文案；尚未完成全页面所有动态文本和第三方 H5 的翻译。
- 发行继续沿用 GitHub Actions 签名 R8 Full Release。详细验证范围和实机验收步骤见 [7.3.6 交付说明](docs/NLMUSIC_7.3.6_DELIVERY.zh-CN.md)。


## 历史：NLmusic 7.3.5 · Build69 定向优化候选

**软件所有代码由 ChatGPT 辅助生成。**

## 固定必看提示词

请严格按照我的要求进行生成/修复，软件的所有ui等设计风格/语言都必须参考我给你上传的Glasmio-main.zip、coui-2.3.0.zip文件中的样式为准，禁止使用其他设计语言！启用经过 R8 Full 优化的 Release 发布版本！如有疑问请先提出，如无疑问，请将优化后的最终完整项目文件zip打包发我，其他地方别动，禁止修改其他任何代码！。

请严格按照我的要求进行生成/修复，软件的所有ui等设计风格/语言都必须参考我给你上传的Glasmio-main.zip、coui-2.3.0.zip文件中的样式为准，禁止使用其他设计语言！启用经过 R8 Full 优化的 Release 发布版本！如有疑问请先提出，如无疑问，请将优化后的最终完整项目文件zip打包发我，其他地方别动，禁止修改其他任何代码！注意细节部分处理。所写代码注并且我要提交git，请给我一句话概括git提交时的描述。注意必须要满足先前所有对话的逻辑要求。自己先测试一下代码是否正确运行，有没有逻辑漏洞等问题。注意适配所有品牌不同设备系统限制等。我是一个小白，请完整、详细的帮助我完成开发！

## Build69 本次交付（未编译候选）
- 曲谱：按 MD3Music 的乐器筛选、卡片尺寸、难度标识和 H5 净化选择器调整，保留 Glasmio / COUI 语义色彩。
- 多语言：六套资源扩充，覆盖本轮新增控件及部分通用按钮。旧模块仍有硬编码文案，尚未达到全应用翻译。
- 同播：主控确认加入、6767 Web 播放器/二维码、当前授权音频 Range 中继、状态采样、进度校正、被控播放入口拦截及设备指标。在线渐进式音频与 SAF 本地文件是候选支持范围，不保证 HLS、DRM、受限源或全部编码兼容。
- MV 全屏切换、自定义主题 Glasmio 色谱/色卡/滑块、奶龙黄改为 `#FFD447`（视觉近似）。
- 保留 Android 13、包名、原版本号、签名和 R8 Full Release 工作流；新增源码与 Kotlin 单元测试。未完成 Android 编译、真机及多设备性能验收，详见 [Build69 验证与使用说明](docs/NLMUSIC_BUILD69_DELIVERY.zh-CN.md)。

Git 提交描述：`feat: 优化曲谱布局、多语言控件、局域网同播审批与音频中继、MV 全屏及主题色选择`

## Build67 定向修复候选

- 酷狗歌曲附加资料使用独立的宽松匹配策略，不改变播放换源规则。
- 曲谱继续使用内置官方谱面 WebView，增加缩放、适应屏幕高度和 HTTP 错误处理。
- MV 增加嵌套清晰度数据、候选 URL 数组解析与重试状态保护；保留平台观看权限校验。
- 手机验证码登录识别服务端 20028 安全验证并清理旧短信状态，仍须完成平台验证。
- 播放器与底栏过渡时保护零尺寸、非有限尺寸及非法夹取区间。
- 保留原包名、minSdk 33、版本号、签名与 R8 Full Release；构建工作流新增定向回归测试。

**验证边界：** 本轮缺少 md3Music-6.5.0.zip 和 CurrentMusicX-1.3.8-ci.377.zip，未能逐行对照；本地无 Android SDK/Gradle 缓存，未完成 APK 编译或真机测试；两份闪退缺少对应 mapping.txt，根因定位属于有源码证据支持的候选修复。

详见 [本次修复与验证记录](docs/NLMUSIC_BUILD67_TARGETED.zh-CN.md)。

## Actions #68 编译热修复

本次仅恢复 `MainActivity.kt` 中汽水音乐账号同步所需的 `qishuiProfileId` 声明（Build65 原有代码），并在现有 Build66 回归脚本中补充声明及使用顺序检查。针对 CI 日志的 `Unresolved reference 'qishuiProfileId'` 进行修复，其他业务、UI、版本、签名、构建脚本以及 R8 Full 配置不变。

详见 [Actions68 定向修复与测试记录](docs/NLMUSIC_ACTIONS68_HOTFIX.zh-CN.md)。

Git 提交描述：`fix(ci): 恢复汽水音乐账号同步标识声明，修复 Actions68 Kotlin 编译错误`

## Build66 本次更新

- 列表歌曲卡片的收藏、下载改为常驻操作（不可下载、批量选择等场景仍按原有权限处理）。
- MV、成绩单和曲谱菜单不再依赖原始平台；按歌曲身份匹配酷狗资料。
- Android 内置 WebView 查看官方曲谱；MV 按视频 ID、清晰度 hash、官方观看 URL 的链路加载。
- 我的页面新增酷狗个人云盘，网易云和酷狗云盘均有独立账号显示开关；已登录账号的播放记录同步默认启用。
- 小米超级岛和 ColorOS 锁屏岛有独立二级设置页；默认启用小米超级岛，新配置可持久保存。
- 单平台及全部平台搜索范围独立记忆，不改变首页平台。
- 保留原包名、Android 13 最低版本、版本号、签名与 R8 Full Release 构建配置。

**验收边界：** 本次未在实际账号、真实安卓设备或厂商固件上验证。云盘只读展示；MV 需平台返回授权播放地址，并使用已登录酷狗账号。ColorOS 不进行 Root/Shizuku 白名单写入，小米不修改推送网络规则；不支持的固件保持系统标准媒体模式。同步每 60 秒尝试一次，受 Android 后台/网络、进程状态及平台接口限制。旧用户已经明确关闭的偏好不被强制覆盖。

详见 [Build66 交付及验收说明](docs/NLMUSIC_BUILD66_DELIVERY.zh-CN.md)。

## Build64 CI 定向修复

GitHub Actions #64 在 `tests/check_nlmusic_735_targeted.py` 的 `lyric offset desktop` 源码检查中失败：原断言要求桌面歌词直接计算 `rawPosition.toLong() - offset`，Build63 已改用统一的 `lyricTimelinePosition(rawPosition.toLong(), offset)`。本次仅更新相关测试断言，并新增统一时间轴边界及符号约定检查；应用源码、依赖、版本、UI、签名、R8 Full 与工作流保持不变。

本地执行 Build 工作流在安装 Android SDK 前的全部 24 个检查步骤，全部退出码为 0。Android 编译、R8 Release、签名与真机验收仍待 GitHub Actions/设备验证。详见 [Build64 修复与测试记录](docs/NLMUSIC_BUILD64_CI_HOTFIX.zh-CN.md)。

Git 提交描述：`fix(ci): 更新桌面歌词时间轴回归断言并验证构建前检查`

---

## Build63 本次定向优化（待 Release 验证）

保留包名、应用名称、最低 Android 13、版本号、原签名配置、Glasmio / COUI-Kit 与 R8 Full。此前版本固定必看提示词原样保留。

- 已增加网易云和 QQ 音乐的独立授权播放上报机制，汽水沿用原有机制。实际平台入账及推荐效果需要登录账号实测。当前工程没有酷我账号登录入口，参考工程提供的公开个人资料查询不能证明登录真实性，故未把公开资料冒充已登录账号，也未开启酷我上报。
- ColorOS：根据提供的锁屏岛指南发布 lyricInfo、oplus.media.config、LYRICS_WHOLE 和 101/102 状态；无歌词显式清理、切歌防过期、PlaybackState 时钟同步，保留系统准入限制。Lyricon 词木已改为 Lyricon 词幕。
- 歌词偏移：保留现有持久化与备份契约，队列原始录音优先，支持输入、±100ms、滑条和实时歌词预览；桌面、蓝牙、歌词推送、刷歌及播放器采用同一符号约定，不修改原始歌词缓存。
- 账号歌单显示平台名；酷狗会员使用业务线权益明细，重叠权益采用同业务线最晚有效期，网络失败不冒充会员。
- 返回手势：引入已提交页面历史、双场景连续预览、保留歌单数据和滚动状态、播放器实际 dock 边界与单一展开进度、取消恢复。不是完整 Navigation3 迁移；搜索来源实时预览、各子元素独立共享元素轨迹、所有机型视觉效果仍需后续真机测试。

Git 提交描述：feat: 增加授权播放上报并修复锁屏歌词、歌词偏移、平台歌单、酷狗会员及返回交互

**验证状态：源码候选，未完成 Android Gradle/R8 构建及真机测试。** 详见 [Build63 交付说明](docs/NLMUSIC_BUILD63_DELIVERY.zh-CN.md)。

---

## Build62 Release #59 插件解析热修复

用户提供的 Release #59 日志在 `verifyMaterialKolorReleaseClasspath` 配置阶段无法解析 Compose Gradle 插件 marker `org.jetbrains.kotlin.plugin.compose:org.jetbrains.kotlin.plugin.compose.gradle.plugin:2.4.21`。同版本在官方 Gradle Plugin Portal 已发布，Maven Central 有同版本实现，因此不降级 Kotlin/AGP/Compose/Gradle。仅将 Compose 的带版本插件请求映射到 `org.jetbrains.kotlin:compose-compiler-gradle-plugin:$version`，Google 插件仓库排除 Kotlin 的两个精确 group，保留 Maven Central、Google 和 Gradle Plugin Portal；新建的 Glasmio consumer 复用此策略。未更改 app 依赖仓库及业务源码。

Build / Release 的无签名 classpath 预检遇到该 Compose 插件解析失败时最多尝试 3 次，后续尝试刷新依赖元数据；真实失败仍非零退出，不跳过 classpath 校验。Release 仍不缓存签名构建，原签名脚本、R8 Full 与 Build61 `ServiceManager` 规则不变。真实仓库端故障原因无法从现有日志确认，尚未实际完成 R8/APK 构建。详见 [Build62 构建修复说明](docs/NLMUSIC_BUILD62_GRADLE_HOTFIX.zh-CN.md)。

Git 提交描述：`fix(build): 修复 Compose 插件解析并增加依赖预检重试`

---

## Build61 Release #58 历史构建热修复

依据用户提供的 GitHub Actions 真实失败日志，SuperLyricApi 4.0 的 `BinderHub.probe()` 直接引用非公开框架类 `android.os.ServiceManager`，该类不在公开 SDK 的 android.jar 中。仅在 `app/proguard-rules.pro` 添加精确的 `-dontwarn android.os.ServiceManager`；保留 SuperLyric AIDL/Parcelable keep、其他缺失类检查、R8 Full、资源压缩、签名工作流以及 Build60 的全部业务和 UI 代码。不添加框架假类，不扩大整个 android 包的警告豁免，不绕过系统限制。

现有歌词发布器已在同步 SDK 调用边界捕获 Exception 和 LinkageError；混淆规则只处理构建告警，不保证各系统允许隐藏 API 或存在对应接收服务。当前环境仍没有 Android SDK/可用 Gradle，需通过新的 GitHub Actions 运行实际核验 Release。新增源码防回归断言进入既有 Build 工作流。详见 [Build61 修复验证说明](docs/NLMUSIC_BUILD61_R8_HOTFIX.zh-CN.md)。

Git 提交描述：`fix(build): 修复 SuperLyric ServiceManager 缺失类导致的 R8 Release 构建失败`

---

## Build60 历史变更

基于用户上传的 Build59 完整源码，保留应用包名、Android 13 最低要求、versionName/versionCode、Glasmio / COUI-Kit 设计语言、原签名流程及 R8 Full。仅修改五项请求的实现、配套测试、构建配置与说明。

1. 歌词时间偏移：固定当前录音/队列身份，修复旧别名遮蔽有效偏移、错误类型、保存时切歌和异步恢复竞态；成功写入后立即刷新播放服务、播放器、桌面歌词、刷歌和歌词推送。
2. 微信收款码：应用私有 AtomicFile 持久缓存，先读缓存；网络恢复、切换或重新验证时刷新，失败保留上次有效图片。
3. 酷狗每日 VIP 福利：复用已登录的酷狗凭据，查询历史、领取畅听、升级概念版、重新查询平台权益。支持按账号开启自动签到、查看实际会员到期时间与业务线 VIP、本月/平台返回的历史记录。自动任务仅在应用前台运行，默认关闭，避免未确认授权时自动发起领取；不伪造广告观看、会员权益或验证码。
4. 预测性返回：手势所有权与页面目标冻结，取消/提交期间保留真实父场景直到动画收敛；左右边缘、播放器、搜寻、IME 和折叠布局继续使用原有组件。Android 13 仅完成式返回，不用隐藏 API。返回搜索来源页的场景仍使用轻量过渡，提交后恢复真实搜索上下文。
5. 歌词推送：在设置 → 播放设置 → 歌词与显示新增入口，提供 Lyricon 词木、SuperLyric、LyricInfo 和关闭。默认 LyricInfo、ColorOSBridge、翻译开启，罗马音及优先翻译关闭。由原播放服务发布同步文档、时间偏移和倍速，切歌、停播、关闭或切换协议清理旧文档。需要设备安装并允许对应接收端，ColorOS 等厂商私有实现不保证普遍可用。

**验证状态：源码候选，不是已签名 APK。** 本地 Java 可执行策略、旧回归和源集成校验已运行；本环境缺少 Android SDK/Gradle 工具链，Gradle 发行包下载网络不可达。新增 Android 仪器用例已纳入沿用的 API 33–37 工作流，尚待 GitHub Actions 编译和真机核验。具体请查看 [Build60 交付指南](docs/NLMUSIC_BUILD60_DELIVERY.zh-CN.md)、[测试日志](docs/NLMUSIC_BUILD60_TEST_LOG.txt)、[改动清单](docs/NLMUSIC_BUILD60_CHANGED_FILES.txt)。

Git 提交描述：`fix: 修复歌词偏移与预测性返回并新增收款码缓存、酷狗VIP签到和歌词推送`

---

## Build59 历史变更

以用户提供的 7.3.5 Build58 Dex Fix 为基线，仅针对指定四项功能、相关回归测试和交付说明修改。Build59 是此次源码包标记，未擅自变更应用版本名或 versionCode。应用包名仍为 `com.apple.android.music`，最低 Android 13（API 33），保留既有 Glasmio / COUI-Kit、GitHub Actions、原发行签名及 R8 Full 优化配置。

1. 我的下载：批量操作、单选、全选/取消全选、退出及确认删除；按歌曲与实际音频 URI 精确操作，保留其他音质副本和音乐库记录，当前播放器使用的音频跳过。
2. 移除 Current 服务器账号界面、账号专属酷狗概念版音源及 Current 听歌上报。升级后仅清理该服务孤立的本地凭据；保留无须该账号的 Current 歌词/网易云服务及原其他平台账号、LX 音源。
3. Glasmio、COUI-Kit 滑条统一优化：直接跟手、手势仲裁、回传取整保护、释放提交、取消恢复、兼容渲染与触感节流，背景模糊预览降低高频 RenderEffect 重建。
4. 预测性返回：Android 14+ 使用公开 Activity Compose 手势事件，页面 SeekableTransitionState 预览真实父页面；支持左右屏幕边缘、手势取消、播放器/搜索返回与关闭遮挡。Android 13 保留完成式返回；系统返回桌面动画由系统决定。不复制参考项目的隐藏 API 绕过方式。

## 验证与发布

- 本环境实际执行：构建工作流在 Android SDK 安装前的 21 组离线步骤全部通过，包括新增 10 项可执行 Java 选择/保护策略断言、22 项源码集成断言。另有既有历史独立脚本 `check_page_loading.py` 的 5 项旧断言不符合 Build58 基线；新旧版本结果一致，未改动无关旧功能。
- Gradle Wrapper 均在下载 Gradle 9.6.0 时因网络不可达中止，未进行 Kotlin/Android 完整编译、Lint、R8、APK 签名或真实设备验收。不要把本源码候选当作已构建成功的正式安装包。
- 新增 Android Instrumentation 滑条与返回分发器用例，接入既有 Android 13–17 兼容工作流（动画开启也复测）。仍须在 GitHub Actions 和真机上运行。
- [本轮详细交付与新手 GitHub 指南](docs/NLMUSIC_BUILD59_DELIVERY.zh-CN.md)
- [真实离线检查日志](docs/NLMUSIC_BUILD59_TEST_LOG.txt)
- [完整文件变更清单](docs/NLMUSIC_BUILD59_CHANGED_FILES.txt)

Git 提交描述：`feat: 完善下载批量删除、移除Current账号专属音源并优化滑条与预测性返回`

---

# NLmusic 7.3.5 · 17 项定向优化候选

**软件所有代码由 ChatGPT 辅助生成。**

## 固定必看提示词

请严格按照我的要求进行生成/修复，软件的所有ui等设计风格/语言都必须参考我给你上传的Glasmio-main.zip、COUI-Kit-main.zip文件中的样式为准，禁止使用其他设计语言！启用经过 R8 Full 优化的 Release 发布版本！如有疑问请先提出，如无疑问，请将优化后的最终完整项目文件zip打包发我，其他地方别动，禁止修改其他任何代码！。

## 本轮优化（17 项）

保留应用包名 `com.apple.android.music`、Android 13（API 33）最低要求、两套既有主题设计、GitHub Actions 构建与 R8 Full Release 发行链。新增概念播放页和 Current 授权服务接入，修复列表状态、收藏、排序、删除下载、设置页面及预测性返回等功能。完整功能说明、兼容边界与验证步骤见 [17 项专项交付与验收](docs/NLMUSIC_735_17_DELIVERY.zh-CN.md)，离线检查与构建尝试输出见 [测试记录](docs/NLMUSIC_735_17_TEST_LOG.txt)。

本交付为源码候选，保留原 7.3.5/versionCode 8；尚未生成 APK。必须先通过 GitHub Actions 的 Debug 编译、单元测试、Lint 与签名 Release 流程，再执行设备和线上服务验收。Current 登录和状态上报由用户自行授权；不将其他音乐平台凭据传给 Current。首次使用概念模式与智能过渡为默认，已有明确保存的设置不强制覆盖。

## 上一轮修复记录

本次修复 Build #54 / Release #51 的 Navigation3 重复类冲突。保留原 Glasmio 的 Miuix Navigation3 实现，将未使用的 COUI-Kit Navigation3 适配源码移至 `coui-kit/upstream-only/`（不参与构建），移除 COUI-Kit 对官方 Navigation3 UI 的依赖，并显式声明 Activity Compose。没有改动 App Kotlin 代码、Glasmio 源码或 R8 签名设置。详见 [本次修复与验收](docs/COUI_NAV3_HOTFIX.zh-CN.md)。

**覆盖旧仓库时务必删除旧路径 `coui-kit/src/main/java/com/itos/coui/navigation3/` 下的四个 Kotlin 文件，不能只上传新增和修改文件。** 推荐使用随交付提供的 Git 补丁，或以新 ZIP 完整同步 Git 工作目录。

上一轮接入用户提供的 COUI-Kit 17.0.2-alpha2 核心源码（`coui-kit/`），迁移普通按钮、开关、普通分段选择器、部分设置滑条、迷你播放器展开进度条和共享图标渲染。未完成全量旧 COUI 替换：导航、搜索、弹窗、部分特殊控件和旧材质采样仍使用原实现，Glasmio 不变。

- [迁移范围、对比、实际验证和发行说明](docs/COUI_KIT_MIGRATION.zh-CN.md)
- [旧/新参考包逐文件 SHA-256 清单](docs/COUI_REFERENCE_FILE_INVENTORY.tsv)
- [本轮真实测试日志](docs/COUI_KIT_TEST_LOG.txt)
- [本轮变更文件清单](docs/COUI_KIT_CHANGED_FILES.txt)
- [COUI-Kit 上游更新记录](coui-kit/UPSTREAM_CHANGELOG.md)
- [COUI-Kit 许可证](coui-kit/LICENSE) · [来源声明](coui-kit/NOTICE)

本轮源码尚未通过完整 Android 编译和真机验收；不要将其当作已经验证的正式 APK。Git 建议提交描述：`fix(build): 隔离 COUI-Kit 可选 Navigation3 适配并修复重复类冲突`。

本轮 15 项定向变更见 `NLMUSIC_7.3.5_15项交付说明.md`，实际执行日志见 `NLMUSIC_7.3.5_15项测试日志.txt`，文件差异清单见 `NLMUSIC_7.3.5_15项变更清单.txt`。

本包是待 Android 编译及真机验收的完整源码候选；未生成 APK。原版本号 7.3.5、包名、最低 Android 13、Glasmio/COUI、R8 Full 及签名发行流程保留。

---

# NLmusic 3.4 · Release33 源码候选

**软件所有代码由 ChatGPT 辅助生成。**

## 固定必看提示词

请严格按照我的要求进行生成/修复，软件的所有ui等设计风格/语言都必须参考我给你上传的Glasmio-main.zip、COUI-Kit-main.zip文件中的样式为准，禁止使用其他设计语言！启用经过 R8 Full 优化的 Release 发布版本！如有疑问请先提出，如无疑问，请将优化后的最终完整项目文件zip打包发我，其他地方别动，禁止修改其他任何代码！。

本轮基于 Release32，实现本周网络统计、最近七日默认柱状趋势、网易云四类任务与前台可选自动签到、个人云盘只读展示、普通横屏播放器顶部与底部控件分布。原包名、Android 13、版本号、Glasmio/COUI、R8 Full 与签名发行流程保持不变。离线专项及既有回归检查通过；完整 Android 编译被 Gradle 下载 DNS 解析错误阻断，网易云实际联机和真机验收尚未完成。

- [Release33 交付、限制及验收步骤](docs/NLMUSIC_RELEASE33_DELIVERY.zh-CN.md)
- [Release33 实际测试日志](RELEASE33_TEST_LOG.txt)
- [Release33 精确变更文件清单](RELEASE33_CHANGED_FILES.txt)

Git 提交：`feat: 新增本周流量与七日柱状趋势，接入网易云任务和云盘展示，优化横屏沉浸播放器`

---

# NLmusic 3.4 · Release32 源码候选

**软件所有代码由 ChatGPT 辅助生成。**

## 固定必看提示词

请严格按照我的要求进行生成/修复，软件的所有ui等设计风格/语言都必须参考我给你上传的Glasmio-main.zip、COUI-Kit-main.zip文件中的样式为准，禁止使用其他设计语言！启用经过 R8 Full 优化的 Release 发布版本！如有疑问请先提出，如无疑问，请将优化后的最终完整项目文件zip打包发我，其他地方别动，禁止修改其他任何代码！。

本轮基于 Release31，针对六项指定需求修改。保留包名 `com.apple.android.music`、Android 13（API 33）、3.4/versionCode 7、Glasmio / COUI 17 设计体系和原签名 R8 Full 发行流程。新增离线回归检查已接入 GitHub Actions。实际运行的 24 组离线检查全部通过；当前环境无法下载 Gradle，缺少 Android SDK，尚未完成完整 Android 编译、APK 生成及真机验收。

- [Release32 六项变更、验收及 GitHub 发行步骤](docs/NLMUSIC_RELEASE32_DELIVERY.zh-CN.md)
- [Release32 实际测试日志](RELEASE32_TEST_LOG.txt)
- [Release32 精确变更文件清单](RELEASE32_CHANGED_FILES.txt)

Git 提交：`feat: 新增每日流量图表和歌词搜索片段，优化横屏沉浸、CD唱片架、高刷默认及边听边存封面`

---

# NLmusic 3.4 · Release31 源码候选

**软件所有代码由 ChatGPT 辅助生成。**

## 固定必看提示词

请严格按照我的要求进行生成/修复，软件的所有ui等设计风格/语言都必须参考我给你上传的Glasmio-main.zip、COUI-Kit-main.zip文件中的样式为准，禁止使用其他设计语言！启用经过 R8 Full 优化的 Release 发布版本！如有疑问请先提出，如无疑问，请将优化后的最终完整项目文件zip打包发我，其他地方别动，禁止修改其他任何代码！。

本候选基于 Release30，保留应用标识、Android 13 最低要求、原版本号与签名 R8 Full 构建。离线测试通过，但 Android 编译受 Gradle 下载 DNS 错误阻断，尚非经真机验证的正式版本。

- [本轮 20 项需求交付、限制和发行步骤](docs/NLMUSIC_RELEASE31_DELIVERY.zh-CN.md)
- [实际测试日志](RELEASE31_TEST_LOG.txt)
- [变更文件清单](RELEASE31_CHANGED_FILES.txt)

Git 提交：`feat: 完善横屏沉浸式播放、音源预检、主题与调试设置、搜索及歌单CD唱片架`

---

# NLmusic 3.4 · Release29 源码候选

## 固定必看提示词

请严格按照我的要求进行生成/修复，软件的所有ui等设计风格/语言都必须参考我给你上传的Glasmio-main.zip、COUI-Kit-main.zip文件中的样式为准，禁止使用其他设计语言！启用经过 R8 Full 优化的 Release 发布版本！如有疑问请先提出，如无疑问，请将优化后的最终完整项目文件zip打包发我，其他地方别动，禁止修改其他任何代码！。

本轮以 Release28 LintFix 为基线，保留原版本号、包名、最低系统要求及原 GitHub Actions 发行配置。本轮源码变更、验证范围和待验收项目见 [Release29 交付说明](docs/NLMUSIC_RELEASE29_DELIVERY.zh-CN.md)。当前未完成 Android 编译及真机验收，不是已确认可发布的版本。

---

# NLmusic 3.4 · Immersive Artwork 统一播放器候选

本轮以用户上传的 Immersive Artwork Candidate 为基线。所有代码由 ChatGPT 辅助生成。保留包名 `com.apple.android.music`、Android 13（API 33）最低版本、Glasmio / COUI 17 双设计体系、原版本号和签名发行规则。

统一沉浸式封面与刷歌页；保留完整歌词、纯净歌词、折叠屏时钟及返回封面入口；倍速、下载独立直达；本地音频导入统一为单曲/文件夹选择。沉浸式封面始终开启，高对比度新安装默认开启，已保存的高对比度偏好继续有效。

交付和实际验证见 [本轮交付报告](docs/NLMUSIC_IMMERSIVE_UNIFIED_DELIVERY.zh-CN.md)。这是待 Android 构建和真机验收的源码候选，不是已经生成或验证的 APK。GitHub Actions 继续使用原签名 R8 Full Release 脚本。

Git 提交：`feat: 统一沉浸式播放器与刷歌页，优化歌词返回、倍速下载入口及本地音频导入`

---

# NLmusic 3.4 · Actions25 专项修复候选

本轮以用户上传的 Actions24 完整项目为基线，保留 `com.apple.android.music`、Android 13 最低要求、原 Glasmio / COUI 17 设计及 R8 Full Release 签名发行配置。

本软件所有代码由 ChatGPT 辅助生成。详见 [交付与四份报告详细分析](ACTIONS25_DELIVERY.zh-CN.md) 及 [实际测试日志](ACTIONS25_TEST_LOG.txt)。本地 21/21 组离线检查通过；Gradle 分发下载因 DNS 失败，尚未进行 Android 完整编译及真机验证，没有生成 APK。本包为源码候选。

Git 提交：`fix: 修复动态列表越界及COUI安全恢复，优化横屏播放工具栏并增加下载确认`

---

# NLmusic 3.4 · Actions24 专项优化候选

基线：用户上传的 Actions23 单元测试热修复完整源码。保留应用包名 `com.apple.android.music`、Android 13 最低版本、Glasmio / COUI 17 原生设计、原版本号、原签名及 R8 Full Release 配置。本轮变更仅覆盖指定功能、必要回归测试与交付说明。

本软件所有代码由 ChatGPT 辅助生成。详见 [本轮变更和真机验收说明](ACTIONS24_DELIVERY.zh-CN.md) 和 [实际验证日志](ACTIONS24_TEST_LOG.txt)。目前为候选源码，未完成 Android 完整编译和真机/真实账号联调；本地 Gradle 下载因 DNS 失败而中止。请在测试分支通过 Build 和 Release 再发行。

---

# NLmusic 3.4 · Actions22 专项优化候选

本轮以用户提供的 Actions21 源码为基线，保留 `com.apple.android.music`、Android 13 起、Glasmio / COUI 17 原生设计与 R8 Full Release。新增手机号/密码登录候选接口、搜索待播、独立歌词配色及下载列表等。详见 [本轮交付与验收说明](ACTIONS22_DELIVERY.zh-CN.md) 与 [实际离线检查记录](ACTIONS22_TEST_LOG.txt)。

本包未完成 Android SDK 编译和真机/真实账号联调，不能当作已验证的正式 APK。GitHub Actions 沿用现有签名与发行规则。

## Actions20：刷歌优化与全局版本化实时备份（更新）


本软件所有代码由 ChatGPT 辅助生成。全局备份默认关闭，且必须具备目录持久化读写权限才可开启；首次需通过 Android 系统文件夹选择器授权 `/storage/emulated/0/NLmusic备份`；目录不存在时请创建。旧版本独立保存，卸载重装后重新授权并选择恢复。应用进程运行时按变更同步，强制终止前未写入的数据无法保证恢复。详见 `NLMUSIC_ACTIONS20_BACKUP.zh-CN.md`。

## 固定必看提示词

请严格按照我的要求进行生成/修复，软件的所有ui等设计风格/语言都必须参考我给你上传的Glasmio-main.zip、COUI-Kit-main.zip文件中的样式为准，禁止使用其他设计语言！启用经过 R8 Full 优化的 Release 发布版本！如有疑问请先提出，如无疑问，请将优化后的最终完整项目文件zip打包发我，其他地方别动，禁止修改其他任何代码！。

---

# NLmusic Actions19 专项升级候选

本软件所有代码由 ChatGPT 辅助生成。保留 NLmusic、`com.apple.android.music`、Android 13 起、Glasmio / COUI 17 与 R8 Full Release 发行配置。

[本轮实现范围、限制与验收指南](ACTIONS19_DELIVERY.zh-CN.md) · [实际测试日志](ACTIONS19_TEST_LOG.txt)

本包尚未通过 Android 完整编译、真实平台账号联调及真机验收；酷我/咪咕完整歌手目录、汽水独立完整取流仍有限制。请先在测试分支验证，不直接作为正式发行。

Git 提交：`feat: 扩展多平台授权音源与歌手专辑目录，优化双栏折叠屏及动感波光默认歌词`

---

# NLmusic Actions18 专项优化候选

本软件所有代码由 ChatGPT 辅助生成。保留应用名 NLmusic、`com.apple.android.music`、Android 13 起、原有 Glasmio / COUI 17 与 R8 Full Release 签名流程。

[本轮逐项完成状态、限制及构建指南](ACTIONS18_DELIVERY.zh-CN.md) · [实际测试日志](ACTIONS18_TEST_LOG.txt)

本轮通过现有 17 个 CI 离线命令及新增纯 Kotlin 策略测试；22 个 Kotlin 文件语法检查无错误。未通过 Android 完整构建或真机验收，未生成 APK；六平台 NativeProvider 完整兜底及部分详情接口仍有未完成项。

Git 提交：`feat: 优化多平台音源适配与试听回退，新增歌手专辑详情、刷歌进度及音乐库并发检查`

---

# NLmusic Actions15 专项升级候选

本轮源码范围、缺失资源、兼容限制与实际测试见 [专项升级与验收](docs/NLMUSIC_ACTIONS15_专项升级与验收.md) 及 [离线测试结果](docs/ACTIONS15_TEST_RESULTS.txt)。本包未通过 Android 编译和真机验收；未生成 APK。

本软件所有代码由 ChatGPT 辅助生成。

Git 提交：`feat: 接入双通道识曲、折叠屏与原生音效，完善酷狗登录、实时调试及播放预判`

---

# NLmusic — Actions14 专项升级候选

本软件所有代码由 ChatGPT 辅助生成。原包名 `com.apple.android.music`、最低 Android 13、3.4 / 7、原发行签名、R8 Full Release 配置均保留。已通过离线回归，尚未完成 Android 编译与真机验收，未生成 APK；本轮仍有未完成需求。

[本轮专项升级、逐项完成状态、构建与验收指南](docs/NLMUSIC_ACTIONS14_专项升级说明.md) · [实际离线测试结果](docs/ACTIONS14_TEST_RESULTS.txt)

Git 提交描述：`fix: 加固启动崩溃诊断与日志隐私，优化汽水登录、音源直连、播放预判及更新安装`

---

# NLmusic — GitHub Actions #13 单元测试热修复

本轮仅针对用户提供的 Release #13 构建日志修复两项失败测试：保留 COUI 模糊默认关闭的启动兼容策略，更新对应旧断言；将单组音源超时从 72 秒调整为 80 秒、两组查询总超时从 150 秒调整为 170 秒，保留单次 URL 25 秒及播放总时限 210 秒。补充超时预算的 JVM 回归断言与已有快速源码检查。未关闭、删除或跳过单元测试。

本轮重新执行 10 组可用离线检查，全部通过；当前环境缺少 Android SDK、Gradle 和 Kotlin 编译器，尚未重跑 Android 的 97 项 JVM 单元测试、Lint 或 R8 Release 构建，不提供未经构建的 APK。原应用版本 3.4 / 7、包名、Android 13 起、UI 设计体系、签名、构建工作流及上一轮其他功能保持不变。上一轮未完成的需求与真机限制仍然适用。

Git 提交描述：`fix: 修复 COUI 安全默认值回归测试及音源解析超时预算`

详细检查输出见 [Actions #13 热修复测试记录](docs/NLMUSIC_CI13_HOTFIX_TESTS.txt)。

---

# NLmusic — 音源链路与启动兼容重构

本软件所有代码由 ChatGPT 辅助生成。保留 `com.apple.android.music`、Android 13 起、原版本 3.4 / 7、Glasmio / COUI 17 设计语言及 R8 Full Release 发行配置。本包为完整源码候选，已通过 10 组离线检查，尚未 Android 编译、真实服务或真机验收，未生成 APK。

[本轮改动、未完成需求、测试及 GitHub Actions 构建指南](docs/NLMUSIC_SOURCE_REFACTOR.zh-CN.md)

## 固定必看提示词

请严格按照我的要求进行生成/修复，软件的所有ui等设计风格/语言都必须参考我给你上传的Glasmio-main.zip、COUI-Kit-main.zip文件中的样式为准，禁止使用其他设计语言！启用经过 R8 Full 优化的 Release 发布版本！如有疑问请先提出，如无疑问，请将优化后的最终完整项目文件zip打包发我，其他地方别动，禁止修改其他任何代码！。

Git 提交描述：`refactor: 重构本地优先播放链路、共享音源查询及分网络音质策略并加固启动兼容性`

---

# NLmusic — 多音源、搜索、全屏刷歌与玻璃渲染定向修订

本软件所有代码由 ChatGPT 辅助生成。以本对话上一轮 Lint 热修复源码为基线；保持应用名称、包名 `com.apple.android.music`、Android 13 起、3.4 / 7、Glasmio / COUI 17 设计语言及 R8 Full Release 配置。离线检查已完成；本轮 Android 编译及真机验收尚未完成，未生成新 APK。

[本轮修订、限制、测试与构建指南](docs/NLMUSIC_PLAYBACK_SEARCH_2026-12-11.zh-CN.md)

---

# NLmusic — 播放、刷歌、统计与崩溃诊断定向修订

本软件所有代码由 ChatGPT 辅助生成。保留原包名、Android 13 起、Glasmio/COUI 17、版本 3.4 / 7、R8 Full Release 及原签名发行配置。此为离线回归已检查但尚未通过 Android 编译及真机验收的源码候选，未生成 APK。

详见 [本轮修订、测试结果、已知限制和 GitHub Actions 操作教程](NLMUSIC_PLAYBACK_BRUSH_CRASH_UPDATE.zh-CN.md)。

---

# NLmusic — 云端音源链路与 myMusic 歌词舞台更新

本软件所有代码由 ChatGPT 辅助生成。本轮以用户提供的 NLmusic ZIP 为基线，保留包名 `com.apple.android.music`、Android 13 起、原版本 3.4 / 7、Glasmio / COUI 17 以及 R8 Full Release 签名发行配置。重点修复云端 LX 脚本解析超时、缓存更新与桥接兼容问题，接入上传的 myMusic 快照中的实际歌词舞台模式及 PCM 律动分析代码。

本次为尚未通过 Android 构建和真机验证的源码修订候选，不是已验收的发行 APK。11 个模式注册项已接入，经典模式继续使用 NLmusic 原歌词列表；其他 10 个模式使用上游渲染器及配置适配。myMusic 全部原生音源、整个播放器外壳与全套预设/自动切换等功能未完成移植。新工作流每周及手动检查上游源码差异，只生成审查报告，不自动执行、合并或发布远程代码。上游许可证与第三方通知见 `licenses/myMusic-LICENSE.txt`、`licenses/myMusic-THIRD_PARTY_NOTICES.md`。

详见 [本轮修改、实际测试与发行指南](NLMUSIC_CLOUD_MYMUSIC_UPDATE.zh-CN.md)。下方保留原 README 历史记录及固定必看提示词。

Git 提交描述：`fix: 修复云端 LX 音源解析链路并接入 myMusic 歌词舞台与上游变更检查`

---

# NLmusic — 歌词舞台、公共元数据与汽水验证定向修复

本软件所有代码由 ChatGPT 辅助生成。本轮保持 `com.apple.android.music`、Android 13 起、Glasmio / COUI 17、原版本号 3.4 / 7 与原 R8 Full Release 签名工作流不变。新增八种独立实现的歌词动画选择、缺失歌词/封面时的公共元数据兜底、高音质请求档位优先，以及汽水 WebView 本地安全验证文档加载修复。

本轮是源码修订及离线回归验证，不是已通过 Android 编译或真机验证的发行版。没有生成 APK；真实服务、品牌设备、完整 myMusic 动画及音源移植仍有待验证/完成。详见 [本轮修改、测试与发行指南](NLMUSIC_LYRIC_METADATA_SODA_UPDATE.zh-CN.md)。

# NLmusic — SodaM 默认签名器与汽水安全 SDK 接入

按用户确认的服务及 SDK 授权，参考 myMusic 的默认公共客户端配置已内置；六个安全 SDK 资源已原样移植并接入现行 2046 二次验证。扫码选择“同意并扫码”后无需再手动填写 Token。保留原双 UI 与 R8 Full 配置。SDK 资源与离线测试已检查，真实 Android Release 和真实服务尚未验证。

详见 [本轮接入与实际测试说明](NLMUSIC_SODAM_SDK_INTEGRATION.zh-CN.md)。本轮说明取代此前报告中关于“未内置 Token、未移植 SDK”的历史状态；旧报告仅保留为开发记录。

# NLmusic 本轮定向更新

本软件所有代码由 ChatGPT 辅助生成。包名 `com.apple.android.music`、Android 13 起、现有 Glasmio / COUI 17 设计语言及 R8 Full Release 构建保持不变。版本号沿用输入项目（3.4 / 7）。

本轮变更、实际测试结果、已知限制与 GitHub Actions 使用步骤见 [NLmusic 定向更新报告](NLMUSIC_UPDATE_REPORT.zh-CN.md)。
历史说明保留如下（其中旧品牌、版本号、测试结论不代表本轮验证结果）。

# 本轮编译兼容修复

详见 [Compose 1.13 / API 37.1 修复及验证记录](COMPOSE_1_13_API37_1_FIX.zh-CN.md)。本轮只修改编译兼容接口和相关构建配置；以下为原项目历史说明。

# NLmusic

## 固定必看提示词

请严格按照我的要求进行生成/修复，软件的所有ui等设计风格/语言都必须参考我给你上传的Glasmio-main.zip、COUI-Kit-main.zip文件中的样式为准，禁止使用其他设计语言！启用经过 R8 Full 优化的 Release 发布版本！如有疑问请先提出，如无疑问，请将优化后的最终完整项目文件zip打包发我，其他地方别动，禁止修改其他任何代码！。

## GitHub Actions 自动构建与发行（ChatGPT 辅助开发）

本软件所有代码由 ChatGPT 辅助生成。本轮仅调整 GitHub 构建/发行、签名配置、Git 忽略规则及说明；Glasmio/COUI 界面、业务逻辑和现有依赖版本不变。

- 当前真实应用配置：`com.apple.android.music`、Android 13（API 33）起、`versionName=3.4`、`versionCode=7`；以下历史说明中的版本号不代表当前 Gradle 配置。
- 本机不设置签名环境变量时，仍使用 Android Studio 原 Debug 密钥构建 Release；GitHub Actions 则必须导入同一个原始密钥库并核验证书 SHA-256，缺失/不匹配即失败，不允许自动生成替代签名。
- 普通 Push/PR 执行 Debug 构建、单元测试、Lint 和原有 Glasmio consumer 检查；手动运行 **Nailong Music Release** 可下载经过 R8 Full 优化并验签的 APK。推送与 `versionName` 相符的 `v3.4` 标签才会创建 GitHub Release。
- 签名与 GitHub 从零配置、验证安装、常见错误：[GitHub Actions 签名发行教程](docs/GITHUB_ACTIONS_RELEASE.zh-CN.md)。
- 本轮的测试范围与结果见该教程末尾；不将静态或模拟测试当作 Android 真机验收。

Git 提交描述：`ci: 配置 GitHub Actions 自动构建与签名发行，复用原 Debug 证书并校验 R8 Release APK`


## 本轮定向调整（账号清理与渲染优化）

- 酷狗账号二维码登录、账号资料、私有歌单和历史同步已移除；升级时清理该平台旧账号记录及扫码设备偏好。保留酷狗公开音乐目录、歌曲播放和歌单导入。
- 刷歌沉浸背景使用同一封面位图进行顶部/底部亮度估算；Glasmio、COUI 原有按钮按估算亮度选择明确的前景与底色，不改变其它页面的主题配色。
- iOS 液态玻璃在滚动、转场和刷歌滑动期间临时使用 Glasmio 原有兼容材质，停止运动约 220ms 后恢复实时玻璃。播放器实时折射期间暂停封面背景位移动画；不改变用户保存的主题设置。
- 汽水扫码按参考项目文档明确引导使用抖音 App。保留平台确认和真实账号资料验证；1049 服务端拒绝尚未通过真实授权联调，不宣称已修复。
- 由 ChatGPT 辅助生成；完整 Android 编译及不同设备的渲染性能需要实际构建和真机验证。


## Android 登录会话专项移植（ChatGPT 辅助开发）

以上一版九项定向优化源码为基线，参考 Coda 的登录生命周期、独立浏览器会话、官方挑战承载及会话恢复设计，新增 Android 实现。只修改登录相关源码及说明，沿用原有包名、版本号、Android 13、Glasmio/COUI、Release R8 Full 和签名配置。

- 汽水：官方验证页面使用不导出的独立 Activity 与独立 WebView 数据目录，保留原 QR 会话，在有效期内返回后由原平台接口重新确认。只接受经校验的官方 HTTPS 页面，不将用户返回当作验证成功。
- QQ/微信/QQ音乐与酷狗：完善每次登录的请求取消、Cookie/临时凭证清理及连接释放，不增加模拟设备身份或改变平台授权条件。
- **范围限制：** Coda 归档仅含 Swift/WebKit 代码和 React 依赖，没有可直接集成的官方 Android 验证 SDK。当前实现支持平台实际提供的官方验证页面；如平台只返回私有 SDK 资源，必须获得该平台授权的 Android 接入能力。完整私有签名和设备注册链路未移植，不保证 1049 或 0/10000/0 已消失。
- 验证：实际运行生产 Java URL 策略与会话状态类的 31 项断言通过；完整 Android/Gradle 构建被网络和工具环境阻塞，未生成 APK。详细说明见 [Android 登录会话移植报告](ANDROID_PASSPORT_PORT.zh-CN.md)。

Git 提交描述：`fix: 新增独立 Android 官方验证会话与原扫码恢复机制，完善 QQ 和酷狗登录会话清理`



## 3.4 本轮九项定向优化（ChatGPT 辅助开发，待 Android 构建验证）

- 保留实际构建配置 `com.apple.android.music`、`minSdk=33`（Android 13）、`versionName=3.4`、`versionCode=7`、R8 Full 和原签名配置。
- 参考 Coda 的扫码状态与资料查询逻辑：汽水已扫码后的 1049 / 7 有限重试，QQ 加密 ID 与数字 ID 资料查询回退，酷狗嵌套响应解析；不绕过平台确认、账号验证及额外安全挑战。酷我仅删除登录入口与专用兼容代码。
- 下载：保留原音源校验、音质降级设置和 scoped storage 发布机制，加入 UTF-8 LRC 同名文件、离线歌词索引、SAF 导入元数据与乱码容错。
- 明暗外观与主题颜色分离；支持预设、自定义强调色、Monet 壁纸或自定义种子；主页/刷歌/我的/设置中部横滑；网络用量查询；刷歌模糊强度；共享按钮多行布局。仅删除蓝牙歌词描述中的指定短语，启用确认仍保留。
- 本次源码修改未完成 Android 编译、运行和真实平台联调。详见 [九项定向优化验收及构建记录](NINE_TARGETED_FIXES.zh-CN.md)。

Git 提交描述：`fix: 优化平台扫码验证、下载歌词与本地编码，新增主题配色、滑动切页、网络流量统计和刷歌模糊调节`



## 3.4 本轮专项修复（ChatGPT 辅助开发）

保留上传工程的 `versionName=3.4`、`versionCode=7`、`com.apple.android.music`、`minSdk=33`、
Release R8 Full 与原签名配置。仅修改本轮需求涉及的文件，使用原有 Glasmio 与 COUI 组件。

- 登录：QQ、微信、QQ 音乐 App 独立扫码通道；汽水区分服务端拒绝、网络超时、限流、过期和安全验证，保留服务端确认及本机加密保存要求。Coda 的官方设备会话初始化与 WebKit 安全验证 SDK 未完整移植；三种 QQ 渠道以及汽水真实登录尚未联调。
- UI：COUI 弹窗使用真实缩放后的窗口宽度与公共自定义内容槽位，公告确认移至按钮栏；限制横屏迷你播放器高度；Glasmio 搜索入口顶部对齐并留出边距，弹窗宽度随窗口变化。
- 播放：Media3 过滤 HTML/JSON 错误响应，QQ CDN 使用限定域名的 Referer；沿用现有解码器回退与标准音质优先的有限恢复逻辑。无授权流、加密文件或平台不提供的格式不会被强制解锁或解密。
- 睡眠定时：15/30/45/60/90 分钟，进程内单调时钟与后台播放器进度检查，到时停止读取并取消待播放任务。
- 下载：我的收藏与歌单多选、已加载项全选、批量入队；按歌曲记录状态，进度每两秒合并保存，重启恢复记录并将中断任务标记为可手动重试（不承诺断点续传）。
- 本次 Gradle 构建在 Wrapper 下载时因 DNS 不可用而失败，未进入 Kotlin 编译；无 APK、无真机/模拟器测试结果。详细验收项目见 [本轮专项修复验收记录](3.4_TARGETED_FIX_REPORT.zh-CN.md)。

Git 提交描述：`fix: 优化扫码登录与双主题布局，修复在线音源响应处理并新增睡眠定时和持久化批量下载`



## 3.5 功能优化（ChatGPT 辅助开发）

版本 `3.5` / versionCode `8`；包名 `com.apple.android.music`、最低 Android 13、现有 Glasmio/COUI 双主题、Release R8 Full 配置及签名方案沿用。

- 奶龙官方 `www.nailong.link` HTTPS 请求经 `Proxy.NO_PROXY` 直连，系统 HTTP 代理不再拦截公告、更新、云端音源清单、统计与目录请求。Android VPNService 的设备级路由仍由系统控制。
- ColorOS 的 COUI 弹窗重新使用官方自定义内容槽位，给正文统一内边距和段间距。竖屏/横屏及各 OEM 的实际居中效果仍需真机复核。
- 播放器在元数据表明原曲更长时，将约 29–30 秒或 43–46 秒的实际流识别为试听，最多尝试三个其他平台；无可用长版本时继续播放原试听。
- 底部与横屏导航在“首页”和“我的”之间新增“刷歌”。可读取网易云每日推荐（启用账号时使用账号会话，否则使用公开新歌接口）、已保存/本地歌单、受支持平台的歌单；封面提供沉浸模糊和封面卡片两种排版。
- 播放页歌手名打开站内作品页，按平台搜索歌曲并显示专辑概览与分页结果。
- “设置 → 账号设置”可在各平台官方网页登录并读取 Cookie。凭据独立使用 Android Keystore AES-GCM 加密，应用关闭云备份；目前只有启用的网易云会话接入每日推荐，其他平台凭据尚未接入各自的账号业务 API。
- 汽水登录页只检查已知会话字段并本机加密保存。按上传的逆向报告，汽水账号播放/歌单业务接口需要服务端认可的 `X-Helios` / `X-Medusa` 签名；本版本没有官方 Android 签名器，因此不伪造签名、不声称账号验证通过，也不提供汽水账号推荐或解锁音质。

源码接线检查、构建结果、未完成的真机验收与限制见 [3.5_TEST_REPORT.md](3.5_TEST_REPORT.md)。

Git 提交描述：`feat: 升级奶龙音乐至 3.5，新增刷歌与歌手页并优化代理、试听回退和账号会话管理`


## 3.4 功能优化（ChatGPT 辅助开发）

基线：本轮上传的 `NailongMusic-3.3-Release签名兼容版-完整源码.zip`。应用标识 `com.apple.android.music`、最低 Android 13（API 33）不变；版本 `3.4` / versionCode `7`。原 Release R8 Full 默认优化及 Debug 证书复用、V1/V2/V3 签名配置不变。

### 本轮变更

1. 版本检查地址改为 `https://www.nailong.link/nlmusic/banbenhao.md`。
2. 更新版本号；删除独立歌单页的路由、状态、加载逻辑、展示参数、底部及横屏导航入口。首页推荐、排行榜、歌单搜索和歌单详情、我的歌单、收藏与导入保留。
3. 横屏两套主题保留固定搜索入口；主导航区域在极短高度时可滚动，避免挤占搜索位置。
4. 完整歌词齿轮设置新增“歌词模糊虚化设置 → 未播放歌词虚化”，默认“滑动时不虚化”；另可选择“持续虚化”。浏览期间清除非当前行的 RenderEffect 模糊，返回当前歌词后恢复；保存时持久化，保留原有时间轴、逐字动画与光晕。
5. 有自定义音源时显示“音源运行逻辑”。默认云端优先，可切换仅用户自定义源或自定义源优先；在每个候选音质内严格按组顺序尝试，健康提示仅调整组内顺序。每组最多尝试 12 条且有时间预算，避免主组超时占满全部时限。删除所有自定义源后恢复原平台直连。自定义源存在时不使用来源无法确认的旧在线 URL/旧音源索引缓存结果绕过优先级（云端清单缓存本身仍保留）；本地 SAF 文件不受影响。切换配置取消尚未完成的在线解析并清理预加载，不强制中止已播放音频。下载在有自定义源时按组解析所请求音质，没有自定义源仍保留 3.3 的单源下载；仍保留同歌曲、同平台、合法授权及下载失败/降档保护。新的源优先级生效后，需真实音源服务联调验证实际成功率。
6. 未保存过的热门搜索偏好默认为关闭；已保存的开关值继续保留。新增默认搜索范围，默认搜索页所选平台；用户可在搜索页临时切换范围，重新进入时使用已保存默认值。
7. 原来状态通知会被新状态替换，现使用独立事件队列。每条正常展示 3.5 秒，允许手动关闭；完整播放器展开期间暂停展示并保留待显示消息。无界面时播放器事件缓冲上限 64 条，异常高频事件可淘汰尚未展示的最旧记录。
8. “我的歌单”“试听列表”“我的收藏”默认收起，可独立展开与收起，标题和数量仍可见。
9. 在本地歌单编辑模式选择已授权的本地文件歌曲后，可批量“添加到试听列表”。仍沿用 3.3 的试听列表最多 100 首限制，按原曲目身份去重，一次保存；超过 100 首需分批整理，旧试听记录按既有容量限制淘汰，不改变原文件或歌单。

### 参考源码与实现边界

- LX Music Mobile：上传的 `src/core/apiSource.ts` 自定义音源生命周期、回退模式与原有 LX JS 桥接。
- Pride-lee：`src/core/apiSource.ts`、`src/core/music/downloadInfo.ts`，保留其音质和下载行为的现有移植。
- CurrentMusicX：`core/media/AudioSourceResolver.kt`、`data/settings/AppleMusicLyricsOptions.kt`、`feature/library/LocalFolderScanner.kt`，参考其音源、歌词展示与 SAF 本地文件机制。
- Glasmio：`glasmio-preference/.../PreferenceDialogs.kt`、项目内既有 Glasmio 组件；保留原有玻璃材质及主题。
- COUI 17：`coui-ui/.../basic/NavigationRail.kt`，复用 COUI 自身搜索图标按钮和可滚动导航区；所有新增 UI 使用项目已有双主题 AppButton/AppAlertDialog/AppListRow/AppSegmentedControl 等适配组件。

### 构建与验收

本环境实际执行过 `bash gradlew :app:assembleRelease :app:testDebugUnitTest --console=plain --no-daemon`，Gradle 9.6.0 下载发生 `UnknownHostException: services.gradle.org`，且没有 Android SDK、adb 或独立 Kotlin 编译器。因此本包**未完成 Android 编译、R8 实际执行、APK 签名验证与真机测试**，不是已验证可发布安装包。已执行的离线测试与未验证事项见 `3.4_TEST_REPORT.md`。

在原来用于签名 3.3 的电脑，使用 JDK 21、项目要求的 Android SDK API 37.1，执行：

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:assembleRelease --console=plain
```

输出目标为 `app/build/outputs/apk/release/app-release.apk`。原签名配置复用当前电脑的 Debug keystore，不同电脑自动生成的 Debug 证书通常不同。必须使用与已安装 3.3 APK 相同的证书才能覆盖升级；请勿删除或更换原 keystore，也不要为了覆盖安装而卸载旧版。上传的 LX 参考项目 debug.keystore 不是本应用已验证的签名密钥。

Git 提交描述：`feat: 升级奶龙音乐至 3.4，优化横屏搜索、歌词虚化、音源优先级、状态通知及本地试听管理`

---


## 3.3 歌词显示与下载音质专项优化（ChatGPT 辅助开发）

基线为本轮上传的 `NailongMusic-3.3-Release自动签名-完整源码.zip`。仅修改本轮需求直接相关的应用源码、测试和本 README；不改变版本 3.3 / versionCode 6、应用包名 `com.apple.android.music`、最低 Android 13、音源接口协议、播放器引擎、数据结构的历史字段、权限、Gradle 依赖或发布配置。保留上轮滑动时持续展示双主题材质的修复。

### 变更说明

1. “设置 → 数据与软件 → 关于软件 → 软件信息 → 开发者”恢复为 `酷安@nailongooo`。
2. 播放页的完整歌词面板在收藏之后增加齿轮设置入口，横竖屏均接入。字号可通过滑块或整数输入设置为 1–200 sp，默认 30 sp；支持已播放、未播放的独立 RGB 色、跟随主题、恢复默认。保存后即时应用并持久化，取消不改变原设置。完整歌词、翻译和罗马音字号同比例调整；不修改封面页短歌词预览或桌面歌词原有字号。过去的歌词与当前已唱文字使用已播放色，未唱文字与未来歌词使用未播放色，原有模糊、光晕、逐字渐变、运动节流、媒体时间轴保留。非当前行仍保留原有景深透明度。
3. 桌面歌词使用已解析的 `LyricLine.translation`，当前原文下显示同一时间戳对应的翻译，独立于播放页翻译开关；没有翻译则沿用原显示。单行模式代表一组原文及其翻译；翻译用 75% 字号，优先于下一句。复用 Android TextView / StaticLayout 换行测量，按窗口宽度、高度、方向及原有行数限制安排内容；空间过小时允许省略，正常设置下优先预留原文和翻译。逐字着色严格限定于原文有效范围，避免把翻译当成歌词单词。继续使用原有 TYPE_APPLICATION_OVERLAY、悬浮窗授权、锁定及点击穿透机制，无新增权限。
4. “下载设置 → 自动降低下载音质”新增持久化开关，默认开启，原默认下载音质及其他配置不变。按已选档位开始，最多尝试七档：master → atmos_plus → atmos → flac24bit → flac → 320k → 128k。选 FLAC 时只尝试 flac → 320k → 128k，关闭开关时只尝试所选档位。顺序沿用原项目七档定义，不保证各平台的臻品、母带等营销档位具有可直接比较的实际码率。固定同一下载任务的已配置音源、平台和歌曲，不自动跨音源、跨平台、跳过合法授权或破解保护。地址解析失败、音频连接/响应/内容校验失败可继续下一档；取消、本地 IO、磁盘空间不足、保存失败及 HTTP 429 停止降档。失败临时文件仍清理，成功后以实际成功的请求档位显示任务状态、应用命名模板和提示，不改变用户保存的默认音质。额外检查 ID3 前缀之后的实际 FLAC/AAC 容器头，避免误将普通 MP3 视为高阶音频；原有完整歌曲/码率校验和 MediaStore 原子发布继续保留。源端标注的 Hi-Res 位深、Atmos/母带真实性仍受实际媒体和设备解码能力限制。

### 参考依据

- 压缩包内 LX Music Mobile `reference/lx-music-mobile/src/core/music/utils.ts` 的 `TRY_QUALITYS_LIST` / `getPlayQuality`、`src/core/lyric.ts` / `src/core/desktopLyric.ts` 的原文与翻译同步传递、`src/screens/PlayDetail/components/SettingPopup/settings/SettingLyricProgress.tsx` 的播放器设置方式。
- 已核对 Pride-lee 公开源码 `src/utils/download.ts` 的七档定义、Hi-Res 别名和命名逻辑，以及 `src/core/music/utils.ts` 的降档选择思路。链接：https://github.com/Pride-lee/lx-music-mobile
- 复用基线现有 CurrentMusicX 风格逐字歌词渲染、Glasmio 模块、COUI 17 组件及已有的双主题颜色选择器/弹窗/滑块。CurrentMusicX 公开仓库可访问，但其本轮指定 ZIP 快照未上传且未取得其完整上游文件；其余单独参考 ZIP 也未重新上传。本次是基于现有代码的定向兼容实现，不声称逐文件复刻所有上游快照。

### 实际验证（本轮）

共选取 13 个 Python/Node 离线检查脚本，9 个通过，4 个原版已有失败，无新增失败。新增专项脚本 `tests/check_33_lyrics_download_fallback.py` 的 17 个静态接线检查全部通过。已新增实际 Kotlin JUnit 用例覆盖所有降档序列、成功即停止、禁止重复、开关关闭、取消/本地失败不降档、ID3 偏移和字号/颜色归一化；这些 JUnit 用例尚未运行。

- `check_page_loading.py`：通过
- `check_lyric_display_integration.py`：通过
- `check_32_library_high_refresh.py`：通过
- `check_coloros_chrome_geometry.py`：原版同样失败
- `check_dual_ui_search_and_service.py`：通过
- `check_startup_safety_source.py`：原版同样失败
- `check_player_settings_regressions.py`：通过
- `check_android_icu_download_startup.py`：通过
- `check_download_ui_31.py`：原版同样失败
- `check_lx_playback_pipeline.py`：原版同样失败
- `check_33_lyrics_download_fallback.py`：通过
- `check_user_api_bridge.js`：通过
- `check_qrc_decoder.js`：通过

实际尝试 `bash gradlew :app:assembleRelease :app:testDebugUnitTest --console=plain --no-daemon`，在 Gradle 9.6.0 下载阶段遇到 `UnknownHostException: services.gradle.org`；本环境也无 Android SDK、adb、Kotlin 编译器。未完成 Android/Kotlin 编译、R8 实际执行、APK 生成、签名验证、真机渲染或在线下载验证。上述离线接线检查不能替代设备验收。不修改原版无关测试失败。

### 本机构建和验收

Windows Android Studio 终端：

```powershell
.\gradlew.bat :app:assembleRelease
```

可选单元测试：`.\gradlew.bat :app:testDebugUnitTest`。保留原 `signingConfig = signingConfigs.getByName("debug")`，正常生成 `app/build/outputs/apk/release/app-release.apk`；原 `isMinifyEnabled = true` 与 R8 Full 默认模式不变。须使用和旧包相同的本地签名证书才能覆盖安装；保留原 keystore。Debug 证书仅用于兼容用户原有打包方式，并非推荐的长期正式发布密钥。

真机重点检查：Glasmio、ColorOS 双主题及横竖屏，字号 1/30/200 与两种不同颜色、取消/保存/重启、逐字与普通歌词、长行及双向文字；桌面歌词有翻译/无翻译、单行/多行、大字号、锁定和系统悬浮窗授权；授权测试音源依次模拟 FLAC 不可用/高品成功、全部失败、关闭降档、取消、断网、磁盘不足、HTTP 429、错误容器与试听片段。各 OEM 的悬浮窗策略、字体缩放、系统资源限制和实际帧率仍须在 Android 13+ 真机验证。

Git 提交描述：`feat: 优化播放页歌词自定义与桌面翻译，新增下载音质自动降档并恢复开发者署名`


## 3.3 Release 自动签名补充（ChatGPT 辅助开发）

本次仅在 `app/build.gradle.kts` 的 Release 配置中增加 `signingConfig = signingConfigs.getByName("debug")`，复用当前电脑的 Debug 签名配置。保留原有 R8 Full、代码优化、版本 3.3 / versionCode 6、包名、最低 Android 13 和所有业务/UI 源码。不额外启用资源裁剪或 ABI 拆包。

Windows Android Studio 终端：

```powershell
.\gradlew.bat :app:signingReport
.\gradlew.bat :app:assembleRelease
```

确认 Debug 和 Release 的签名指纹一致。可选的单元测试命令为 `.\gradlew.bat :app:testDebugUnitTest`；本项目的 `testReleaseUnitTest` 不存在，不应与构建命令一起执行。

也可在 Build Variants 中选择 app 的 `release`，再使用 Build → Generate App Bundles or APKs → Generate APKs。正常输出为 `app/build/outputs/apk/release/app-release.apk`。实际路径以本机构建输出为准。

仅当之前安装的 APK 使用相同证书，且版本兼容时，才能覆盖安装并保留数据。请保留原 Debug keystore，不要把签名私钥提交 Git。不同电脑和 CI 的默认 Debug keystore 可能不同；不要把 CI 自动签名的 APK 当作原证书的升级包。Debug 证书不适合作为长期正式公开发行签名。此次按用户原有 Generate APKs 打包方式兼容处理，未更改 CI 工作流或签名密钥，也未验证用户电脑原有 APK 的证书。

已核对签名配置、R8 优化配置及 ZIP 内容差异；未在当前环境完成 Android 编译、APK 签名验证或真机安装。

Git 提交描述：`build: 为 3.3 Release 复用 Debug 签名并保留 R8 Full 优化`

## 3.3 材质持续展示与版本更新（ChatGPT 辅助开发）

- 保留 Glasmio 与 COUI 原设计、原主题/模糊开关及 GPU 启动兼容保护。滚动、惯性滑动和底栏收缩时，前台可见主页面的模糊、液态玻璃、折射及共享背景采样不再受普通动画的 220ms 空闲节流限制；普通跑马灯、唱片动画、网络请求调度及隐藏页面保护继续沿用原逻辑。
- 全屏歌词的手势浏览保留原逐字运动节流与浏览/回到播放位置逻辑，模糊、光晕、透明度不再因滚动关闭。系统动画关闭及原有主题安全限制仍有效。
- 关于软件的开发者信息改为 `酷安@nailongooo、@刷过锅没有碗`。只改指定的开发者信息行，不改免责声明文字。更新检测地址改为 `https://www.nailong.link/nlmusic/aaabanbenhao.md`。
- 版本 `3.3` / `versionCode=6`，运行时版本显示和上报回退统一使用 `BuildConfig.VERSION_NAME`；保留包名 `com.apple.android.music`、最低 Android 13（API 33）、目标 SDK 和原有发布配置。
- 原工程包含 LX Music Mobile 参考目录及 Glasmio 模块；本次沿用这些现有实现及 COUI 依赖，不引入新 UI 库，不改音乐接口、播放器引擎、用户数据库或权限。未收到单独的 CurrentMusicX/Pride/Glasmio/COUI ZIP，不能声称已完整复刻其指定快照。
- 现有 AGP 9.4.1 的 Release 已开启 `isMinifyEnabled = true` 并使用 `proguard-android-optimize.txt`，R8 Full 为默认模式，未设置关闭项；不改依赖版本或签名配置。官方说明：https://developer.android.com/topic/performance/app-optimization/full-mode

### 本次实际检查

- `check_page_loading.py`：通过
- `check_lyric_display_integration.py`：通过
- `check_32_library_high_refresh.py`：通过
- `check_coloros_chrome_geometry.py`：失败（原版同样失败）
- `check_dual_ui_search_and_service.py`：通过
- `check_startup_safety_source.py`：失败（原版同样失败）
- `check_player_settings_regressions.py`：通过
- `check_user_api_bridge.js`：通过
- `check_qrc_decoder.js`：通过
- `check_android_icu_download_startup.py`：通过

以上为离线脚本检查，并非 Android 编译、真机运行或帧率实测。实际执行 `bash gradlew :app:assembleRelease :app:testReleaseUnitTest --console=plain --no-daemon`，Gradle 9.6.0 下载报 `UnknownHostException: services.gradle.org`，环境缺少 Android SDK / adb，未产出 APK，未运行 Gradle/JVM Kotlin 单元测试。使用原发布签名构建 Release 后才能覆盖安装 3.2。请在正式发布时同步远端版本文件为 3.3，并核对下载链接。

真机验收：分别在 Glasmio 与 ColorOS 主题开启模糊，在首页、歌单、我的、设置、搜索与全屏歌词连续拖动/惯性滑动；确认材质持续、开关仍有效、前后台及进入/退出播放器正常；用 Android 13 和更新系统、不同厂商与低端 GPU 设备检查兼容回退和实际帧率。持续实时材质可能增加 GPU 负载，尚无实测 FPS 或全品牌兼容结论。

Git 提交描述：`fix: 发布奶龙音乐 3.3，保留滑动时双主题材质效果，更新开发者及版本检测地址`


## 3.2 歌单缓存与全局高刷修复（ChatGPT 辅助开发）

- 参考 LX Music Mobile 和 Pride 分支的歌单、排行榜及资源分离逻辑，并沿用 CurrentMusicX 的同键请求合并方式。歌单目录、排行榜和歌曲详情使用现有磁盘资料缓存。已缓存的页面先显示，在线目录可在后台更新，歌曲详情可用工具栏刷新。刷新失败时保留上次保存的歌曲，分页失败时可重试原页。
- 导入歌单时保存已经验证的首屏，优先缓存“我的”歌单封面。本地新建和导入的歌单在数据库事务提交后立即准备内存快照。滚动接近列表末尾时提前请求下一页。浏览、导入和资料预取只保存封面与曲目信息，音频继续由播放流程管理。
- 参考 CurrentMusicX 的同分辨率显示模式、前台窗口生命周期和 Android 15+ View / Compose 帧率请求。设置分别报告屏幕当前 Hz 和应用请求 Hz。COUI 保留原渐进模糊，复用页面绘制图层，并把顶部模糊透明度更新移到绘制阶段。Glasmio 继续使用原共享背景与弹窗材质。
- 应用名为“奶龙音乐”，包名为 `com.apple.android.music`，最低系统为 Android 13。屏幕 Hz 由系统报告。滑动或动画的实际渲染帧率需要在真机测量。

### 本次验证

- 使用 JDK 21、Android SDK 37 和 Gradle 9.6.0 完成 `:app:assembleDebug` 与 `:app:testDebugUnitTest`，全部 42 项 Gradle 单元测试通过。
- 使用离线测试数据验证了并发请求合并、缓存再读、断网回退、导入复用首屏，以及刷新成功或失败时的分页一致性。
- 真机 FPS 和各平台在线接口表现尚待设备验证。解压后可使用 Android Studio 打开 `NailongMusic-3.2`，用 Android 13 或更高版本的设备安装调试版。查看窗口渲染耗时可用 `adb shell dumpsys gfxinfo com.apple.android.music framestats`。

Git 提交描述：`perf(android): 缓存歌单资料并优化全局刷新率与模糊渲染`

## 3.2 音乐库、本地音源、歌单与高刷专项优化（ChatGPT 辅助开发）

本次基于上传的 `NailongMusic-3.2-Optimized.zip`，延续 Android 13+、包名 `com.apple.android.music`、versionName 3.2 和 versionCode 5，所有新增界面仍使用 Glasmio 与 COUI。

| 功能 | 实现依据与行为 |
| --- | --- |
| 本地音乐 | 参考 CurrentMusicX 的 `LocalFolderScanner.kt` 与 `LocalMusicScreen.kt`，使用 Android SAF 文件夹授权，递归读取音频标签及内容 URI，批量合并到“我的 → 本地音乐”歌单。同一 URI 不重复导入，不申请全盘存储权限；本地歌单沿用已有 10000 首容量并在超限时明确提示。 |
| 全局高刷 | 延续 CurrentMusicX `RefreshRateControl.kt` 的同分辨率物理模式、生命周期监听和 Android 15+ View/Compose 帧率投票。补齐页面、播放器、Glasmio 弹窗及独立菜单、桌面歌词窗口。前台退出或悬浮歌词暂停时释放对应刷新率请求，不改系统全局设置。 |
| 模糊性能 | 按 Glasmio sample 的共享背景及 `layerBackdrop(reuseContent = true)` 实现复用实时采样；COUI 顶部与底部组件共享页面内容的背景，避免再录制带模糊顶部栏的完整 Scaffold。保留两套原有的材质与主题。 |
| 音乐库刷新 | “我的”右上角刷新需先确认。参考 LX/Pride 的独立音频、封面、歌词链路，最多同时检查四首，共享正在进行的音频探测；原音源有效就不换源，资料缺失时单独补齐。原有录音匹配规则和重复合并确认继续有效；只修改本地可编辑列表，在线歌单不直接修改平台数据。 |
| 本地 LX 音源 | “设置 → 数据与软件 → 音源与网络 → 自定义音源 → 用户自定义音源接口”可选择本地 `.js` 文件。参考 LX/Pride 的 UserApi v2、脚本头部信息和能力声明，读取/校验文件大小（1 MiB）、按 SHA-256 去重并复制到应用私有目录。运行时使用原有受限 WebView、超时及网络策略，不授予脚本额外文件权限。仅导入有权使用的可信音源；并非所有第三方脚本都实现相同协议。 |
| 完整歌单 | 修正 QQ 旧接口将 100 首误认为全量的边界、网易云截断 ID 快照的复用；详情页滚动至底部自动请求下一页，显示已取得与平台报告总数，重复/错误分页保留已有内容并提示重试。仍受平台接口权限、有效数据、重复条目和现有最大 100 页限制影响。 |
| 桌面歌词 | Glasmio ColorPicker / COUI ColorPicker 支持已播放与未播放独立 RGB 颜色，保留原预设与自动反色选项，删除未播放颜色的旧说明。颜色选择完成后才写入设置。 |
| 导入歌单提示 | 使用本次指定的完整中文文案。 |

### 本次实际验证与构建状态

- 通过 `python3 tests/check_32_library_high_refresh.py` 的 14 项新增静态接线检查，及 `tests/check_lyric_display_integration.py` 的 12 项既有检查。
- 通过两项 Node 行为测试：`node tests/check_user_api_bridge.js`（含 LX 脚本元数据与标准初始化）和 `node tests/check_qrc_decoder.js`（合成歌词样本）。
- 既有 COUI 几何、双主题与服务、播放链路、播放器设置、启动安全、Android ICU 等回归检查通过。历史版本相关的失败断言在原始压缩包中亦存在；本次保持项目版本及原有功能不变。
- 新增分页单元用例及 RGB 颜色策略用例。当前验收环境无法下载 Gradle 9.6.0（Network is unreachable），且无 Android SDK 和 Kotlin 编译器，故 **本次尚未完成 Android APK 编译、Gradle 单元测试执行和真机实际帧率测量**。不要将物理刷新率请求值当作实际渲染 FPS。

### 本次真机验收建议

1. 使用 JDK 21 与项目原有 Gradle/Android SDK 配置执行 `bash gradlew :app:assembleDebug :app:testDebugUnitTest`，Windows 执行 `.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest`。
2. 真机分别选择 60/90/120/144 Hz（以实际支持的档位为准），开启两套主题的模糊效果，滑动首页、歌单和“我的”，打开播放器、菜单、弹窗及桌面歌词。先运行 `adb shell dumpsys gfxinfo com.apple.android.music reset`，交互后执行 `adb shell dumpsys gfxinfo com.apple.android.music framestats`，对照 120 Hz 的 8.33 ms、144 Hz 的 6.94 ms 帧间隔分析渲染瓶颈。受系统省电、温控、OEM 刷新率管理和 GPU 能力限制，不承诺所有设备始终达到设置值。
3. 测试含子文件夹的音乐目录、重复扫描、重启后播放本地歌曲、撤销授权、不支持的文件格式。Android 13+ 的系统文件选择器可能限制存储根目录、Android/data 等目录，改选有权访问的音乐文件夹即可。
4. 用授权的 LX v2 测试脚本分别验证本地和 HTTPS 音源导入、重启、解析、删除及无效文件处理；用 100 首以上的公开歌单逐页核对数量。
5. 用相同录音的跨平台条目检查换源、资料补齐及取消/确认去重；验证两类桌面歌词颜色切换后仍能正确保存。

Git 提交描述：`feat: 优化全局高刷与模糊渲染，完善音乐库并发检测、本地导入、歌单分页及桌面歌词配色`

## 3.2 逐字歌词、全局刷新率与音乐库刷新（ChatGPT 辅助开发）

奶龙音乐的代码由 ChatGPT 辅助生成和维护。包名为 `com.apple.android.music`，最低支持 Android 13（API 33）。

- **逐字歌词**参考 CurrentMusicX 的 `AppleMusicWordMotion`、`AppleMusicWordInk` 和 `AppleMusicLyricsRail`。播放页按 Media3 位置随显示帧推进渐变，支持分词间隙、重叠时间戳、换行和双向文字。逐字抬升与长音强调由歌曲时间决定，暂停与跳播会重新对齐。仅手势拖动和随后的惯性滚动清除模糊，滚动结束即恢复。随播放自动滚动时保留模糊。
- **全局刷新率**参考 CurrentMusicX 的 `RefreshRateControl` 和 `RefreshRateSlider`。在“设置 → 显示与兼容性 → 刷新率”中可选当前分辨率支持的档位，默认请求当前分辨率可用的最高档。应用在前台窗口及独立弹窗请求对应的物理显示模式，Android 15 及以上同时设置 Compose 与原生视图的帧率提示。界面分别显示屏幕当前刷新率、请求值与支持档位。渲染帧率需另外测量，实际刷新率由硬件和 Android 的省电、温控与厂商策略决定。
- **刷新音乐库**在“我的”页面右上角点“刷新”。应用检查收藏、试听、本地歌单和已导入的在线歌单，并按照 LX Music Mobile 与 Pride 版本分开处理播放地址、封面和歌词。只有原音源不可用时才匹配其他平台的音频。可用音源缺少封面或歌词时继续使用原音源，并从匹配歌曲补齐资料。在线检查依赖可访问的目录、媒体地址及现有音源配置，列表较长时可以停止检查。缺少可核对的歌手或时长信息时，保留原条目。
- **确认合并**跨平台录音按歌名、歌手、时长和版本标签核对。优先推荐经检查通过的原平台音频，再按音质、封面和逐字歌词排序。选择“确认合并”后，收藏、试听和本地歌单各保留一个匹配来源，并保留歌曲所属列表。选择“全部保留”时只应用检查和补齐结果。在线歌单内容由原平台管理，刷新后的音源和资料可在奶龙音乐中使用。

新增界面复用现有的 Glasmio 与 COUI 组件。

### 本次验证

- 已完成 Debug APK 构建，Gradle 运行的 41 项单元测试全部通过，其中 5 项覆盖音源响应识别、最佳来源选择、版本区别和未验证歌曲的保留逻辑。
- 离线验证覆盖 39 项歌词解析断言、29 项显示策略断言、逐字动画曲线和 12 项歌词与刷新率接线检查。旧版 `check_coloros_style.py` 的两项历史断言在原始项目中同样失败。
- 跨品牌真机的实际高刷、长时间渲染表现和线上平台的音源可用性需使用对应设备和音源验证。

### 本地构建及验收

1. 解压完整项目，在 Android Studio 打开包含 `settings.gradle.kts` 的 `NailongMusic-3.2` 目录。准备 JDK 21、Android SDK 37.0、Build-Tools 36.0.0、NDK `27.1.12297006` 和 CMake `3.22.1`。
2. macOS/Linux 运行 `bash gradlew :app:assembleDebug :app:testDebugUnitTest`。Windows PowerShell 运行 `.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest`。调试 APK 输出到 `app/build/outputs/apk/debug/app-debug.apk`。
3. 在高刷真机打开逐字歌词播放页，分别检查自动跟词、手势拖动、惯性结束、暂停和向后跳播。在设置页记录屏幕报告刷新率，用 `adb shell dumpsys gfxinfo com.apple.android.music framestats` 另测应用渲染。切换两套主题，分别检查主页面、全屏播放器和弹窗。用同一录音的不同平台条目进入“我的”，分别试验“全部保留”和“确认合并”。

Git 提交描述：`feat: 优化逐字歌词与全局高刷，新增音乐库换源、资料补齐和重复确认`

## 3.2 歌词与刷新率专项优化（ChatGPT 辅助开发）

以 `NailongMusic-3.2-Playlist-UI-Fix.zip` 为基准，保留奶龙音乐名称、包名、Android 13 最低要求、3.2 版本和 versionCode 5。手动滑动和浏览歌词时即时取消行模糊与发光；新增跟随设备最高可用刷新率的全局设置及手动档位；桌面歌词新增独立未播放颜色，应用内低频背景取色，跨应用时按系统明暗模式和反差阴影降级，不新增屏幕捕获权限。详见 [3.2_LYRICS_REFRESH_RATE_FIX_REPORT.md](3.2_LYRICS_REFRESH_RATE_FIX_REPORT.md)。离线逻辑及语法检查通过，完整 Android APK 编译与真机验证未完成。

Git 提交描述：`feat: 优化歌词滑动清晰度，新增全局刷新率设置和桌面歌词自动对比色`

## 3.2 歌单导入与双主题 UI 专项修复（ChatGPT 辅助开发）

基于 `NailongMusic-3.2.zip` 定向修复，保留包名、Android 13 最低要求、versionName 3.2、versionCode 5 及原有功能。补全酷狗 GCID 签名转换、混合分享链及五平台导入兼容性，优化 Glasmio 图标语义、COUI 设置分割线与导入入口，修正下载说明。详见 [3.2_PLAYLIST_UI_HOTFIX_REPORT.md](3.2_PLAYLIST_UI_HOTFIX_REPORT.md)。离线核心 Kotlin 测试通过；完整 Android 构建及联网、真机验收尚未完成。

Git 提交描述：`fix: 完善五平台歌单导入兼容性，修复酷狗GCID解析并优化双主题图标和设置分割线`

## 3.2 版本更新（ChatGPT 辅助开发）

基于 `NailongMusic-3.1-Startup-ICU-Fix.zip` 定向修改。应用名称、包名 `com.apple.android.music` 和 Android 13（API 33）最低要求保留；版本 3.2（versionCode 5）。继续使用原项目 Glasmio 与 COUI 双主题，参考上传的 LX Music Mobile 两个版本及 CurrentMusicX。

本版包含可选第三方网络防护、公告固定高度与顶部确认、系统点按触感、有限试听换源、默认 90% 缩放、试听转收藏、歌单和榜单独立布局设置、交互稳定后延迟加载、更新地址和非 `.apk` 下载直链支持。详见 [3.2_TEST_REPORT.md](3.2_TEST_REPORT.md) 的离线检查结果、变更范围、设计边界与真机验收步骤。本版尚未完成 Android 构建/真机测试。

Git 提交描述：`feat: 发布奶龙音乐 3.2，优化音源防护、试听回退、双主题布局、公告与启动性能`

## 3.1 专项修复：双主题界面、搜索、隐私政策和逐字歌词（ChatGPT 辅助开发）

本次以用户提供的 `NailongMusic-3.1.zip` 为基线；软件代码由 ChatGPT 辅助生成及维护。保留应用名称、包名、最低系统版本、版本号及原有服务配置。参照上传的 COUI、Glasmio、CurrentMusicX 与 LX Music Mobile 源码，修复搜索页底栏、COUI 搜索材质与深色顶部渐变、状态提示、隐私政策显示时机、长文字及歌词逐字时间轴。

本次新增的逐字时间轴为 CurrentMusicX 连续渐变高亮思路的兼容适配，并非其完整字形网格/光效渲染器的移植。离线测试通过，Android 构建因 Gradle 下载 DNS 失败而未完成，不能据此宣称真机效果完全一致。改动清单、测试范围及设备验收步骤见 [本次专项修复报告](docs/3.1-ui-lyrics-fix.md)。

Git 提交描述：`fix: 修复双主题搜索底栏、COUI模糊与长文本展示，优化隐私阅读门槛及逐字歌词动画`

## 3.1 搜索交互、缓存与统计优化（ChatGPT 辅助开发）

基于用户上传的 `NailongMusic-3.0-Technical-Upgrade.zip` 修改，保留包名 `com.apple.android.music`、最低 Android 13（API 33），版本 3.1（versionCode 4）。参考用户提供的 LX Music Mobile、CurrentMusicX、Glasmio 和 COUI 源码，沿用原工程的主题、播放、搜索、存储与服务结构。

- 搜索页面保留迷你播放器，默认全平台搜索，移除搜索联想；沿用 Glasmio 搜索同元素过渡和 COUI 原生浮动材质、工具栏搜索组件，区分深浅色顶部渐变。
- 持久化已访问歌单和榜单详情、已缓冲的音乐及资源索引；按曲目、资源类型和平台选择清理内容，默认不选中。
- 更新检测地址为 `https://www.nailong.link/nlmusic/aaabanbenhao.md`；开发者显示为 `酷安@nailongooo`。
- 页面统计在后台继续累计切换前的页面时长，恢复或切换页面时按原页面结算；不绕过 Android 后台限制。本次将上报地址固定为 `https://www.nailong.link/nlmusic/nailong-analytics/public/api.php?action=ingest`，保留原有活动统计开关；关闭时不发送上报。

完整改动范围、测试结果和真实设备验收步骤见 [3.1_TEST_REPORT.md](3.1_TEST_REPORT.md)。离线源码回归检查通过；当前环境缺少 Android SDK，Gradle Wrapper 下载因 DNS 解析失败，尚未完成 APK 编译、运行和真机视觉验收。两套 UI 模块均保留在工程中，按主题选择运行时 UI 分支，并非删除非当前主题的所有二进制资源。

Git 提交描述：`feat: 发布奶龙音乐 3.1，优化双主题搜索交互、精细缓存管理与后台页面统计`

## 3.0 技术补充升级（ChatGPT 辅助开发）

本次在五平台歌单域名兼容版基础上，接入歌单分型与大型歌单补全、可重试分页、聚合搜索及联想、有限换源与请求取消、队列身份和进度持久化、本地 SQLite 歌单及 v4 备份。继续使用 Glasmio / COUI 双主题，保留原版本及更新配置。

详细的 21 项审计覆盖、其他功能差距、源码实现边界、测试结果与设备验收步骤见 [TECHNICAL_UPGRADE_REPORT.md](TECHNICAL_UPGRADE_REPORT.md)。QuickJS、Room 全库迁移、局域网同步、完整音频缓存身份和脚本签名等尚未完成。离线检查与独立 Kotlin 核心检查已通过；完整 Android 构建因 Gradle 下载 DNS 失败未完成。

## 3.0 五平台歌单域名通配兼容修复（ChatGPT 辅助开发）

基线：`NailongMusic-3.0-QQ-Playlist-Import-Fix.zip`。实际复核 LX Music Mobile 的 `src/utils/musicSdk/tx|wy|kg|kw|mg/songList.js`。

- 歌单导入统一按官方域名家族判断：`y.qq.com`、`music.163.com`、`kugou.com`、`kuwo.cn`、`migu.cn`，接受根域名与任意层级合法子域名（严格匹配域名本身或 `"." + domain` 后缀，不接受简单字符串后缀造成的仿冒域名）。网易云限定音乐业务域名，不开放整个 `163.com`；咪咕依据 LX 的 `h5.nf.migu.cn`、`c.migu.cn` 分享地址使用 `migu.cn`。
- 直链识别与每一次重定向使用同一域名规则。保留 HTTPS、无 URL 认证信息、默认或 443 端口、链接长度和最多四次跳转限制。`url.cn` 与 `163cn.tv` 只作为原有短链跳转入口，不能直接冒充歌单 ID。拒绝重定向到未许可域名，并在校验实际 Location URI 后才提取 ID。
- 保留 QQ `8165011414`、`8956954060` 等新版分享兼容，以及原有歌单 ID 规则；新增 LX 明确记载的咪咕 `/playlist/index.html?id=...` 形式。域名识别通过不代表任何 URL 都是可导入的歌单：仍要识别 ID 并经原有公开歌单详情接口验证，未实现的路径、私密或被删除的歌单可能无法导入。
- 只修改 `PlaylistLinks.kt`、`PlaylistLinksTest.kt`、`tests/check_qq_android_share_links.py` 和本 README。保留 3.0 版本号/包名/最低 Android 13/更新地址，所有 UI、播放、音源、歌单详情接口和保存业务代码保持不变。
- 实测 JDK URI/正则离线样本共 72 项全部通过，包含五平台根域、模拟新子域、多层子域、仿冒域名拒绝、短链跳转校验及上一版 23 项测试。全工程 19 个 Python/Node 离线检查脚本全部通过。实际 Kotlin JUnit 用例已补充但未运行：当前缺少 Android SDK，Gradle wrapper 再次因 `UnknownHostException: services.gradle.org` 无法下载。未完成 APK 构建及在线歌单验证；模拟域名仅用于本地测试，不代表真实站点存在。

Git 提交描述：`fix: 统一五大音乐平台官方域名及子域名识别，兼容咪咕分享链接并强化重定向校验`

## 3.0 QQ 音乐歌单导入专项修复（ChatGPT 辅助开发）

本次基线为 `NailongMusic-3.0-ColorOS-Fluid-Search-Back.zip`，实际对照用户上传的 `lx-music-mobile-master (1).zip` 中 `src/utils/musicSdk/tx/songList.js` 的 `getListId`、`handleParseId`、`getListDetail`、`getListDetail2` 和 `filterListDetail`。

- 根因：QQ Android 新版分享链接 `https://i2.y.qq.com/n3/other/pages/details/playlist.html?...&id=...` 的域名不在旧版解析和重定向白名单中，导致请求歌单详情之前直接返回链接解析失败。将 `i2.y.qq.com` 纳入共用精确域名白名单，沿用 LX 的路径/查询 ID 提取策略；长整型 ID 保持原有精确范围校验。能直接提取 ID 时不请求分享页。
- 支持带中文分享标题/括号、Markdown 链接及 `\\&`、`&amp;` 形式的分隔符；多个链接片段中选择首个可解析的官方链接。拒绝伪造域名、携带 URL 认证信息、非 HTTPS、非标准端口及不完整的 QQ 数字 ID。其他四平台的原有 ID 匹配规则保持不变。
- 已核对两个公开歌单详情入口的请求字段：LX 旧版 `fcg_ucc_getcdinfo_byids_cp.fcg`、新版 `music.srfDissInfo.aiDissInfo / uniform_get_Dissinfo`，以及现有的兼容回退、歌曲解析和验证后保存逻辑，均保留不动。若已成功提取 ID、但 QQ 平台未返回可用歌曲，将明确显示已识别的 ID 和读取失败原因，而非混淆为链接格式错误。
- 回归样本：用户反馈的 `8165011414`（appversion 21000008）及 `8956954060`（appversion 20090808），测试中的 `hosteuin` 使用占位符，避免将用户关联的分享账号参数提交 Git。
- 测试：新增 `tests/check_qq_android_share_links.py`，从 Kotlin 源码提取正式 URL/ID 正则、域名和数值上限，使用 JDK 的 `URI`/`Pattern` 实测 23 个离线样本；新增 `PlaylistLinksTest.kt` 中的实际 Kotlin 解析及 `resolve` 回归用例。全部 19 个 Python/Node 离线检查脚本通过。修正两处旧测试断言（导入入口已为 `PlaylistLinks.resolve`；3.0 的 COUI 默认值已为 true），不是修改应用业务或 UI。
- 构建/网络限制：再次尝试 Gradle 构建及 JUnit，wrapper 无法解析 `services.gradle.org`；当前环境无 Android SDK，亦无法解析 `c.y.qq.com` / `u.y.qq.com`。因此未完成实际 Kotlin/JUnit 编译、APK 和 QQ 在线歌单详情联调；本次确认的是链接解析层的根因及离线 JVM 样本，不承诺私密、已删除或服务端受限的歌单可导入。
- 未要求提高版本号，保留 `versionName=3.0`、`versionCode=3`、包名、最低 Android 13、更新检测地址与原 3.0 UI/返回层级/音源/播放器等配置。请用原签名重新构建并覆盖安装，测试两个公开分享链接。

Git 提交描述：`fix: 修复QQ音乐i2分享链接及转义参数解析，完善歌单导入回归测试与失败提示`

## 3.0 本次定向优化（ChatGPT 辅助开发）

以用户上传的 `NailongMusic-2.0-DualUI-Playlist-Analytics-BuildFix.zip` 为唯一应用修改基线，实际核对 `coui-coui17.zip` 与 `Glasmio-main.zip`。本轮不修改音源、播放器协议、统计后端、歌单导入实现或原有签名配置。LX Mobile 与 CurrentMusicX 本轮未重新上传完整源码，因此沿用基线已有的相关实现，不声称对这两个项目做了新的全量复刻。

- 应用名：奶龙音乐；包名 `com.apple.android.music`；最低 Android 13 / API 33；`versionName=3.0`，`versionCode=3`。
- 版本检测地址：`https://www.nailong.link/nlmusic/banbenhao.md`（原更新机制不变）。发布前须将服务器版本文件与 3.0 对齐，并使用原签名证书才能覆盖安装 2.0。
- ColorOS 流体：按 COUI 的 `FloatingNavigationBar.kt`、`FloatingAccessoryNavigationBar.kt` 和 `example/.../utils/PanelBlur.kt` 共用原生 25px 模糊规格、深浅色混合参数、回退色及采样层；搜索页也接入自身的独立 COUI 采样层，避免采样自身。使用 `TopAppBar.kt` 的 `glowScrollOffsetPx()` 和 `TopAppBarGlow.kt` 的原生暗色 0.4→0、亮色 1→0.7→0 渐进透明度；不开启 COUI 模糊时采用 COUI 原生不透明材质。iOS 分支沿用 Glasmio 原组件，不同时挂载两种 UI 的渲染宿主；双 UI 库仍需打入 APK 以支持切换。
- 模糊开关：默认开启；退出后重新打开（新 Activity 或进程重建）恢复开启，普通前后台切换和同进程配置重建保留本次关闭状态。稳定首屏后才允许使用着色器；写入崩溃保护标记失败时按 2、4、8、16、30 秒递增退避并继续重试，关闭开关、切换 UI、进入后台会取消该重试任务。异常退出后的下一次启动保持 COUI 不透明材质，再以 30、60、120、240 秒的跨启动退避自动尝试。设备不支持着色器或通用首屏安全保护尚未解除时保持兼容模式，不强行激活 GPU；无法承诺所有厂商驱动均可成功启用模糊。
- 搜索空白页：平台热搜左列、最近搜索右列；单独关闭任意板块时另一列占满宽度；空历史提示、清空历史、点击关键词、平台切换、查询结果分页均保留。沿用各自 UI 的组件，不引入第三套设计语言。
- 返回：优先交给输入法、弹窗、搜索及全屏播放器的既有返回处理；搜索打开的歌单详情回到原搜索上下文；法律文档回关于软件、详情回所属主页面、非首页根页回首页，首页才结束 Activity。播放服务的原有后台处理不变。

### 本次检查与验收边界

- 18 个离线检查脚本，17 个通过（包括本次新增的 `tests/check_v3_coloros_search_back.py` 和 2 个 Node.js 测试）。历史 `check_optimizations.py` 的一项断言要求旧的 `PlaylistLinks.parse`，而原始上传工程已使用 `PlaylistLinks.resolve`，故修改前即失败；本轮保留该断言及原歌单逻辑，未将其计为通过。
- 实际运行 `bash gradlew :app:assembleDebug :app:testDebugUnitTest --offline --no-daemon`；Gradle 9.6.0 wrapper 下载时发生 `UnknownHostException: services.gradle.org`。本环境没有 Android SDK、ADB 或真机，未完成 Kotlin 编译、JUnit、APK 构建、截图对照或跨厂商真机测试；不能承诺像素级 1:1 或全设备无闪退。
- 本地 Android Studio：解压本次 ZIP，打开 `NailongMusic-3.0`（包含 `settings.gradle.kts`），使用 JDK 21，保留项目原 Gradle 9.6.0 和 compileSdk 配置，联网同步依赖。Windows PowerShell 执行 `./gradlew.bat :app:assembleDebug :app:testDebugUnitTest`；macOS/Linux 执行 `bash gradlew :app:assembleDebug :app:testDebugUnitTest`。通过后使用 `app/build/outputs/apk/debug/app-debug.apk` 测试。
- 真机重点检查：Android 13 及较新版本；OPPO/一加、vivo、小米、华为（支持 Android APK 的系统版本）及原生 Android；亮/暗/跟随系统、横竖屏、COUI 开关关闭与重开、后台恢复、搜索双列/无历史、搜索→歌单→搜索→来源页、设置→关于→法律文档→关于→设置→首页→退出、全屏播放器和键盘优先返回。

Git 提交描述：`fix: 发布奶龙音乐3.0，统一COUI导航与搜索模糊、自动恢复重试、双列搜索及主页返回层级`

> 以下为先前版本的历史开发记录，其中的旧版本号、更新地址、旧模糊开关说明及测试状态仅反映当时版本；当前配置与本次测试以 3.0 段落为准。

## 本次专项修复与统计系统

本次以 `NailongMusic-2.0-DualUI-Build-Fix.zip` 为基线，代码由 ChatGPT 辅助修改。
- 双 UI：修复 ColorOS 模式列表背景混用；新增 COUI 模糊独立开关、稳定启动后启用及异常降级/手动重试；搜索结果分行展示歌手、专辑和既有封面。
- 歌单：对照 LX 公开接口和 CurrentMusicX 的导入确认逻辑，验证后保存，支持 QQ 公开歌单长整型 ID 与有限分享链接跳转。
- 统计：新增 `server/analytics` 的 PHP、HTML、SQL 与部署配置，自愿启用的前台访问区间上报；默认关闭且不存储精确 IP、不使用不可重置设备指纹。

详细操作、已修改文件、数据口径和验收边界请见 [本次修改与雨云部署指南](本次修改与雨云部署指南.md)。本环境仅完成后端静态语法/校验测试和源码检查，Android 编译、真机及 MySQL 联调仍需在实际环境进行。

Git 提交描述：`fix: 完善双UI与公开歌单导入，新增自愿访问统计及雨云部署后台`

## 2.0 双 UI、搜索与服务线路专项修复

本次以 `NailongMusic-2.0-ColorOS-Fluid-UI-compile-fix.zip` 为唯一修改基线，核对上传的 COUI 17、Glasmio、LX Mobile、CurrentMusicX 源码。保留包名 `com.apple.android.music`、`versionName=2.0`、`versionCode=2`、`minSdk=33`，未更换 UI 框架或修改音源播放协议。

- **ColorOS 流体**：按 COUI `Button.kt`、`IconButton.kt`、`TextField.kt`、`Card.kt`、`SegmentButton.kt` 的实际材质/轮廓层级删除外置的重复边框；卡片的细边线进入原生按压层并匹配原生 squircle。分段组件使用 COUI 自带无 shader 模式（保留触摸及指示器弹簧），校验选项和索引、关闭响应式固有宽度计算；采样页面及搜索内容不能再采样自身的记录层。启动兼容模式同步关闭 squircle shader。无设备日志，以上是针对已发现的渲染风险的代码修复，不能宣称实际闪退已复现或已消除。
- **底部状态条**：参考 COUI `FloatingNavigationBar.kt`，复用底栏的背景模糊参数、浅色/深色不透明回退颜色，实际圆角半径为底栏 56dp 高度的一半（28dp），跟随收缩和横滑变换。横屏也传入同一个页面采样源。
- **图标**：按 COUI glyph 源码核查全局 `AppVisualRoles`，将消息转发/返回错误映射替换为音乐切歌图标；COUI 没有专用切歌、循环、随机 glyph 的部分依照其 Play 三角形及圆头描边约定补齐，播放含义参考 CurrentMusicX `PlayerControls.kt`。iOS 图标分支不改。
- **桌面歌词**：重置预设仅恢复 `DesktopLyricPreferences` 的字体大小 80、窗口宽度 100%、最大 2 行、字体透明度 100%；保留开关、颜色、锁定、对齐和窗口位置。
- **搜索**：对现有 Glasmio `GlasmioFloatingSearch` 增加默认关闭的空搜索页选项，并在本应用开启；导航命中层置于移动播放器之上。歌曲结果沿用虚拟化歌曲行和 48dp 缩略图，规范化封面 URL、使用已有元数据及 LX 的咪咕 `mg/pic.js` / `mg/musicInfo.js` 详情接口回退；缺图、超时或服务失败保留占位图，不预先拉取全部结果。重复搜索结果使用稳定键。
- **CurrentMusic 服务**：沿用公开 `announcements?limit=1` 健康检查，将 HTTP 探测总耗时（毫秒，非 ICMP ping）与线路地址一起显示。自动模式并行择优，手动关闭自动模式时只测速主线路；点击当前服务线路可重新测速，失败显示不可用，不填造假数值。后台预选与页面测速串行，避免并行覆盖。
- **离线核查**：15 个 Python 检查脚本及 2 个 Node.js 测试脚本均通过（包括新增专项 12 项源码契约、1111 组底栏几何样本和两个已有 JS 算法/桥接测试）；两处历史源码断言同步更新为本次新的轮廓和线路字段契约。这里没有 Android SDK、ADB、Kotlin 编译器，也无法解析 `services.gradle.org` 下载 Gradle 9.6；`bash gradlew :app:assembleDebug --offline --no-daemon` 因 `UnknownHostException` 在 wrapper 阶段失败。未生成 APK，未完成 Kotlin/Android 编译或实际网络、真机测试。

### 本地复测（Android Studio）

解压完整项目，打开含 `settings.gradle.kts` 的 `NailongMusic-2.0` 目录；保留原项目的 Gradle 9.6、JDK 21 和 compileSdk 37 配置，安装对应 Android SDK/NDK（如 Gradle 提示）。联网同步依赖后，在项目根目录运行：

```bash
# macOS / Linux / Git Bash
bash gradlew :app:assembleDebug :app:testDebugUnitTest
```

Windows PowerShell 使用 `./gradlew.bat :app:assembleDebug :app:testDebugUnitTest`。构建通过后使用 Android Studio Run，或安装 `app/build/outputs/apk/debug/app-debug.apk`。本次需要重点验收：两种 UI 的亮暗模式、搜索入口和空搜索页、歌单及平台切换、五平台封面显示、迷你条与导航的滚动/拖动/横屏变形、播放器切歌及播放模式图标、歌词预设、自动与主线路测速（离线/失败/重试），以及 Android 13 与较新系统、不同厂商系统兼容回退。如再次闪退，在 Android Studio Logcat 选择包名 `com.apple.android.music`，导出 `FATAL EXCEPTION` 到完整 `Caused by` 堆栈。

## 2026-11-24 UI 双样式与 2.0 版本

- 设置 → 主题设置可切换“iOS液态玻璃”与“ColorOS流体”；**没有历史选择的新安装默认使用 ColorOS 流体**，已保存的用户选择继续保留。ColorOS 分支只挂载 COUI 主题，不创建 Glasmio 主题、背景采样宿主或液态玻璃折射路径。
- ColorOS 流体的页面标题使用 COUI 17 大标题栏，隐藏页面内容中旧的大标题副本；开屏标题测量 COUI 标题的文字边界，衔接现有飞入动画。弹窗改用 COUI OverlayDialog，按钮、工具栏、卡片、输入框和分段选项加 COUI 主题边线；状态提示和全屏播放器使用 COUI 深浅颜色。
- 底部导航和独立搜索按钮使用 COUI 17 悬浮导航配件，宽屏容器内整体居中，并保持搜索圆钮与导航胶囊均为 56 dp 高。迷你播放条按 COUI 卡片和 IntentSlider 重做，随页面滚动缩为 48 dp，沿用播放器封面飞行动画和上下/左右手势；悬浮导航标签设置连接至 COUI 底栏与横屏侧栏。
- 软件版本更新地址改为 `https://www.nailong.link/nlmusic/aaabanbenhao.md`；`versionName=2.0`、`versionCode=2`，最低 Android 13/API 33。
- UI 样式、主题颜色与三种底栏标签模式均沿用原有设置项持久化；主题色会跟随系统深色模式，支持手动亮色、暗色。

**构建限制**：已运行工程内离线脚本检查；当前容器无法联网下载 Gradle 9.6，不能在此生成 APK，也没有真机验证不同厂商设备的实际布局和模糊效果。详见本 README 后续的 Android Studio 复测步骤。

## 2026-11-24 全平台音源播放链路兼容修复（本次）

**问题定位**：用户反馈上版编译后所有线上歌曲提示音源播放失败、切换音源仍不能播放。本次对照压缩包 `lx-music-mobile-master (1).zip` 中的 `android/app/src/main/assets/script/user-api-preload.js`，修复的是可复现的协议和播放链路问题，**不包含未经授权的音源或破解内容**。

1. **LX UserApi v2 初始化**：LX 的标准调用是 `lx.send(lx.EVENT_NAMES.inited, { sources })`；脚本不需要 `status: true`。此前原生侧错误地强制检测 `status`，导致合规脚本一律初始化失败。现在按 `sources` 声明的音乐平台、`musicUrl` 动作和 `qualitys` 音质做实际能力检查；仅显式声明 `status: false` 时拒绝初始化。
2. **音源请求与播放地址**：遵守 LX 音源 API 的 GET/POST、URL 编码表单、multipart 文本字段和 `binary` 二进制回调，修复原来把带签名的 HTTP 播放地址强行改成 HTTPS 的问题。播放地址支持公网 HTTP 和 HTTPS，仍拒绝显式本机（localhost/.local）、IP 字面量和无效协议；远程 JS 脚本、更新以及一般元数据请求继续走 HTTPS。HTTP 音乐源需要清晰告知：应用清单的 `usesCleartextTraffic` 已开启，这涉及明文传输风险，优先推荐 HTTPS 音源。
3. **音质选择**：按每份脚本实际声明的音质派发 `128k`／`320k`／`flac`／`flac24bit`。修复 CurrentMusic 网易云直连把小写 `128k/320k` 错判为无损质量等级的问题，真正回落到 `standard/exhigh` 等级。
4. **来源切换与失效恢复**：优先使用用户显式导入的脚本，云端脚本索引作为后备；读取 Markdown 中的 `.js` 链接时兼容单独 URL 与 Markdown 链接。已失败的音频地址不会反复重试；一个播放会话内仅允许一次失效索引刷新，并保留 LX 风格的音质降级、不同源轮换、歌曲/歌手/时长严格匹配的跨平台回退。
5. **播放器和缓存**：Media3 接收通过检查的公网 HTTP(S) 音频 URL；流加载失败时清除对应音频缓存，避免缓存损坏让重试失败。保留播放器错误码与 HTTP 状态码记录、不改变 Glasmio 界面和其他功能。

**排障前提**：LX 官方现在不内置保证可用的全平台音源，本应用也无法仅靠切换按钮获取播放授权。若云端 `https://www.nailong.link/nlmusic/yinyuan.md` 不可用、没有导入具有播放权限且支持当前平台的 LX UserApi v2 脚本，或平台返回 403/404/会员受限/签名失效，则可能仍无法播放；这是音源配置/授权/服务器问题，不能宣称已修复到“所有歌曲保证播放”。

**离线复测**：

```powershell
# Windows：项目根目录，通过 Android Studio 的终端执行
.\gradlew.bat :app:assembleDebug :app:assembleDebugUnitTest :app:assembleDebugAndroidTest
# Linux/macOS，需安装 Node.js、Python 3 和 Kotlin/JVM 开发工具
node tests/check_user_api_bridge.js
python3 tests/check_lx_playback_pipeline.py
bash tests/check_lx_remote_index.sh
bash tests/check_playback_retry.sh
```

以上离线用例覆盖 LX 无 status 初始化、HTTP(S) 原样返回、异步请求与二进制响应、索引解析、音质和重试策略；**不能替代实际 APK 编译或有效音源的真机试听**。请使用 Android 13+ 真机、本人有权限的源，对 QQ/网易云/酷狗/酷我/咪咕各选择有授权的歌曲测试 128k、320k、无损请求，确认首次播放、换源、断网、403 和过期 URL 的提示。若再次失败，请复制 Android Studio Build 输出和 `adb logcat -s NailongPlayback:E` 的错误码（注意遮盖请求链接中的 token）。

**本次 Git 提交一句话**：`fix(android): 对齐 LX UserApi v2 音源协议并修复全平台播放解析、音质回退与 HTTP 音频兼容`

**本轮 Git 提交描述（一句话）**：`feat(android): 默认启用 COUI 流体界面并完善主题、导航、迷你播放器与弹窗适配`

## 2026-11-24 用户指定的 6 项功能优化

本次沿用项目内的 Kotlin / Jetpack Compose、Glasmio 原生主题/组件、LX Music 音源适配器和 CurrentMusicX 歌词/唱片墙实现思路。只更改与以下六项功能有关的 9 份现有源码、新增一份专用于图片导出的 `ListeningWallExporter.kt`，未替换其他 UI 设计语言、音源接口、播放队列、数据库结构或 Android 版本配置。

1. **歌单详情收藏**：从列表内容区域移到歌单详情页固定顶部导航栏的右上角；保留原来的收藏/取消收藏行为、红色选中标识和无障碍说明。
2. **歌单封面背景**：在详情页放大展示歌单封面，并将同一封面按现有播放器的 64×64 缩小多次盒式模糊算法生成柔和背景；后台生成模糊图以降低主线程开销，渐变遮罩继续使用 Glasmio 配色。
3. **悬浮底栏标签显示方式**：位于“设置 → 主题设置”，使用 Glasmio 级联菜单选择“图标+文本”（默认）、“仅图标”或“仅文本”；支持底部导航、独立搜索按钮及横屏侧栏，并通过现有 Preferences/SharedPreferences 保存。
4. **Apple Music 风格歌词**：参考 CurrentMusicX 的行焦点、逐词亮色推进、中心滚动、非当前行模糊与高亮辉光。字号 **30sp**、歌词行间距相对字号 **65%**、换行行高 **1.20×**、动画速度 **1.0×**、辉光启用且亮度 **100%**、歌词视图模糊启用且强度 **100%**；保留逐字、翻译、罗马音、点击歌词定位播放及后台实时播放器时钟。
5. **听歌统计 → 唱片墙**：根据本机真实听歌记录和已有专辑封面生成九宫格预览；通过“生成海报”“生成壁纸”在 `Pictures/奶龙音乐` 保存 PNG，使用 Android 13+ 的 MediaStore 分区存储，不请求宽泛相册写入权限。没有记录时禁用导出，封面无法获取时使用歌曲文字作为后备。
6. **启动动画与首页标题衔接**：持续测量最终标题真实位置；飞入动画最后 15% 与首页标题同步交叉淡入。首页数据仍在加载时，骨架屏标题也使用同一段过渡；保留原有动画故障回退和减少动态效果处理。

### 本次验证情况

- 对整个项目 **222 个 Kotlin `.kt/.kts` 文件**进行 Kotlin 编译器 PSI 语法解析，**0 个语法错误**。这只是语法级校验，不是 Android 类型检查/链接/编译。
- `tests/verify_project.py` 原有 **75 项**结构检查通过；`tests/check_2026_11_23_requests.py`（34 项源码 + 18 个 Kotlin/JVM 测试）、`tests/check_performance_refactor.py`（23 项）、`tests/check_startup_animation_recovery.sh`（27 项动画几何 + 12 项启动安全）、`tests/check_player_settings_regressions.py`（19 项）通过；其他导航、音源解析、歌词解析、播放重试和 JavaScript 离线检查也通过。
- 旧版 `tests/check_2026_11_19_twelve_fixes.py` 有 **1 项文字匹配检查不再适用**：该检查要求必须调用 *旧版* `LyricText` 全屏组件，而本次明确要求重构成新的 `AppleMusicLyricRow`。其余检查通过；没有为了通过旧测试而保留两套歌词视图。
- 运行 `bash ./gradlew :app:assembleDebug :app:testDebugUnitTest --offline --no-daemon` 时，环境中缺少 **Gradle 9.6** 离线分发包，且无法解析 `services.gradle.org`，构建停止；**没有生成或验证 APK**。不同 Android 13+ 厂商机型的真机歌词帧率、媒体库写入、开屏动画和后台播放仍必须人工复测，不应把离线检查视为设备兼容性保证。

### 给第一次接触 Android 开发的用户

1. 解压整个项目 ZIP，安装最新版 Android Studio，在启动页选择 **Open**，选中包含 `settings.gradle.kts` 的项目根文件夹（不是一个 Kotlin 源码文件）。
2. 在 Android Studio 的 **SDK Manager** 安装项目 `compileSdk` 所需的 Android SDK Platform（当前为 API 37.1；minSdk 33、targetSdk 37 不变），在 **Settings → Build Tools → Gradle** 使用 **JDK 21**，确保电脑联网后等待首次 Gradle 同步完成。
3. 使用 Android Studio 的 Run ▶ 启动 Android 13 或以上的模拟器；或在 Android 手机上打开 **开发者选项 → USB 调试**，连接电脑运行。命令行可执行 `gradlew.bat :app:assembleDebug :app:testDebugUnitTest`（Windows），成功生成的调试包位于 `app/build/outputs/apk/debug/app-debug.apk`。
4. 重点验收：歌单右上角收藏；歌单有封面/无封面场景；三种底栏模式的竖屏横屏排版；普通 LRC 和逐字歌词、长句换行、翻译开关；有/无听歌记录的海报与壁纸是否出现在相册；冷启动时正常首页和加载骨架屏的标题衔接；Android 13、14、15 以及手头设备支持的更新版本。
5. 可以在工程根目录执行 `git init`（如果仓库尚未初始化）、`git add .`、`git commit -m "feat(android): 优化歌单收藏与封面、底栏标签、Apple歌词、唱片墙导出及开屏过渡"`。提交前先在真机安装成功，并核实许可证及所用音乐服务对音频/封面的授权要求。

**本次 Git 提交描述（一句话）**：`feat(android): 优化歌单收藏与封面、底栏标签、Apple歌词、唱片墙导出及开屏过渡`

## 2026-11-23 用户指定的 11 项体验修复（本次）

**工程信息**：应用名“奶龙音乐”、`com.apple.android.music`、`versionName=2.0`、`versionCode=2`、`minSdk=33`（Android 13）。本文件开头保存本轮指定的 Glasmio/COUI 固定必看提示词。

1. 设置页移除人工“检查更新”入口与临时检查代码，分组“公告与更新”改为“公告”。**注意**：原来的启动版本校验、强制更新与 APK 校验链仍保留，避免误删软件已有安全功能。
2. “蓝牙耳机断连时自动暂停播放”新安装默认开启，后续尊重已存储的用户选择。
3. 设置页入口“音乐音源、歌词来源与…”缩短为“音源与网络”。
4. CurrentMusic 服务自动测速/择优对新安装默认开启。
5. CurrentMusic 当前服务 URL 独立成可换行文本，加入不可见换行机会点；仅格式化展示，不改变真实请求 URL。
6. 逐字歌词跟随 Compose 显示帧时钟采样 Media3 播放时间，以实际 `TextLayoutResult` 缓存逐词几何；每帧只做**一次**亮色文字绘制，避免旧版多词重复绘制同一段文字。保留原 Glasmio 字体/字号/焦点动画，不使用外部歌词 UI 组件。
7. 播放设置新增 Glasmio 级联选项“歌曲衔接”：**无**（默认）／**智能过渡**／**淡入淡出**。借鉴 CurrentMusicX 的双 Media3 解码器、READY 预备、等功率音量包络、过渡中点歌曲状态交接与失败放弃策略。**限制**：本工程没有 CurrentMusicX 自定义 PCM 能量探针，智能模式使用其无探针时的 **5 秒回退过渡**，并非完整节拍/静音探测。
8. 播放设置新增“预加载下一首”，新安装默认开启。下一首的链接解析/Media3 缓存最多并行一个可取消任务，切歌、队列变更和用户改变设置时及时取消。
9. 开启预加载后才显示“允许计费网络预加载”，默认关闭，说明“包括移动网络，会额外消耗流量”；判定 Android 当前网络是否计费，同时尊重省电及后台数据限制。歌曲衔接需要短时预备播放，网络限制可能使过渡自动退回普通切歌。
10. 屏幕触摸时暂停**非必要**的 HTTP 元数据、搜索、封面、脚本请求、POST 上传、后台缓存预热、更新包下载及下一首**预备播放器**网络读取，触摸松开后再恢复。**必须保留当前歌曲的 Media3 实时音频下载**，否则长时间手势会直接导致声音断续；这一不可中断的音频流是对“暂停全部网络”的刻意安全例外。未增加统计上报服务。
11. 打开“液态玻璃折射”且没有触发安全回退时，设置页显示 Glasmio 原生“液态玻璃通透性”5 档滑块，**1/5 最清晰默认**对应旧版本原始 shader 参数，增加档位仅增强 Glasmio 的现有折射表面模糊度。

### 本次离线验证与限制

已在可用的本地 Kotlin/JVM 工具中执行 `tests/check_lyrics_parser.sh`（39 项歌词解析）、`tests/check_playback_retry.sh`（21 项重试状态机）、`tests/check_glass_startup.sh`（14 项启动保护）、`tests/check_2026_11_23_requests.py`（34 项功能接线 + 18 项**实际 Kotlin/JVM** 歌曲衔接策略），并复跑原项目结构和功能 Python 回归检查。它们**不等同于安卓编译成功或真机运行**。

尝试执行 `bash gradlew :app:assembleDebug :app:testDebugUnitTest --offline --no-daemon`，但构建环境缺少 Gradle 9.6 缓存，且不能解析 `services.gradle.org`，因此没有产出 APK，也无法证明不同 Android 13+ 厂商机型的帧率、蓝牙事件及双解码器切歌成功率。请按下面步骤在能联网的 Windows/Android Studio 与真机执行完整编译与回归测试。

```powershell
# Android Studio 中打开本文件所在项目根目录，先安装 Android SDK API 37，并选用 JDK 21。
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest
# 设备在开发者选项开启 USB 调试后：
adb install -r app/build/outputs/apk/debug/app-debug.apk
# 真机复测：60/90/120Hz、长服务器 URL、全屏/横屏歌词、蓝牙断连、移动网络/省电、
# 无/智能过渡/淡入淡出、预加载开关、玻璃 5 档、安全兼容回退、手势滑动帧率。
```

**本次 Git 提交一句话**：`feat(android): 优化Glasmio设置、逐字歌词与歌曲衔接，加入安全预加载和交互网络节流`

## 2026-11-23 全局流畅性优化

- 开屏背景在品牌字样飞入首页时逐步淡出。页面标题、搜索过渡和迷你播放器把连续动画移到绘制或布局阶段，减少列表在动画期间的重复组合。
- 默认的 Glasmio 兼容材质跳过页面顶部及全屏播放器不使用的背景采样。开启实验性液态玻璃时，保留折射和页面顶部模糊，启动就绪后再启用。
- 封面、播放页和通知栏共享封面缓存。合并同一地址的并发加载，封面磁盘缓存接近容量上限时才重新遍历。歌词和 Markdown 的读取、解析在后台执行。
- 播放进度先随手指预览，松开才调用 Media3 跳转。逐字歌词复用已排版文本，播放时只更新需要点亮的区域，保留焦点放大和高潮标记。

**验证状态**：10 个 Python 源码检查、2 个 Node 离线检查通过。Android 构建在下载 Gradle 9.6 时因网络不可达中止。APK 构建、真机运行和前后帧率对比仍待确认。

### 在 Windows 上构建并复测帧率

在解压后的项目根目录打开 PowerShell，连接已启用 USB 调试的手机。用同一台设备、相同刷新率、相同网络和玻璃设置对比上一版与本版。

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell dumpsys gfxinfo com.apple.android.music reset
```

重置后依次复测首页纵向滑动和黑胶左右拖动、搜索打开和关闭、页面切换、展开播放器、歌词滚动和连续拖动进度条。先按默认兼容材质复测，再单独测开启液态玻璃时的表现。操作完成后保存帧统计，查看掉帧比例和 95 百分位帧耗时。60 Hz 和 120 Hz 的每帧预算分别约为 16.7 ms 和 8.3 ms。

```powershell
adb shell dumpsys gfxinfo com.apple.android.music framestats > nailong-framestats.txt
```

**Git 提交描述**：`perf(android): 减少滚动重组和玻璃采样，优化封面缓存与播放进度拖动`

## 2026-11-23 启动闪退保护修复（历史记录）

- 将原有玻璃启动异常后的 **900ms 自动重试／15 秒超时** 改为持久安全回退：检测到上次玻璃前台会话异常中断，下次启动用 Glasmio 兼容材质，不再自动重新启用折射。
- 即使设置保留默认开启，新启动也先显示普通材质，待主页准备好后再以同步写盘的异常标记尝试开启玻璃；正常退后台清除标记，重新进入前台会再次设置标记。
- 兼容分支跳过 Glasmio 背景采样宿主、侧边栏采样监听，并提供安全模式提示与手动重新开启的入口；修改其他设置不会意外取消回退。
- 已运行 14 项纯 Kotlin/JVM 启动保护断言与原有源代码回归检查。**无真机 logcat、Android SDK 和 APK 构建验证，尚不能确定所有设备的实际闪退原因或保证完全消除。**

**[修复原理、变更文件、真机测试与日志采集说明](docs/NAILONG_GLASS_SAFE_START_2026-11-23.md)**。本包交付完整 Android 工程源码，**不是 APK**。

## 2026-11-23 用户指定功能优化（历史记录）

- 移除可选开屏动画设置，固定使用“Nailong Music”品牌字样逐字显现并飞入首页同一标题位置；首页标题改为“Nailong Music”。每日推荐说明改为“网易云音乐·每日推荐歌单”，黑胶封面点按可播放，拖动后停靠到对应歌曲。
- 新增“音源与网络”：CurrentMusic 网易云直连失败时自动回退到奶龙音源清单；可选歌词来源、自动测速 CurrentMusic 服务，并在同一页管理用户自定义音源脚本。
- 关于页新增官网隐私政策 Markdown；公告入口与手动更新检查并列，更新版本和下载地址继续读取奶龙服务器配置；播放设置新增蓝牙输出断开自动暂停。
- 播放页新增焦点歌词缩放和 CurrentMusic 歌曲高潮区间金色进度条。
- 将用户指定的固定必看提示词保留在本文开头。

**本轮验证：**项目结构检查的 72 项断言、核心功能静态检查及两个 Node 离线检查通过。用户提供的 Windows 构建日志指出 3 处 Kotlin 编译错误（CurrentMusic 请求参数、开屏动画 Compose 调用位置、法律文档错误字符串插值），已修复。当前环境再次构建时因无法访问 `services.gradle.org` 下载 Gradle 9.6 而中止，因此这些修复尚未经过重新编译确认；也没有真机界面或在线接口验证。本包是完整 Android Studio 源码 ZIP，不是已验证 APK。若干历史静态脚本仍断言旧的开屏默认值、旧缓存键或旧导航写法，与本轮明确需求不一致。

**本轮 Git 提交一句话：** `feat(android): 固定品牌开屏并接入CurrentMusic音源、更新检查与播放器焦点效果`


**Android 原生音乐平台 · 版本 2.0 · 源码开发版（仍需真机与在线接口验证）**

## 2026-11-22 本轮优化交付（历史记录）

- 新安装默认启用“液态玻璃折射（实验性）”。新增“Nailong Music”启动动效选择；默认启动时品牌字样会飞入首页标题位置，动效尊重系统减少动态效果设置。
- 首页新增每日推荐黑胶滑动封面区。沿用 CurrentMusicX 的账号每日推荐优先、公开新歌兜底的数据思路；奶龙音乐当前没有网易云账号登录数据链路，所以从网易云公开新歌接口取数，规范化曲目字段、去重并限制 30 首。数据请求带 15 秒超时、10 分钟进程缓存和并发合并；刷新失败时保留本次进程中已有的数据。公开接口可能变化，需联网复测。
- 设置里的主题、展示列数、音质与启动动画改用 Glasmio 原生级联菜单。迷你播放条与沉浸式播放页共享一个飞行封面节点；播放页继续使用专辑色与缓存模糊封面作为背景。
- 收藏、历史、搜索、音源和导入歌单等较大的偏好 JSON 改为 IO 线程解码后一次性发布到 Compose 状态，避免首屏主线程逐项写入。

**本轮验证结果：**9 个 Python 离线结构/回归脚本（235 项断言）通过，2 个 Node 音源协议/QRC 合成数据检查通过。Kotlin/JVM 脚本无法运行，因为环境没有 `kotlinc`；Android APK 构建无法运行，因为没有 Android SDK/`ANDROID_HOME`，而 Gradle 9.6 分发下载受网络限制。没有执行真机 UI、不同品牌 GPU、真实在线接口或帧率测试；交付为完整源码 ZIP，不是 APK。

**本轮 Git 提交一句话：** `feat: 新增奶龙开屏与首页黑胶每日推荐，优化播放器封面过渡和数据加载`

## 2026-11-19 本次定向优化：加载骨架屏、iOS 页面切换、QQ 歌单链接

本次只针对用户指定的三处行为修改源码（并添加相应离线测试），**保持原有 Glasmio 设计语言、包名 `com.apple.android.music`、版本 1.0、最低 Android 13、播放/设置/缓存逻辑不变**：

- **全局页面初始加载：**首页、歌单、我的、设置及其二级页面统一先绘制 Glasmio 静态骨架布局。等页面平移动画结束、两帧内容绘制完成后，才允许发起首屏网络读取或装配页面数据。首页榜单、歌单列表、歌曲详情继续保留骨架，直到响应处理完毕（失败则显示原有错误说明）；搜索结果等 Glasmio 搜索框展开后才启动搜索。骨架无持续闪烁动画，避免增加 GPU 压力；首页不可见的热门歌单仍采用原项目的按需请求机制。
- **iOS 式页面过渡：**四主标签按「首页 → 歌单 → 我的 → 设置」排列。向后进入的页面从右侧滑入，旧页面向左做轻微视差平移；返回反向。歌单详情、备份、统计、关于、免责声明、开源协议按页面层级进出。保留 Glasmio 透明材质、固定背景采样与独立底部导航/迷你播放器。
- **QQ 歌单导入：**兼容 `ryqq_v2` 地址和常见分享文案，严格校验平台域名与数值 ID。QQ 详情先使用上传的 LX Mobile `uniform_get_Dissinfo` 方案，遇到 HTTP 200 但业务失败、缺失歌曲/结构异常时，尝试 QQ `CgiGetDiss` 兼容请求，再于首页条件下参考 LX 的旧 CGI 接口。无效/私有歌单保留明确错误提示，不假造歌曲或绕过平台授权。

**本轮已运行离线检查：** `bash tests/check_playlist_links.sh`、`bash tests/check_page_navigation.sh`、`bash tests/check_catalog_kotlin.sh`、`python tests/check_page_loading.py`，以及项目原有的回归与结构检查（见交付说明）。其中 Kotlin/JVM 测试覆盖用户给定的 QQ 完整链接、QQ 主/备用结构的响应判定、空列表、错误码和四主标签/二级页方向。**当前环境没有 Android SDK 或模拟器，也无法连接 Gradle 分发服务下载 Gradle 9.6，因此没有完成 APK 编译、联网接口实测或不同品牌真机帧率验证。** 打包的是完整可导入 Android Studio 的源码，而非已验证可安装的 APK。

**本次 Git 提交一句话：** `fix(android): 优化全局骨架屏加载与iOS页面平移动画，修复QQ音乐歌单导入兼容性`

## 2026-11-19 追加 12 项用户指定修复

针对本次上传的现有奶龙音乐源码，已定向处理：**公告弹窗/设置入口文案、完整歌词数据链路及桌面同步、桌面歌词默认大小 80 与设置右上角完成按钮、存储入口说明、清空搜索历史确认、我的页听歌统计折射层风险、首页排行榜及热门歌单每页 9 个、网易云歌单默认最热**。歌词解析器不再截取头 32 个时间戳，针对五个平台按 LX Music 的数据格式提供普通 LRC 行级补全，旧版歌词缓存改用新键避免错误沿用。未改包名、版本、Android 最低要求或 Glasmio 设计语言。

**[阅读本次 12 项详细修改清单、测试记录及 Android Studio 真机验收指南](docs/NAILONG_2026_11_19_TWELVE_FIXES.md)**。已通过 39 项 Kotlin 歌词用例及其它项目离线回归检查；**环境缺少 Android SDK 和模拟器，尚未实际编译 APK 或验证所有品牌 GPU、流媒体接口与悬浮窗权限，请不要误认作已通过真机测试。**

**本次 Git 提交一句话：** `fix: 补全五平台歌词与桌面歌词，修复我的页玻璃风险并优化公告、确认及首页分页`


## 2026-11-19 修复交付（以本节为准）

本轮根据上传的完整源码、Glasmio 和 LX Music Mobile 参考源码进行**定向代码修改**，针对截图中后半段歌词混入 JSON/时间戳、桌面歌词无实际时间轴、前后台资源竞争、低端设备高成本背景模糊、蓝牙开关的未确认状态、收藏与队列按钮、跨平台音源优选数据、公告和缓存分类进行了专项修复。

最终应用包名 **`com.apple.android.music`**、版本 **1.0**、最低 **Android 13**；20 GiB 缓存；新版备份 **v3**（兼容导入 v1/v2）；默认 **网易云音乐**。Glasmio 的 `sample` APK 模块和工作流构建入口已移除，**保留被应用依赖的 Glasmio 组件源码**。所有已有的必要法律/来源声明继续保留。

**[查看本轮 17 项功能清单、已运行测试、局限及 Android Studio 新手完整指南](docs/NAILONG_2026_11_19_RELEASE_NOTES.md)**。

**尚未验证：**本环境无法下载 Gradle 9.6、无完整 Android SDK/模拟器，因此不应将 Kotlin/JVM 离线单元测试等同 Android APK 构建或真机 UI 兼容性。`https://www.nailong.link/nlmusic/gonggao.md` 在本轮访问时返回 HTTP 404；应用已实现失败提示和重试，**请先在服务器部署 Markdown 公告**。包名 `com.apple.android.music` 可能与 Apple Music 安装包冲突，旧包名的数据不会由 Android 自动迁移，建议先导出旧版备份。

**Git 提交（一句话）：** `feat(android): 修复歌词与桌面歌词、优化Glasmio性能及缓存、完善公告备份与音源优选并移除示例构建`

> 下方 2026-11-18 与更早记录是历史开发日志，出现的 **5GiB 缓存、v2 备份、示例 APK 等旧描述不代表本轮最终状态**，以上方 2026-11-19 更新为准。

**2026-11-18 定向修复说明：**已以本压缩包包含的 LX Music Mobile 播放事件处理与 Glasmio 原始组件为基准，针对 403/404 在线流加入有限且去重的音源 URL 恢复，保留当前进度并尝试低音质和其他已配置源，另按 LX 原版加入 25 秒缓冲超时保护；移除会被部分 CDN 拒绝的跨域固定 Referer；云端清单 404 有明确诊断。滑动紧凑状态的迷你播放器缩为与 Glasmio 控件同高的 48 dp，移至左右紧凑菜单按钮之间；横屏右侧导航继续使用 Glasmio 原生折射材质。**玻璃偏好始终新装默认开启，异常启动只在当前会话临时回退，不再永久关闭用户设置。**所有上游内容接口、在线播放及不同品牌的表现仍需真机联网验证；修复不会绕过 403/404、版权授权或服务端文件缺失。

**启动闪退兼容修复（2026-11-17）：**修复页面采样层包含底部导航玻璃叠层的潜在递归渲染问题。新安装默认启用 Glasmio 液态玻璃折射；如果特定设备的 GPU/渲染器导致启动中断，下次启动自动回退到 Glasmio 兼容材质。详见 [启动闪退修复记录](docs/NAILONG_STARTUP_CRASH_FIX.md)。**本压缩包提供修订后的完整源码，不是已在设备验证的 APK。**

**2026-11-18 本次新增的12组功能：**已按上传歌词异常截图修复逐行/逐字解析，新增播放页「词」桌面歌词自定义、评论「评」、区分四种列表模式、罗马音/蓝牙歌词提示/混音设置、5GiB资源缓存与彩色存储管理、奶龙音符主题应用图标、听歌统计与新版备份。

**[本次改动对照表、真实测试结果与新手构建/验收步骤](docs/NAILONG_2026_11_18_FEATURES.md)**。AVRCP 不提供跨品牌统一的完整歌词协议，蓝牙歌词为元数据兼容方案；当前环境无法打包实测 APK，详见该文档。

- 应用名称：**奶龙音乐**
- `applicationId` / 安装包名：`com.apple.android.music`（安装包名与源码 namespace 一致）
- `versionName`：`2.0`，`versionCode`：`2`
- 最低 Android：**13 / API 33**
- `targetSdk`：37，`compileSdk`：37
- **界面技术**：iOS 液态玻璃样式使用 Glasmio；ColorOS 流体样式使用 COUI 17 Android 组件；两种主导航/顶栏/搜索/菜单按设置分支渲染
- **数据协议参考**：所上传 LX Music Mobile 的在线元数据/榜单/歌单/音乐搜索适配器
- **重要说明**：目前是可继续开发的**源码预览工程**，**不是完成了全网免费正版音乐播放的 APK**。本执行环境没有 Android SDK/模拟器，因此已检查工程结构、对歌单链接解析执行独立 Kotlin 编译与用例测试，并模拟音源 JS 协议，但不能被声明为已完成 Android APK 构建或真机测试。

## 固定必看提示词（按用户原文逐字保留）

> 请严格按照我的要求进行生成/修复，软件的所有ui等设计风格/语言都必须参考我给你上传的Glasmio-main.zip（https://github.com/NEORUAA/Glasmio 项目源码）、 coui-coui17.zip（ https://github.com/suqi8/coui  项目源码）文件中的样式为准，禁止使用其他设计语言！启用经过 R8 Full 优化的 Release 发布版本！如有疑问请先提出，如无疑问，请将优化后的最终完整项目文件zip打包发我，其他地方别动，禁止修改其他任何代码！。

以上提示词应作为未来编辑本项目的开发协作约束：修改时仅在用户指定范围变更代码，优先复用 Glasmio 原始组件，不得擅自换用 Material You 等其他视觉体系。原文中有笔误，也按要求不修改。

## 本轮定向优化：播放页、备份与关于（源码交付）

本轮以原始奶龙音乐工程、随附 Glasmio 与 LX Mobile 源码和 `歌词界面异常样例.jpg` 截图为基准。版本号及最低系统要求保持不变，安装包名已按本次需求校正为 `com.apple.android.music`；未替换 Glasmio 上游模块。

- 迷你播放器上滑展开、左右滑切歌，播放页采用封面采样取色/模糊底图、同元素位置及尺寸动画、真实歌词时间轴、进度、系统音量和歌词/评论/列表三种切换。
- 参照 LX Mobile 的五个平台歌词/评论实现；没有逐字数据时只显示逐行歌词，不伪造时间轴或评论。第三方接口、授权、地区限制与 HTTPS 可用性仍须验证。
- 四种循环模式（顺序、列表循环、单曲循环、随机播放）与后续播放队列。音频仍走现有 Media3 链路。
- 设置增加备份管理：原生 SAF 文件选择器、32 MiB 上限、版本化 JSON、完整校验、覆盖前确认。备份收藏、历史、已导入公开歌单引用、搜索历史；不复制音频、临时播放 URL、音源脚本或本地存储授权。格式不是 LX .lxmc 文件。
- 二级页面与搜索结果共用 Glasmio 滚动收缩逻辑；横屏用 Glasmio 的 `GlassSurface`、导航光学材质与原始边缘背景延展采样，搜索按钮分离。软键盘显示时避让底部导航；全屏播放器独立覆盖导航。
- 关于页面包含名称、版本、包名、系统、开发者、联系邮箱、Apache 2.0 与 LX 补充协议；使用 Markwon 原生渲染 CommonMark/GFM 常用扩展（表格、任务列表、删除线、图片、链接、代码、受支持的 HTML）。不承诺每种非标准 Markdown 方言、数学公式或 Mermaid，也不执行任意 HTML 脚本。声明地址保持原样；本轮访问返回 404，应用内提供错误提示和重试，不伪造声明。
- Android 13+ 使用现有兼容策略、系统音量 API、安全区和自适应布局。设备实际 GPU/系统限制仍需真机检查。

**构建与测试**：本轮环境缺少 Android SDK、ADB 和模拟器；可用独立 Kotlin 编译器执行纯 Kotlin 解析单元测试，但无法完成 Android APK 构建。源码回归检查、测试脚本与构建尝试见 `docs/NAILONG_PLAYER_BACKUP_TESTS.md`。交付的是完整开发源码，而非经过真机认证的 APK。Android Studio 打开项目根目录 `NailongMusic-v1.0`，按既有开发文档安装 SDK、同步 Gradle，再执行 `:app:assembleDebug`。不要在未验证的情况下公开发布。

**Git 提交建议：** `feat: 修复歌词解析与动效，新增桌面歌词、播放设置、5GB缓存、存储管理及听歌统计备份`

## 本轮重点修复（Android 13+，仍需真机验收）

- **播放链路**：参照上传的 LX Music Mobile 所采用的 TrackPlayer/ExoPlayer 架构，把旧的 Android `MediaPlayer` 单一路径改为 **Media3 ExoPlayer**，统一管理 SAF `content://` 本地文件与 HTTPS 音频数据源，启用缓冲、解码器回退、媒体焦点、拔耳机暂停和 HLS；在 Logcat 保留底层 `errorCodeName`，不再用一条“音频流无法解码”概括所有异常。
- **音源解析重试**：云端音源与用户自定义源共同参与；遇到播放失败的 HTTPS 链接时拒绝同一坏链接，尝试低码率/其他源（**每首歌一次有限恢复**），并以 Mutex 串行化 JS WebView 防止快速切歌串话，取消后一个请求时不覆盖新的加载状态。
- **酷狗 HTTPS**：排除旧 `mobilecdnbj.kugou.com` 的证书域名不匹配地址；榜单/榜单歌曲改用 `m.kugou.com` JSON 路由，分类歌单请求改到 `mobiles.kugou.com`，严格保留证书验证。**外部非公开接口的可用性需要手机联网验证**，不能保证第三方永久开放。
- **搜索和封面**：在 Glasmio 搜索入口显示热搜、历史、清空记录；歌曲行使用实加粗的 `QQ/网易云/酷狗/酷我/咪咕/本地` 前缀，每行请求真实专辑图并在没有上游专辑图时懒加载补查，本地文件读取嵌入封面。没有元数据/内嵌图片时仍只能显示 Glasmio 占位图，**无法保证每首歌都有真实图片**。
- **液态玻璃与横屏**：继续复用 Glasmio 原生 `GlassSurface`、`Capsule`、页背景采样。迷你播放器在上下两种形态均保留歌名、歌手、封面及进度条；横屏时将浮动标签栏改为右侧竖向玻璃胶囊并加入位移动画。不同 GPU、折叠屏和厂商系统仍需设备视觉与安全区验收。

## 本轮需求优化

- 播放页歌词高亮与逐字进度增加平滑过渡，播放器覆盖层拦截底层点击，并支持下滑收起；歌词/评论/队列按钮统一采用 Glasmio 图标体系。评论解析表情文字并展示评论图片。
- 搜索/热门搜索页面与 Glasmio 布局统一；首页排行榜与歌单、歌单列表均支持继续分页加载。排行榜和歌单卡片、歌单搜索结果可收藏；“我的歌单”长按可刷新、重命名或移除。
- 收藏和试听列表歌曲新增删除；去掉首页说明文案、搜索设置说明和“我的”页顶部本地导入入口，保留页面中的本地导入按钮。
- 新用户默认展示“欢迎使用奶龙音乐”迷你状态条；有上次歌曲时恢复为暂停状态并显示已保存进度。状态条宽度随全局界面缩放与导航栏对齐，顶部消息避开状态栏和摄像头安全区。
- 音源解析失败后，可在其他平台检索并严格核对标题、歌手及可用时长后再切换。歌单作者字段会解析嵌套昵称对象，减少显示原始 JSON 的情况。
- 导入歌单注释、更新下载目录和“关于”文档地址已按需求调整；删除关于页包名及上游项目入口。更新器用 `context.packageName` 读取/校验当前安装包名，无需另外硬编码请求参数。
- 液态玻璃启动中断后先显示 Glasmio 兼容材质，并在累计 15 秒内反复重试；超时后提示重启。应用包名固定为 `com.apple.android.music`；若已安装版本的包名为 `com.apple.android.music`，Android 将它视为不同应用，不能覆盖更新，需先备份并迁移。

开源协议与免责声明的在线地址分别为 `https://www.nailong.link/nlmusic/kyxy.md` 和 `https://www.nailong.link/nlmusic/mzsm.md`。安装包固定保存到系统 `Download` 目录。

新增离线回归检查可运行 `python3 tests/check_playback_regressions.py`；**离线检查通过不等于 Android APK 已编译或在线播放已成功**。具体操作见 `docs/NAILONG_DEVELOPMENT.md`。

## 项目结构

| 目录 | 说明 |
| --- | --- |
| `app/` | **奶龙音乐新增的 Android app 模块**；主代码在 `app/src/main/java/com/apple/android/music/` |
| `glasmio-core/`、`glasmio-glass/`、`glasmio-ui/` | 上传的 Glasmio 原始 UI、Liquid Glass、底层主题组件 |
| `glasmio-scaffold/`、`glasmio-preference/`、`glasmio-icons/` | Glasmio 顶栏、紧凑标签栏、悬浮搜索、设置及图标组件 |
| `sample/` | Glasmio 的原始示例，不作为奶龙音乐入口 |
| `reference/lx-music-mobile/` | 上传的 **LX Music Mobile 源码参考副本**，并非本 APK 可直接运行的 React Native 引擎 |
| `GLASMIO_UPSTREAM_README.md` | 原始 Glasmio README 备份 |
| `docs/NAILONG_DEVELOPMENT.md` | 零基础开发、构建、测试、排障说明 |
| `tests/verify_project.py`、`tests/check_user_api_bridge.js` | 离线工程检查和 LX 音源 JS 事件模拟测试 |
| `tests/check_playlist_links.sh`、`tests/check_catalog_kotlin.sh`、`tests/check_optimizations.py` | 歌单链接 Kotlin 用例、真实音乐 API/适配器 Kotlin/JVM 离线编译、定向功能静态回归 |
| `docs/NAILONG_OPTIMIZATION_1_0.md` | 本次 11 项优化对应文件、验证状态、限制与设备测试表 |
| `docs/UPDATE_SERVER_EXAMPLE.md` | 更新 JSON、版本号文件、云端 `.js` 音源与 APK 发布示例 |

**原始 Glasmio 源码保留，奶龙音乐功能变更集中在 `app/`、必要的 `README.md`、`docs/` 与 `tests/` 中。** LX 参考代码保留完整，未对源文件批量做不必要的修改。

## 已实现与仍待开发的功能边界（请必读）

| 功能 | 本版状态 |
| --- | --- |
| Android 13+ 应用工程配置、中文名称、包名、版本 | ✅ 源码配置完成，尚待实际构建 |
| 首页/歌单/我的/设置四标签 | ✅ Glasmio 原生组件构建 |
| Glasmio 浮动底部标签栏、滚动紧凑态、播放器随其动画移动并缩小、点击打开底部播放器 | ✅ 源码调用原始 Glasmio 动画与 BottomSheet，**未经过实际设备视觉比对** |
| 搜索按钮触发 Glasmio 自下而上的变形搜索体验 | ✅ 使用原始 Glasmio FloatingSearch/Transition |
| QQ、网易云、酷狗、酷我、咪咕来源切换、圆形图标和级联菜单 | ✅ 界面可切换；Logo 暂加载第三方可访问 CDN 的在线图，不能保证官方授权或持续可用 |
| 5 平台排行榜标题与多列卡片 | ⚠️ 基于 LX 榜单 ID 映射并请求在线封面；平台不返回封面时显示统一占位图，未经过五平台联机验证 |
| 五种歌单筛选、封面、多列 2/3/4（默认 3） | ⚠️ 支持 LX 对应平台实际提供的分类；返回失败时明确提示，**不伪造歌单** |
| 本地音乐导入及播放、暂停/进度、试听列表、收藏 | ✅ 使用 Android SAF 和 Media3/ExoPlayer；未经过设备验证 |
| 浅色/深色/系统主题；默认液态玻璃、记进度、同时播放、歌词翻译、FLAC 首选设置 | ⚠️ 设置及持久化已实现；音质作为源请求参数使用；歌词翻译与罗马音读取已接入，取决于音源是否返回相应数据 |
| 热搜及历史搜索设置 | ⚠️ 已接入五平台 LX 风格热搜适配及历史记录，在线接口尚待验证 |
| 音乐与歌单搜索 | ⚠️ 五平台按页检索，逐行显示歌曲/歌单封面，提供“加载更多”；已移除视频搜索选项，在线接口尚待验证 |
| 五平台歌曲列表、音乐播放资源 URL | ⚠️ 五平台榜单及歌单歌曲详情适配已写入；点击尝试 LX UserApi v2 云端/自定义音源解析，不保证音源提供可用且合法的流媒体 |
| 云端音源清单 `https://www.nailong.link/nlmusic/yinyuan.md` | ⚠️ 启动自动拉取并缓存，始终参与解析、UI 隐藏且不可关闭；播放时受限 WebView 执行云端源脚本，**需要来源安全审查及服务器可用** |
| 用户自定义音源 `.js` | ⚠️ 可添加/删除 URL、保存到本地，使用 LX UserApi v2 JS 桥接解析；不保证每个旧版脚本都兼容 |
| 榜单/歌单大列表性能 | ✅ 换成 LazyColumn 单曲懒加载，限制封面请求并发、24 MiB 图像缓存与失败重试退避；真实帧率仍待设备测量 |
| 网易云分类/酷狗歌单 TLS 错误 | ⚠️ 网易云仅展示最热/最新；去除错误的酷狗双重域名，HTTPS 备选接口仍待在线验证 |
| Glasmio 迷你播放器 | ⚠️ 使用源项目 GlassSurface/Capsule，并跟随标签栏紧凑动画；支持向左/向右滑动切歌，待实机校验灵动回弹和碰撞边界 |
| 全局 UI 缩放及收藏图标 | ✅ 设置新增 60%—120% 密度缩放；所有收藏按钮采用空心/红色实心爱心 |
| 我的歌单导入 | ✅ 支持五平台常见公开歌单 HTTPS 直链或纯数字 ID，本地保存并点击读取；短链/需登录的歌单暂不支持 |
| Android 品牌/后台播放/通知栏/耳机键/车载 | ⚠️ 已加入媒体前台服务、MediaSession、播放/暂停/切歌/进度通知控制，兼容性待真机验证；厂商独有实时活动需要品牌专项适配，无法保证通用 |

### 本次新增：强制更新、音源协议与安装目录

1. `UpdateManager` 读取 `https://www.nailong.link/nlmusic/aaabanbenhao.md`，**只有在远程校验出版本不一致时**锁定主界面；已验证的服务器版本写入本地以防离线绕过。更新页从 `gengxindizhi.json` 读取说明、多个下载渠道、可选的 SHA-256。
2. 用户选择渠道后自动下载 APK，检查文件格式、包名、`versionName`、递增的 `versionCode` 和配置的 SHA-256；下载完成后使用 Android 安装器打开，并提供“立即打开安装包”及“采用其他方式打开”。更新不能静默安装；需按系统要求授权安装未知应用。
3. 更新包保存到本机 `Download` 目录；安装仍由 Android 系统安装器完成，并遵循未知来源安装授权要求。
4. `UserApiEngine` 参照上传的 LX Music 用户音源事件协议，在不可导航的 WebView 中运行源脚本，使用受限 HTTPS 请求和 Android 加密桥获取播放地址。**它不是进程级安全沙盒**，正式发行前仍须审核第三方脚本；无有效音源时应显示错误而不是跳转浏览器。
5. 五平台的 metadata/singer/album/quality/hash 字段从 LX 适配；QQ、网易云、酷我、咪咕、酷狗签名代码在 `MusicSignatures.kt`。相关 API 并非官方公开稳定接口，**仍需在线和真机验证**。

**先前的线上检查记录（本次无法重新确认）**：曾报告 `yinyuan.md` 返回 404，`gengxindizhi.json` 的更新描述值缺少 JSON 双引号；当前环境尝试访问云端清单时，网页工具不支持其 `application/octet-stream` 内容类型，**不代表已确认当前为 404 或 200**。请先按 [完整服务器配置范例](docs/UPDATE_SERVER_EXAMPLE.md) 修复；客户端无法自动替你创建网站中的文件。

### 音乐数据/版权

- QQ 音乐、网易云音乐、酷狗音乐、酷我音乐、咪咕音乐各自拥有其品牌、商标、专辑封面、版权音乐。此项目**不是任何平台官方客户端**。
- 现阶段不提供付费内容、DRM 规避、未授权流媒体解密或盗链；提供本地授权音频播放。
- 外部平台接口非公开稳定 API、可能需要登录或随时失效；所有网络失败均有明确提示。
- Glasmio 原始源码许可为 Apache-2.0，LX 源码 `README.md` 含额外使用限制（包括非商业性质等），需阅读并遵守；保留全部上游授权文本，公开发布前核实商标、平台数据及素材许可。
- 原始 Glasmio 中的特殊字体为独立授权资产，本包未额外携带 Apple 字体。没有相关字体文件时使用 Glasmio 代码提供的回退效果，无法保证同原示例截图逐像素一致。

## 构建入门

具体步骤、真机安装、Git 提交与注意事项请看 **[零基础开发指南](docs/NAILONG_DEVELOPMENT.md)**。概要：

1. 安装 Android Studio、JDK 21、SDK Platform 37、Build Tools、NDK 27.1.x、CMake 3.22.1（版本以原始 Glasmio 项目的构建要求为准）。
2. 用 Android Studio 打开**本目录**，等待 Gradle 同步并安装缺少依赖。
3. 选中 `app` 模块执行 `assembleDebug`；默认 APK 在 `app/build/outputs/apk/debug/app-debug.apk`。
4. 连接 Android 13 或更新设备，开启开发者模式和 USB 调试，安装 APK。
5. 使用前先按 [服务器部署说明](docs/UPDATE_SERVER_EXAMPLE.md) 发布三个有效 HTTPS 文件；需合法、可用的 LX UserApi v2 音源才能测试在线播放。

命令行（在已配置 Android SDK/JDK 的电脑中）：

```bash
chmod +x gradlew  # macOS / Linux 首次执行前授权
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest
python3 tests/verify_project.py
python3 tests/check_optimizations.py
sh tests/check_playlist_links.sh
sh tests/check_catalog_kotlin.sh
sh tests/check_playback_retry.sh
node tests/check_user_api_bridge.js
```

Windows 将 `./gradlew` 改为 `gradlew.bat`。

## Git commit 建议

`fix: 完善ColorOS流体双主题适配、悬浮导航与迷你播放器联动、弹窗配色及开屏标题过渡`

## 上游来源与许可

- Glasmio: https://github.com/NEORUAA/Glasmio （`LICENSE`、`THIRD_PARTY_NOTICES.md`）
- LX Music Mobile: https://github.com/lyswhut/lx-music-mobile （`reference/lx-music-mobile/LICENSE`、`reference/lx-music-mobile/README.md`）
- 设计必须以**用户上传**的 Glasmio ZIP 为实际版本基准；这里列出的仓库链接只作出处标注，不能擅自用新版本替换。



## 本次 3.1 定向修复：导航、唱片墙、下载与活动上报

- 保留 `com.apple.android.music`、Android 13（minSdk 33）、3.1 版本及 Glasmio / COUI 双 UI。
- “我的”导入歌单使用导入方向图标；听歌统计的刷新进入顶栏；唱片墙只采用解码成功的真实封面，封面少时复用已有封面填满网格，完全没有封面时不显示空网格、不允许导出。
- iOS 液态玻璃紧凑播放器居中，搜索独立按钮加强材质填充，亮暗主题分别处理。
- 下载设置与歌曲列表按钮参考 Pride-lee/lx-music-mobile `src/core/music/downloadInfo.ts`、`downloader.ts`、`src/utils/download.ts`、`lrcTools.ts`；不更换 UI 框架，不跨平台或自动降音质。Android 13+ 通过 MediaStore 写入 Download 及其子目录，默认 `/storage/emulated/0/Download/NLmusic`；同名文件不覆盖，失败/取消清理临时文件。使用 CurrentMusicX 选用的 Android Jaudiotagger 3.0.1 处理歌曲标签、封面及歌词，标签失败保留音频并显示警告。
- 下载不代表拥有版权授权；只使用具有下载授权的音源。七档音质是否可用由当前音源声明决定，Hi-Res 的实际标识为 `flac24bit` 或 `hires`，不是 21 bit 的技术保证；服务器可能不提供相应音质，或不能从 URL 验证音质。
- 下载任务在应用进程内运行，跨页面/旋转保留；进程被系统回收或强制停止后不保证续传。本次未引入广泛文件访问权限。
- 活动记录默认编译到指定 HTTPS 地址 `https://www.nailong.link/nlmusic/nailong-analytics/public/api.php?action=ingest`，保留原有统计开关及隐私说明；禁用上报后停止提交。
- Git 提交说明：`feat(android): 优化液态玻璃底栏与唱片墙，新增七档音质下载设置及任务链路并配置活动上报地址`



## 3.1 启动闪退专项修复

修复下载文件命名模板在 Android ICU 正则引擎下的静态初始化异常；下载设置延迟初始化，旧连续闪退设备允许一次兼容启动，保留音乐数据与双主题。首屏稳定后延迟启用玻璃效果，异常 COUI 模糊不自动重试；下载列表减少额外背景采样，唱片墙可视时限并发加载。完整定位、实际 ICU 测试和未完成的真机验证见 `docs/NAILONG_3_1_STARTUP_ICU_REPAIR_REPORT.md`。

Git：`fix(android): 修复下载模板 ICU 初始化闪退并降低首屏及玻璃渲染负荷`


## 3.2 开发必看提示词

请严格按照我的要求进行生成/修复，软件的所有ui等设计风格/语言都必须参考我给你上传的Glasmio-main.zip、COUI-Kit-main.zip文件中的样式为准，禁止使用其他设计语言！启用经过 R8 Full 优化的 Release 发布版本！如有疑问请先提出，如无疑问，请将优化后的最终完整项目文件zip打包发我，其他地方别动，禁止修改其他任何代码！。


## 3.3 Release 签名兼容配置

继续复用本机原 Debug 签名配置，不生成或更换 keystore。仅对 Release 显式启用 V1（JAR/META-INF 签名文件）、V2 和 V3，兼容只检查传统签名文件的 APK 检测工具，保留 R8 Full 优化和原有业务/UI 源码。V4 保持原默认行为。不同 APK 的签名文件内容不可能逐字节相同，覆盖安装需要相同的签名证书。

Windows PowerShell：先执行 `.\gradlew.bat :app:signingReport`，比较 debug 和 release 的 Store、Alias、SHA-256；再执行 `.\gradlew.bat :app:assembleRelease`。使用 Android SDK Build-Tools 的 `apksigner verify --verbose --print-certs` 检查实际 APK 的签名方案及证书指纹。不要删除旧 debug.keystore，不要提交私钥文件至 Git。

本次依据 AGP 9.4 ApplicationVariant.signingConfig 及 SigningConfig 签名方案属性进行最小配置修改。未取得用户实际 APK、报错原文和本机签名证书，无法确认原报错原因；当前仅验证源码差异、ZIP 和已有源码回归脚本，尚未进行 Android Release 构建及实际 APK 签名验证。

## 汽水音乐 1049 专项诊断与会话边界修复（ChatGPT 辅助开发）

- 继续使用原有平台授权链路；不新增未经平台认可的客户端身份、签名、验证绕过或凭证导出方式。
- 修复验证分支错误码显示、失败/过期二维码清理和响应错误码格式检查。
- 登录弹窗在会话终止后提供“复制本次登录诊断”，仅记录受限的状态枚举、错误码、相对时间和计数；不记录账号、二维码内容、Cookie、token、请求地址、设备标识或响应原文。
- 当前仍未完成真实汽水账号授权联调，1049 尚未确认修复。本轮诊断用于确定失败阶段，不能证明服务端具体拒绝原因。
- 参考本地 Coda、libresoda、sodam、qishui-api、qishui-reverse-report，以及公开的抖音 Android 授权文档；没有把通用 OAuth 授权模块冒充汽水登录实现。

请严格按照我的要求进行生成/修复，软件的所有ui等设计风格/语言都必须参考我给你上传的Glasmio-main.zip、COUI-Kit-main.zip文件中的样式为准，禁止使用其他设计语言！启用经过 R8 Full 优化的 Release 发布版本！如有疑问请先提出，如无疑问，请将优化后的最终完整项目文件zip打包发我，其他地方别动，禁止修改其他任何代码！。


## 本次专项稳定性修复（2026-12）

基线：NLmusic 3.4 (7)。本次不擅自修改软件包名、最低 API、签名配置或发行版本号。

- 启动诊断边界增加针对性的 R8 保留规则，完整 R8 Full Release 优化仍开启。
- 播放选歌去重、最新请求优先、过期回调防护及取消预加载；歌词共享任务按等待者计数释放。
- 刷歌模式与歌词动画弹窗、桌面歌词设置使用 Glasmio/COUI 原有组件固定顶部操作区。
- 歌词默认动画为“动感波光”，保留用户已保存的动画选择；酷我负数时间标签、歌词编码、空结果与封面回退专项处理。
- 音源测速逐平台发起真实地址解析，排除脚本读取、目录搜索与媒体下载耗时；保留网络保护及授权链路。
- 批量导入限制、后台合并、封面预热限量；液态玻璃滑动期间暂停实时折射，静止后恢复。
- 更新启动图标、Android 13 单色主题图标和通知图标。应用内图标继续遵守 Glasmio/COUI 设计语言。
- GitHub Actions 增加桥接回归与 R8 Release 启动烟测；原签名和校验流程不变。

详细日志定位、修改清单、已执行测试、未验证项目及构建说明见
[本次专项修复与验证报告](docs/NLMUSIC_2026_12_RELIABILITY_REPORT.zh-CN.md)。
本次交付环境不能访问 Gradle 下载服务且无 Android SDK、原签名密钥，
因此没有实际编译或签名 APK；请通过既有 GitHub Actions 完成构建验证。


## Actions16 专项修复候选

本轮以 Actions15 完整源码为基线，保持 `applicationId=com.apple.android.music`、`minSdk=33`、原 Release 签名及 R8 Full 配置。实际改动、构建环境限制、回归测试结果、剩余项目与发行步骤见 [Actions16 交付说明](ACTIONS16_DELIVERY.zh-CN.md)。候选版尚未通过 Android SDK 编译与真机验收，不应标记为已验证正式发行版。


## Actions17 · 原版音效、图标及一级页面性能深度优化

以 Actions16 候选版为基线，保留固定必看提示词、包名、最低系统版本、Glasmio/COUI、R8 Full 与原签名流程。详见 [Actions17 交付及验收说明](ACTIONS17_DELIVERY.zh-CN.md)。本包尚未通过 Android 完整构建与真机联机验收。


## ChatGPT 辅助开发 · 固定必看提示词

请严格按照我的要求进行生成/修复，软件的所有ui等设计风格/语言都必须参考我给你上传的Glasmio-main.zip、COUI-Kit-main.zip文件中的样式为准，禁止使用其他设计语言！启用经过 R8 Full 优化的 Release 发布版本！如有疑问请先提出，如无疑问，请将优化后的最终完整项目文件zip打包发我，其他地方别动，禁止修改其他任何代码！。

## ChatGPT 辅助开发固定必看提示词

> 请严格按照我的要求进行生成/修复，软件的所有ui等设计风格/语言都必须参考我给你上传的Glasmio-main.zip（https://github.com/NEORUAA/Glasmio 项目源码）、 coui-coui17.zip（ https://github.com/suqi8/coui  项目源码）文件中的样式为准，禁止使用其他设计语言！启用经过 R8 Full 优化的 Release 发布版本！如有疑问请先提出，如无疑问，请将优化后的最终完整项目文件zip打包发我，其他地方别动，禁止修改其他任何代码！。

本软件代码由 ChatGPT 辅助生成；发行构建请使用现有 GitHub Actions 工作流和原签名密钥。

## Build65 专项候选：媒体入口、岛歌词、歌曲更多与刷歌

本版本基于 Build64，保持包名、Android 13 最低版本、Glasmio/COUI 风格及 R8 Full Release 配置。详细改动、25 项主机回归结果、真机验收清单及限制见 [Build65 专项交付说明](docs/NLMUSIC_BUILD65_DELIVERY.zh-CN.md)。尚未完成 Android SDK 编译与真机验收，请先通过 Actions 验证再发行。


## ChatGPT 辅助开发 · 固定必看提示词

请严格按照我的要求进行生成/修复，软件的所有ui等设计风格/语言都必须参考我给你上传的Glasmio-main.zip、coui-2.3.0.zip文件中的样式为准，禁止使用其他设计语言！启用经过 R8 Full 优化的 Release 发布版本！如有疑问请先提出，如无疑问，请将优化后的最终完整项目文件zip打包发我，其他地方别动，禁止修改其他任何代码！


## Build68 专项候选

详见 [Build68 交付及验收说明](docs/NLMUSIC_BUILD68_DELIVERY.zh-CN.md)。本包未完成 Android 编译与真机验收；界面语言与同播仍为部分实现/试验性功能，请勿直接作为正式发行版发布。
