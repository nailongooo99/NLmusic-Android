# NLmusic 汽水播放签名器补充更新

## 修改范围

基于上一轮 `NLmusic-定向优化-完整源码.zip`。参考用户上传的 myMusic `SodaProvider.kt`、`SodaQrSigner.kt`、`SodaQrHttpGateway.kt`、`SodaQrLogin.kt` 以及 `THIRD_PARTY_NOTICES.md`。

### 已实现源码

- “我的 → 账号设置 → 汽水播放签名器”改为实际配置界面，默认选中参考项目中的 SodaM 公共签名服务地址，支持自建 HTTPS 签名服务、Token 输入、同意并启用、关闭。
- 签名配置绑定已验证账号、稳定设备 ID，使用原 Android Keystore AES-GCM 加密账户库保存；退出汽水账号清理签名配置，账号切换不能沿用其他用户授权，禁用账号暂停使用。
- 对已授权会话的 `track_v2`、播放计数和最近播放写入接入参考服务的 POST `/sign` 接口形状。保持原业务请求体、请求头与 HTTPS 目标；签名响应仅允许已知签名字段及指定查询参数，不接受第三方提供的替换 URL、Cookie、Host 或 Authorization。设备标识不匹配拒绝提交；签名服务限流/忙可短暂重试，业务写不自动重复。
- 与现有播放上报共享业务设备标识；保留原始二维码登录设备标识。保护原有账号验证、明文可播放范围、音质和预览限制，不进行 DRM 解密或绕过会员权限。
- 保留原 Glasmio/COUI 组件、包名、Android 13 最低要求、版本号、R8 Full 和签名构建工作流。

### 与 myMusic 尚未完全一致的部分

1. 参考项目明确记载其作者获得了 SodaM 公共签名服务使用授权。该授权及其内置 Token 没有复制到 NLmusic。需要从服务方获得自己的 Token，然后在设置中填写。没有凭据时不会自动发送 Cookie。
2. 公共服务为明文 HTTP。如果用户明确同意且已获授权，签名服务会收到汽水 Cookie、业务请求内容和设备标识，网络中间方也可能读取这些数据。首次启用必须在应用内明确同意。建议使用已授权的可信 HTTPS 服务。不会自动将所有用户登录态上传到该地址。
3. myMusic 中的私有安全 SDK（sdk-glue.js、bdms.js 等）和注入官方同源身份的验证桥未移植。参考通知中明确其为厂商闭源、混淆的 Web 安全组件，未提供可验证的独立再分发及集成授权。本轮仍保留上一轮平台官方 HTTPS 验证页面、原会话恢复与服务器重新确认路径，不能声称达到完整 SDK 等效。
4. 未执行真实 SodaM 签名请求、真实汽水登录、官方 App 播放记录互通测试；接口能否接受本实现尚待验证。本轮不包含受保护流解密。
5. 本地环境未安装 Android SDK、Kotlin 编译器及 adb，Gradle Wrapper 下载失败，没有生成真实 APK，也无法保证 Android 编译通过。新增 Android instrumentation 测试未运行。不要将本包当作已验收的正式 Release。

## 实际测试

- 新增纯 Java 签名策略测试：14 项断言通过（可见 ASCII、长度、设备 ID、签名头白名单、拒绝 Cookie/Host/Authorization 注入、设备一致性）。
- 上一轮播放时钟及汽水登录诊断：播放时钟测试及 42 项断言通过。
- 原发行流程测试：17 项通过，使用模拟 Gradle/apksigner，不等于真实 APK。
- 新增 Android 测试覆盖地址校验、签名响应解析、伪造目标 URL 与 Cookie/Host 覆写拒绝；未执行。
- Gradle Wrapper 实际构建尝试未成功，无法下载 Gradle 9.6.0。保留 `.github/workflows/build.yml`、`.github/workflows/release.yml` 和签名脚本，Build 工作流增加 JDK-only 签名策略检查。

## 使用方法（需有效服务授权）

1. 将 ZIP 解压到原仓库，提交后先等待 Build 工作流真实编译和检查结果。
2. 使用原签名密钥和已配置的 GitHub Actions Secrets 运行 `Nailong Music Release`；下载通过验签的 Artifact。版本号仍为 3.4/7，未擅自改动标签。
3. 安装已构建 APK 后，扫码登录并启用汽水账号。打开“我的 → 账号设置 → 汽水播放签名器”，地址默认选择 SodaM 公共服务；填写服务方授予你的 Token。请阅读授权提示后决定是否开启。
4. 测试开播、暂停恢复、切歌、最近播放、关闭签名器和退出账号；观察真实平台结果。业务写入尚未确认能否成功。

Git 提交：`feat: 接入可授权的 SodaM 签名服务配置与汽水播放请求签名`
