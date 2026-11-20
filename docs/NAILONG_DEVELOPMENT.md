# 奶龙音乐 1.0：零基础开发、编译与真机验证

> 本项目目前交付的是**完整 Android Studio 源码**，不是已在真机验证的 APK。不要把 Python/JS/Kotlin 子模块的静态测试当作真实 Android 构建或在线音乐播放成功。

## 第一步：认识项目

- `app/`：奶龙音乐 Android 原生工程，安装包名 `com.apple.android.music`、源码 namespace `com.apple.android.music`，`versionName=1.0`，最低 Android 13 (API 33)。
- `glasmio-*`：你上传的 Glasmio 组件；全部界面继续使用 Glasmio 风格和组件，没有替换 UI 框架。
- `reference/lx-music-mobile/`：你上传的 LX Mobile 源码参考副本；React Native 代码**不能直接作为 Kotlin 工程运行**。
- `app/src/main/java/com/apple/android/music/MusicCatalogAdapters.kt`：基于 LX `musicSdk/{tx,wy,kg,kw,mg}` 的歌曲搜索、歌单/排行榜明细以及关键字段映射。
- `MusicSignatures.kt`：QQ zzc、网易云 EAPI/WEAPI/LinuxAPI、酷我 WBD、咪咕、酷狗签名移植。
- `UserApiEngine.kt` 和 `app/src/main/assets/lx-user-api-bridge.js`：带网络/大小/超时限制的 LX UserApi v2 JavaScript 音源桥接。远程 JS **仍是不可信代码**，WebView 不是单独进程的安全沙盒，不应在未经审查的音源上处理任何敏感资料。
- `RemoteSources.kt`：始终加载不向用户展示的 `yinyuan.md` 多行源列表；支持用户自定义源并保留缓存。
- `UpdateManager.kt` / `UpdateScreen.kt`：版本检查、强制更新、渠道/说明、APK 下载与校验、Android 安装器/其他打开方式。

## 第二步：安装 Android Studio

1. 在电脑安装 Android Studio、JDK 21；确保电脑能访问 Google Maven 等 Gradle 源。
2. 通过 Android Studio 的 **SDK Manager** 安装 Android SDK Platform 37、对应 Build Tools、Platform Tools；如 Gradle 提示缺少 NDK/CMake，再按它要求安装。Android 13 的 API 33 是**支持的最低设备版本**，不是编译平台版本。
3. 解压最终 ZIP。Android Studio → **Open** → 选择含 `settings.gradle.kts` 的**项目根目录**，不要只打开 `app` 目录。
4. Gradle 同步后，选择 `app` 的 **Build → Make Project**，或打开 Terminal 运行：

```bash
./gradlew :app:assembleDebug
```

Windows 电脑将命令改成 `gradlew.bat :app:assembleDebug`。成功后的 APK 在 `app/build/outputs/apk/debug/app-debug.apk`。如构建失败，请粘贴完整 Gradle 错误，不能仅提供“编译失败”。

## 第三步：在手机运行

Android 手机：进入“关于手机”连续点击版本号开启开发者选项，在开发者选项中打开 USB 调试，用数据线连接并确认设备授权。

```bash
adb devices
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb logcat -s AndroidRuntime:E NailongPlayback:E
```

若提示签名不一致，**不要直接清空资料卸载正式版本**；应使用相同签名构建升级包。首次安装调试包则按系统提示安装。

## 第四步：部署三个云端文件

参见 [更新/音源服务器部署示例](UPDATE_SERVER_EXAMPLE.md)。必须具备以下可读取的 HTTPS 文件：

1. `/nlmusic/banbenhao.md`：当前发行版本，例如 `1.0`。如果写成 `1.1`，当前 `1.0` 客户端会锁定在更新页。
2. `/nlmusic/gengxindizhi.json`：合法 JSON 数组，列出更新说明、至少一个 HTTPS APK 直链，以及推荐的 SHA-256。
3. `/nlmusic/yinyuan.md`：每行一个有效的 HTTPS `.js` LX v2 音源脚本地址。云端源始终参与解析、不可关闭也不展示，用户另可添加自己的音源。

本次服务器检查发现 `/nlmusic/yinyuan.md` 返回 404，`gengxindizhi.json` 中“新版本更新内容”的值没有双引号。**这属于服务器侧阻断**；只修改客户端不能让不存在的音源自动生效。

## 第五步：逐项测试

1. `banbenhao.md` 设为 `1.0`：可进入首页；改成 `1.1`：强制更新界面，不能进入音乐功能。再次启动、断网后重复测试缓存规则。
2. 提供正确 APK/哈希与错误 APK/哈希两组，确认拒绝错误包；版本号、包名、签名、版本代码必须正确。点击不同渠道后检查下载进度、重复下载复用与系统安装器。
3. 在 Android 13+ 检查更新包保存在本机 `Download` 目录，并验证未知来源安装授权以及“采用其他方式打开”。
4. 安装有权限的 LX UserApi v2 音源，从 QQ、网易云、酷狗、酷我、咪咕各搜索一首公开、可播放歌曲，分别尝试收藏/播放/暂停。记录该歌曲的返回字段/失败 HTTP 码与手机 Logcat。**平台元数据成功不等于真实音源有效或拥有版权**。
5. 五个平台分别打开榜单、歌单详情、切换歌单分类，检查图片、歌曲顺序、错误提示；第三方非公开接口可能随时更改，需要线上回归测试。
6. 在有歌曲播放时上下滑动首页/歌单页：迷你播放器应随 Glasmio 紧凑标签栏的缩放进度移动；点击后弹出 Glasmio 播放器底部 Sheet，确认返回/滑动关闭。
7. 设置页默认启用液态玻璃折射。若检测到启动中断，会先使用 Glasmio 兼容材质，并在累计 15 秒内持续重试；超时会提示重启软件。
8. 测试本地音乐 SAF 导入、进度、收藏、暗黑主题、字体放大、横屏、分屏、弱网、超时、断网。

**品牌适配**：至少在 Pixel（原生 Android）、三星 One UI、小米 HyperOS、OPPO ColorOS、vivo OriginOS、荣耀 MagicOS 分别验证。不要把任何一个品牌的测试替代全部品牌的系统权限验证。目前已实现媒体前台服务、MediaSession 与 Media3 ExoPlayer；但没有真实设备测试，仍不能承诺长时间后台锁屏播放、蓝牙耳机媒体键或所有厂商的进程存活策略均正常。

## 第六步：静态自检与 Git

在项目根目录运行：

```bash
python3 tests/verify_project.py
node tests/check_user_api_bridge.js
python3 tests/check_playback_regressions.py
./gradlew :app:assembleDebug
```

前两项是离线检查，第三项才是 Android 编译。请在真实 Android Studio/SDK 环境里补齐编译、模拟器和真机测试。本环境缺 Android SDK/Gradle 依赖，不能诚实宣称 APK 已编译成功。

Git 一句话提交说明：

```bash
git add app README.md docs tests
git commit -m "fix: 优化Media3本地及在线播放、酷狗HTTPS、Glasmio玻璃播放器与横屏导航"
```

提交前确保 `.gitignore` 已排除私钥、签名文件、`local.properties`、日志、构建产物、下载的 APK；不要提交真实机密。正式发行 APK 签名必须与旧版一致，升级时增加 `versionCode`。

## 不能跳过的实际限制

- **版权**：LX 的元数据接口不会提供万能的可播放音频 URL。某些歌曲因付费、登录、地区和 DRM 必然无法播放，应用不会通过绕过认证方式强行播放。
- **云端执行**：不可信 JS 即使被限制在无导航的 WebView 中也不能视为安全的完整沙盒。正式公开分发前应审核和隔离这些脚本，最好放入独立进程。
- **Root 目录**：`/data/adb/NLkernel/` 无法在普通 Android 设备直接写入。当前用用户可见的 Downloads 替代，特定 Root 设备若确实需要可另加用户授权导出。
- **兼容性**：五平台上游接口非公开、会变动；本次未连真实 Android 设备和有效云端源进行全链路测试，不能承诺每个平台都即时可用。
