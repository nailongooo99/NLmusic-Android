# 奶龙音乐：GitHub Actions 签名发行（零基础 Windows 教程）

本软件所有代码由 ChatGPT 辅助生成。本次只调整构建、签名、Git 与发行相关内容，不改变应用功能或设计语言。

## 1. 以实际 Gradle 配置为准

| 项目 | 当前配置 |
| --- | --- |
| 软件名 / 包名 | 奶龙音乐 / `com.apple.android.music` |
| 最低系统 | Android 13（API 33） |
| targetSdk / compileSdk | 37 / 37.1 |
| versionName / versionCode | 3.4 / 7 |
| JDK / Gradle / AGP | 21 / 9.6.0 / 9.4.1 |
| NDK / CMake / CI 验签 Build-Tools | 30.0.16248370 / 3.22.1 / 36.0.0 |
| Release | 原 `isMinifyEnabled=true`、`proguard-android-optimize.txt`、`android.enableR8.fullMode=true` 与 V1/V2/V3 签名设置 |
| 发行文件 | `NailongMusic-v3.4.apk`、`SHA256SUMS.txt` |

注意：README 中 3.5 / versionCode 8 属于历史说明；当前上传源码的真实版本是 3.4 / 7。本轮没有擅自修改版本。若旧手机上已安装更高 versionCode 的版本，必须在你明确确认升级版本后提高 versionCode，不能靠相同证书规避 Android 降级保护。

## 2. 找到本机原始证书（不要生成新证书）

在 Windows 电脑上解压完整项目，使用 Android Studio 打开含 `settings.gradle.kts` 的目录，打开底部 Terminal（PowerShell），在没有设置本教程 CI 签名环境变量的情况下运行：

```powershell
.\gradlew.bat :app:signingReport --console=plain
```

查找 `Variant: debug` 下的 `Store`、`Alias`、`SHA-256`、`Valid until`，并确认本地 `release` 的 SHA-256 与 `debug` 一致。Android Studio 默认路径通常是：

```powershell
$key = Join-Path $env:USERPROFILE ".android\debug.keystore"
Test-Path -LiteralPath $key
```

`True` 表示存在。若 signingReport 的 Store 不是默认路径，请将 `$key` 改成实际完整路径，不能使用另一台电脑新生成的同名文件。若 signingReport 出现 `Missing` 或文件找不到，停止发布，先寻找历史备份。不同电脑通常生成不同证书；相同别名和密码不代表相同签名。上传的工程里 `reference/lx-music-mobile/android/app/debug.keystore` 是参考项目自带的密钥，不是你的已验证原签名，不能使用。

Android Studio 默认生成的 Debug 密钥一般使用：

- Alias：`AndroidDebugKey`（以 signingReport 中实际 Alias 为准）
- Store password：`android`
- Key password：`android`

如果以前改过密码、别名或路径，必须填写自己的真实值，不能照抄默认值。若有历史已发行 APK，强烈建议用 Android SDK 的 apksigner 先验证其证书指纹与 signingReport 完全一致：

```powershell
# 将下面的 SDK 目录和旧 APK 路径换成你的真实路径。
$sdk = Join-Path $env:LOCALAPPDATA "Android\Sdk"
& "$sdk\build-tools\36.0.0\apksigner.bat" verify --verbose --print-certs "D:\APK\旧版本.apk"
```

SDK 实际路径在 Android Studio → Tools → SDK Manager 查看；若未安装 Build-Tools 36.0.0，先在 SDK Tools 的 Show Package Details 中安装，或改用本机已安装的可用 apksigner 版本。比较 `Signer #1 certificate SHA-256 digest` 与 signingReport 的 SHA-256（忽略冒号、空格和大小写）。

把原密钥库备份到可靠的加密离线存储，并单独保存密码。不要删除、重建或覆盖原 debug.keystore；不要发给 ChatGPT、其他人、公开仓库或网盘共享链接。

本方案是“以原 Debug 证书签名的优化 Release APK”，不是新生成的正式发布证书，也不是 Google Play 推荐的生产签名方案。即使 Release 不可调试，Debug 证书本身仍是 Debug 证书，安全性与商店准入可能受限。若未来要迁移密钥，先单独规划已安装用户的升级和签名轮换方案，不能直接换证书。

## 3. 建立 GitHub 私有仓库

1. 在 GitHub 登录后，点击右上角 `+` → `New repository`。
2. Repository name 可填写 `NailongMusic`，Visibility 建议选择 **Private**。
3. 首次导入已有项目时，不要勾选 Add a README、.gitignore 或 License，创建空仓库。已有仓库请不要强制覆盖原历史。
4. 电脑安装 Git for Windows；用 Android Studio Terminal 或 PowerShell 进入解压后的项目根目录。

## 4. 配置 GitHub Actions Secrets 与证书指纹

在仓库页面进入 `Settings → Secrets and variables → Actions → Secrets → New repository secret`。逐项创建以下四个 Repository secrets（不是代码文件）：

| Name（区分大小写，请原样复制） | Secret 内容 |
| --- | --- |
| `ANDROID_KEYSTORE_BASE64` | 原 debug.keystore 完整文件的 Base64 单行文本 |
| `ANDROID_KEYSTORE_PASSWORD` | 原密钥库密码（默认通常 android） |
| `ANDROID_KEY_ALIAS` | signingReport 的 Alias（默认通常 AndroidDebugKey） |
| `ANDROID_KEY_PASSWORD` | 原密钥密码（默认通常 android） |

获取第一项的方式：在刚才设置了 `$key` 的本机 PowerShell 中执行下列命令，将 Base64 文本直接放入剪贴板，不产生需要上传的本地文本文件：

```powershell
Set-Clipboard -Value ([Convert]::ToBase64String([System.IO.File]::ReadAllBytes($key)))
```

然后将剪贴板内容粘贴进 `ANDROID_KEYSTORE_BASE64` 的 Secret 输入框并保存。不要粘贴文件路径、证书指纹或 Base64 的前缀；必须是完整密钥库的 Base64。粘贴后清空剪贴板及系统剪贴板历史。Base64 只是编码，不是加密。

再进入同一页面的 **Variables** 标签，点击 `New repository variable`，创建：

| Name | Value |
| --- | --- |
| `ANDROID_SIGNING_CERT_SHA256` | 第 2 步确认过的原证书 SHA-256 指纹，支持带冒号或不带冒号的 64 位十六进制字符串 |

指纹是公开证书的标识，不是密钥或密码。设置这一项是为了防止错误密钥库生成无法覆盖安装的 APK。没有真实密钥库或真实指纹时，发行工作流会失败，不会生成替代证书。

不要把真实密钥、Base64 或密码添加到仓库、README、`local.properties`、工作流 YAML 或提交记录。项目的 `.gitignore` 已包含常用密钥与签名配置文件。`.gitignore` 不能移除之前已被 Git 跟踪的敏感文件，必须检查 `git status`；若曾泄露真实私钥，应按密钥泄露事件处理，而不是只删除当前文件。

## 5. 将项目提交 Git

首次向空仓库导入（已有 Git 历史时跳过 `git init`、`remote add` 等初始化操作，并先确认原分支和 remote）：

```powershell
git init
git branch -M main
git add .
git update-index --chmod=+x gradlew
git status --short
git commit -m "ci: 配置 GitHub Actions 自动构建与签名发行，复用原 Debug 证书并校验 R8 Release APK"
git remote add origin https://github.com/你的GitHub用户名/NailongMusic.git
git push -u origin main
```

将 URL 中的用户名和仓库名换成你创建的实际名称。Git 可能提示通过浏览器登录或首次设置用户名/email。不要使用 `git push --force` 来解决历史冲突。Windows 解压可能丢失 gradlew 的可执行位，因此需要 `git update-index --chmod=+x gradlew`；普通 CI 也显式设置了执行权限。

在 GitHub 的 Actions 页面查看 `Build`。普通 push 或 pull request 只运行离线发行脚本回归、Debug 构建、单元测试、Lint 与原有 Glasmio Maven consumer 检查，不传入用户的发行签名 Secrets。原流程缺少 consumer 所需的本地 Maven staging 步骤，本轮补齐，保留原有库验证逻辑。该 Debug APK 使用 CI 自己的 Debug 证书，只用于测试，不要拿它覆盖原手机上的应用。

## 6. 先手动构建验收，再正式发行

1. 打开仓库 → Actions → **Nailong Music Release** → Run workflow，在默认 `main` 分支上运行。
2. 等待实际 GitHub Actions 的 `verify` 和 `apk` 作业显示绿色。手动分支构建不会创建 GitHub Release。
3. 点击对应运行记录，下方 Artifacts 中下载 `nailong-music-signed-release`，解压获得 APK 和 SHA256SUMS.txt。不要误下载 `nailong-music-debug-and-reports` 里的 Debug APK。
4. 在 Android 13 及以上的测试手机上先备份重要数据，再尝试覆盖安装；不要卸载旧应用来掩盖签名不一致问题。

当手动构建验收通过，且 `v3.4` 标签尚不存在时，在项目终端执行：

```powershell
git tag -a v3.4 -m "奶龙音乐 3.4"
git push origin v3.4
```

必须从已审核、可信的提交打标签。工作流会在 `verify → apk → publish` 全部成功后，将 APK 和校验和自动上传到仓库 Releases。真实 APK 的 `versionName` 必须匹配 tag（3.4 对应 v3.4）；`v3.5` 标签会被当前 3.4 源码拒绝。已有同名 Release 不会通过本流程静默覆盖；正式更新请先确认并提高 versionName/versionCode 后创建新 tag。原有 `gradle.properties` 的 `VERSION_NAME=0.1.3` 是 Glasmio 库版本，不是奶龙音乐应用版本，勿拿它当应用标签。

`publish` 仅在标签构建中拥有 `contents: write` 权限，使用 GitHub Actions 内置 token，无需额外 PAT。如果提示 403，请检查 Settings → Actions → General、组织策略及是否允许 Actions 创建 Release，按最小权限修正。不要为普通 PR 流程增加写权限。

私有仓库只有有权限的用户能访问 Releases 与 Artifacts。如果要向公众分发 APK，需另行设计公开下载渠道；本轮不改变 `www.nailong.link` 的远端更新检测和分发服务器。应用若仍受远端强制版本限制，请核对既有更新系统的版本文件与下载信息（见 `docs/UPDATE_SERVER_EXAMPLE.md`）。GitHub Release 不会自动修改现有业务服务器。请在确认平台内容授权、开源许可证和项目中无真实凭据前，不要公开完整仓库。

## 7. 如何核对发行结果

本地原密钥签名路径仍保留。未设置 CI 环境变量时，可在 Android Studio 终端执行：

```powershell
.\gradlew.bat :app:testReleaseUnitTest :app:lintRelease :app:assembleRelease --console=plain
```

本地 APK 一般位于 `app\build\outputs\apk\release\app-release.apk`。GitHub 的发行 APK 可用前述 apksigner 命令验证；证书 SHA-256 应与旧 APK 完全一致。文件本身 SHA-256 每次构建可能不同，并不代表证书变化。可比较 `Get-FileHash -Algorithm SHA256 .\NailongMusic-v3.4.apk` 与 `SHA256SUMS.txt`。

原 `android-compatibility.yml` 保留，可以在 Actions 中手动运行原 Android 13–17 模拟器矩阵测试（取决于对应系统镜像是否可用）。模拟器不能代表所有品牌。建议另外使用 Android 13 以上的 Pixel、三星、小米/Redmi、OPPO/一加、vivo/iQOO、荣耀和支持 Android APK 的华为系统版本真机抽测安装覆盖、首次启动、播放、息屏/后台播放、通知与下载。系统签名限制、OEM 安装安全扫描、后台电池策略、存储权限及非 Android 兼容的系统不能由签名配置保证。没有改动既有兼容代码、ABI、权限、界面或音频业务。

私有仓库的 R8 mapping 在 `nailong-music-r8-mapping` Artifact 中单独保存 30 天；请按版本备份它用于还原崩溃堆栈。它不会进入 GitHub Release 公开发行资产；公开仓库不上传该 mapping Artifact。

## 8. 常见错误

| 提示 | 处理 |
| --- | --- |
| Missing release signing setting | 检查 4 个 Secrets 和 1 个 Variables 的名字、是否为空 |
| Keystore certificate does not match / APK signer fingerprint ... different | 找回历史发行所用原密钥库，核对旧 APK 指纹，不要用参考项目的密钥 |
| Keystore was tampered with / password incorrect / alias does not exist | 检查真实密钥库密码和别名 |
| Release tag must equal v3.4 | 当前 Gradle 版本是 3.4；先确认版本，勿重写旧 tag |
| `INSTALL_FAILED_UPDATE_INCOMPATIBLE` | 旧 APK 与新 APK 证书、包名或升级规则不一致 |
| `INSTALL_FAILED_VERSION_DOWNGRADE` | 手机已装更高 versionCode；需要明确更新应用版本，不能强制降级 |
| SDK/NDK/Gradle 下载失败 | 检查 Actions 的具体任务日志、SDK 包可用性和网络；不要为通过 CI 随意降低依赖版本 |
| R8/Lint/Unit tests 失败 | 查看第一个失败任务，按实际堆栈定位；本流程不关闭 R8 或跳过测试 |
| Release 已存在或发布 403 | 核对原标签、发行记录和仓库权限；不得静默覆盖已发布安装包 |

## 9. 本轮验证与限制

- 实际检查上传工程的 Gradle 配置、原有签名逻辑、3 个工作流 YAML、README 和 Git 忽略规则。
- `bash -n scripts/build_signed_release.sh` 语法通过；三个 Actions YAML 通过 YAML 解析。
- 实际执行 `python3 -S tests/check_github_release.py`：17 项离线发行流程回归全部通过。使用真实 JDK keytool 创建一次性测试密钥，使用模拟 Gradle 和 apksigner 测试正确密钥、手动分支、指纹大小写/冒号、缺失配置、损坏 Base64、错误证书/密码/别名、构建失败、缺少 R8 mapping、错误包名/标签、验签失败、错误/多签名者、旧产物隔离、密钥清理及文件校验和。测试密钥未打包，不涉及用户原密钥。
- 实际尝试 `bash gradlew :app:assembleRelease :app:testReleaseUnitTest --console=plain --no-daemon`，在 Wrapper 下载 Gradle 9.6.0 时因 `UnknownHostException: services.gradle.org` 失败。执行环境无 Android SDK/NDK、adb、apksigner，无法进入真实 Android 编译/R8、真实 APK 验签、真机测试或执行用户 GitHub Actions。没有构建出真实 APK；上述 17 项不是实际 APK 安装测试。
- 原历史测试中有写死旧 README 提示词或旧版本号的断言，本轮按你的要求替换固定提示词，不修改无关历史测试和业务代码。本轮不宣称原有所有历史回归均已通过。
- 签名流程在 GitHub 使用真实原密钥及 SDK 后仍须完成第 6、7 节验收，才可视为正式发行成功。

官方资料：
- Android 应用签名：https://developer.android.com/studio/publish/app-signing
- apksigner：https://developer.android.com/tools/apksigner
- AGP 9.4 / Gradle 兼容：https://developer.android.com/build/releases/agp-9-4-0-release-notes
- GitHub Actions secrets（含 Base64）：https://docs.github.com/en/actions/how-tos/write-workflows/choose-what-workflows-do/use-secrets
- GitHub CLI Release：https://cli.github.com/manual/gh_release_create
