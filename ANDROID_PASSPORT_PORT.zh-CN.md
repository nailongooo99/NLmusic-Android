# 奶龙音乐 3.4 · Android 登录会话移植报告

## 本次交付状态
基线：NailongMusic-3.4-nine-fixes-source.zip。
这是包含实际 Android 代码的完整源码候选包，不是已编译或已联调的正式版本。包名 com.apple.android.music、minSdk 33、版本号、Release R8 Full、签名及九项既有修改保持不变。

## Coda 参考依据与移植范围
- `QishuiPassportSession.swift`：参考独立 WebView 会话、官方验证来源校验、用户验证生命周期、取消与资源清理。
- `QishuiMusicAPI.swift`：参考原二维码会话在验证期间保留、验证返回后继续检查平台确认、错误和过期处理。
- `QQMusicCollectionTransport.swift`、`QQMusicAdditionalLogin.swift`、`QQMusicAuth.swift`、`KugouMusicAuth.swift`：参考会话隔离及资源生命周期。当前仅完善原有登录请求资源清理，未完整移植其设备注册协议。
- Coda 的 `QishuiVerificationAssets/` 实际只含 React 与 ReactDOM 两个 JavaScript 文件；归档未包含 Android 官方授权 SDK 或 AAR。其 Swift 代码运行时加载安全组件，而不是一个可直接在 Android 引入的完整 SDK。

## 新增 Android 实现
`PassportVerificationPolicy.java` 校验平台发出的可导航 HTTPS 验证页面及资源域名，拒绝非官方地址、异常端口、用户信息和 SDK 脚本文件。
`PassportAttemptGate.java` 使用原服务端过期时间，允许一次验证页面交接，绑定当次随机本地标识，返回后仅允许继续原扫码请求。
`PassportVerificationRequest.kt` 从明确的验证页面字段读取地址，并仅交接本次匹配目标地址的未认证会话 Cookie，不读取其他 WebView 的账号数据。
`PassportVerificationActivity.kt` 使用私有非导出 Activity、独立进程及数据目录承载官方页面，禁用文件访问、明文混合内容及 JS 接口，拒绝 TLS 错误，返回只携带本地请求关联标识。用户完成官方挑战后选择返回，原 QR 业务接口仍须确认并验证资料才能保存账号。此实现不向主进程导出 WebView Cookie。
`QishuiProvider.kt`、`MusicAccounts.kt`：接入上述状态机、页面交接、返回重查及取消处理。
`AdditionalAccountQr.kt`：补齐已有 QQ/微信/酷狗会话关闭清理，保留原平台身份与验证条件。

## 明确未完成的部分
完整 Coda 私有 SDK 初始化、非公开客户端签名、设备模拟/注册流程及 SDK 跨域桥接未移植。仅当平台提供真实可打开的官方验证页面时，新 Android 页面承载才可用。若返回 SDK-only 挑战或平台拒绝，程序提示缺少授权接入组件，不强行保存账号。现有 1049、QQ 10000、酷狗接口拒绝仍可能出现。真正完整的官方授权接入需要平台提供适用于本应用的 SDK/API、应用登记与授权范围；普通抖音或 QQ 账号登录不自动获得汽水/QQ音乐业务权限。

## 测试
生产 Java 类由 javac 实际编译成功，java 执行 31 项断言通过（官方 URL、伪造域名、非 HTTPS、资源类型、会话状态、错配、过期、取消）。
新增 JUnit `PassportSessionPolicyTest.java`；完整 Gradle JUnit 未执行。
Gradle 构建实际尝试结果：Gradle exit 1。环境无法解析 services.gradle.org，未进入 Kotlin/Android 编译、R8、APK 安装或真机平台联调。没有 APK。
建议在 Android 13/14/15/16 等真实设备以及不同 WebView 实现上验收页面加载、扫码过期、返回、拒绝、旋转、退出和重启。真实平台验证结果不可用时不得标记通过。

## 构建
沿用原有 JDK 21、Android SDK 和 Gradle 配置：
```
./gradlew :app:testReleaseUnitTest :app:assembleRelease
```
Windows 使用 `gradlew.bat`。成功后检查 `app/build/outputs/apk/release/`，保持与旧 APK 一致签名。

## 本次变更文件
原有文件修改 5 个，新增源码/测试文件 5 个，另新增本报告；其余原有文件保持字节一致。

- `README.md`
- `app/src/main/AndroidManifest.xml`
- `app/src/main/java/com/apple/android/music/AdditionalAccountQr.kt`
- `app/src/main/java/com/apple/android/music/MusicAccounts.kt`
- `app/src/main/java/com/apple/android/music/QishuiProvider.kt`
- `app/src/main/java/com/apple/android/music/PassportAttemptGate.java`
- `app/src/main/java/com/apple/android/music/PassportVerificationActivity.kt`
- `app/src/main/java/com/apple/android/music/PassportVerificationPolicy.java`
- `app/src/main/java/com/apple/android/music/PassportVerificationRequest.kt`
- `app/src/test/java/com/apple/android/music/PassportSessionPolicyTest.java`

## Git 提交描述
`fix: 新增独立 Android 官方验证会话与原扫码恢复机制，完善 QQ 和酷狗登录会话清理`
