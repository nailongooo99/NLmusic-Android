# 奶龙音乐 3.1 启动闪退专项修复与负荷优化

## 基线与定位

基于上次交付的 `NailongMusic-3.1-Download-UI-Fix.zip`，不回退下载功能、包名、版本、最低系统版本或 UI 设计语言。

本次未取得实际手机的 FATAL EXCEPTION 堆栈，因此不能断言该设备仅有一个闪退原因。但在源码中找到一个可独立复现、足以导致启动闪退的错误：

`UserData` 构造时立即读取下载设置，触发 `DownloadRules` 的静态初始化。
上一版的正则 `\{(name|singer|album|source|id|quality)}...` 与 `歌名|\{name}` 
在桌面 JDK 的正则中可能接受未转义的右花括号，而 ICU 严格报错。
使用本地 ICU 76 的 `uregex_open` 原生接口实测，两条旧表达式均返回 66305（规则语法错误）。
Android 的 Java 正则实现基于 ICU，静态初始化失败可能引发 PatternSyntaxException、
ExceptionInInitializerError 或后续 NoClassDefFoundError。它发生在复杂 UI 完整加载之前，
所以用户观察到的打开即闪退并不一定是 GPU 造成的。

## 修复内容

- 修正下载模板正则的右花括号转义；歌名是否存在直接用字符串判断；重复使用其他已编译的规则。
- 下载设置按需初始化，只有打开下载设置或点击下载才读取和验证；UserData 初始化异常时记录堆栈并显示简洁错误提示，而不是让整个 Compose 树因普通异常或类初始化错误退出。
- 对旧版本已触发连续启动保护的设备提供一次自动兼容启动机会。保留安全锁，不清除歌单、收藏、历史、音源、下载设置。新的异常仍按原有规则升级到应急界面。
- iOS 液态玻璃和 COUI 模糊在首屏稳定后等待 5 秒并避开触摸交互再启用。若 COUI 上次未正常完成，不再按定时器反复开启，需要在设置中明确重试。正常启动的 COUI 默认设置保留；原生兼容材质及双主题保留。
- 保留原版本检查优先级，延后非必要公告、服务延迟测量与活动统计；冷启动不创建禁用的桌面歌词浮窗，不主动实例化尚未使用的远程音源仓库。未完成启动时退到后台不再重新创建播放器。
- 在线歌曲列表的下载按钮沿用原生组件、原有图标和触摸尺寸，不单独增加背景采样；仅在下载状态布尔值变化时重绘相关按钮。
- 唱片墙只在进入可视范围时读取封面，两路并发，最多保留 15 张已解码封面；无有效封面仍不展示空网格。海报导出使用点击时的封面快照。普通封面解码拒绝异常巨大尺寸，位图内存不足时使用既有占位表现。
- 保留上报地址和已有隐私开关，不修改播放、音源、下载音质与文件存储规则。

## 实际执行的测试

- Python 项目源码和回归检查 20/20 通过。
- ICU 76 原生正则测试：2 个旧表达式复现语法错误；修复后 4 个正则全部通过编译，13 个合法/非法模板标记匹配用例通过。
- 项目 JavaScript 音源桥接、QRC 解码检查 2/2 通过。
- 新增/补充启动恢复策略的 Kotlin 单元测试与离线测试源文件。当前环境没有 Kotlin 编译器、Android SDK，也未安装 Gradle 分发包，不能实际运行这些 Kotlin 测试。
- 实际尝试 `bash gradlew --offline :app:compileDebugKotlin :app:testDebugUnitTest`，
  在 Gradle 9.6.0 下载阶段出现 `java.net.UnknownHostException: services.gradle.org`。
  因此未成功生成 APK，未进行真实手机启动、GPU、下载或厂商适配验证；不能声称已完全解决实际设备的所有闪退。

## 本地验收与进一步排查

1. 用 Android Studio 打开完整工程并执行 `gradlew.bat :app:assembleDebug :app:testDebugUnitTest`（Windows），
   或 `./gradlew :app:assembleDebug :app:testDebugUnitTest`（macOS/Linux）。
2. 使用和已安装 APK 相同的签名进行覆盖安装；不要为排查而先卸载或清除应用数据。
3. 打开应用，先确认兼容界面可进入首页，再等待十余秒、切换页面、测试两种主题，之后按需恢复玻璃效果。
4. 打开下载设置验证命名模板、音质和已有偏好；查看歌单、排行榜、搜索结果、统计唱片墙。测试旋转及后台返回。
5. 如仍闪退，在电脑开启 Android Studio Logcat 或运行 `adb logcat -b crash -d -v threadtime > nailong-crash.txt`，
   提供完整 `FATAL EXCEPTION`、所有 `Caused by` 或 native `Fatal signal` 段落，以及设备型号、Android 版本和所选 UI 风格。
   若 crash buffer 无结果，可在复现后执行 `adb logcat -d -v threadtime > nailong-full-log.txt`。
   分享前检查并删除可能含有账号、个人信息或网络令牌的内容。

Git 提交建议：`fix(android): 修复下载模板 ICU 初始化闪退并降低首屏及玻璃渲染负荷`
