# NLmusic 7.3.5 · Build60 五项定向修复交付

## 重要说明
本包是从用户上传的 Build59 解包后修改的完整工程源码。**不是已编译或签名的正式 APK**。包名仍为 `com.apple.android.music`，minSdk=33，原 compileSdk、targetSdk（37.1/37）、版本号 7.3.5、versionCode=8 与原发行签名策略均保持不变。Build60 仅为本次工程包标识。
 
### 五项功能
| 功能 | 使用路径及实现 | 需要真机/服务端确认 |
|---|---|---|
| 歌词时间偏移 | 播放器/设置 → 歌词设置 → 时间偏移（仅此歌曲）。输入毫秒，正数延后、负数提前。固定打开对话框时的录音与队列身份，保存前校验范围，IO commit 成功后立即刷新；0 是有效的显式重置。保留历史键兼容、跨平台已验证录音匹配、个性化备份。 | 同一首歌进出播放器、切歌曲后返回、重启、音源切换、逐字/桌面/蓝牙/推送时间轴；未播放时不创建偏移记录。 |
| 收款码缓存 | 设置 → 支持我们。先从 filesDir 私有原子缓存读取最近一次有效图片，网络状态改变/验证后重新向原 HTTPS 地址取图；页面打开时每约 60 秒条件刷新，失败退避重试，断网保留缓存。无缓存时显示重试入口；不使用明文 HTTP 或跨域跳转。第一次离线且此前没有缓存无法显示图。 | 首次在线加载→断网重启→进入设置→恢复网络→服务器换图；坏图、HTTP 错误、慢网不覆盖旧缓存。实际付款前应确认官方收款人。 |
| 酷狗 VIP | 设置 → 账号设置 → 启用且已验证的酷狗账号 → 每日 VIP 福利签到。按账号隔离自动开关、领取状态；先查服务端历史，基础领取、概念版升级、重新查记录和会员详情。平台要求验证时停止并提示官方客户端验证。直接使用官方网关，未向参考项目公共 API 代理转交凭据。自动默认关闭；开启后在应用前台每五分钟检查，会员弹窗打开每分钟刷新，可手动刷新/领取。 | 登录真实账号核验接口签名/资格；领取日按平台时间（中国标准时间）计算；仅服务端实际返回的记录可见，无法保证跨月份全量或自动领取成功。参考项目 schema 对 tvip 的名称与参考客户端分支有差异，因此以服务端业务线 active concept 最终核验，绝不本地伪造会员资格。系统杀进程/强行停止/后台冻结时不保证签到。 |
| 预测性返回 | 设置 → 主题设置 → 预测性返回手势。Android 14+ 公开 Activity Compose API；真实父场景手势预览与同一 transition 保持到取消/完成，防止目标切换导致动画跳变。页面/播放器所有权变化时不执行旧手势，搜索保留内容至收起完成，并尊重 IME 与上层播放器。Android 13 及禁用状态为普通按键完成式返回。 | 三键、手势左右边、桌面、半途取消、旋转/折叠、快速连按、搜索回退、播放器弹窗；由系统控制返回桌面动画。搜索历史来源返回使用轻量变换，提交时恢复上下文，不声称与 CurrentMusicX Nav3 动画完全一致。未采用参考项目隐藏 API 绕过。 |
| 歌词推送 | 设置 → 播放设置 → 歌词与显示 → 歌词推送。Lyricon 词木/SuperLyric/LyricInfo/关闭，单选；默认 LyricInfo、ColorOSBridge、翻译开启，罗马音/优先翻译关闭。优先翻译会在有翻译时替换主行、清除与原词不对应的逐字时间，缺翻译保留原词。LyricInfo 写入 framework MediaSession extras 和自定义元数据；ColorOSBridge 扩展原始 ELRC、翻译、提供方等字段。Lyricon 使用参考 SDK，SuperLyric 使用 4.0 全量文档 API；切歌清空、异步生成防过期、暂停/倍速/seek 由唯一播放时钟同步。过大的文档不推送，避免 Binder 事务超限。 | 对应接收端须安装/授权并支持协议；不同 OEM、系统版本与模块权限会影响显示。必须确认第三方 SDK Maven/JitPack 解析、R8、Binder 和真机显示。LyricInfo 是参考项目中的正式拼写。 |

## 参考范围
- Glasmio-main / COUI-Kit-main：保持原组件导航、搜索、弹窗、列表、按钮和主题；本次没有导入另一套设计语言。
- myMusic 1.1.184：按播放歌曲身份保存偏移、缓存歌词与舞台歌词分离；LX Mobile：毫秒时间基准、原 LRC 解析与逐行/逐字偏移原则。
- kgka Music HL 4.0.0：领取记录、签到、升级与会员业务线字段；md3Music 6.5.0 的打包模块用于查阅直连网关路径，以及原生三个歌词协议的模型与生命周期。
- CurrentMusicX 1.3.8：按页面所有权、返回取消收敛、搜索/播放器覆盖层优先级的设计；保留 NLmusic 自身的导航结构与公开 API。
 
## GitHub 新手发布步骤
1. 先把当前 Git 仓库保存为独立分支或提交，避免直接覆盖主分支导致无法回退。将本 ZIP 解压到一个空目录（ZIP 根即项目根），不要将 ZIP 文件本身放进仓库。对比同包的变更清单，把修改与新增文件同步到仓库，保留 `.git/` 和原密钥/Secrets。
2. GitHub Desktop 可检查 Changes，再 Commit 到测试分支并 Push；命令行可在仓库根运行 `git status`、`git diff --check`、`git add -A`、`git commit -m "fix: 修复歌词偏移与预测性返回并新增收款码缓存、酷狗VIP签到和歌词推送"`、`git push`。不要把签名私钥或账号 Cookie 提交到 Git。
3. 在 GitHub 仓库 **Actions → Build**，等待新增离线测试、SDK 安装、Kotlin 编译、重复类校验、unit test、Lint、assembleDebug 全部通过。先下载 Debug artifact 验证五项功能；若失败，提供失败日志而不是忽略。
4. Actions → **Android 13–17 compatibility smoke** → Run workflow；现有工作流会构建 minified Release 并运行全部 Debug instrumentation（包括 Build60FeatureTest），随后以真实动画时钟复测 Build59InteractionTest（增加了返回所有权变更测试）。模拟器成功并不替代 OPPO/OnePlus/realme、vivo/iQOO、小米/Redmi、三星等真机的实际接收端和系统行为验证。
5. 保留原仓库 Settings → Secrets and variables → Actions 的 `ANDROID_KEYSTORE_BASE64`、`ANDROID_KEYSTORE_PASSWORD`、`ANDROID_KEY_ALIAS`、`ANDROID_KEY_PASSWORD` 以及变量 `ANDROID_SIGNING_CERT_SHA256`。不要重新生成不同签名，否则可能不能直接覆盖安装。已有 Release workflow 会先调用 Build；手动分支构建生成签名 Artifact，推送新的唯一 v* 标签才触发 GitHub Release。当前包未擅改 versionCode；正式升级发布前按你的发行计划递增 versionCode，使用未发行的标签。
6. Release 构建保留 `isMinifyEnabled = true`、`isShrinkResources = true`、`android.enableR8.fullMode=true`，新增仅限歌词协议 SDK 的 keep 规则，保留之前签名/校验流程。不要在编译失败时关闭 R8 绕过问题。

## 验证边界
- 本地仅实际执行离线 Java 策略、自带 Python 源码集成/旧回归、ZIP 文件完整性测试，详见测试日志。
- 没有本地 Android SDK、Gradle 缓存或可用的公网 Maven/Gradle 下载；Wrapper 下载失败，未进行 Kotlin 完整编译、Android instrumentation、R8/APK 构建、签名或品牌真机验收。VIP 服务及收款码线上地址未经实地请求；没有使用任何真实登录凭据。第三方依赖版本为所给参考文件内版本，需 CI 验证解析。
- 所有新增行为均限制于指定五项功能及相关测试、README、构建依赖、第三方说明和原工作流。其他源文件按原始字节保留（见改动清单）。
