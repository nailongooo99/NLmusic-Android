# 奶龙音乐 v1.0：本次定向优化与验证报告

> 源码基准：用户上传的三个 ZIP。本次变更集中在 `app/`、本报告、`README.md` 和测试脚本；保留 Glasmio 模块与 LX 参考项目，不批量替换其原创设计与代码。该工程是源码交付，不包含编译验证过的 APK。

## 需求与修改位置

| 需求 | 修改文件 | 已完成的源码工作 | 仍需要验证的事项 |
| --- | --- | --- | --- |
| 1 歌单/榜单详情卡顿 | `Screens.kt` `MusicApi.kt` | 歌曲列表按 `LazyColumn.items` 虚拟化；缩略图 4 并发、24 MiB LRU、失败 5 分钟退避，榜单/歌单卡片短时缓存 | 在 100/300 首列表中测 60Hz/120Hz 帧率；手机内存峰值 |
| 2 平台分类、缺封面和酷狗域名 | `MusicModels.kt` `MusicApi.kt` `MusicCatalogAdapters.kt` | 按 LX 限制实际存在的分类（网易云无推荐）；移除 `www2.kugou.kugou.com` HTTPS 请求；修复酷狗嵌套元数据，酷狗/酷我缺失封面按 LX pic.js 惰性查找 | 在线接口必须逐平台检查状态码、TLS、封面解析；无封面则显示 Glasmio 风格占位符 |
| 3 下方液态玻璃音频条 | `Screens.kt` `MainActivity.kt` | Glasmio `GlassSurface(Capsule())`、拖拽弹簧/阈值切歌；与原导航栏 compactProgress 同步尺寸/位置 | 透明材质 GPU 兼容、横向手势与滚动冲突、各厂商全面屏安全区 |
| 4 详情歌曲封面 | `Screens.kt` `MusicCatalogAdapters.kt` | 每个懒加载歌曲行前独立封面，缺图时再尝试来源专属获取 | 上游未提供专辑封面时无法凭空生成真实封面 |
| 5 搜索和视频 | `MusicModels.kt` `Screens.kt` `MusicCatalogAdapters.kt` `MainActivity.kt` | 删除视频搜索类型；歌曲/歌单分页、逐行封面、手动“加载更多”，五平台对应页码/偏移 | 服务端可能需要 Cookie/签名；结果是否完整需实际比较服务端总数 |
| 6 全局缩放 | `MusicModels.kt` `MainActivity.kt` `Screens.kt` | 60%—120% UI 密度倍数，持久化设置，Glasmio 对话框和滑块 | 极端字号、系统无障碍放大、横屏/折叠屏布局 |
| 7 收藏 icon | `Screens.kt` | 全局统一爱心绘制，未收藏空心、收藏实心红色 | 无障碍可读性与触控反馈 |
| 8 热搜 | `MusicCatalogAdapters.kt` `MainActivity.kt` `Screens.kt` | 参照 LX 五个平台各自的热搜 API + 错误提示 | 各平台可能随时变更接口/签名 |
| 9 我的歌单导入 | `PlaylistLinks.kt` `MusicModels.kt` `MainActivity.kt` | Glasmio 链接输入框、平台选择、类型识别，保存到本机并可删除，支持五平台公开链接和数字 ID | 短链、私密列表、需登录列表未提供自动导入 |
| 10 本地音频导入 icon | `Screens.kt` `MainActivity.kt` | 换为 Glasmio 内置向下箭头图标，与原界面语言一致 | 各 Android 文件选择器对 audio MIME 的返回行为 |
| 11 Android 系统媒体组件 | `MediaPlaybackService.kt` `AudioPlayer.kt` `MusicRuntime.kt` `AndroidManifest.xml` | MediaSession、媒体前台服务、音乐通知、进度/上一曲/下一曲/播放暂停；Activity 退出后应用级音源解析不依赖被销毁的 Compose 作用域 | 真实 Android 13+ 锁屏、通知、控制中心、蓝牙耳机、MIUI/HyperOS、ColorOS、OriginOS、HarmonyOS 等设备实测；厂商专有实时活动无法用标准 API 保证实现 |
| 云端音源 | 保留 `RemoteSources.kt` `UserApiEngine.kt` 逻辑 | 默认请求 `https://www.nailong.link/nlmusic/yinyuan.md`，逐行读取 HTTPS `.js`；默认参与播放解析且不在 UI 提供关闭按钮，同时保留用户自定义源 | 服务器配置、证书、有效脚本及授权范围；不保证第三方脚本安全 |

## 已执行的离线测试

- `python3 tests/verify_project.py`：**48 项通过**，涵盖 Manifest、包名、Android 13 minSdk、Glasmio/LX 引用、源码基本结构和云端音源约束。
- `node tests/check_user_api_bridge.js`：**通过**，模拟 LX UserApi v2 init/event/request/buffer/musicUrl 回调。
- `sh tests/check_playlist_links.sh`：**15 项通过**，使用本地 Kotlin 编译器实际编译 `PlaylistLinks.kt`，覆盖 5 个站点及不安全 URL 拒绝。
- `python3 tests/check_optimizations.py`：**25 项通过**，验证新增模块各自存在、核心实现位置和遗漏回归。
- `sh tests/check_catalog_kotlin.sh`：**通过**，使用 Kotlin/JVM 编译器对**真正的** `MusicApi.kt` 与 `MusicCatalogAdapters.kt` 进行离线编译（仅用简化的 Android/JSON/模型桩代替运行库），额外验证缩略图链接规范化、无效网易云筛选、空搜索行为。**它不是完整 APK 编译。**

**并未执行成功完整 Android 编译。** 当前执行环境没有 Android SDK/Gradle 分发缓存/设备模拟器，也无法实际进入各厂商定制系统。音源清单的网页访问出现 `application/octet-stream` 内容类型限制；酷狗 HTTPS API 也无法通过此处的网络工具直接确认响应。因此没有证据能保证“所有接口已经完全修好”或“所有手机都兼容”。实际交付是有针对性的源码优化和可复现测试，不是经真实设备认证的 APK。

## Android Studio 新手验证步骤

1. 解压源码 ZIP 到纯英文路径（如 `D:/NailongMusic`），只在 Android Studio 中打开 `NailongMusic-v1.0` 项目根目录，不要打开 `app` 子目录。
2. 安装 Android Studio 及 JDK 21，并按项目提示安装 `compileSdk 37`、NDK/CMake。首先等待 Gradle Sync 成功；若同步失败，保存 **Build Output 的完整第一处错误**，不要先修改上游 Glasmio 源码。
3. 菜单 **Build → Make Project**，再运行 `:app:assembleDebug`。APK 如成功生成位于 `app/build/outputs/apk/debug/app-debug.apk`。
4. 在 Android 13、14、15+ 真机中依次：从首页打开榜单/歌单看滚动是否明显掉帧；依次切换 QQ/网易云/酷狗/酷我/咪咕；检查图片与报错；搜索 35 首以上的词后加载第 2 页，核对去重；导入五种平台链接；收藏/取消；把缩放调到 60% 和 120%；拖动迷你播放器向左右切换。
5. 播放本地授权音频，锁屏后确认通知和媒体控件；关闭 Activity（不要强制停止应用），确认后台播放/切歌；对当前五大厂商及定制 ROM 再分别检查权限和省电限制。
6. 从一个**有权限、可信赖**的音源脚本开始联机验证。禁止绕过 HTTPS 证书校验；第三方元数据和播放地址应遵守服务条款/版权授权。

## 兼容性边界

- Android 标准 MediaSession 可以让系统显示媒体通知和控制，但**不能**让任意厂商定制的“灵动岛/实时活动”都出现相同 UI；部分品牌需要专有 SDK/白名单/系统版本支持。
- 本项目是使用上传的 Glasmio 组件；系统不支持其 GPU 折射时会回退到 Glasmio 的非透明材质，不应因此引入另一套设计语言。
- 所有非公开音乐平台元数据 API 都可能变更；客户端只能记录失败和安全回退，无法保证其永久可用，也不应跳过证书校验。

## 2026-11-17：针对本次播放错误、酷狗 TLS 和横屏的补充修复

- `AudioPlayer.kt` / `app/build.gradle.kts`：将原来的 `android.media.MediaPlayer` 替换为 AndroidX Media3 ExoPlayer 1.11.1（依照上传 LX Music 的 Android ExoPlayer 方向），使用 `DefaultDataSource` 对 SAF 本地 `content://` 和 HTTPS 在线音频分别选择数据源，启用 HLS、解码器回退、音频焦点和耳机拔出暂停；失败信息带 Media3 错误码并写入 `NailongPlayback` 日志。
- `MusicRuntime.kt`、`UserApiEngine.kt`、`assets/lx-user-api-bridge.js`：对在线流失败进行一次受限恢复；切换品质/源，拒绝重用失败的 URL；支持老音源的 HTTP 链接**只升级为 HTTPS**（不放开 Android 明文网络或 TLS 校验）；异步解析请求带代次标记，JS WebView 通过 Mutex 串行处理，单个音源超时后继续尝试其他源。
- `MusicApi.kt`、`MusicCatalogAdapters.kt`：删除仍在酷狗歌单分类中使用的 `mobilecdnbj.kugou.com` 请求，榜单、榜单歌曲改为 `m.kugou.com` JSON 接口；歌单分类尝试 `mobiles.kugou.com` 的 HTTPS category 接口。**此类上游非公开服务能否返回数据尚未联机证实**。
- `Screens.kt`、`LocalArtwork.kt`、`MediaPlaybackService.kt`：歌曲行加粗显示平台名，优先显示提供方真实封面或本地音频嵌入封面；迷你播放器收缩前后均为 Glasmio 的长胶囊玻璃条，保留封面、歌手、歌名与进度；媒体通知同样提取本地专辑封面。服务器缺少图片时仍会安全回退为占位图。
- `MainActivity.kt`、`Screens.kt`、`AndroidManifest.xml`：横屏导航变为靠右竖向玻璃胶囊，并添加切换位移动画；所有玻璃组件仍来自原始 Glasmio 源码。不同厂商 GPU、导航栏安全区、旋转过程仍需人工验收。
- `RemoteSources.kt`：维持 `https://www.nailong.link/nlmusic/yinyuan.md` 的隐藏常开音源清单及用户自定义源并存设计。

另加入 `python3 tests/check_playback_regressions.py`；`node tests/check_user_api_bridge.js` 现模拟 HTTPS 链接和 HTTP→HTTPS 升级。新增测试只验证结构与协议约定，**不是** APK、模拟器或真机播放通过。较早章节中的原始测试数量和限制以本补充节及实际命令输出为准。
