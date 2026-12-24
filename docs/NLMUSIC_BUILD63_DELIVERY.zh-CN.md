# NLmusic 7.3.5 Build63 · 源码候选交付

基于用户上传的 Build62 完整工程。此次保留版本名 7.3.5、versionCode 8、applicationId com.apple.android.music、minSdk 33、release 签名配置和现有 UI 组件。本包是源码，不是 APK，也不是已经通过 Release 的最终发行版。

## 变更与边界

| 需求 | 本次实际源码处理 | 仍需确认 |
|---|---|---|
| 播放上报 | 网易云 EAPI startplay/play、QQ SDK/时长信标；独立默认关闭授权开关；按实际 Media3 音源路由，计时不以 seek 充当听歌时长，队列和账号/授权版本校验。汽水保留既有业务和遥测机制。 | 账号主人核验官方最近播放、排行和推荐；QQ/网易云内部协议可能变化。酷我在 NLmusic Build62 中没有已验证登录账户；myMusic 的公开资料接口不是登录认证，不能据此开启账号上报，故本次没有实现酷我上报。 |
| ColorOS 16+ 锁屏岛 | 新建 Metadata Builder，握手键、101/102、无词负载、真实 songId、trackKey、generation、逐行/逐字/翻译/罗马音、负偏移起点裁切；TTML 常见媒体时钟与 span textContent 解析，保留英文空格。状态时钟使用 elapsedRealtime、实际位置、倍速、discontinuity revision；暂停低频 tick。 | 仅公开 MediaSession / MediaStyle，保留当前包名，不改系统白名单，不伪装，不新增 Root/Xposed 或隐藏 API。OEM 入口、通知态和云端准入决定原生岛歌词能否显示。未验证厂商逐字/翻译/罗马音 UI。TTML frames/ticks 或未知嵌套角色仍需样本。 |
| 歌单平台标识 | 仅“我的”账号歌单展示行追加平台名，已有标识不重复。 | 多平台真实账号返回的文案检查。 |
| 酷狗会员 | 使用官方 gateway 现有 vipDetail，解析 busi_vip 同业务线最晚有效期；独立于福利领取历史读取；失败显示待核验。 | 实际登录、多会员业务线、签到权益、跨时区真机验证。 |
| 返回手势 | 记录提交页面历史，原 SeekableTransitionState 保留上下场景，预测进度驱动页面变换和弹簧恢复；歌单按 ID 保留列表与滚动；播放器测量 mini dock，独立单一展开进度，取消/关闭/重开，从当前进度连续变化，避免旧封面独立再触发关闭动画。 | 这是架构改造候选，不等价于 CurrentMusicX/COUI-Kit 完整 NavDisplay。搜索返回仅恢复既有上下文，真实搜索场景的实时预览仍不完整；播放器封面、信息、控件尚未独立按各自共享元素端点插值；圆角使用主题近似值。尚不能声称无闪烁/黑屏、系统圆角、所有折叠屏/IME/横竖屏行为已验证。 |
| 歌词偏移 | 原始队列恒定身份优先，历史别名、0ms 重置、±60000ms 输入和滑条、±100ms、实时当前句预览（不修改缓存）；磁盘提交失败回滚内存；预览片段时间裁切，统一时间偏移符号与服务状态刷新。 | 试听窗口内预览当前句而不是同步调整所有外部接收端；保存后各输出更新。具体 OEM 接收行为、进程重启和备份恢复需真机验证。 |

参考版本确认为 myMusic 1.2.189、COUI-Kit 17.0.3-alpha2、CurrentMusicX 1.3.8-ci.377、Glasmio-main、kgka Music hl 4.0.0、md3Music 6.5.0、LX Music Mobile master 及锁屏岛指南；会话未提供 myMusic 1.1.184，因此使用上传的 1.2.189。

## 构建和提交（GitHub Actions）

1. 先备份 Git 仓库。解压源码包到临时目录，覆盖仓库中的对应文件（保留原 .git 目录与未提交变更）。
2. 检查 git status、git diff --stat；参考本目录的变更清单。
3. 在 GitHub 仓库 Settings → Secrets and variables → Actions 确认原发行签名配置仍在。不要把密钥库、密码、Cookie 提交源码。Release workflow 使用原 ANDROID_KEYSTORE_BASE64、ANDROID_KEYSTORE_PASSWORD、ANDROID_KEY_ALIAS、ANDROID_KEY_PASSWORD 和 ANDROID_SIGNING_CERT_SHA256 变量。
4. 提交后运行 Build workflow；通过 assembleDebug、testDebugUnitTest、lintDebug 后，再运行 Android compatibility smoke（API 33–37）。最后运行 Nailong Music Release（workflow_dispatch 或原有 v* 标签）。
5. Release 经 scripts/build_signed_release.sh 签名、R8 Full 优化、资源收缩、证书和 SHA256 验证。下载对应 nailong-music-signed-release artifact。若 CI 失败，请保留完整失败日志，不应绕过 R8 或签名校验。
6. 用旧版同一签名原包覆盖安装，确认个人数据保留；不建议先卸载或发给所有用户。ColorOS 16 / 17 真机分别验证系统准入和通知态。

建议 Git 提交描述：

feat: 增加授权播放上报并修复锁屏歌词、歌词偏移、平台歌单、酷狗会员及返回交互

## 真机复测清单

- 网易云/QQ/汽水：开关关闭、未登录、换账号、播放/暂停/切换、拖动时间轴、短试听、网络错误；在各平台官方客户端检查真实最近播放（不以 HTTP 200 作为入账）。
- ColorOS：正常歌词/无词/纯音乐、英文带空格、切歌、暂停、倍速/seek、熄屏、后台、系统回收后用户合法恢复服务、通知关闭/权限不支持降级。
- 播放偏移：±60000ms、0ms、100ms 步进、入口滑条、取消不保存、保存即时刷新，切换音源、重启、备份、试听片段，核对负时间戳边界。
- 返回：两套主题、左/右边缘、取消/提交/快速重按、歌单→歌手→专辑、设置多级、搜索文字和滚动、输入法、弹窗、播放器→dock、重新展开、横竖屏/折叠/三键。
- 酷狗：普通账号、长期畅听、短期签到、概念版、豪华 VIP 同时存在、日期格式、过期及网络异常。

## 测试边界

当前执行环境存在 Java 21（可通过 java -m jdk.compiler 编译 Java 策略），无 Android SDK/Kotlin 编译器；Gradle wrapper 请求 9.6.0 发行包时网络不可达。不能证明 Kotlin 编译或 APK 可安装，更不能代替平台和真机验证。新增 JUnit / AndroidJUnit4 用例已随源码交付并由既有 workflow 调用。详见测试日志。
