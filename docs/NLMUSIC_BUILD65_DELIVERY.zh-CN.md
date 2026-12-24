# NLmusic 7.3.5 · Build65 专项候选交付说明

基线：用户上传的 Build64 CI Hotfix 完整源码。保留 `com.apple.android.music`、Android 13 (API 33) 起、Glasmio/COUI 组件、原 GitHub Actions 签名与 R8 Full。未擅自调整 `versionCode=8`、`versionName=7.3.5`；实际发布新安装包前，按仓库发布计划确定新的 versionCode，避免同版本覆盖或更新困难。

## 1. 闪退排查

报告来自 vivo（Android 16/API 36）。异常为主线程 `IllegalArgumentException`，调用链经 R8 混淆的 `ce1.v`、`o70.invoke`、`k10.T0` 及 Choreographer。报告没有有效的异常消息及对应版本的 mapping.txt，因此不能证明具体源码行。此前有网络失败和账号同步，RSS 为 1057776 KiB，但并没有足够证据判定它们就是根因或 OOM。

本轮针对可能的主线程 UI 参数异常路径进行加固：歌曲/歌单/封面流/播放队列/离线列表去重，下载副本使用路径标识防止误合并；封面布局宽度保护；刷歌分页范围、切换失效及队列状态保护；媒体进度边界与主线程调度；新增固定分类诊断而非记录原始异常内容。遇到同类报告请同时保留 Build64 的 Actions mapping 对应构建产物，使用 R8 retrace 还原堆栈再确认原因。

## 2. 歌词与显示

- 增加小米超级岛歌词、ColorOS锁屏岛歌词开关及设备/权限提示。
- 小米使用 NeriPlayer 所参考的 Focus API 1.4 焦点通知模型，跟随当前歌词、播放状态、封面与进度，提供停止清理、去重、重试退避及非小米设备降级。
- ColorOS 通过标准 MediaSession 的兼容歌词扩展字段发送行歌词、逐字时间轴和进度，兼容已有 ColorOS/ LyricInfo 配置。新开关可独立驱动歌词加载。
- 不修改系统白名单、系统应用配置或越权屏蔽系统通知。不保证任意 OEM ROM 的私有显示功能都会接收第三方媒体扩展；需要真实 HyperOS/ColorOS 支持、允许显示以及相应通知权限。普通设备仍使用原有播放及歌词流程。

## 3. 酷狗帐号

优先采用官方概念版会员业务线数据 `get_union_vip` (`busi_type=concept`)，对旧数据保留兼容。按 `svip`/`tvip` 区分概念版与畅听、选择同类型仍有效的最晚到期时间、按中国时区解析/展示、明确空业务列表与未返回状态，保留原账号和音效授权。没有登录真实账号验证线上接口；没有向参考项目第三方服务传递账号 Cookie。

## 4. 更多菜单与资料

SongRow 卡片末尾新增竖向更多按钮，长按与点击共用选择弹窗。封面、歌名、歌手、来源、时长为头部，操作按一行四项布局；收藏、下一曲、添加本地歌单、评论、查看歌手/专辑、下载沿用原业务；酷狗歌曲基于返回的元数据条件显示 MV，并新增成绩单与曲谱入口。成绩单支持平台展开、登录后的历史分页；曲谱支持乐器筛选及官方页面跳转；MV 支持资料和官方页面跳转。使用现有 COUI 样式，不复刻参考项目专有素材，不提供新的受版权保护音视频下载、曲谱复制或绕过授权的播放路径，也未实现参考项目完整内嵌 MV 播放器/弹幕。成绩单、曲谱、MV 界面不是逐像素相同，线上结构及各条链接须真机验证。

## 5. 刷歌、交互及媒体入口

刷歌默认列表，底部按钮以实际按钮中心为波纹起点、AGSL GPU 折射与 CPU 轮廓降级过渡到竖向 Pager；进入后才允许滚动到稳定页面时自动切歌，返回列表停止刷歌顺序托管，考虑前后台状态、减少动态效果与列表数据异步加载。实现依据 MD3Music 的波纹过渡思路重新适配原生 Compose，不是直接复用 Flutter 渲染管线；时长、折射视觉和驱动兼容性需真机对比验收。“预测性返回手势（试验性）”默认关闭；保留已有用户显式设置。主 Activity `singleTask`、统一 MediaSession/通知 PendingIntent、`onNewIntent` 不重建页面，以减少控制中心/灵动岛回到应用时的重载。如果进程已被系统终止或配置发生改变，仍可能正常重建。

## 6. 验证结果与限制

- `.github/workflows/build.yml` 所有 25 个前置主机回归步骤实际运行，通过 25/25；新增 17 个 JVM 可执行边界检查及 Manifest/源码接线检查通过。
- 新增 `Build65FeatureTest.kt` 真机/模拟器 instrumentation 回归（会员重叠到期、任务复用声明、独立歌词开关、歌曲 ID 区分），已纳入原 `connectedDebugAndroidTest` 测试发现范围，但本环境未运行。
- 本环境在尝试启动 Gradle wrapper 时下载 Gradle 9.6.0 失败：`Network is unreachable`，且没有 Android SDK。无法验证 Kotlin/Compose/Focus API 编译、APK 签名、R8 Full 输出或真机动画。此为候选源码，不是通过完整发布测试的正式发行包。
- 主机回归记录见 `NLMUSIC_BUILD65_TEST_LOG.txt`；源码修改清单见 `NLMUSIC_BUILD65_CHANGED_FILES.txt`。

## 7. 小白发布步骤

1. 新建测试分支，解压源码 ZIP 到仓库（不覆盖 `.git`，不更换签名密钥）。检查差异及 README。
2. 提交中文说明，例如 `feat: 优化闪退和媒体入口，新增系统岛歌词、概念版会员与歌曲更多菜单，重构刷歌过渡`。
3. 在 GitHub Actions 运行原构建工作流，确认源码编译、R8、Lint、测试及 release APK 签名检查全部成功。
4. 运行现有 Android 13–17 compatibility smoke 工作流（API 33–37；emulator 无 OEM 私有特性）。
5. 实机检查：原报告 vivo Android 16 复现路径、在线/断网切换、系统控制中心/通知反复进入、旋转/分屏、播放暂停与进度拖动、Xiaomi HyperOS 超级岛（通知授权/撤销）、ColorOS 锁屏岛（系统支持/播放结束）、酷狗账号有无概念版 VIP、歌曲菜单各入口和无数据场景、刷歌连续滑动/动画中退出/关闭动画、旧设置迁移。
6. 真机验收通过后再使用原签名与发布工作流打标签发布。R8 mapping 与实际版本匹配保存，供后续崩溃还原。
