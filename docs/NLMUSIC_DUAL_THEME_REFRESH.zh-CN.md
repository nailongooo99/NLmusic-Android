# NLmusic 双主题升级候选版说明

## 1. 范围与结论

输入：NLmusic 7.3.5 完整源码、Glasmio-main（CHANGELOG 0.1.7）、COUI-Kit-main（CHANGELOG 17.0.2-alpha2，2026-12-16）。

本次是**有范围的兼容回移与分阶段迁移候选版**，不是两个上游库的完全替换，也不是经过 Android 编译或真机性能认证的发布版。保持包名 `com.apple.android.music`、minSdk 33、versionName 7.3.5、versionCode 8、原有签名/发版流程和 R8 Full 配置。没有修改网络音乐、登录、播放核心、下载、数据库、账号及隐私逻辑。

## 2. Glasmio 对比

基线 `gradle.properties` 为 0.1.3，但当前内置代码包含许多 NLmusic 专用修改，不能用纯上游 0.1.3 代替它。以实际源码哈希逐一比较六个模块：

| 模块 | 相同 | 内容不同 | 上游新增 | 仅 NLmusic |
|---|---:|---:|---:|---:|
| core | 6 | 3 | 0 | 0 |
| glass | 29 | 59 | 12 | 1 |
| icons | 6 | 3 | 2 | 0 |
| preference | 2 | 2 | 0 | 0 |
| scaffold | 11 | 20 | 10 | 0 |
| ui | 22 | 31 | 24 | 1 |
| 合计 | 76 | 118 | 48 | 2 |

完整逐文件差异和本次处置见 [NLMUSIC_DUAL_THEME_FILE_COMPARISON.zh-CN.md](NLMUSIC_DUAL_THEME_FILE_COMPARISON.zh-CN.md)。

0.1.7 的变化包括：局部背景采样/光学材质、共享 mip 和色彩空间、菜单及控件手势、导航及横屏、弹层与键盘、滚动/回弹、排版及组件 API 等。0.1.7 改用了归一化 glassDiffusion；原宿主还有 clarity、色散、折射及色差开关，不能用新单一参数覆盖原有偏好。保留原图标映射、高刷 PopupFrameRate、NativeControlLensFieldPlane、原生 JNI、NDK、设备启动安全策略和原 Release SDK 工具链。

本次主要回移：
- LiquidMenuContour 单解析轮廓仅计算 25/96 条独立射线，剩余对称镜像；仍对双轮廓/离散采样走全独立计算，不声称整页 GPU 或 FPS 提升相同比例。
- 单椭圆路径直接绘制；Tapback 空轮廓和路径合并失败保护。
- NavigationContactField 直接 ByteBuffer 复用、同窗口屏幕变换矩阵惰性创建、Shader cache 成功交换后归还旧 lease，避免编译失败时重复租借。
- 新版曲线凸性快速路径、ShapeProvider 字号缩放缓存失效，保留本地形状与光学参数。
- 标题和侧栏预览应用固定循环 AGSL 动画模糊及有界输出；原兼容/关闭折射走平台模糊，AGSL 构建抛出 RuntimeException 后按线程记忆失败，避免逐帧重试。
- 横向控件手势让出纵向滚动，接管后持续消费，处理手指交接及节点退出取消；保留独立的业务提交回调。
- 更新 grouped 背景色与重排留白，保留现有高刷、滚动暂停捕获和样式切换逻辑。
- 仍未迁移：整套 0.1.7 原生光学/mip/backdrop 重构、全局新 diffusion API、导航和横屏布局重构、sheet/menu 系统重写、完整新组件目录。不能标记 Glasmio 已完整升级至 0.1.7。

## 3. COUI 对比

原项目引用 `io.github.suqi8.coui.kmp:coui-*-android:2.1.0` 四个 Maven 依赖；本轮未提供旧 coui-coui17.zip，不能逐字节复原旧库源码。新版为另一套源码与公开 API（`com.itos.coui`），按已有调用方、上传的新版源码/CHANGELOG/接口文档逐类比较。17.0.2-alpha2 相对 alpha1 的三个模块源及公开 API 无额外变化；相对 17.0.0/17.0.1 则有开关和 120 Hz 弹簧修复、进度条、浮动材质复用、按钮/输入重构、导航指示器和取消修复等。

| 旧功能入口 | 新参考公开入口 | 实际迁移 |
|---|---|---|
| Button、IconButton | button.Button、CouiButtonDefaults | 普通按钮/符合约束的图标按钮/独立弹窗操作；保留特殊长按、尺寸和画面配色路径 |
| BasicComponent、HorizontalDivider、PreferenceCategory | layout.Item、Divider、text.Text | 常规列表/开关行、分隔线及分组标题；特殊自定义 leading 保留 |
| Switch | switch.Switch | 行唯一 toggle owner，thumb 拖动提交，读用户震动设置 |
| Slider | slider.Slider | 新滑动及触感；本地扩展取消回调，保留范围与设置草稿 |
| SegmentButton | segmentbutton.SegmentedControl | 普通分段选择与 release commit；特殊选中配色和自定义动画保留 |
| IntentSlider（迷你播放器） | progressbar.ProgressBar | 非紧凑只读播放进度；不启用锥光或按压扩展，紧凑进度维持 draw-only |
| COUITheme/ThemeController | theme.CouiTheme | 由宿主已有色板/Monet/深浅色兼容桥接，不清空偏好 |
| FloatingNavigationBar / NavigationRail | navigation.NavigationBar | 暂保留旧悬浮底栏与轨道；新版采样要求 API 34+、独立兄弟背景与 renderer 生命周期 |
| TopAppBar/ToolbarFloatingSearchBar | topappbar.*、search.SearchBar | 暂保留旧折叠标题和搜索弹层，避免双背景捕获和坐标回退 |
| OverlayDropdownMenu/OverlayDialog | menu.Menu、dialog.Dialog、sheet.BottomSheet | 暂保留旧弹层及键盘焦点、输入值契约 |
| TextFieldValue | textfield.TextField / TextFieldState | 暂保留旧受控 IME 选择、密码变换等契约 |
| Card/Squircle | layout.Group、shape.CouiShape | 保留原卡片与封面一致的外轮廓，以免新旧叠层裁剪不一致 |

将新版 core Android `coui/src/main` 源码与资源及 MPL-2.0 许可/NOTICE 引入私有 `:coui-kit` 模块。没有引入新版 demo、全量图标模块或 Material3 适配模块；已有图标与特殊控件继续走原 host。新旧 COUI 仍同时在依赖图中，R8 可以剔除未用实现，但最终 APK 大小与依赖资源冲突必须通过构建验证。新接口不再引入 Oplus 私有依赖。新的普通控件不新增背景捕获；着色器仅在原 guarded material 已启用且处于允许绘制的页面时可运行；关闭材质或不采样行按钮用非 Shader 路径。启动兼容回退仍保留。

## 4. 构建使用

Actions 已保留并更新 `.github/workflows/build.yml`、`release.yml` 和 `android-compatibility.yml` 的 SDK 安装参数（同时保留 37.1 / Build Tools 36.0.0，新增上游要求的 37.2 / Build Tools 37.0.0）。Gradle wrapper、AGP、JDK 21、NDK 30、原证书校验及签名 Secrets 保持不变。新的 COUI 模块不进入 Glasmio Maven 发布配置。Build 工作流新增源码检查和两个 Glasmio 单元测试类；Release 工作流先调用 Build 验证，再进行原有签名 R8 Full Release 构建。

本地（已安装 SDK、JDK 与 Gradle 依赖环境时）：
```bash
bash ./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug --console=plain
bash ./gradlew :glasmio-glass:testDebugUnitTest --tests "*LiquidMenuMorphMotionTest" --tests "*RuntimeShaderPoolTest"
bash ./gradlew :app:verifyMaterialKolorReleaseClasspath --console=plain --no-configuration-cache
```
真实签名发行请使用已有 Release workflow，勿用本地 debug 密钥覆盖原签名。首次验证先推非 tag 分支，直到 Build 与 Android compatibility 通过，再按原发行规则设置适当的 versionName/versionCode 和 tag。源码未擅自改版本号。

## 5. 验证记录（本次实际运行）

- 新 `tests/check_dual_theme_refresh.py`：20 条源码/资源检查通过。
- 原 `check_actions17_candidate.py`、`check_actions24_targeted.py`、`check_actions25_targeted.py` 通过。
- 原 `check_github_release.py`：17 条模拟发行编排用例通过，非真实 APK/apksigner。
- `check_coloros_style.py`（历史断言缺少旧设置标题）与 `check_startup_safety_source.py`（3 条历史断言失败）在未修改的输入源码上同样失败；未修改测试掩盖旧失败。
- `check_glass_startup.sh`、`check_actions16_policies.sh`、`check_actions24_targeted.sh`、`check_actions25_targeted.sh` 因本机缺 kotlinc/javac 无法执行。
- 尝试运行 `gradlew --version` 时，下载 Gradle 9.6.0 报 Network is unreachable；本环境也无 Android SDK。尚未执行 Android 编译、Lint、Android JVM 单元测试、R8、APK 安装或帧时实测。不承诺零卡顿、所有品牌无崩溃，也不把源码检查当运行通过。

## 6. 上线前真机验收

至少 Android 13/14/15+，Pixel、三星、OPPO/一加/真我、小米/Redmi、vivo 的若干可用设备；60/90/120 Hz、深色/浅色、系统大字体、低功耗、屏幕旋转、多窗口、IME、反复切换 UI；玻璃效果关闭和兼容锁两种状态须分别测试。
重点：启动后首次打开菜单、列表快速滑动与多次切页、分段选择取消、滑块父级抢占及返回、开关一触一提交、登录输入、播放切换、迷你进度、长按、搜索退出、R8 签名升级。用 Perfetto/Android Studio System Trace 与应用现有 FrameMetrics 看主线程、RenderThread、GPU、丢帧、内存，而不是只看帧率上限。目标 60 Hz 帧预算约 16.67 ms、120 Hz 约 8.33 ms；设备调度及渲染实际可能不同。新增/旧 shader 路径均需真机验证。

Git commit 建议：`perf(ui): 回移 Glasmio 0.1.7 渲染优化并接入新版 COUI-Kit 常用控件，保留 R8 Full 发布与兼容回退`
