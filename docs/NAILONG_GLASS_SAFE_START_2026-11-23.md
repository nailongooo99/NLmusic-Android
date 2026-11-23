# 奶龙音乐 v1.0：液态玻璃启动闪退保护补丁

修复日期：2026-11-23。以 `NailongMusic_v1.0_fixed.zip` 为基础，保留 Glasmio 组件原貌与应用包名、音乐功能、UI 设计。源码修复不等同于真机 GPU 驱动问题已完全排除。

## 排查结论（有源码依据，但缺少设备崩溃日志）

- 现有 `MainActivity` 有检测 `glass_trial_incomplete` 的保护，但在启动异常后仍会自动经过 900ms 重新开启玻璃；15 秒后只是提醒重启。对于原生 HWUI／GPU 驱动异常，这会让刚恢复的进程再进入高风险渲染路径。
- 原有逻辑只在短暂的 `withFrameNanos` + 1.8 秒后清除异常标记；帧回调发生不等于 GPU 后续绘制与各页面均安全。
- 使用 Glasmio 的 `GlassAppearance(reduceTransparency = true)` 虽可关闭折射，但此前仍建立 `GlasmioBackdropHost` 和不必要的侧边栏实时采样监听。兼容材质应跳过采样宿主。
- 先前源文件已正确把页面采样区域和底部导航分层，且抽样验证与上传的 `Glasmio-main.zip` 核心实现一致；没有必要替换或改造 Glasmio 上游 shader。

以上是**发现的风险路径**，并非已经确认某特定机型的闪退堆栈。闪退也可能来自 Android SDK / NDK、播放组件、WebView、其他原生依赖或厂商渲染驱动。

## 修复后的运行机制

1. **安全分阶段启动**：即使用户原来启用了液态玻璃，首次 Compose 加载也先呈现 Glasmio 原生兼容材质；等待首页用户数据就绪、版本检查放行、两个帧回调和约 1.5 秒后，才尝试打开折射。若主页未就绪，保持兼容材质，不提前创建玻璃采样宿主。
2. **启用前同步提交**：切换到折射路径前，用 `SharedPreferences.Editor.commit()` 同步写入 `glass_trial_incomplete=true`。提交失败则继续使用兼容材质，避免无保护地激活 GPU 渲染。
3. **整个前台会话都受保护**：不再过早通过计时器清除标记。正常退后台（`onStop`）会同步清除标记；返回前台（`onStart`）重新同步标记。native RenderThread/GPU 进程崩溃不会正常执行 `onStop`，下次冷启动时能识别中断。
4. **失败后持久回退**：检测到未完成的玻璃会话，就保存 `glass_compatibility_lock=true`，自动进入兼容材质，**不再定时重新打开折射**。界面和设置中提示原因。保留原有 `liquidGlassEnabled` 用户偏好，不覆盖成 false。
5. **手动重新试用**：设置 → 显示与兼容性 → 液态玻璃折射（实验性）。安全回退后，开关会显示关闭；用户手动点击开启才会原子地解除锁定并重新写入保护标记。如果再次异常退出，再次进入安全模式。
6. **避免兼容模式 GPU 负担**：安全分支用 `GlasmioBackdropProvider(emptyBackdrop())`，不再挂载 `GlasmioBackdropHost` 的采样图层；横屏侧边栏不再启动 `rememberRasterizedBackdrop` 的预绘制监听。通过 `movableContentOf` 移动同一个 Compose 子树，避免切换材质时清空导航与播放器状态。异常回退还会跳过自定义开屏飞行动画。
7. **避免误触发重试**：修改音质、主题等其他偏好时不会解锁玻璃；只有玻璃开关的明确点击可重新试用。用户主动关闭玻璃则永久保持普通材质，直至再次开启。

### 注意：回退不等于自动原地重启

Android 的 native GPU 进程崩溃可能直接结束 App，Kotlin `try/catch` 不能原地补救。这套保护是在**下次启动**自动改用兼容材质，也无法保证与液态玻璃无关的崩溃能被修复。强制杀死仍处于玻璃前台的进程也可能被保守判定为异常；此时用户可以在设置中重新试用。

## 代码变动

- `app/src/main/java/com/apple/android/music/GlassStartupGuard.kt`：独立状态机（可纯 JVM 测试）。
- `app/src/main/java/com/apple/android/music/AndroidGlassStartupStore.kt`：SharedPreferences 持久化适配。
- `app/src/main/java/com/apple/android/music/MainActivity.kt`：分阶段启动、前后台会话标记、兼容渲染路径、提示文案与侧栏条件采样。
- `app/src/main/java/com/apple/android/music/MusicModels.kt`：保存偏好时隔离明确手动重试，保证提交顺序。
- `app/src/main/java/com/apple/android/music/MusicRuntime.kt`、`Screens.kt`：安全模式 UI 状态及开关。
- `app/src/test/java/com/apple/android/music/GlassStartupGuardTest.kt` 与 `tests/GlassStartupGuardOfflineTest.kt`：持久回退、旧标记迁移、损坏配置和手动重试测试。
- 其余修改为回归检查、文档和对原有默认值断言的修正。Glasmio 上游、音源、Media3、应用包名均未改动。

## 复现和验收（Android Studio + Android 13+ 真机）

使用 JDK 21、原工程要求的 Android SDK 37 / Gradle / NDK / CMake，先执行：

```bash
./gradlew :app:assembleDebug :app:testDebugUnitTest --stacktrace
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

建议按顺序测试：

1. **干净启动**：默认开关保留开启，但先看到普通材质；主页和版本检查就绪后再切为玻璃。正常按 Home 退后台、从桌面重进不应误判异常。
2. **模拟异常退出**：确认折射已激活后，保持 App 在前台，从 PC 执行 `adb shell am force-stop com.apple.android.music`，再次启动应自动进入兼容模式，且后续重新启动不会自动尝试折射。
3. **解锁保护验证**：在兼容模式下切换主题/音质，玻璃不应自动恢复；打开玻璃开关后应重新尝试。再次强制结束进程，下一次仍应回退。
4. **手动关闭**：关闭玻璃后退后台/重启应继续使用非折射材质。
5. **横屏、导航、弹出搜索和全屏播放器**：比较两种材质，检查无递归采样、黑屏、闪屏和状态丢失。

日志获取：

```bash
adb logcat -c
adb shell am start -n com.apple.android.music/.MainActivity
adb logcat -d -v threadtime > nailong-startup-logcat.txt
```

若仍闪退，请附 `nailong-startup-logcat.txt` 中对应时刻的 `FATAL EXCEPTION`、`Caused by`、`Fatal signal`／RenderThread 或 native tombstone 信息，另外注明机型、Android 版本、GPU 和是否已在兼容模式。否则无法确认单一根因。

## 实际完成的验证

- `bash tests/check_glass_startup.sh`：14 项纯 Kotlin/JVM 状态机用例通过。
- `tests/verify_project.py`、`check_optimizations.py`、`check_performance_refactor.py` 等静态检查及项目既有专项回归检查已运行通过。
- 源码包的 Glasmio 核心 `GlassTokens.kt`、`GlassBackdrop.kt`、`GlassSurface.kt` 与所上传的 `Glasmio-main.zip` 对照一致。
- **环境无 Android SDK、Gradle 缓存和 Android 模拟器，未能编译 APK，也未做真机渲染／Logcat 验证。** 本交付是修复后的完整源码 ZIP，不应被误认为已编译且实测通过的安装包。
