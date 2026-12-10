# NLmusic：SodaM 默认签名器与汽水安全 SDK 接入

## 本轮基准与授权

基于上一轮 `NLmusic-SodaM发行授权预配置-完整源码.zip`。
以用户提供的 `myMusic-main.zip` 为参考。用户确认 NLmusic 已获得 SodaM 公共服务、内置公开客户端凭据及安全 SDK 的使用与发行授权；本项目按该确认完成源码接入，未独立向服务运营者或 SDK 权利人复核授权范围。保留上游许可文件与第三方声明。

## 已实现的源码改动

### 1. 默认 SodaM 签名器

- 默认服务地址及公开客户端 Token 从 myMusic 的 `SodaProvider.DEFAULT_SIGNER_URL`、`DEFAULT_SIGNER_TOKEN` 原样取得。离线检查确认相等；不在文档、日志或界面中回显完整 Token。
- 不再要求手动填写 Token、配置 GitHub Secret 或自建服务才能选择默认签名器。首次扫码选择“同意并扫码”，保存经服务器确认的账号后同时启用默认签名器。原版本已登录账号在设置中点击“同意并启用”即可，Token 留空。仍可切换自定义服务、手动填写独立 Token、关闭签名器。
- 保留可选的 Release 环境变量 `NLMUSIC_SODAM_PUBLIC_CLIENT_TOKEN` 作为发行者后续轮换凭据的覆盖项；不设置也有参考默认值。默认凭据只绑定到参考默认地址，不发送至自定义服务。
- 签名协议支持原业务请求中的 GET 与 POST、原 URL/请求头/请求体、`X-SS-STUB`、签名头及查询参数。补齐参考 PC 公共参数与 UA。接入本项目既有取流、账号资料、账号歌单、歌单详情、播放计数、最近播放读写和个性化 feed 路由；无签名的首次 QR 登录资料确认仍走原平台接口。
- 签名服务返回新设备 ID 时，在任何业务请求发出之前，使用更新后的 URL 重新请求一次签名；拒绝无效标识、重复变更及替换原业务目标的响应。采用的签名设备标识在当前账号签名会话内保持一致，登录设备与业务身份仍分别管理。
- Cookie 和用户配置继续经 Android Keystore 加密保存。公共服务使用明文 HTTP，Cookie 会包含在获得同意的签名请求中；明文连接及可提取的 APK 客户端凭据风险依然存在。登录前明确告知并允许选择不启用，未登录用户不自动向该服务提交账号凭据。

### 2. 安全 SDK 资源与实际运行路径

myMusic `app/src/main/assets/soda/security/` 的 6 个文件全部原样复制，逐个 SHA-256 校验：
- `bdms.js` — `dd918a8d2028d68b47407e205eae01d9d674daa51013bc6c5efc0573e4b0a8e0`
- `react-dom.js` — `9db33292007ab6c38527b39d5663e976a305564e19b2a5a8713ea2b2c00f505d`
- `react.js` — `229bbf4d0e7488209564152c6723497f1ac3934136ca1684233d2fa88fa4146f`
- `sdk-glue.js` — `42f03c3d8f25c3b4f8c499b456999377b1a9d7c5238a0a95d252d6a64ae91b13`
- `security_host.html` — `6ccd76ea5e9a7f65c923015927aecdb7d31715731a1f239962c3f698c022b6cf`
- `soda_verify.html` — `5cbd2d637a9024d0504085a08fb9f180fc21d8e98fdd357f79e606f65c78c314`

- 参考项目目前的默认 `SodaQrHttpGateway` 使用独立的直接 HTTP(S) Passport 会话；仅 `error_code=2046` 时调用 `SodaQrSigner` 的可见二次验证窗口。本项目沿用现有直接 HTTPS QR transport，并移植此生产验证路径，而非把整个 myMusic Activity、Compose 界面和账号系统覆盖到 NLmusic。
- `SodaVerificationHost.kt` 解析平台下发的完整验证决策，支持 `verify_center` 决策和官方组件 URL，向原版 `soda_verify.html` 传递当前尝试的通用参数。
- 触发 2046 时自动打开原隔离的 `PassportVerificationActivity`，从本地加载 SDK，等待就绪后调用 `__runSecondVerify`。保留原包内浏览器进程隔离、会话期限、取消、页面退出、官方 HTTPS/CDN 白名单；对运行时宿主附加资源策略，不修改原 SDK 文件。
- SDK 完成回调仅表示用户提交了安全验证。继续原二维码会话并携带原 `biz_params` 和 `isResend=true` 重新请求服务器，只有平台确认及账号资料验证成功才保存登录态。不以本地 JS 回调直接认证账号。重复挑战上限为 3 次且不延长原服务端二维码期限。
- `security_host.html` 也已包含；由于参考项目当前生产默认通道不再以旧隐藏 WebView 发二维码请求，该旧宿主不作为 NLmusic 的默认运行入口。
- R8 Full 配置保留，新增 JS 完成桥的保留规则。

### 3. 保留及范围说明

- 保留包名 `com.apple.android.music`、Android 13 起、原版本 3.4 / 7、Glasmio / COUI 17 双 UI、原签名证书及 GitHub Actions 发行流程、固定 README 提示词。
- 保留上一轮播放解析提示、洛雪在线歌单及其他未指定模块，不移植 myMusic 无关平台、原独立界面、私有服务器代码或受保护音频解密。本轮“完整”指请求的默认签名客户端配置和六个安全 SDK 资源及其现行 2046 验证接入，并非所有 myMusic 功能的逐文件复制。
- 当前实现保留 NLmusic 原有的播放授权及受保护流限制，仍需真实服务和真实账号验证音频授权、播放记录互通、SDK 资源域名等兼容性。
- 原始项目 Apache-2.0 文件许可保留，新增上游 AGPL-3.0 许可和相关第三方声明；发行包含上游 AGPL 代码的组合应用时需满足适用的许可证义务，除非另有授权。

## 实际执行的测试

- 19 项签名策略断言通过。
- 26 项 SDK 会话、来源、设备标识断言通过。
- 6 个资源的字节级 SHA-256 检查通过；全部 JS 及 HTML 内联脚本语法检查通过。
- 5 个离线模拟二次验证场景通过（成功、取消/不通过、缺少 URL、脚本加载失败、verify_center 决策展开）。测试仅使用假浏览器与假响应，没有执行真实账号验证或真实网络请求。
- 原播放时钟测试、42 项 QR 诊断断言及 17 项模拟发行编排测试通过。
- 新增 Android instrumentation 测试未执行，不能以离线测试代替 Kotlin/Android 编译及真机验证。
- Android Release 构建尝试：Gradle Wrapper 下载失败：services.gradle.org DNS 解析失败。 当前环境无 Android SDK、adb、apksigner、Kotlin 编译器，也无用户发行签名密钥，因此未生成可安装的真实 APK。

## 使用方法

在 GitHub 原仓库提交此包，先通过 `Build` 工作流真实编译、单测和 lint，再运行 `Nailong Music Release` 生成原签名证书的 R8 Full APK。原有签名 Secrets 不变。默认 SodaM 客户端 Token 已内置，不需要额外配置。真机首次汽水扫码选择“同意并扫码”；真实出现 2046 时验证窗口自动打开。验证成功后原二维码会话会再次检查平台确认。

Git 提交：`feat: 内置 SodaM 默认签名配置并接入汽水安全 SDK 与二次验证`
