# 奶龙音乐 v1.0 性能优化说明（2026-11-22）

## 目标与范围

根据用户提供的《奶龙音乐与 CurrentMusicX 性能对比分析》对奶龙音乐源码进行了**不改变功能模块、页面布局、歌源、播放模式、持久化数据格式及应用包名**的针对性性能优化。参考 CurrentMusicX 的状态更新边界设计，而不是照搬它的 UI 或模块。原 Glasmio 设计和用户的全部功能入口保持原样。

## 已实施的改动

1. **合并高频全局进度刷新**：删除 `MainActivity` 的 950 ms 循环和 `FullPlayer` 的 90 ms 全局循环。只有 `MediaPlaybackService` 周期性调用 `AudioPlayer.refreshProgress()`，前台约 350 ms、后台约 1200 ms；即时暂停、切歌、错误处理及生命周期保存仍可主动采样。播放器发布位置采用 250 ms 的有效变化阈值；拖动和跳转仍立即设置位置，退出进度仍保存精确值。
2. **系统音量与进度解耦**：`refreshProgress` 不再向 AudioManager 查询音量。用户拖动音量滑块时立即同步，系统音量变化广播和 Activity 启动时单独同步。桌面歌词继续以 320 ms 读取准确引擎时钟，但不再触发全局 Compose 状态或听歌统计。
3. **听歌统计后台写库**：`ListeningStatistics.observe/finish/restartSession` 只累计、入队，**不执行 SQLite IO**。独立单线程后台写队列批量事务提交，约每 10 秒或计入一次有效播放时提交；写入失败保留队列重试。统计读取、条数读取和备份恢复都通过同一队列串行化；备份与偏好设置仍在同一个恢复事务里。备份页面的统计记录数量也改为 IO 查询。播放状态变化时由 Media3 回调及时累计，减少停顿、切歌时遗漏。
4. **局部歌词时钟**：封面歌词和全屏歌词拥有只在相应页面可见、播放中、应用在前台时运行的 90 ms 局部插值时钟。离开页面/进入后台自动取消，不写全局播放器状态。全屏歌词 `derivedStateOf` 只在当前活动行改变时更新整体列表；逐字进度仅在当前行计算。`LyricLine.hasTimedWords` 缓存“逐词文本与整行一致”的校验；保留歌词翻译、罗马音、渐变逐字高亮、自动滚动和点击跳转。
5. **GPU 默认更保守**：新安装的实验性液态玻璃折射默认关闭，使用 Glasmio 轻量兼容材质；**已保存的用户开关值不被覆盖**，设置页原开关和启动失败保护完全保留。轻量材质下大标题折叠不再叠加实时 blur，但继续原有 alpha/scale 动画；用户主动开启完整玻璃时保留原模糊效果。
6. **减轻媒体通知负担**：通知和 MediaSession 元数据只在歌曲、播放状态、封面、时长或蓝牙歌词等实际内容改变时重新生成；拖动进度条不再持续上传相同的专辑封面/重复创建相同的通知。MediaSession 的进度/控制指令依旧更新。

## 已做离线检查

- `tests/verify_project.py`：完整源码结构与 Kotlin 基本词法平衡检查。
- `tests/check_optimizations.py`、`tests/check_2026_11_19_twelve_fixes.py` 等：原功能模块静态回归。
- `tests/check_performance_refactor.py`：新增 14 项性能边界和功能保留专项断言。
- `tests/check_lyrics_parser.sh`：39 项独立 Kotlin 歌词解析测试。
- 针对 `ListeningStatistics.kt` 使用本地 Android/SQLite 桩进行 `kotlinc` 编译与运行，覆盖时长/播放次数累计、跨曲、写队列、备份恢复与回滚；桩及输出保存在本地研究目录，不包含在交付包内。

## 仍需 Android 真机验证

本交付物是**完整可继续编译的 Android 项目源码**，不是已经证明 60/120 FPS 稳定的 APK。本环境没有 Android SDK 37/Gradle Android 工具链，也未提供实际手机的 FrameTimeline/Perfetto 轨迹，因此不能声称已在实机消除全部掉帧，更不能捏造性能提升百分比。

推荐在 Android Studio 中导入根目录，按项目 Gradle Wrapper 下载 SDK Platform 37 和依赖，执行 `:app:assembleDebug`、`:app:testDebugUnitTest`。然后用相同手机、release 构建、相同曲目分别比较：首页滚动、播放器进出、普通与逐字歌词、队列滚动、锁屏/蓝牙歌词、桌面悬浮歌词以及玻璃效果开/关。至少分别采样 30 秒，记录 FrameTimeline、主线程阻塞、GPU RenderThread、P95/P99 帧时间；同时验证暂停/快进/切歌后的听歌累计及备份恢复。

**保留的工程**：`app`、各 `glasmio-*` 模块、完整 `reference`、资源、测试、脚本、许可证和 Gradle 配置。只修改性能相关代码、相应的静态回归测试及本说明，不添加或删除任何功能模块。
