# NLmusic — 发行时预置公共客户端授权配置

本轮仅针对上一版“安装后必须输入 Token”的使用体验，新增可选的发行构建配置。未复制 myMusic 使用的签名服务授权凭据，未移植官方闭源安全 SDK 或受保护音频解密。

## 开箱即用方式

服务运营者应明确授予 NLmusic 一份**允许随公开 APK 分发**的公共客户端凭据。请勿使用私密服务 Token、账号 Cookie 或其他项目未经授权的凭据。

1. 在自己的 GitHub 仓库 Settings → Secrets and variables → Actions 中，创建名为 `NLMUSIC_SODAM_PUBLIC_CLIENT_TOKEN` 的 Repository secret，值为获准随 NLmusic APK 分发的凭据。
2. 原有发行签名配置保持不变。运行 Actions → Nailong Music Release。Release 构建将该值写入 `BuildConfig.SODAM_PUBLIC_CLIENT_TOKEN`；Debug 构建保持空值。未配置时仍可正常构建。
3. 安装真实构建成功的 APK 后，扫码登录汽水账号，进入原有汽水播放签名器设置。若已配置发行授权且使用默认公共服务，Token 输入框提示“已配置发行授权，留空即可”。阅读账号 Cookie 传输提示后点击“同意并启用”，不需要手动输入 Token。
4. 如果更换自定义服务地址，不会将预置凭据传给该地址；自定义地址仍使用独立授权。旧的同账号、同地址配置优先保留；如需换用新的发行授权，先关闭签名器再重新启用。

**注意：** GitHub Secret 只是避免将值直接提交进源代码。任何写入 APK 的公共客户端凭据都可以被提取，R8 不能保证其保密性；因此只有明确允许公开客户端分发的凭据适合此方案。默认公共服务仍使用明文 HTTP，且签名请求含账号 Cookie；不会在用户未确认前自动发送。

## SDK 范围

参考 myMusic 的 `THIRD_PARTY_NOTICES.md` 和 libresoda 上游 README：Web 安全 SDK `sdk-glue.js`、`bdms.js` 不属于 libresoda 的 AGPL 授权范围。当前未取得 NLmusic 集成与发行的授权证明。本轮保留上一版官方验证页面和原会话校验；不声称完成全量 SDK 等效移植。需要平台提供可集成和再分发的 SDK 或书面授权。

## 验证

- 实际通过 19 项签名策略断言（其中 5 项为本次新增的预置凭据绑定检查）。
- 实际通过播放时钟测试、42 项汽水登录诊断断言、17 项原有模拟发行编排测试。
- 未进行真实服务请求、真实账号联调、Android SDK 编译或真机验收。当前环境缺少 Android SDK，Gradle Wrapper 下载失败，未生成真实 APK。
- 原包名 com.apple.android.music、Android 13 起、原版本号、Glasmio/COUI 17 双 UI、R8 Full 配置、原签名证书检查、README 固定提示词保持不变。

建议 Git 提交：`feat: 支持发行时预置获授权的 SodaM 公共客户端配置`
