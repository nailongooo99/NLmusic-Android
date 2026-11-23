# 奶龙音乐 v1.0：启动动画崩溃修复与双层安全启动（v2）

修复日期：2026-11-23。基于前一版 `NailongMusic_v1.0_startup_recovery_fixed.zip` 的完整工程做增量修改。代码修复不等于已在发生闪退的 Android 设备上确认根因；最终诊断仍需 Logcat／native tombstone。

## 一、找到的明确代码风险

**1. 自定义启动动画第一帧可能创建半径为零的 RadialGradient。**

`NailongLaunchAnimation.kt` 中 `rootSize` 初始值为 `IntSize.Zero`，旧代码在首次 Compose 组合时就执行：

```kotlin
radius = maxOf(rootWidth, rootHeight) * .65f
```

因此首次计算半径为 `0f`。在 Android 的径向渐变着色器中，这种半径是非法参数（常见异常为 `IllegalArgumentException: radius must be > 0`，不同 Android 版本错误文案可能不同）。如果测量和绘制调度恰好触发该路径，就可能导致 Java 主线程渲染异常。原有玻璃保护不会覆盖自定义启动动画。

**2. 自定义动画在新旧安装中默认开启。**

上一版默认启动项为 `Nailong Music`，使已安装用户与新安装用户都可能每次触发有风险的开屏效果。还存在未测得 Home 标题边界时的动画等待、视图坐标系不一致与尺寸变化时的动画协程重启。

**3. 原有保护只识别玻璃会话异常，不识别首屏其它异常。**

在用户数据/版本检查/动画第一帧之前崩溃，玻璃的 `glass_trial_incomplete` 标记可能尚未写入；因此下一次依然会走同一个首屏路径。

**4. 启动链还存在其它异常传播风险。**

`MainActivity.onStart` 在任何普通界面帧之前会强制构造播放器；公告或版本更新偏好中若存储了错误类型的数据，特定读取路径可在启动协程抛出未处理的 `ClassCastException`；之前的播放恢复又在异步读取收藏/最近播放列表完成之前执行。

以上是源码分析发现的风险，而不是已有的用户设备崩溃堆栈。

## 二、本版修复

1. `NailongLaunchAnimation.kt`：**零尺寸时仅显示普通底色**，尺寸均有效时才创建径向渐变；目标标题边界/缩放值校验有限性和合法性。正确转换 `boundsInWindow()` 和遮罩局部坐标。加入点击跳过、短超时、取消协程处理及普通动画异常后的自动结束；系统“减少动态效果”时不进行长动画。
2. `Screens.kt` 的黑胶唱片组件也校验实际绘制尺寸，禁止零半径着色器；设置里保留两种开屏效果供用户手动选择。
3. `MusicModels.kt`：将默认开屏选择改为 **“系统简洁”**，同时将液态玻璃改成默认关闭、手动开启的实验功能。使用一次性 `launch_animation_safety_v2_migrated` 和 `glass_safety_v2_migrated` 标记，升级用户首次启动同样迁移到简洁模式与普通材质（**会覆盖以前保存的开屏特效和玻璃开关，但不会清空音乐或其它设置**）；此后用户仍可在设置单独开启这两种效果。
4. `AppStartupGuard.kt`：在 Activity 安装 Compose 内容**之前**同步写入 `app_startup_incomplete_v2=true`；首屏组成、动画结束和额外两帧+短暂延迟之后清除。正常 `onStop` 也清除，防止正常退后台的误判。如果上次中断，则持久锁定 `app_startup_safe_mode_v2`，跳过自定义开屏与液态玻璃，默认不再自动开启；保留原有玻璃独立保护。
5. **重复失败应急界面**：如果普通启动中断后，已在兼容模式下再次中断，则设置 `app_startup_emergency_v2`，下一次优先显示只有 Compose 基础组件的诊断页，不构造 Media3、Glasmio 或自定义着色器；用户需要点击“尝试进入兼容界面”才加载复杂 UI。此页面不会自动删除数据。
6. `MainActivity.kt`：先绘制一帧普通浅色界面，再初始化播放器、网络与 Glasmio；把 `onStart/onStop` 的播放器访问改成只处理已存在的播放器，避免 Lifecycle 反过来过早创建媒体引擎。
7. `UpdateManager.kt` / `Announcement.kt`：对本地偏好类型错误做无崩溃回退；`MainActivity` 在用户数据加载后才恢复播放状态，并容错处理可选桌面歌词服务。启动恢复模式不自动弹出公告 Markdown，但仍可从设置手动打开。
8. 设置 → 显示与兼容性：展示首屏保护状态和**“下次启动重新尝试完整视觉效果”**。此操作只解除下次启动的安全锁，不会直接在当前进程开启高风险 GPU 路径。若玻璃独立保护仍锁定，之后还需通过玻璃开关单独重试。

## 三、启动状态与测试矩阵

| 场景 | 期望行为 |
| --- | --- |
| 初次安装 / 从旧修复版更新 | 简洁系统开屏；普通材质默认持续使用。自定义动画与液态玻璃都需要从设置中主动开启 |
| 首屏／动画进行时进程异常结束 | 下次进入持久兼容启动（无自定义动画、无玻璃采样） |
| 兼容启动仍异常结束 | 下次先显示基础诊断页，需手动点击才加载界面 |
| 一次正常启动+返回后台 | 清除启动挂起标记；下次不误判异常 |
| 在设置中选择“恢复完整视觉效果” | 仅下次冷启动解除首屏锁；建议先保留“系统简洁”观察 |
| 选择 `Nailong Music` 自定义开屏 | 下次启动使用已修正的动画；仍受启动中断保护 |
| 音频初始化抛出可捕获的 Exception | 显示简单诊断消息、记录 Logcat，而不是直接未处理异常退出 |
| 旧版本损坏的公告/版本偏好 | 优先显示可用界面，不因错误类型直接崩溃 |

**注意**：驱动层/native 崩溃通常无法在同一个进程捕获。安全模式只在*下次*启动时恢复，不等于进程内自动重启。用户强制终止正在加载的 App 可能被保守地判定为启动中断。

## 四、实际执行的检查

```bash
bash tests/check_startup_animation_recovery.sh
bash tests/check_glass_startup.sh
python3 tests/verify_project.py
python3 tests/check_performance_refactor.py
# 可运行 tests/ 下其它既有回归脚本
```

- 新增的纯 JVM 测试覆盖常规退出、普通启动中断、兼容模式再次中断、手动解锁、提交失败、偏好损坏、无效动画几何等。
- 新增针对源码的检查覆盖迁移开关、首帧先于播放器初始化、透明材质锁定、首屏完成时机以及零尺寸绘制。
- 旧有页面导航、歌词、音源、播放恢复与 UI 设置回归脚本复核通过。
- **未能完成 Android APK 编译或真机渲染验证。** 执行 `bash ./gradlew --offline :app:assembleDebug` 时，环境未缓存 Gradle 9.6.0，网络无法解析 `services.gradle.org`；该环境也没有 Android SDK 37。请勿将静态检查误认为 APK 成功运行。

## 五、建议的 Android Studio 验收步骤

1. 使用 JDK 21、Android SDK 37 及项目自带 Gradle Wrapper。执行：

   ```bash
   bash ./gradlew :app:assembleDebug :app:testDebugUnitTest --stacktrace
   adb install -r app/build/outputs/apk/debug/app-debug.apk
   ```

   包名未变：`com.apple.android.music`。**覆盖安装必须使用与当前安装包相同的签名密钥**，否则 `INSTALL_FAILED_UPDATE_INCOMPATIBLE` 是签名冲突而不是启动闪退。建议保留数据覆盖测试以验证旧偏好一次性迁移；先备份再考虑卸载，避免丢失歌单和收藏。

2. 第一次启动确认显示“系统简洁”且液态玻璃开关为关闭，能进入首页；反复冷启动至少 5 次，进退后台、旋转屏幕、切换播放页。
3. 设置里先关闭“液态玻璃折射（实验性）”，再选自定义“`Nailong Music`”动画。完全退出后启动，验证动画可结束、点击可跳过、标题能飞入正确位置。
4. 在开屏动画阶段通过 `adb shell am force-stop com.apple.android.music` 模拟未正常结束；下次应跳过自定义动画并进入兼容 UI。再模拟一次，第三次应先显示简易诊断页。
5. 确认音乐库、搜索、播放、恢复上次播放进度、公告和音源设置都可使用。模拟退出时不要误把 Activity 返回后台判成闪退。

如在 Windows 的 PowerShell 上运行，可直接执行项目附带的 `tools/collect-startup-logcat.ps1`（需已安装 adb）。日志包含系统输出，**分享之前请检查并移除私人数据**。

收集实际闪退日志：

```bash
adb logcat -c
adb shell am force-stop com.apple.android.music
adb shell am start -n com.apple.android.music/.MainActivity
adb logcat -d -v threadtime > nailong-startup-logcat.txt
adb logcat -b crash -d -v threadtime > nailong-crash-buffer.txt
```

在日志中优先查找：`FATAL EXCEPTION`、`IllegalArgumentException`、`RadialGradient`、`Caused by`、`Fatal signal`、`RenderThread`、`SIGSEGV`。如果仍出现闪退，请附关键堆栈、机型、Android 版本，以及是“正在检查版本/正在准备/开屏动画/首页刚出现”哪一步出错。仅凭现有源码无法确认厂商 GPU/native 崩溃的最终根因。
