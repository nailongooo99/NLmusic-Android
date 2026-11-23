# Windows / Android Studio：SDK 与 NDK 构建环境修复

适用：奶龙音乐 v1.0 性能优化完整源码；不修改应用模块、不关闭原生液态玻璃。

## 本次日志的两个真正错误

- `SDK location not found`：Gradle 无法找到 Android SDK。报错指向你的电脑上的 `D:\T\codex-nlmusic\local.properties`。
- `NDK not configured`：需要原生 NDK 来编译 `:glasmio-glass` 的 C++ 模块。请注意：本 ZIP 中该模块明确固定 **NDK `27.1.12297006`**，而这份错误日志显示 AGP 提示的 *Preferred NDK version* 是 **`28.2.13676358`**。两者不一致，不能据此修改源码或认定是性能优化导致的编译错误。应先修复 SDK 路径并安装项目指定版本，再观察新的错误。

工程的真实约束，均从 ZIP 中 Gradle 文件核实：

| 项目 | 指定值 | 依据 |
| --- | --- | --- |
| Android SDK Platform | API 37 | `app/build.gradle.kts` |
| NDK | `27.1.12297006` | `glasmio-glass/build.gradle.kts` |
| CMake | `3.22.1` | `glasmio-glass/build.gradle.kts` |
| JDK | 21 | 项目 Gradle 编译配置与 CI |

## 手动修复（推荐）

1. Android Studio 打开完整项目根目录。进入 **Tools → SDK Manager**，查看顶部 **Android SDK Location**；SDK 必须确实安装在这里，而不只是安装了 Android Studio。
2. 在 `SDK Platforms` 中安装 **Android API 37**（具体可安装的命名随 SDK Manager 显示而定）。
3. 在 `SDK Tools` 勾选 **Show Package Details**，安装 **NDK (Side by side) 27.1.12297006**、**CMake 3.22.1**、**Android SDK Command-line Tools (latest)** 和 **Platform-Tools**。下载完成后确认 SDK 目录下有 `ndk/27.1.12297006` 及 `cmake/3.22.1`。
4. 在项目根目录（和 `settings.gradle.kts` 同级）创建或修正 `local.properties`，仅写入当前电脑上的实际 SDK 路径，例如（以 Android Studio 显示路径为准）：

   ```properties
   sdk.dir=C:/Users/Alice/AppData/Local/Android/Sdk
   ```

   不要照抄别人的用户名；不要把 `sdk.dir` 指向 Android Studio 的安装目录、NDK 目录或项目目录。Windows 下正斜杠 `/` 有效，并避免 `\` 转义问题。`local.properties` 已在 `.gitignore` 中排除，不会出现在分发 ZIP 里。
5. Android Studio 的 **Gradle JDK** 设为有效的 **JDK 21**，然后 **Sync Project with Gradle Files**。
6. 在项目根目录终端执行：

   ```powershell
   .\gradlew.bat :app:assembleDebug --console=plain
   ```

   成功后 APK 通常位于 `app\build\outputs\apk\debug\app-debug.apk`。

## 一键检查脚本（不会修改任何应用功能）

在解压项目根目录打开 PowerShell：

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File ".\tools\repair-android-sdk.ps1"
```

脚本只定位已有 SDK、将其实际路径记录到本机 `local.properties`、检查 NDK/CMake/API 37 是否存在，保留该文件其他属性。若要通过 Android 官方 `sdkmanager` 自动安装缺失组件，并继续执行 Debug 构建：

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File ".\tools\repair-android-sdk.ps1" -InstallMissing -BuildDebug
```

此操作需要 **已安装 Android SDK Command-line Tools**、网络连接和接受 SDK 许可；会向本机 SDK 下载组件，不会替你绕过原生构建。若 SDK 完全不存在，先在 Android Studio 安装。

若 SDK 位于自定义目录，可以明确指定：

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File ".\tools\repair-android-sdk.ps1" -SdkPath "D:\Android\Sdk" -InstallMissing -BuildDebug
```

将示例 `D:\Android\Sdk` 替换为真实路径。

## 关于日志中的 NDK 28.2.13676358

如果修复 SDK 路径、安装 27.1.12297006 后仍提示“Preferred NDK 28.2.13676358”：

- 确认 **当前导入**的是本 ZIP 的 `NailongMusic-v1.0` 根目录，且 `glasmio-glass/build.gradle.kts` 存在 `ndkVersion = "27.1.12297006"`。
- 检查是否存在独立配置（本地改动、Gradle init script、别的版本源码）将 NDK 版本覆盖。
- 如果新的日志 **明确要求** 28.2.13676358，可以在 SDK Tools 同时安装 28.2.13676358（多版本共存），但不要直接删除 CMake / `externalNativeBuild` / JNI/C++ 代码；它们属于原有液态玻璃功能。
- 先不要全局强制切换项目 NDK 版本，以免引入不必要的原生编译差异。

## 验证边界

这次错误发生于 Gradle **项目配置阶段**，还没进入 Kotlin/C++ 编译，因此日志并不能证明性能优化代码有语法问题，也不能证明已成功构建。本 ZIP 只额外加入构建环境检查脚本与说明，现有应用源码和全部模块**与上一份优化 ZIP 字节一致**。在本执行环境仍未安装 Android SDK/NDK，无法代替你的 Windows 电脑实际构建 APK。

官方参考：
- https://developer.android.com/studio/projects/install-ndk
- https://developer.android.com/tools/variables
