# 奶龙音乐 Nailong Music

## 2026-11-23 启动闪退保护修复（本包最新）

- 将原有玻璃启动异常后的 **900ms 自动重试／15 秒超时** 改为持久安全回退：检测到上次玻璃前台会话异常中断，下次启动用 Glasmio 兼容材质，不再自动重新启用折射。
- 即使设置保留默认开启，新启动也先显示普通材质，待主页准备好后再以同步写盘的异常标记尝试开启玻璃；正常退后台清除标记，重新进入前台会再次设置标记。
- 兼容分支跳过 Glasmio 背景采样宿主、侧边栏采样监听，并提供安全模式提示与手动重新开启的入口；修改其他设置不会意外取消回退。
- 已运行 14 项纯 Kotlin/JVM 启动保护断言与原有源代码回归检查。**无真机 logcat、Android SDK 和 APK 构建验证，尚不能确定所有设备的实际闪退原因或保证完全消除。**

**[修复原理、变更文件、真机测试与日志采集说明](docs/NAILONG_GLASS_SAFE_START_2026-11-23.md)**。本包交付完整 Android 工程源码，**不是 APK**。


**Android 原生音乐平台 · 版本 1.0 · 源码开发版（仍需真机与在线接口验证）**

## 2026-11-22 本轮优化交付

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
- `versionName`：`1.0`，`versionCode`：`1`
- 最低 Android：**13 / API 33**
- `targetSdk`：37，`compileSdk`：37
- **界面技术**：完全基于所上传 Glasmio 的 Kotlin / Jetpack Compose 组件、动效与样式
- **数据协议参考**：所上传 LX Music Mobile 的在线元数据/榜单/歌单/音乐搜索适配器
- **重要说明**：目前是可继续开发的**源码预览工程**，**不是完成了全网免费正版音乐播放的 APK**。本执行环境没有 Android SDK/模拟器，因此已检查工程结构、对歌单链接解析执行独立 Kotlin 编译与用例测试，并模拟音源 JS 协议，但不能被声明为已完成 Android APK 构建或真机测试。

## 固定必看提示词（按用户原文逐字保留）

> 请严格按照我的要求进行生成/修复，软件的所有ui等设计风格/语言都必须以考我给你上传的Glasmio-main.zip（https://github.com/NEORUAA/Glasmio 项目源码）文件中的样式为准，禁止使用其他设计语言！，如有疑问请先提出，如无疑问，请将优化后的最终完整项目文件zip打包发我，其他地方别动，禁止修改其他任何代码！。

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

1. `UpdateManager` 读取 `https://www.nailong.link/nlmusic/banbenhao.md`，**只有在远程校验出版本不一致时**锁定主界面；已验证的服务器版本写入本地以防离线绕过。更新页从 `gengxindizhi.json` 读取说明、多个下载渠道、可选的 SHA-256。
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

`fix: 修复音源播放重试与缓冲超时，优化Glasmio紧凑播放器和横屏液态玻璃`

## 上游来源与许可

- Glasmio: https://github.com/NEORUAA/Glasmio （`LICENSE`、`THIRD_PARTY_NOTICES.md`）
- LX Music Mobile: https://github.com/lyswhut/lx-music-mobile （`reference/lx-music-mobile/LICENSE`、`reference/lx-music-mobile/README.md`）
- 设计必须以**用户上传**的 Glasmio ZIP 为实际版本基准；这里列出的仓库链接只作出处标注，不能擅自用新版本替换。

