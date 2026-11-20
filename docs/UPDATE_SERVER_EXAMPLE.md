# 奶龙音乐：版本更新与云端音源部署（Android 13+）

客户端版本 1.0 / applicationId `com.apple.android.music`。请在对应 HTTPS 站点部署下面三个文件，并用手机浏览器逐一确认返回 HTTP 200 **且响应体是纯文本或合法 JSON**。

## 1. 版本号 banbenhao.md

地址：`https://www.nailong.link/nlmusic/banbenhao.md`

UTF-8 文件仅放当前版本号，例如：

```text
1.1
```

也可写 `版本号：1.1`。远程版本不等于当前安装 APK 的 `versionName` 时，应用关闭音乐功能，只显示强制更新界面。失败/离线时若有上次验证到的版本，按上次版本判断；首次离线、完全没有可信版本时不会谎称发现更新。

## 2. 更新信息 gengxindizhi.json

地址：`https://www.nailong.link/nlmusic/gengxindizhi.json`

必须是**标准 JSON**。新版本更新内容必须加双引号，渠道必须是返回 APK 文件的**直链**。例如：

```json
[
  {
    "新版本更新内容": "修复排行榜加载错误，提升播放器稳定性。",
    "channels": [
      {
        "name": "服务器1",
        "url": "https://example.com/releases/NailongMusic-v1.1.apk"
      },
      {
        "name": "网盘1",
        "url": "https://example.net/direct/NailongMusic-v1.1.apk"
      }
    ],
    "sha256": "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
  }
]
```

请把示例 `example.com`、`example.net` 换成有效的 HTTPS 直链。示例 `sha256` 不是任何真实 APK 的哈希，必须换成实际文件的 SHA-256，否则会拒绝下载。暂时不使用哈希时，**删掉 sha256 字段**即可；建议正式发布始终填写正确的 SHA-256。`sha256` 也支持保留字 `"可选"`，但不推荐。

新 APK 的包名必须是 `com.apple.android.music`，`versionName` 必须与版本号文件一致，`versionCode` 必须大于已安装应用，并使用**与现有 `com.apple.android.music` 版本相同的签名证书**。如设备上已安装其他包名（例如 com.apple.android.music）的历史测试版本，Android 会把本版视为另一个应用；请先备份数据再切换。

## 3. 云端音源 yinyuan.md

地址：`https://www.nailong.link/nlmusic/yinyuan.md`

按行填写通过审查、你有权使用的 LX UserApi v2 JavaScript 音源 HTTPS 地址：

```text
https://example.com/sources/source-one.js
https://example.com/sources/source-two.js
```

空行及以 `#` 开头的注释可跳过。程序会把所有有效地址加入内部始终启用的云端源列表，界面不展示也不可关闭它们；用户可另外添加、删除自定义音源 URL。来源脚本须按 LX v2 协议执行 `lx.on(lx.EVENT_NAMES.request, ...)`、`lx.send(lx.EVENT_NAMES.inited, { status: true, sources: ... })`，在请求 `action: musicUrl` 时返回可播放 HTTPS 直链。音源服务是否能够提供合法音频、是否需要登录、是否有版权限制，应由发布者负责核实。

**当前线上检查**：测试时 `yinyuan.md` 返回 404，而更新 JSON 存在未加引号的中文更新内容。请先部署/修正，否则云端音源无法生效，强制更新界面也不能正常列出渠道。

## 4. 下载路径与安装

- 普通 Android 13 及更新版本：下载至本机 `Download/` 目录，这是应用可以通过 MediaStore 正常写入、用户也可以找到的目录。
- `/data/adb/NLkernel/` 是受系统与 Root 权限保护的私有目录。普通应用无法直接写入；为避免让普通设备崩溃、越权或静默执行 Root，本项目没有擅自调用 `su`。若确实需要这个**精确路径**，必须另行在有 Root 的设备上设计用户可见的授权导出流程，并进行机型专项测试。
- 下载后校验文件头、包名、版本号、递增 versionCode（以及配置的 SHA-256），使用 `content://` 和 Android 系统安装器安装。若系统不允许未知来源安装，按提示前往系统设置授权，再返回点“立即打开安装包”。用户可以选“采用其他方式打开”。
- 不提供静默安装或跳过系统安全确认。安装完成后重新启动应用，重新检测云端版本。

## 5. 发布前必须完成的真机验证

在线版本匹配、版本不匹配强制更新、首次离线/已缓存版本离线、无效 JSON、HTTPS 直链重定向、SHA-256 错误、APK 包名/版本不符、重复已下载包、安装器打开失败、无“允许安装未知应用”权限、Android 13~最新系统以及主要品牌 ROM 的文件访问限制。
