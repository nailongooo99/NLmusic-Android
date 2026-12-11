# NLmusic 音源链路与启动兼容重构交付说明

## 交付状态

本软件所有代码由 ChatGPT 辅助生成。本包为基于用户上传的原工程修改的完整源码候选，包含既有依赖配置、Gradle Wrapper、Actions、签名发行脚本及本轮回归检查。不是已验收的正式发行版。包名 com.apple.android.music，最低 Android 13（API 33），版本仍为 3.4 / 7，保留原有 Glasmio / COUI 17 设计语言及 R8 Full 配置。未重置签名或用户数据。

Coda-0.1.6-beta3.zip 内为编译后的 macOS Coda.app 而非 Swift 源工程，不能据此确认其全部接口与实现。myMusic 源码可用于参考签名器设备身份策略；LX 源码用于已有脚本协议。Glasmio / COUI 保持现有组件体系。

## 本轮源码变更

- 启动：非必要组件延迟初始化、启动异常隔离、首次迁移使用非采样渲染兼容路径、持久化兼容锁；保留用户主动恢复渲染功能的机制。新安装默认关闭 COUI 模糊。没有崩溃堆栈，因此这些是防御性修订，不能证明闪退由 GPU 或 UI 线程造成。
- 播放：已下载文件（新索引）→完整缓存→当前可接入的在线音源→最后试听和失败跳过。原始歌曲身份、失败地址、解析会话和换歌代数用于控制失效结果；缓存播放不设网络回源。已有旧下载文件不会自动全部重新索引。
- 在线：网易云采用现有 Current 路线；汽水采用已有授权接口；其他现有平台走奶龙云端与已启用的 LX 自定义脚本。官方接口缺失的平台未虚构接口。跨平台匹配需要原有的歌曲身份一致性检查。
- 音源设置：移至账号与主题之间，移除原来的平台/Current 服务手工选择；显示云端及自定义音源、启停用和测速。测速是脚本读取耗时，并非端到端音频下载速度。云端清单变化或显式刷新会失效对应旧版本；同 URL 内容变化依赖脚本 TTL / 摘要，不保证所有服务端更新立即发现。
- 共享查询：脚本地址、脚本摘要/版本、歌曲与音质组成结果键；短 TTL 缓存、并发合并、失败诊断和按需查询。播放、预取与下载复用脚本查询结果；官方接口尚未完整接入同一缓存。取消固定脚本数量及候选档位数量上限，仍保留并发、超时、内存与安全限制，避免无限请求。
- 优选弹窗：显示本地、已接入的官方及云端/自定义来源，默认读取已知结果，按行查询、查询其他平台、查询其余、从已核实结果中选最佳；同排名优先本地。初次打开并不请求所有网络音源。未知脚本能力只能在初始化后获知。部分账号失败原因仍为通用诊断。
- 音质检测：限量读取 64 KiB 文件头；识别 FLAC 位深/采样率、WAV、MP3/AAC 等，利用可信文件长度与时长计算平均码率，缺少真实时长标明估算。24 bit 无损统一为 Hi-Res，无法核实的音质保留未知，已检测不符显示红色。文件头并不能证明母带制作来源、杜比认证或转码历史。
- 期望音质：Wi-Fi、蜂窝、计费网络、其他非计费网络独立设置，保留优先全景声选项；按 Android 当前网络能力选择并刷新后续预取，不因设置变化主动打断当前播放。VPN 的计费分类取决于系统报告，不能保证所有 ROM 正确；Android 无法可靠识别 Mac 网络或热点宿主品牌。
- 歌词：基于已有平台歌词、Current 与 LRCLIB 实现增加选项；未完成 Coda 所有歌词协议移植。
- 汽水：在已有用户授权签名器会话中先获取服务返回的设备身份，再使用该身份签名，不能将本地模拟设备号当作签名器身份；保留授权/保护检查。旧签名器未返回有效设备 ID 时会失败并需更新服务，不以无授权音频替换会员音频。未验证真实 SVIP 账号；无权播放或受保护内容不解锁。

## 尚未满足的要求

本轮不是需求 1—3 全量验收。尚缺 Coda 全平台官方播放适配、波点平台及其 320k 规则、全部歌词来源、统一官方结果共享、旧下载全量迁移、下载音源明细选择、部分官方音质/缓存联动标记及详细权益原因、所有扩展音质识别/排序、授权加密音频完整下载与解密接口。未验证 Current 真实服务择优、远程云端更新/脚本兼容、Android VPN/低数据模式所有情形、真实播放切源、全部品牌机型及闪退消除。只凭标称档位或文件头不能确认完整实际音质。授权加密音频需合法的解密接口及格式说明，不实现绕过 DRM 或账号权益。

## 实际验证与构建阻塞

10 组离线检查均通过（详见同目录 NLMUSIC_SOURCE_REFACTOR_TESTS.txt）。其中包含 JS 桥接测试、静态源码结构断言、模拟发行流程、签名器策略和 SDK 资源/模拟挑战检查，不等同于 Android Kotlin 编译、R8 打包、服务联调或手机测试。Gradle Wrapper 实际下载尝试报 java.net.UnknownHostException: services.gradle.org；当前工具环境没有 Android SDK、adb、已安装的 Gradle/Kotlin 编译器，也无法访问原发行密钥。没有生成 APK，不提供假 APK。

## 小白构建步骤（GitHub Actions）

1. 在本地原仓库新建测试分支，解压本包到仓库根目录，保留 .git，不删除已有签名 Secrets。先审阅 git diff，确认只包含本轮功能相关变更。
2. push 测试分支，打开 Actions → Build，确认 Debug 编译、单元测试、Lint、MaterialKolor 依赖检查和离线检查全部成功。
3. 确认仓库 Settings → Secrets and variables → Actions 中原有 ANDROID_KEYSTORE_BASE64、ANDROID_KEYSTORE_PASSWORD、ANDROID_KEY_ALIAS、ANDROID_KEY_PASSWORD 仍有效，Variables 中有 ANDROID_SIGNING_CERT_SHA256（原证书 SHA-256）。不要公开密钥或密码。原授权 SodaM 公共客户端令牌如确有需要仍使用既有可公开分发的配置，不将服务器私钥写入 APK。
4. Actions → Nailong Music Release → Run workflow，选择测试分支。成功后下载 nailong-music-signed-release Artifact；里面为 APK 和校验文件。发行脚本检查包名、签名证书及 R8 mapping。手动分支构建不自动发布 GitHub Release。
5. 同签名、版本允许的前提下先备份数据再在测试机安装；保留原生产版本，测试通过后才发行。当前版本 3.4 / 7 未修改，如需新版本正式发行，应自行递增 versionCode/versionName，标签必须等于 v + versionName，且不能重复已有 release 标签。

## 闪退复现与验收

使用 Android Studio Logcat，或连接手机并开启 USB 调试后执行：

    adb devices
    adb logcat -c
    adb shell am force-stop com.apple.android.music
    adb shell am start -n com.apple.android.music/.MainActivity
    adb logcat -b crash -d > nlmusic-crash.txt
    adb logcat -d -v threadtime > nlmusic-startup.txt

若应用可以打开，也可用原有运行日志导出功能。日志需先去除账号、Cookie、签名令牌、个人路径等敏感信息。首次启动、覆盖升级、冷启动、切换两套主题、开启/关闭模糊均需要实机验证。还应测试断网下载播放、完全缓存播放、过期链接/404/超时换源、失败后跳过、不同网络预取、登录/退出账号、SVIP 合法完整音频与试听区别。最低测试 Android 13，再测试实际主力 ROM 和新 Android 版本；签名相同的 Release 构建与 Debug 均需检查。

Git 提交描述：
refactor: 重构本地优先播放链路、共享音源查询及分网络音质策略并加固启动兼容性
