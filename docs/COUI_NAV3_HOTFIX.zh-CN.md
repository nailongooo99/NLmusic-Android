# NLmusic 7.3.5 — Navigation3 构建冲突修复

## 问题
用户提供的 Build #54、Release #51 日志均显示同一重复类错误：
`top.yukonga.miuix.kmp:miuix-navigation3-ui-android:0.9.3` 与
`androidx.navigation3:navigation3-ui-android:1.2.2` 同时提供 `androidx.navigation3.scene`、`androidx.navigation3.ui` 类。
前者来自原有 Glasmio scaffold；后者由上一轮 COUI-Kit 模块声明的官方 navigation3-ui 1.2.1 依赖引入（日志中的实际解析版本是 1.2.2）。
并非签名、最低 Android 版本或 R8 的报错。

## 修复
- 保留 Glasmio 原有 Navigation3 UI 提供方和 Navigation3 runtime，避免破坏其专用导航 API。
- COUI-Kit 当前已接入的普通按钮、开关、滑条、分段选择器、图标及进度条不引用可选 `com.itos.coui.navigation3` 包。
- 将该包四个 Kotlin 文件原字节移动至 `coui-kit/upstream-only/src/main/java/com/itos/coui/navigation3/`。该目录不属于 Gradle 默认编译源集。删除 COUI-Kit 的官方 Navigation3 UI 依赖，不做全局排除、不替换 Glasmio 的实现。
- 显式加入 `androidx.activity:activity-compose:1.13.0`，因为 COUI-Kit 的 `CouiTopAppBarDefaults.kt` 仍使用 `LocalActivity`，不能依赖已移除的传递依赖。
- 保持全部 181 个上游文件的原 SHA-256，并在静态检查中验证归档位置及编译源集隔离。CI 在常规编译前增加 Debug/Release 的 AGP 重复类检查。
- App Kotlin、Glasmio、原签名、R8 Full、minSdk 33、包名及版本号不变。没有改动 UI 样式或业务逻辑。

## 更新方法（任选其一，不要同时应用两次）
### 方法 A：Git 补丁（推荐，针对上一轮 COUI-Kit 源码）
在旧项目的 Git 工作目录中，将交付的 `.patch` 放在仓库外，确保工作区干净：
```
git status
git apply --check ../NLmusic-COUI-Nav3-hotfix.patch
git apply ../NLmusic-COUI-Nav3-hotfix.patch
git add -A
git commit -m "fix(build): 隔离 COUI-Kit 可选 Navigation3 适配并修复重复类冲突"
git push
```
如 `git apply --check` 失败，先核对仓库是否与上一轮源码一致，不要强行应用。

### 方法 B：完整 ZIP
解压后同步至现有 Git 仓库，保留 `.git`。若采用复制覆盖，必须手动删除旧目录 `coui-kit/src/main/java/com/itos/coui/navigation3/` 中以下四个文件（新归档目录中的同名文件必须保留）：
- BackMotionState.kt
- BackTransitions.kt
- CouiBackPreset.kt
- PredictiveBackNavDisplay.kt

仅在 GitHub 网页上传新增文件不会自动删除旧路径，必须同时提交四个旧路径的删除。否则新静态检查会主动报错。
提交后先看 Build 工作流中的 `COUI-Kit source integrity and migration checks` 和 `Check Debug and Release duplicate classes`，再看编译/Lint。通过后手动运行 Release 工作流；原签名 Secrets 不需要修改。

## 验证边界
本地实际通过 181 个源码哈希、Navigation3 隔离检查、14 项原集成检查、7.3.5 专项回归和 17 项模拟发行编排测试。Gradle 下载仍被 DNS 阻断（UnknownHostException: services.gradle.org），本地也缺少 Android SDK；未执行真实依赖解析、重复类检查、完整编译、R8 或真机验收。本修复针对日志所示的冲突，不能保证后续编译无其他错误。详细命令与原始输出见 COUI_NAV3_HOTFIX_TEST_LOG.txt。
