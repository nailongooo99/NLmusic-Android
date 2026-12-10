# NLmusic 定向更新及交付说明

## 1. 本轮修改范围

基于用户上传的 `NailongMusic-R8-Release单元测试修复版-完整源码.zip`，核对同批上传的 myMusic、LX Mobile、Glasmio 与 COUI 17 参考项目。保留原有 Glasmio/COUI 组件与页面布局、包名、minSdk、已有更新地址、签名要求和数据存储标识，不对其他模块作升级。原项目真实版本号为 3.4 / 7，本轮不擅自修改它。新安装包的桌面显示名与应用内相关文案为 NLmusic。

### 汽水音乐

- 原生二维码请求采用每次扫码独立 CookieJar，并为其设置会话专属 msToken Cookie；补充参考项目的扫码状态（2/scanned）、过期状态和成功响应中的多种会话字段。
- 继续要求服务端确认和账号资料校验；不以 Cookie 存在、二维码扫描或 WebView 返回直接认定已登录。官方验证入口支持显式的嵌套 decision 验证 URL，验证返回后使用原会话与服务端发出的有界 biz_params 重发确认，保护原二维码 token 和身份字段。未提供可安全打开的验证页面时仍拒绝继续。
- 新增“账号设置 → 汽水音乐 → 重置登录设备”。确认后只退出本机汽水账号并清除本机汽水扫码设备标识，下次扫码重新生成。
- 新增“汽水播放签名器”状态说明。**没有启用参考 myMusic 的 SodaM 公共签名器**：参考源码的默认服务为明文 HTTP，且请求包含账号 Cookie；不向第三方泄露账号凭据，不使用私有签名或 DRM 解密机制。继续使用原项目的汽水官方 HTTPS 路径。没有复制 myMusic 的私有安全 SDK/脚本资源，也没有实现私有组件的完整同等行为。
- “同步汽水播放记录”默认关闭，首次开启需明确同意。已验证账号通过汽水平台直接返回的音频实际播放时，尝试向官方 HTTPS 接口发送最近播放、播放计数及真实播放进度/时长事件。15 秒实际播放间隔统计，不按拖动后的进度估算收听时长，不因预加载计数。暂停/切歌/播完/播放器释放结算；后台工作串行、有界，不自动重复写入；退出或切换账号、设备重置、关闭开关后丢弃未发出的旧身份事件。已发出的网络请求无法撤回。
- **未验证服务端是否接受未签名写入、埋点或是否与官方 App 实际互通**；这些是待真机/真实账号验证的尝试性功能，不是已保证成功的互通。不复制参考项目的签名密钥、Token、私有 SDK 或受保护音频处理代码。

### 状态通知

解析开始和解析失败类通知不再按 3.5 秒自动消失；成功解析（播放器获得地址并初始化）清除旧解析提示，新通知替代旧常驻解析提示。其他普通通知继续保留原有 3.5 秒显示规则。沿用现有关闭按钮和播放器展开时隐藏横幅的规则；用户手动关闭仍可关闭提示。

### 洛雪音乐

“我的 → 导入在线歌单”支持 LX Mobile 源码实际使用的 `lxmusic://songlist/play/{source}/{id或百分号编码URL}/{index可选}`、`lxmusic://songlist/play?data=百分号编码JSON` 及 `source__id` 在线队列标识。支持 `wy/tx/kg/kw/mg` 五个平台，自动选择原始平台并沿用既有歌单预览、校验及保存逻辑。只导入，不执行 LX 的播放动作；链接域名、重定向及来源匹配仍受原项目限制。未新增 LX 本地 `.lxmc` 备份文件导入，未新增私密歌单的授权能力。

## 2. 已执行的测试

- JDK playback / QR trace: 通过
- Original release orchestration: 通过
- Shell syntax: 通过
- check_page_loading.py: 未通过
- check_playback_regressions.py: 未通过
- check_startup_safety_source.py: 未通过

JDK 纯 Java 测试实际编译并运行生产 `QishuiPlaybackClock.java` 与 `QishuiLoginTrace.java`：播放时间、暂停恢复、单次计数、进度周期通过；原 QR 诊断 42 项断言通过。原发行编排测试 17 项通过，使用模拟 Gradle/apksigner，不等同真实 APK 构建或验签。

三个历史静态回归脚本对照未修改的原上传包，发现以下失败均原本存在：
- `check_page_loading.py`：requested build metadata remains；visible material does not depend on list scroll or optional-motion throttling。\n
- `check_playback_regressions.py`：landscape right rail and orientation transitions。\n
- `check_startup_safety_source.py`：startup helpers tolerate malformed update/announcement preferences。\n

新增 `NLmusicPlaylistCompatibilityTest.kt` Android instrumentation 测试覆盖 LX 路径、JSON 形式及恶意链接拒绝；当前环境缺少 Android SDK/设备，未执行。也没有运行完整 Kotlin/Compose 编译、Lint、真机、R8 或各品牌机型测试。

实际尝试命令：`bash gradlew :app:assembleRelease --offline --console=plain`。Gradle Wrapper 尝试下载 Gradle 9.6.0 时失败（`UnknownHostException: services.gradle.org`）。本环境无 Android SDK、adb 或 apksigner。因此没有生成真实 APK，不提供伪造安装包。没有用户原签名密钥，无法制作能够覆盖原安装的发行包。

## 3. GitHub Actions 构建

源码包含 `.github/workflows/build.yml`、`.github/workflows/release.yml`、`.github/workflows/android-compatibility.yml`、Gradle Wrapper 和 `scripts/build_signed_release.sh`。保留原始 R8 Full、minify、资源压缩、签名证书指纹校验及原 APK 文件命名。新增 JDK 回归测试步骤。

1. 将 ZIP 解压后的项目文件放入已有 Git 仓库根目录，检查变更，保留自己的 `.git` 历史。不要提交密钥库。
2. 使用 `git add -A`、`git commit -m "feat: 更名 NLmusic，完善汽水登录与播放上报、常驻解析提示及洛雪在线歌单导入"`、`git push`。
3. GitHub 仓库的 Actions 页面先查看 Build 是否通过。此步骤会运行 Debug 编译、JUnit、Lint 及现有 consumer 检查。
4. 在 Settings → Secrets and variables → Actions 设置已有原始签名的 4 个 Secrets：ANDROID_KEYSTORE_BASE64、ANDROID_KEYSTORE_PASSWORD、ANDROID_KEY_ALIAS、ANDROID_KEY_PASSWORD；在 Variables 设置 ANDROID_SIGNING_CERT_SHA256。必须使用原 APK 对应证书，不要换新证书。原有配置已存在则不要覆盖。
5. Actions → Nailong Music Release → Run workflow，选中分支并运行。通过后下载 `nailong-music-signed-release` Artifact 中的 APK、SHA256SUMS.txt。手动运行不会创建 GitHub Release。
6. 只有决定新版本号并同步 `app/build.gradle.kts` 与自身更新服务器后，才推送匹配 versionName 的新版本标签触发正式发行；不要覆盖已有标签。原项目版本仍是 3.4 / 7。

真机验收需覆盖 Android 13 及以上、不同品牌 WebView/后台音频和系统电池策略，扫码、2046 验证、取消、超时、退出、切歌、后台播放、拖动进度、断网、洛雪链接解析、Release 冷启动和升级安装；确认汽水服务端实际返回结果后，才可判断互通完成。
