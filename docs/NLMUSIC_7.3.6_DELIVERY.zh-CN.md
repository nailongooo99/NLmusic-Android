# NLmusic 7.3.6 定向修改交付（候选源码）

基线：NLmusic-7.3.5-Build69-Candidate.zip。仅修改曲谱展示、界面语言、同播及必要的版本、说明、验证脚本；未替换现有平台账号、音源解析、下载、签名库或 Glasmio/COUI 主题库。

## 1. 版本与发行

| 项目 | 值 |
|---|---|
| applicationId | com.apple.android.music |
| minSdk | 33 (Android 13) |
| versionName | 7.3.6 |
| versionCode | 9（基线为 8，递增以便覆盖升级） |
| 检测链接 | https://www.nailong.link/nlmusic/7.3.6banbenhao.md |
| release | minify + shrinkResources + R8 Full；保留原签名脚本 |

已有 .github/workflows/build.yml、release.yml、android-compatibility.yml、Gradle Wrapper 与 scripts/build_signed_release.sh 均在包中。build.yml 新增 7.3.6 专项验证；旧版 HTTP 和资源硬编码断言改为与实际新协议、资源调用对应。README 顶部保留指定必看提示词。

## 2. 曲谱

参考已授权的 md3Music 的 lib/modules/sheet/song_sheet_sheet.dart。延续 0.65 初始高度、0.4–0.9 可拖动范围、四个乐器筛选、列表、难度及谱者信息；使用项目自带 Glasmio/COUI 色彩及控件。H5 谱面改用与参考 WebView 类似的移动视口，剩余区域占满，加载和错误使用覆盖层，避免改变 WebView 可用高度。净化规则缩小到明确推广、评分与占位元素，不再通配隐藏所有 top_bar、one-page-toolbar 和通用 dialog，保留谱面、调性、分页、原曲及交互相关 UI。安全限制仍为第一方 HTTPS，不注入特权 JS Bridge、不绕过访问授权。

该改动为源码层面的布局修复；未访问远程曲谱，也未在安卓真机上比较截图，不能保证官方 H5 实时版本全部按钮或视觉像素级一致。需以实际可授权访问的谱面验收。

## 3. 本地化

基线六套资源，每套约 66 项；新六套 keys 校验一致，覆盖主要设置项、部分弹窗、菜单、导入导出、播放、下载、歌词、统计、账号、Accessibility 文案、曲谱及同播状态。引用 NeriPlayer 的部分可匹配跨语言资源，其余采用人工语义翻译。选择菜单使用原始值回调，仅翻译可见标签；设置搜索可匹配已翻译名称并保留中文键。系统语言通过 Android LocaleManager 选择。

仍有旧模块静态中文、动态插值提示、平台服务返回的原文、系统授权界面及第三方 H5。未达到 100% 全页面覆盖；资源键一致也不是覆盖率指标。保留此前的部分覆盖提示。需后续完成完整文案清单、动态格式资源化及逐页面母语审校，尤其俄文长文本和小屏/大字体布局。不要自动翻译用户歌名、歌词、歌单名、账号信息或协议字段。

## 4. 同播 v2 实现

- 主控仍使用 NSD 发现和明确批准；服务类型升级为 _nlmusic-v2._tcp.，使用 TCP 6767；旧版本客机不能加入新协议。
- HTTP GET / 仅提供网页入口，GET /ws 完成标准 Upgrade。时钟、控制状态和音频均走 WebSocket 长连接。旧 /join、/state、/audio、/leave HTTP 接口与 Range 音频转发删除。网页与安卓均不获得原音源地址、密钥、账号 Cookie。
- 四时间戳：offset=((t2-t1)+(t3-t4))/2；RTT=(t4-t1)-(t3-t2)。本地单调时钟；滑动窗口选低 RTT 样本，平滑估计；异常样本丢弃。
- 从现有 Media3 解码 PCM 链路末端采样，且只共享允许的当前音频；每约 20 ms 一帧，16-bit little-endian PCM，单声道/双声道、8–192 kHz。帧头为大端序：magic(NLP2)、epoch、sequence、rate、channels、hostTime(double, ms)、payloadLength。
- 主控与安卓客机共同用 AudioTrack，按相同播放时间线输出；网页使用 Web Audio API AudioBufferSource，估计输出时间映射。主控给原 Media3 音频链路写等长静音以保持其进度时钟。同播期间关闭交叠淡入淡出，避免多个解码器同时推送。
- 缓冲根据 RTT、抖动动态请求，主控统一采用 180–800 ms 延迟，显著变化重建 epoch；端侧有界排队、过期帧丢弃、慢连接隔离及 AudioTimestamp 漂移修正。暂停、切歌、跳转、格式变化重置队列。客机保留播放入口拦截，音频焦点丢失或耳机断连退出。
- 限制：该候选仅支持 1 倍速及进入 PCM16 单/双声道 DSP 链路的音频；不保证直通、DRM、浮点/多声道、厂商特殊路由、蓝牙硬件及全部后台策略。原播放在不支持格式时仍可继续，但客机可能无声。应用界面进度与实际同步声音存在公共缓冲时差。房间当前按原 Activity 生命周期管理，界面销毁会退出。暂不保证透明自动重连。WS 是本地明文协议；仅在可信局域网内使用，不向公网转发端口；所有被共享内容须由用户拥有分享权利。
- 零延迟不符合网络与声学实际条件：目标是降低听感上的设备间相对偏差，而非清除每台设备的绝对输出延迟。UI 的 RTT/偏差/Drop 不是声学实测；不得用它宣称毫秒级同步或零延迟。

## 5. 验证

运行 tests/check_nlmusic_736.sh：四时间戳、异常 RTT、动态缓冲范围、PCM 帧编码/解码及截断/坏帧拒绝，六套 XML 资源键与占位符一致、版本/R8、网页脚本语法和不使用 HTTP 轮询的源码检查。
Android 构建已尝试执行 ./gradlew :app:compileDebugKotlin --offline --console=plain；环境没有 Gradle 9.6.0 缓存，网络无法连接 services.gradle.org，未进入 Kotlin 编译；没有 Android SDK、模拟器或实体安卓设备，故不能提供通过编译的 APK 或设备性能声明。

## 6. 提交前验收清单

1. GitHub Actions Build：Debug 编译、单元测试、lint、Release duplicate class checks；Release 需用户自己的原签名 secret，禁止更换签名。先跑工作流再打 v7.3.6 标签。
2. Android 13/14/15/16/17 分别在横竖屏、小屏、大字体及折叠屏下检查曲谱四筛选、关闭、列表、官方 H5 分页/调号/原曲、遮罩、退出返回及加载错误。
3. 逐一切换简中、繁中、英语、日语、俄语、韩语，检查设置、主页、搜索、我的、弹窗、账号、播放器；记录仍未本地化的静态、动态文案及截断。
4. 同一 Wi-Fi 上用至少两台安卓设备及一个网页（Chrome/Safari）测试待批准、拒绝、暂停、跳转、换曲、断网、切后台、音频焦点、耳机断连。用**自有/授权测试音频**和独立麦克风录音测量各扬声器真正的相对输出偏差，多次统计中位数、P95 及异常次数。蓝牙额外测试，不把 RTT 作为声音延迟。
5. 网络弱网、突发丢包、慢设备、二十四连接上限、拒绝后重入房间应专项验证；跨品牌重点包括 HyperOS、ColorOS、OriginOS、One UI、原生 Android 的后台与本地网络限制。

## 建议 Git 提交说明

feat: 升级 NLmusic 至 7.3.6，修复曲谱展示并扩展界面本地化，重构 WebSocket 时间戳 PCM 同播及发行验证

## GitHub Actions #74 修复（7.3.6 版本号不变）

- 原 Release31 测试要求在 Screens.kt 直接出现“猜你喜欢”“音乐榜单”；多语言资源化后这些文案已在默认语言 XML 中，导致误报。
- tests/check_release31_requested.py 使用现有 ui_resource_source.resolve_static_ui 还原静态资源调用，并明确检查搜索历史、推荐列表和音乐榜单的实际入口、长按删除及分组。未调整应用业务源码、发行配置或版本号。
- 重新按 GitHub Actions 的 bash -e -o pipefail 方式运行 build.yml 所有 30 组 Android SDK 安装前的检查，全部通过。此次仍不代表 Android 编译、R8 或真机测试完成。
