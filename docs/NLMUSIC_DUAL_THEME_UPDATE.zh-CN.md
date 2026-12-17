# NLmusic 7.3.5 双主题更新交付与验收

基线：用户上传的 NLmusic-7.3.5-source-fixed.zip；参考：用户上传的最新版 Glasmio-main.zip（0.1.7）、coui-coui17.zip（2.3.0）。本次不提升应用 versionName/versionCode，不修改应用包名、最低系统要求、音乐来源、网络、账号、播放、歌词、存储或签名策略。构建仍沿用原项目的 GitHub Actions。

## Release #48 自动取消：发行资源诊断与构建隔离（最新补丁）

用户提供的完整日志（1123 行）表明 Release 应用及六个 Glasmio 模块的 Kotlin/Java 编译已推进，Release 单测任务未报告失败，COUI/MaterialKolor compile/runtime 原始包与 AGP JAR 检查通过。签名构建步骤共 15m28s，最后在 lintAnalyzeRelease/minifyReleaseWithR8 阶段收到 The operation was canceled；未记录 OOM、缺失类、Gradle daemon 消失、超时或正式构建成功。用户确认未手动取消。原任务已配置 180 分钟及 cancel-in-progress: false；调用的 Build 工作流与 Release 的并发组名称不同。现无证据证明自动取消的根因。

此次只修改发行流程与其离线验收：
- Release ABI 预检增加 --no-daemon，避免在签名独立 Gradle JVM 启动时额外保留可复用 Gradle daemon。签名构建增加 --max-workers=2，以降低 Gradle 并发任务的资源竞争（不是 R8 内部线程上限，资源充分时可能延长构建时间）。保留 180 分钟、全部测试/Lint/ABI/R8/签名验证、禁用签名构建缓存、证书及 mapping 校验；并发组与版本不变。
- 新增标准库 Python 资源监测：预检前一次快照，签名构建每 30 秒及正常信号退出时尽力记录 UTC、耗时、CPU load、内存/交换空间、磁盘剩余、Java 总 RSS、可读取的 cgroup v2 内存事件。只记录固定字段，不读取进程命令行、环境变量、Gradle 原始日志或密钥文件；签名构建的监测进程使用清空的环境（只保留 PATH）。监测不改变构建的退出结果。
- GitHub Actions 尽力上传资源报告 Artifact nlmusic-release-resource-diagnostics（7 天），即使失败/取消也尝试。Runner 被强制终止或网络断开时，上传和最后快照仍无法保证；可查构建日志中的 [Release resources]。
- 增加真实监测程序快照、循环、信号退出、测试秘密不泄露的测试，以及签名构建模拟成功/失败启用监测两例；原 17 个发行校验用例全部保留，扩展至 19 个。验证诊断 artifact 仅包含 resources.jsonl。所有 29 组离线 CI 检查及 14 项双主题静态约束通过；本地真实 Gradle 下载失败，未验证新配置的实际耗时或自动取消是否消失。
- 提交新源码后需针对新 commit 手动 Run workflow，而不是重跑旧 #48 commit。如果再次失败，请提供 Summary 的取消说明及 Artifacts 中的 nlmusic-release-resource-diagnostics.zip（若未成功上传，请提供包含 [Release resources] 的日志）。无需提交任何 Secrets、原始密钥或签名材料。

应用、Glasmio/COUI 版本、Android13 最低要求、依赖、README 固定提示、Gradle R8 Full 和签名策略均与 Actions #50 交付一致。

## Actions #50 AndroidTest Compose API 导入修复（上一补丁）

用户提供的日志表明上一轮导航栏兼容修复后的应用已经完成 Debug Kotlin 编译并进入 APK 打包阶段。此轮唯一报告的 Kotlin 编译错误是 app:compileDebugAndroidTestKotlin 中 DualThemeSmokeTest.kt 第 19 行的 UNRESOLVED_IMPORT：`androidx.compose.ui.test.assertExists`。该无效导入是首次加入主题 UI 测试时引入的问题。

依据 [Android 官方 SemanticsNodeInteraction API](https://developer.android.com/reference/kotlin/androidx/compose/ui/test/SemanticsNodeInteraction)，assertExists() 与 assertDoesNotExist() 均为类的成员方法，不是包级扩展函数。删除错误导入，保留测试中的 8 处 assertExists()、2 处 assertDoesNotExist() 以及其他所有断言、交互和主题测试逻辑。对比上一交付 ZIP，AndroidTest 文件仅删除一行；扫描 app 与六个 Glasmio 模块的 558 个 Kotlin/Java 文件，无其他两种成员方法的无效导入。双主题源码契约检查新增相应禁止错误导入的规则，仍保留已有导航模式、ABI 和光学保护检查。

生产源码、README 固定提示词、Glasmio/COUI 版本、Gradle、Actions、应用包名/版本、Android 13 最低要求、签名策略与 R8 Full 配置均与 #49 修复包逐字节一致。没有省略 AndroidTest 编译或其他验收门槛。最新回归测试及实际 Gradle 尝试记录见测试日志顶部；完整 Debug、Lint、Release 和设备验证仍需 CI 完成。

## Actions #49 应用导航栏显示模式接口恢复（上一补丁）

用户上传的日志表明 6 个 Glasmio 模块已成功执行 Debug Kotlin 编译（包含上轮 Paint API 修复），应用 `app:compileDebugKotlin` 失败。共 18 条错误：`LocalNavigationTabDisplayMode` 4 条、`NavigationTabDisplayMode` 8 条，以及因 CompositionLocalProvider 参数无法解析产生的 6 条 Composable 上下文级联报错。两个符号是原 NLmusic 0.1.3 内置 Glasmio 的自定义兼容层，不是 Glasmio 0.1.7 上游提供的 API；这是初次升级遗留的兼容遗漏。

- 在 GlassBottomBar.kt 恢复原公开枚举 `ICON_AND_TEXT / ICON_ONLY / TEXT_ONLY`、默认 `ICON_AND_TEXT` 的 CompositionLocal，保持 MainActivity 现有四个调用原样。
- 在新共享导航内容渲染实现里真正应用枚举：默认图文仍走新版上游绘制路径，仅图标不组合文字且去掉多余顶部留白，仅文本不组合图标并恢复原文字尺寸和选中强调。文本模式在紧凑形变时保留身份文字，采用新版选中/替代内容 alpha 交接，避免叠字。横向新布局按实际可见内容测量宽度，默认测量公式不变。
- GlasmioFloatingSearch.kt 恢复组合式尾部导航项目的文本模式及锚点更新，原 NLmusic Melox 独立搜索按钮（始终使用搜索图标）保持不变。横屏原强制图标模式、COUI 导航、现存偏好键与迁移、播放页及其他业务逻辑未改动。
- 新增导航显示模式静态约束，新增 DualThemeSmokeTest 的三模式切换 Android UI 用例。29 组 Gradle 前检查在本地全通过，新增双主题源代码检查合计 13 项全通过。Android UI 用例编译/运行和修复后的应用 Kotlin 编译仍交由 CI；本地 Gradle Wrapper 下载仍因网络不可达失败。

本次没有更改 Glasmio 0.1.7、COUI 2.3.0、依赖版本、Compose BOM、Gradle/Actions 工作流或 R8 Full/签名配置。仅两处生产库文件及相关测试和文档变化。

## Actions #48 Compose 1.13 原生 Paint API 迁移（上一补丁）

用户上传的日志确认构建已进入 Debug 编译阶段，COUI/MaterialKolor 的 Release classpath 预检以及之前源码回归检查已通过；本次失败是 `glasmio-glass:compileDebugKotlin` 的 6 个 `DEPRECATION_ERROR`。AndroidX Compose 1.13 将旧的 `Paint.asFrameworkPaint()` 及 Compose NativePaint/NativeCanvas 类型别名提升为编译错误。上游推介的 Android 扩展属性是 `androidx.compose.ui.graphics.nativePaint`，直接返回 AndroidPaint 的现有原生 Paint 引用；无需创建 Paint、Bitmap 或额外渲染层。

- NavigationDropShadow.kt：两处 RenderNode 合成绘制 Paint 访问。
- render/highlight/HighlightModifier.kt：两处 Paint xfermode 访问。
- render/shadow/InnerShadowModifier.kt：两处原生 colorFilter/RenderNode 合成 Paint 访问。

六处均迁移为 `.nativePaint` 并导入对应扩展属性。原图层、混合方式、模糊、阴影参数、高亮着色器及现有 Paint 对象完全保留。全项目扫描 app 与六个 Glasmio 模块的 558 个 Kotlin/Java 源文件，无其他旧 API 调用或旧 Compose NativePaint/NativeCanvas 类型别名引用；新增源代码回归检查。Android 原生 android.graphics.Paint/Canvas 的本地别名是合法使用，未擅自修改。

官方依据：[AndroidX 上游变更说明](https://android.googlesource.com/superprojects/androidx/+/d72e9e5a338fd154b4c4fdac6e1c94fd81a95e12)、[Paint API 原生扩展属性](https://developer.android.com/reference/kotlin/androidx/compose/ui/graphics/Paint)。未降低 Compose BOM，未使用 DEPRECATION_ERROR 压制，未更改 Gradle 依赖、COUI、R8、签名、业务代码或 Actions 工作流。

本地测试记录见最新测试日志；Android 编译、R8 及真机性能仍须实际 CI/设备验证。

## Actions #47 MaterialKolor 发布坐标修复（上一补丁）

日志显示全部 COUI 组件已经解析到 2.3.0，但 MaterialKolor 解析图中只出现了 `material-color-utilities-jvm:6.1.0`，旧工程写的 `material-kolor-android:6.1.0` 没有成功解析。MaterialKolor 6.x 将旧单体拆分为 core 和各 UI 工具包适配器。Maven Central 已确认新版 [material-kolor-core-android:6.1.0](https://central.sonatype.com/artifact/com.materialkolor/material-kolor-core-android) 和 [material-color-utilities-jvm:6.1.0](https://central.sonatype.com/artifact/com.materialkolor/material-color-utilities-jvm)。根据 COUI 上传源码的依赖说明，保留同一 6.1.0 JVM 色彩引擎，并改为 Android Core 组件供既有歌词场景的 KTX 扩展使用。[上游扩展函数 API](https://docs.materialkolor.com/material-kolor-core/com.materialkolor.ktx/index.html) 确认了 blend、darken、lighten、toColor、toHct。

修复范围：app/build.gradle.kts 的显式依赖、别名替换和 ABI 检查；MaterialKolorAbiTest 增加已有五种 KTX 扩展与 HCT 引擎的联合测试；双主题静态检查增加新依赖及验证路径约束。依然检查 Release 编译/运行两个 classpath，原始 archive 与 AGP 变换 class JAR 两阶段的引擎类、KTX 包和重复类；任何未解析依赖直接打印坐标和失败原因。没有删除校验任务，不降级 COUI、不跳过 R8、不改变歌词配色调用或其他生产源码、不修改 Actions 工作流。

最新本地回归结果和 Gradle 验证限制见测试日志；实际 Release 二进制检查、Android APK 编译、R8 及 Android 单测仍需 GitHub Actions 执行。

## Actions #46 光学开关回归修复（上一补丁）

实际 Actions 日志中的失败项是 `check_actions24_targeted.py` 的 `optics switch controls effective enablement`。Glasmio 0.1.7 升级时遗漏了 NLmusic 原先在 `GlassSurface.kt`（导航透镜）和 `GlassMorphRenderer.kt`（形变渲染）里的不透明快速分支。已恢复这两条逻辑，关闭色散/光学效果并且无背景采样时，不再执行相应的玻璃光学渲染路径。旧 Actions24 断言保持原样，另在双主题源代码测试增加提前返回路径的回归约束。Glasmio/COUI 版本、应用业务代码、Gradle 与 Actions 配置没有因本补丁变化。

通过 JDK 21 编译器模块重新执行 Build 工作流进入 Gradle 之前的全部 29 组本地检查，最终 29/29 通过；Actions24 的 12 个 JVM 断言及 17 个源码断言均通过，新双主题测试 10 项通过。其余 Android 构建与设备测试仍须由 Actions/真机验证。下方初次交付的历史记录保留，最新结果见测试日志顶部。

## 1. Glasmio：0.1.3 → 0.1.7

对基线中 6 个 Glasmio 模块与新快照同名模块逐文件计算 SHA-256（包含模块构建文件，非最终改动清单）：

| 模块 | 原文件数 | 新文件数 | 内容变更 | 新增 | 移除 |
| --- | ---: | ---: | ---: | ---: | ---: |
| core | 9 | 9 | 3 | 0 | 0 |
| glass | 89 | 100 | 59 | 12 | 1 |
| icons | 9 | 11 | 3 | 2 | 0 |
| preference | 4 | 4 | 2 | 0 | 0 |
| scaffold | 31 | 41 | 20 | 10 | 0 |
| ui | 54 | 77 | 31 | 24 | 1 |
| 合计 | 196 | 242 | 118 | 48 | 2 |

76 个文件完全相同。逐项路径和新旧哈希见 [NLMUSIC_GLASMIO_017_DIFF.tsv](NLMUSIC_GLASMIO_017_DIFF.tsv)，版本间行为变更以随包的 [上游 CHANGELOG](Glasmio-0.1.7-CHANGELOG.md) 和 [MIGRATION](Glasmio-0.1.7-MIGRATION.md) 为准。比较范围是 NLmusic 实际内置的库，不包含旧参考包中不存在于 NLmusic 的示例应用、外部工具及图片。

- 0.1.4：冷启动绘制、背景重复录制、界面更新开销、导航和安全区等改进；增加 popover、tooltip 等。
- 0.1.5：可拖动滚动条、渐进模糊、跨窗口弹层、导航栈、手势与控制光效；使用 SFCompose 渲染图标。
- 0.1.6：修正导航透镜轮廓和固定位置效果更新。
- 0.1.7：接触融合、浮层背景以及动画状态读取改进；复用光学程序、mip 纹理及亮度采样，减少布局分配，调整菜单/搜索/弹窗/滑块/分段控件。
- 以新版本六个模块源码为主体，保留 NLmusic 的应用集成桥接：色散/折射偏好、可见页面装饰动画限制、滑动取消回调、顶部搜索对齐和空结果、颜色弹窗布局、菜单高刷新修饰符及语义图标映射。新图标静态目录由上游 SFCompose 0.1.2 数据在构建时打包，保留全量目录以防动态图标遗漏，未引入示例 APK 或其字体。
- 清晰度 0–4 的控制从旧 blur multiplier 改成新版 diffusion 0.5–1.0，保留默认清晰效果和逐级磨砂语义；光学效果的具体外观可能不同。系统、安全模式和滚动保护仍可暂停或关闭高级材质。主题切换时记忆 Material 色彩方案。
- 透镜渲染沿用上游硬件支持检测以及默认几何复用，非默认折射系数才构造调整后的几何。新增控件并未擅自替换无关业务页面。

## 2. COUI：2.1.0 → 2.3.0

原工程仅使用 Maven 的 COUI 2.1.0 Android AAR（未内置旧 COUI 完整源码，用户也未提供旧 COUI ZIP）。因此不能逐行比较两份 COUI 完整树；依据旧工程依赖/调用、新版源码及其 [官方升级说明副本](COUI-2.3.0-UPGRADING.zh-CN.md) 分析 2.1→2.2→2.3。

- 2.2：系统字体、ColorOS 深色风格、libhwui 风格的阴影及材质校准；滚动容器的交叉方向裁剪行为更新。
- 2.3：Chip 恢复普通填充；增加 LocalPanelMaterialBlur；Backdrop 的画面与捕获共用一次录制并避免自采样；滚动中的光晕、滑块、滚动条减少每帧重组；预测性返回、鼠标滚动、焦点描边、弹窗重开及 insets 等修正。
- 保持原本 Maven Android-only 依赖管理，四个 COUI 组件统一 2.3.0。将 MaterialKolor engine 统一 6.1.0，依据新源码迁移 DynamicScheme 类路径。CI 检查两个 Release classpath 里的版本、必需类以及重复类，避免 R8 隐藏二进制缺失问题。
- 删除额外的全页 graphicsLayer，让捕获与页面共用录制；光晕改由绘制时读取 scrollOffsetPx；给已有安全采样的弹出层提供 Panel/Popup 模糊上下文。NLmusic 自定义确认框仍使用明确的不透明配色和原窗口布局，不强制模糊。
- COUI 原默认关闭材质模糊设置保留；仅在安全条件满足时提供捕获和模糊。滑块处理非有限值及无效范围，避免错误状态传播。品牌专属全局字体/深色策略由参考库处理，NLmusic 没有加厂商白名单。
- 未将最新版 COUI 源码重复内置成自建库；构建需 Maven Central 能解析上述版本。本地未验证 Maven 发布、R8 或 APK 成功。

## 3. 测试记录及验证边界

见 [NLMUSIC_DUAL_THEME_TEST_LOG.txt](NLMUSIC_DUAL_THEME_TEST_LOG.txt)。Build workflow 的 29 组脚本中，17 组成功（其中新增双主题源代码契约 9 项全通过），12 组因本地无 javac 而未运行到断言。附加历史静态脚本存在基线已有失败，未借本次 UI 变更修改无关业务。
新版 COUI 的命名参数与当前调用已进行源码级比对，但不能代替 Kotlin 编译和运行。
实际尝试 Gradle Debug、AndroidTest、单元测试、Lint 与 Release 任务时，Gradle Wrapper 下载失败（Network is unreachable）。本地无 Android SDK/NDK、JDK 编译器、Android 模拟器及真机；因此没有生成 APK，没有验证 R8 编译、UI 运行、掉帧数字或各品牌系统的真实兼容性。

新增 DualThemeSmokeTest：Glasmio 与 COUI（关闭/开启受保护的模糊）的共享按钮点击和异常滑块范围；由 Android compatibility 工作流在 API 33–37 上运行。Build 工作流编译测试 APK，并覆盖各 Glasmio 模块的 JVM 单测以及既有独立消费者测试。所有这些 Android/Gradle 验收均必须在 GitHub Actions 进一步运行，本地未通过这些门槛。

## 4. GitHub 小白操作指南

1. 先备份自己的 Git 仓库，建议从现有代码建立独立分支（如 dual-theme-update）。解压本文件，将根目录内容覆盖到该分支的工作目录，保留自己原本的 .git 目录及仓库 Secrets；对于报告明确移除的文件，也应删除旧副本。最终变更清单见 NLMUSIC_DUAL_THEME_CHANGED_FILES.tsv。
2. 在仓库目录执行：

```bash
git status
git add -A
git diff --cached --stat
git commit -m "feat(ui): 同步 Glasmio 0.1.7 与 COUI 2.3.0 并优化主题渲染"
git push -u origin dual-theme-update
```

3. GitHub → Actions → Build；等待全绿。下载 Debug 构建报告及 APK。若依赖下载、编译、单测或 Lint 失败，先查看第一条真正错误，不要跳过 R8 预检查，不要添加广泛的 -dontwarn 来掩盖问题。
4. 手动运行 Android 13–17 compatibility smoke，等待各 API 的测试结果。请在实际手机验证 iOS 液态玻璃开关/清晰度/浅深色，高速滑动列表、搜索、键盘、菜单、颜色设置及切换主题；COUI 模糊启用/关闭、暗色与系统字体、滚动光晕、菜单、导航及确认框。覆盖 OPPO/OnePlus、vivo、Xiaomi、Samsung、Pixel 及至少一台中低端 Android 13；再测横屏、折叠屏、刷新率和省电模式。记录 Perfetto FrameTimeline / JankStats、冷启动和长时间滚动帧耗时，不以主观流畅度代替数据。
5. 所有测试通过后，用原签名执行 Actions → Nailong Music Release 手动构建；原 release.yml 仍由 Build 验收约束，并使用原 ANDROID_KEYSTORE_* Secrets、ANDROID_SIGNING_CERT_SHA256 校验及 R8 Full。若要发正式 GitHub Release，再按既有流程创建未使用的 v 标签、确认应用 versionCode 适合覆盖安装。本轮保留 versionName=7.3.5、versionCode=8，不自动发版、不上传 Git、未替换签名或密钥。

可阅读根目录 THIRD_PARTY_NOTICES.md 和随包授权声明，确认引用项目及所含第三方资产的分发授权范围。
