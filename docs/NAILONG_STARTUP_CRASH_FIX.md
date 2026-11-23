# 奶龙音乐 v1.0 启动闪退修复（2026-11-17 历史记录）

> **新版说明：** 2026-11-23 已将此处的短时自动重试升级为持久安全回退、兼容采样宿主隔离。请以 [最新修复说明](NAILONG_GLASS_SAFE_START_2026-11-23.md) 为准。

修复日期：2026-11-17

> **验证边界：**未提供真机 `adb logcat` / Java 堆栈 / native tombstone，因而不能百分之百断言原始闪退根因；以下修改专门处理发现的自采样渲染风险，并为硬件驱动不兼容提供可用的保底路径。此容器缺少 Android SDK 和 Gradle 9.6 分发包，无法在这里真实编译或安装应用。请勿把静态检查通过视为真机已验证。

## 已定位的高风险问题

原来的 `app/.../MainActivity.kt` 在 `GlasmioFloatingSearch` 的 `content` 内，对整棵根 `Box` 使用了：

```kotlin
.glassBackdropSource(backdrop)
.trackBackdropPosition(backdrop)
```

这棵 `Box` 同时包含 `GlasmioPinnedPage`、`GlasmioNavigationBarWithTrailingItem` 与 `MiniPlayer`；导航又将同一个 `backdrop` 作为自身玻璃材质采样源。这样玻璃层可能包含自己的渲染结果，违反 `GlasmioBackdropHost` 中“采样内容和玻璃叠层必须分离”的设计约束。具体 GPU 是否会崩溃因机型/驱动而异，需要 logcat 佐证。

## 修复内容

1. **采样层改为单向依赖：**`GlasmioBackdropHost(sampledColor = …)` 使用 Glasmio 原生的均匀填充优化；根容器不再采样导航/搜索/迷你播放器，仅将页面放入 `Modifier.matchParentSize().glassBackdropSource(...)` 子容器；底部导航、播放器及搜索继续作为外侧兄弟层。这样即使用户手动启用折射，也不会把导航自身录入导航的采样源。
2. **安全启动默认值：**新增 `Preferences.liquidGlassEnabled = false`。新安装默认使用原始 Glasmio 提供的 `GlassAppearance(reduceTransparency = true)` 路径，禁用高成本的玻璃折射/背景采样，但保留 Glasmio 的导航、排版、控件和动效。绝不替换成另一套设计系统。
3. **可控恢复：**“设置 → 显示与兼容性 → 液态玻璃折射（实验性）”允许用户主动开启。开始试用或以玻璃模式冷启动时，先同步保存 `glass_trial_incomplete` 标记；若在首个稳定阶段进程退出，下次启动前会自动关闭玻璃并清除标记。显示 5 秒并经历合成帧后才撤销标记。普通手动强停或快速退出也可能触发保护性回退，这是有意的保守策略。
4. **配置容错：**用户设置类型不匹配时回退到安全默认值；云端源缓存损坏时回退为空列表，降低启动阶段的非渲染类异常风险。
5. **回归检查：**扩展 `tests/verify_project.py`，验证默认安全材质、启动保护标记、独立页面采样层和设置入口；新增 JVM 单测断言默认关闭实验性玻璃。

## 真机安装和复现测试

先备份重要个人数据。此修复不改变 `applicationId`，通常可作为原应用的更新安装，但若原 APK 与新包签名不一致，Android 无法直接覆盖安装；请先处理签名，而不是直接清除用户数据。

```bash
# 在具备 JDK 21、Android SDK 37、NDK 27.1、CMake 3.22.1 和网络的环境执行
./gradlew :app:assembleDebug :app:testDebugUnitTest --stacktrace
adb install -r app/build/outputs/apk/debug/app-debug.apk

# 清理旧日志并重新启动，收集故障线索
adb logcat -c
adb shell am force-stop com.apple.android.music
adb shell am start -n com.apple.android.music/com.apple.android.music.MainActivity
adb logcat -d -v threadtime > nailong-startup-logcat.txt
```

建议依次完成：**(1)** 新安装默认兼容模式冷启动/退后台/重启；**(2)** 切换首页、歌单、我的、设置并打开悬浮搜索；**(3)** 导入音频并播放，检查底部迷你播放器；**(4)** 在设置中开启实验性玻璃并测试同样流程；**(5)** 切换开启后马上强制停止 App，再启动，确认能退回兼容模式；**(6)** 在多个 Android 13+ 品牌设备及夜间主题测试。

若仍闪退，请提供 `nailong-startup-logcat.txt` 中的 `FATAL EXCEPTION` 及 `Caused by` 附近日志（或 native crash 的 `signal`、进程及 tombstone 摘要），并说明系统版本、机型、是否启用了玻璃模式。这样才能进一步定位具体设备的 HWUI、RenderEffect 或第三方组件异常。

## 变更文件

- `app/src/main/java/com/apple/android/music/MainActivity.kt`
- `app/src/main/java/com/apple/android/music/MusicModels.kt`
- `app/src/main/java/com/apple/android/music/Screens.kt`
- `app/src/main/java/com/apple/android/music/RemoteSources.kt`
- `app/src/test/java/com/apple/android/music/MusicCatalogTest.kt`
- `tests/verify_project.py`
- `README.md` 和 `docs/NAILONG_TEST_REPORT.md`（说明更新）

Glasmio 上游源码、LX 参考源码、Gradle 模块结构、应用包名、API 级别及原有界面组件没有被替换。
