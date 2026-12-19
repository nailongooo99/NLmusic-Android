# NLmusic 7.3.5 · ColorOS 流体 / COUI-Kit 定向迁移交付

## 1. 交付状态

这是基于用户上传的 `NLmusic-7.3.5-15项优化-源码候选.zip` 的完整项目源码候选，不是已通过 Android 编译和真机验证的正式发行包。本轮没有生成 APK，也没有声称已达到无掉帧、全品牌兼容或全量 UI 迁移。

新版参考 `COUI-Kit-main.zip` 的 CHANGELOG 标注最高版本为 `17.0.2-alpha2`（2026-12-16）；该版本是预览版，库模块源码与 alpha1 相同。旧参考 `coui-coui17.zip` 属于 suqi8 的 Compose Multiplatform 项目，README 示例使用 2.3.0；NLmusic 原项目实际声明的旧 Android 依赖为 2.1.0。二者不能直接当作同一个库的版本号升级。

## 2. 两个参考项目对比

| 维度 | coui-coui17 | COUI-Kit-main |
| --- | --- | --- |
| 上游 | suqi8/coui | ItosEO/COUI-Kit |
| 包命名 | `io.github.suqi8.coui.kmp` | `com.itos.coui` |
| 架构 | Compose Multiplatform，多平台源集 | Android Jetpack Compose 核心 + 可选 M3 适配、图标 |
| 模块 | core、ui、preference、icons、blur、nav、navigation3-ui、shader、squircle | coui、coui-material3、coui-icons |
| 许可 | Apache-2.0 | MPL-2.0，第三方代码各自保留许可 |
| 主题 | COUITheme / ThemeController / 动态色 | CouiTheme / CouiColorScheme / CouiStyle，可选 M3 桥接 |
| 动效 | 原 COUI 组件动效及跨平台渲染后端 | Android 原生公开 API、独立运动通道、120Hz CouiSpring 修复 |
| 材质 | LayerBackdrop 与 COUI Blur | CouiBackdrop、浮动渲染器、采样范围裁剪、缓存和分层 |
| 底栏 | FloatingNavigationBar / Accessory / Item | NavigationBar / Action / Item；新版选中指示器、图标模式、拖动触感及取消修复 |
| 设置控件 | BasicComponent / Switch / SegmentButton / Slider | Group 等容器及 Switch / SegmentedControl / Slider，主题角色与独立手势 |
| 音乐进度 | IntentSlider | ProgressBar，缓冲、交互、锥光可选，支持 Android 13 |
| 按钮 | Button / IconButton | Button 的 RowScope 内容槽、统一胶囊布局与可选材质 |
| 搜索、弹窗、顶栏 | ToolbarSearchState、OverlayDialog 等 | 新 SearchBar、Dialog、CollapsingTopAppBar 等，生命周期及参数不同 |
| 系统门槛 | 多平台库，具体组件能力各异 | 核心 API 31+；ProgressBar API 33+；背景采样/浮动导航等 API 34+ |

新参考的 CHANGELOG 还记录了：底部面板首帧与投影资源复用、手势取消和回弹修复、菜单轮廓光和长正文滚动、IME 与小窗安全区、RTL 锚点、Material 色调角色、输入框 API、Nav3 预测返回以及其他组件变化。完整上游历史原文保存在 `coui-kit/UPSTREAM_CHANGELOG.md`，不把未接入的上游改进称作 NLmusic 已生效的改进。

### 可复核的逐文件比较

- 旧参考包文件数：1581；新参考包文件数：595。
- 同相对路径同字节：0；同路径不同字节：21。
- 仅旧包存在的路径：1560；仅新包存在的路径：574。
- `COUI_REFERENCE_FILE_INVENTORY.tsv` 列出两个项目每个文件的路径、状态与 SHA-256。路径迁移会显示为 old_only / new_only，不能据此断言所有这些文件都是独立新增或删除的功能。该清单是完整的文件级差异索引，不是逐行语义等价证明。

Glasmio 参考也已检查：NLmusic 内置模块与上传的 Glasmio-main 存在既有定制差异。本轮保留原 NLmusic 的 Glasmio 源文件，不用参考包覆盖它们。

## 3. 本轮实际代码修改

| 范围 | 实际迁移内容 |
| --- | --- |
| `coui-kit/` | 本地引入上传快照的 core 源码和资源；181 个上游源文件/资源 SHA-256 验证一致。单独适配宿主 Gradle 构建，保留许可和来源声明 |
| `ColorOsUi.kt` | 在 ColorOS 作用域桥接现有主题模式和配色到 CouiTheme；轮廓光遵循现有材质开关，不改 Glasmio 作用域 |
| `ColorOsWidgets.kt` | 普通按钮、开关、满足条件的 32/40dp 分段选择器、无取消回调的设置滑条使用新版组件；保留原特殊配色、主题回退、外部动画、取消回调路径及触感设置 |
| `Screens.kt` | 展开态迷你播放器只读进度使用新版 ProgressBar，关闭锥光和按压背景展开，不在此处主动编译锥光 shader；紧凑态保留原 draw-phase 进度 |
| `AppVisualRoles.kt` | ColorOS 图标改为新版 Icon 渲染，保留现有图形映射、尺寸、无障碍说明和 iOS 图标 |
| Gradle / Actions | 独立 :coui-kit 模块、保留现有发布脚本；上游核心 compileSdk 37.2，原 app 与 Glasmio 37.1；CI 安装两个 SDK |
| README / notices | 更新用户要求的固定提示词、来源、MPL 许可和交付状态 |

所有原始 app/src 文件中仅以上四个 Kotlin 文件发生修改；音乐播放、音源、账号、歌词、下载、业务数据、Glasmio 实现等未被本轮改写。原版本号 7.3.5 / versionCode 8、包名 com.apple.android.music、最低 API 33、现有签名方式及 R8 Full 配置保留。

## 4. 性能与兼容边界

- 新版 Switch、Slider 等所使用的新版运动通道及缓存实现来自原始 COUI-Kit 源码，不是手工仿造。适用组件受益于上游高刷修复；旧导航等仍不受该修复自动覆盖。
- 新按钮、滑条、分段控件均不请求页面 backdrop。启动兼容回退、COUI GPU 回退或开发者材质禁用时，相关着色器控件走旧路径。只读迷你进度不启用锥光；紧凑进度仍在绘制阶段更新。
- 新 Switch 与 Slider 遵循原应用触感开关。特殊分段颜色、外部动画、不同固定高度和取消回调等维持旧路径。
- 新版核心公开 API 不依赖 OPPO 私有 SDK；不能据此保证所有 OEM 的 GPU、低内存、小窗、字体缩放及省电模式都表现一致。
- 旧版浮动底栏、侧栏、搜索动画、顶栏、背景录制、特殊输入框、弹窗、部分卡片/特殊播放器控件尚未完成迁移。新版 NavigationBar 需要独立的 CouiBackdrop 并要求 API 34+；不能将旧 LayerBackdrop 强转或在旧录制路径上盲目叠加新录制层。应在完整编译和真机性能基线建立后作为单独迁移阶段完成。
- 无实际 Perfetto / FrameTimeline / JankStats / 设备 GPU 帧时间数据。不能承诺主/UI 线程永不卡顿。旧路径继续保留，也不能宣称彻底移除了旧设计依赖。

## 5. 实际验证

详见 `COUI_KIT_TEST_LOG.txt`。已执行本轮完整上游源哈希和集成静态检查、7.3.5 专项回归、17 个模拟发行编排用例。四个历史静态检查失败已在原始源码包复现，未为了通过检查而删除或修改它们。完整 Gradle 构建因 `UnknownHostException: services.gradle.org` 中断；本环境没有 Android SDK，未执行 Android 编译、Lint、真实 R8、APK 安装和真机验收。

## 6. GitHub Actions / 初学者验收

1. 解压最终 ZIP 到一个新目录，保留隐藏的 `.github` 目录。
2. 在现有仓库创建测试分支（不要直接覆盖已发行的主分支），复制解压后的项目文件至该分支工作目录。
3. 用 Git 查看 `git status` 和 `git diff`。确认没有将本地密钥、密码或 `local.properties` 提交到仓库。
4. 提交并推送：
   ```
   git add -A
   git commit -m "refactor(ui): 接入 COUI-Kit 17.0.2-alpha2 并迁移 ColorOS 流体常用控件"
   git push
   ```
5. GitHub Actions 的 Build 应完成 Debug 编译、单元测试和 Lint；失败先看日志，不要发布正式标签。`Android 13–17 compatibility smoke` 可手动启动 API 33–37 的模拟器验证（是否有对应镜像，以 CI 实际结果为准）。
6. 在已有签名 Secrets 和证书指纹不变的前提下手动运行 `Nailong Music Release`，下载 Artifact 验证。Release 沿用 `scripts/build_signed_release.sh`、minify、资源收缩、R8 Full 和签名校验。
7. 真机测试：ColorOS、OriginOS、HyperOS、One UI、MagicOS、原生 Android；至少覆盖 API 33 和 34+、60/90/120Hz、深浅色、字体缩放、横屏/分屏、触感关闭、节电/材质关闭、滑条取消与来回拖动、长列表滑动和冷启动。使用 Perfetto 的 FrameTimeline 检查卡顿，重点观察新控件首次点击、首次绘制及播放器更新。
8. 所有检查完成后，才由维护者决定是否提升正式版本号和创建新发行标签。当前保留 7.3.5，不应覆盖原已存在的同名版本标签。

本轮 Git 一句话：`refactor(ui): 接入 COUI-Kit 17.0.2-alpha2 并迁移 ColorOS 流体常用控件`
