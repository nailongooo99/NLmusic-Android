# NLmusic 3.4 · Immersive Artwork 沉浸式播放器候选版

**交付性质：真实修改源码，尚未经过 Android 编译及真机验收。不是 APK 或正式发布版。**

## 1. 工作范围

按照用户上传的《NLmusic — Immersive Artwork 沉浸式歌曲播放页全面重构工程》Markdown 指令，在原始 Actions25 Candidate 工程上独立实现新版竖屏沉浸式播放路径。对照 CurrentMusicX 的封面合成、控件与歌词设计思路，没有直接导入其整个播放器或 ViewModel，也没有新增网络服务或修改播放引擎。

原工程版本号、包名、签名配置、Gradle 配置、工作流、播放内核、媒体服务、音源解析、备份格式均保持不变。此版本没有对这些功能做 Android 运行验证，不能据此宣称完全没有运行时回归。

## 2. 实现内容

| 范围 | 候选实现 |
| --- | --- |
| 播放器入口 | 保留 FullPlayerSheet / FullPlayerContent；新增竖屏 COVER 分支，旧模式可回退 |
| 高清封面 | 复用现有图片与本地封面缓存；按视口宽度请求 1200 或 1600px 解码上限；缩略图过渡、全宽等比裁切 |
| 封面融合 | 独立 Offscreen 图层、33 点 smoothstep 透明度采样、DstIn 蒙版；消融终点跟随下部内容实测位置 |
| 动态色彩 | 64×64 采样、24 个色相区间、透明度及下部区域权重、饱和度和亮度限制、32 项有界缓存、后台提色 |
| 对比度 | 白色前景与调色板中较亮背景的合成对比度估算；另设高对比度开关 |
| 动态背景 | 独立渐变色场及低频环境色运动；暂停、不可见、弹窗、系统关闭动画时停止或降级 |
| 顶部导航 | 透明导航、真实系统栏、局部可读性保护、系统文本分享 |
| 歌曲信息 | 左对齐歌名、歌手、长标题详情、原有歌手入口 |
| 三行歌词 | 上下文与当前句、原有歌词时钟和逐字绘制、翻译/罗马音、淡入淡出、加载失败重试 |
| 快捷功能 | 收藏、评论、睡眠定时、音效/音源优选、更多；不伪造收藏或评论数量 |
| 评论 | 复用 MusicDetailApi.comments；热门/最新、分页、真实数据、空态、失败重试；不支持时禁用 |
| 进度条 | Canvas 4dp/6dp 轨道、预计算光束蒙版、真实副歌区间、播放位置、拖动预览、单次提交 Seek、取消清理、RTL、辅助功能 |
| 时间与音质 | 已播放/剩余时间；使用实际音质元数据，未知或缓冲时显示音质入口 |
| 播放控制 | 五列无容器控件、现有四种 PlaybackMode、播放/暂停、上一曲/下一曲、队列 |
| 队列 | 底部覆盖式 Dialog，复用 QueuePane 的播放、移除、播放模式功能 |
| 更多 | 复用 PlayerSourceSpeedRow / PlayerDownloadAction；桌面歌词、歌词设置、完整/纯净歌词、经典模式入口 |
| 手势 | 封面区域方向判断、下拉跟手与回弹、横向进入完整歌词；Seek 区域独立 |
| 共享元素 | 保留原有方形转场；长形目标新增按真实宽高重新裁切及蒙版变化的飞行动画 |
| 多设备 | 竖屏满足条件才启用新版；特殊窗口、横屏、折叠屏、大字号和启动恢复状态沿用原有兼容布局 |
| 设置 | 复用 UserData.updateSettings / SharedPreferences，无需重置既有配置 |

## 3. 新增设置

位置：设置 → 播放设置。

| 字段 | 默认 |
| --- | --- |
| immersivePlayer 沉浸式封面播放器 | 开启 |
| immersivePalette 封面动态取色 | 开启 |
| immersiveMotion 环境流体动画 | 开启 |
| immersiveSeekGlow 进度条光束 | 开启 |
| immersiveChorus 副歌进度标记 | 开启 |
| immersiveThreeLines 三行歌词预览 | 开启 |
| immersiveRemaining 显示剩余播放时间 | 开启 |
| immersiveHighContrast 沉浸式高对比度控件 | 关闭 |

启用新版的初始条件为：竖屏、宽度至少 320dp 且小于 600dp、高度至少 600dp、字体缩放不超过 1.25、无分隔铰链、非启动兼容恢复。条件来自候选设计决策，需在真机上根据屏幕密度、应用内缩放和实际 Insets 调整。高清封面为自动策略，不提供单独的分辨率选项。

## 4. 测试结果（不是 Android 构建结果）

| 验证 | 结果 |
| --- | --- |
| 新增 Kotlin/JVM 配色、对比度、蒙版、区间、RTL、光束测试 | 通过 |
| 新增源码接线检查 | 11 项通过 |
| Actions25 COUI 恢复策略 | 266 项可执行断言通过 |
| Actions25 源码回归 | 18 项通过 |
| Qishui 播放时钟及诊断 | 通过，含 48 项诊断断言 |
| 歌词显示策略 | 31 项通过 |
| 逐字歌词扫光 | 通过 |
| 变更 Kotlin 文件的 Kotlin PSI 语法解析 | 9 个文件通过；不等同于类型检查或 Compose 编译 |
| check_player_settings_regressions.py | 原版及改版同样失败：旧评论检查 |
| check_playback_regressions.py | 原版及改版同样有 6 项失败 |
| check_coloros_style.py | 原版及改版同样 ValueError: substring not found |
| check_lyric_display_integration.py | 原版及改版同样 ValueError: substring not found |
| check_playback_retry.sh | 原版及改版同样在 PlaybackRecoverySessionTest.kt 第 28 行失败 |
| check_targeted_player_offline.sh | 本次运行被执行时限中断，没有取得通过/失败结果 |
| ./gradlew --offline :app:assembleDebug | 实际尝试；Gradle Wrapper 下载失败，UnknownHostException: services.gradle.org |

未修改旧回归脚本或放宽旧测试断言。具体日志位于 docs/immersive-validation/。

## 5. 尚未完成的验收和限制

- 缺少原工程所需的 Gradle 9.6.0、本地 Android SDK API 37.1 / NDK 及依赖缓存，网络无法解析 Gradle 下载地址。未完成 Kotlin/Compose 类型检查、Android 资源链接、APK 构建。
- 未取得四张参考类型的真实 Android 渲染截图、交互录屏、Macrobenchmark/Perfetto Trace、60/90/120Hz 帧率、真机内存及功耗数据；没有用静态设计稿冒充验收结果。
- 新版主要针对普通竖屏封面页。完整歌词页沿用现有高级歌词舞台及其布局，并非已完成统一的沉浸式双页手势 Pager；进入/返回的连续过渡、横屏、平板和折叠屏的新风格均需后续实际设备验证与完善。
- 共享元素蒙版、跟手拖动、队列 Dialog、TalkBack、系统状态栏及 Seek 取消行为已进行源码实现，但尚未验证 Android 实际触摸分发与动画表现。
- 色彩策略目前使用加权 HSL 色相量化；并非完整 OKLCH 色域映射。对比度测试针对生成的调色板估算，不是逐像素的实际屏幕 WCAG 审计。明暗混合封面的顶部对比度需要真机继续调校。
- 1200/1600px 是解码请求上限，图像原始分辨率及原有下载大小限制仍决定最终清晰度。没有新增动态视频封面、真实缓冲轨道或平台点赞数，避免虚构数据。
- 歌词辅助文本空间不足时优先保留当前句；未实现所有可选高级设置（例如隐藏状态栏、自动隐藏控制栏、独立封面构图模式和独立高清档位）；切歌动画的中断表现仍待验证。
- 设置默认启用新版是依据上传的方案作出的设计决定；如发现运行问题可在播放设置中关闭，恢复经典路径。不要把本候选包直接当作正式发行源码，先完成构建和真机回归。

## 6. 变更清单

### 修改的既有文件
- `app/src/main/java/com/apple/android/music/FullPlayer.kt`
- `app/src/main/java/com/apple/android/music/MusicModels.kt`
- `app/src/main/java/com/apple/android/music/Screens.kt`

### 新增的源码与测试文件
- `app/src/main/java/com/apple/android/music/player/immersive/ImmersiveArtworkPolicy.kt`
- `app/src/main/java/com/apple/android/music/player/immersive/ImmersivePlayerArtwork.kt`
- `app/src/main/java/com/apple/android/music/player/immersive/ImmersivePlayerOverlays.kt`
- `app/src/main/java/com/apple/android/music/player/immersive/ImmersivePlayerScreen.kt`
- `app/src/main/java/com/apple/android/music/player/immersive/ImmersiveSeekBar.kt`
- `tests/ImmersiveArtworkPolicyTest.kt`
- `tests/check_immersive_player_integration.py`
- `tests/check_immersive_player_offline.sh`

## 7. 本地复验

在具备原工程要求的 Android SDK、NDK、JDK 21、Gradle 依赖的环境下，解压完整源码包并在项目根目录执行：

```bash
bash tests/check_immersive_player_offline.sh
bash tests/check_actions25_targeted.sh
bash tests/check_nlmusic_playback_clock.sh
bash tests/check_lyric_display_policy.sh
bash tests/check_timed_lyric_sweep.sh
./gradlew :app:assembleDebug
```

然后使用 Android Studio 或真机安装 Debug APK，分别复验冷灰人像、白色雪景、低饱和蓝色、暖铜色、缺失封面及极端高饱和封面。检查封面尾部是否存在分割线、系统栏对比度、文本重叠、真实播放和音源状态、切歌与 Seek、折叠屏与横屏回退、播放页收起后动画是否停止。验证后再考虑发布。

原始输入 SHA-256：
ac5550208bce293867012b187a62ba6fc43d44f25047447d5747cfda2894fccf
