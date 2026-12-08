# 奶龙音乐 3.2 — Compose 1.13 / API 37.1 编译兼容修复

## 基线与问题

基于用户本次上传的 AGP 9.4.1 修复版完整源码。
用户构建日志显示两项失败：
- `:glasmio-glass:compileDebugKotlin`：三个 Kotlin 文件共六处 `Paint.asFrameworkPaint()` 为 DEPRECATION_ERROR。
- `:app:checkDebugAarMetadata`：四个 Compose 1.13.0 AAR 要求 compileSdk >= 37.1。

## 修复

- 使用 Android Compose 官方 `androidx.compose.ui.graphics.nativePaint` 扩展属性替换六处旧调用；保留 Paint 实例、RenderNode、滤镜、混合模式和原有渲染逻辑。
- app、六个 Glasmio 库的共用配置及独立 Maven 消费端示例使用 `compileSdk { version = release(37) { minorApiLevel = 1 } }`。
- 三个 CI 工作流及 Windows SDK 检测/安装助手同步使用 `platforms;android-37.1`。
- 保留 AGP 9.4.1、Gradle 9.6.0、Compose BOM 2026.11.01、Kotlin Compose 插件 2.4.21、NDK r30、Java 21。
- 保留 minSdk 33、targetSdk 37、包名、versionName 和 versionCode。
- 图标 AutoMirrored 弃用警告并非本次编译失败原因；为了避免改变现有 RTL 图标行为和视觉风格，本次不修改。
- 不修改任何音乐业务实现、UI 布局、着色器、音源、网络配置、服务端或原始参考源码。
- 选择满足 AAR 要求的 API 37.1，而非额外提高至 37.2；编译 SDK 的提高不等于提高最低安装系统要求。

## Windows 构建

1. 解压到新目录，用 Android Studio 打开含 settings.gradle.kts 的项目根目录。
2. SDK Manager > SDK Platforms > Show Package Details，安装 Android SDK Platform API 37.1。
   Gradle JDK 保持 JDK 21，使用项目 Gradle Wrapper。
3. 可使用项目原有助手（已更新 SDK 要求）：
   `powershell -NoProfile -ExecutionPolicy Bypass -File ".\tools\repair-android-sdk.ps1" -InstallMissing`
4. 同步 Gradle，然后执行：
   ` .\gradlew.bat :glasmio-glass:compileDebugKotlin :app:checkDebugAarMetadata --stacktrace `
5. 两项通过后执行 ` .\gradlew.bat :app:assembleDebug --stacktrace `。
6. APK 预期位置：app/build/outputs/apk/debug/app-debug.apk。
7. 真机或模拟器分别验证 API 33、34、35、36、37（必要时补测 37.1/37.2），重点检查双主题、阴影、高光、播放与后台播放。

## 官方依据

- https://developer.android.com/reference/tools/gradle-api/9.4/com/android/build/api/dsl/CompileSdkSpec
- https://developer.android.com/build/releases/about-agp
- https://developer.android.com/jetpack/androidx/releases/compose-ui
- https://android.googlesource.com/platform/frameworks/support/+/1e41492dedf72667309443c4929b4436e9b96c41/compose/ui/ui-graphics/src/androidMain/kotlin/androidx/compose/ui/graphics/AndroidPaint.android.kt

## 验证边界

本次交付为定向源码修复，不是已通过 Android 编译的 APK。
已检查全量 ZIP 文件保留、非修改项字节一致、旧 Paint 调用清除、Gradle/CI/SDK 安装助手一致性、消费者 Python 脚本语法。
当前环境不能完成 Android Gradle 构建及设备运行，不能保证没有后续 Kotlin 或依赖错误，也不能宣称 Android 13–17 已通过真机验证。
历史报告保留原状，以本报告为本轮变更依据。
