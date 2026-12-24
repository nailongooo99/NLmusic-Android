# NLmusic 7.3.5 · Build66 功能优化候选版

基于上传的 NLmusic-7.3.5-Build65-CI-Hotfix 完整工程，仅修改用户要求对应业务、配置、必要的回归测试与文档。版本号、包名、最低 Android 13、原项目签名规则、原 Glasmio/COUI 双主题及 R8 Full Release 构建链未改动。

## 变更与验收

| 请求 | 实现 | 真机验收 |
|---|---|---|
| 列表歌曲卡片 | 心形收藏状态/取消收藏、下载按钮位于竖向更多左侧；原下载确认和权限保留。选择模式、本地文件、不可下载歌曲保留原有条件 | 小屏、横屏、折叠屏、大字体、歌单、收藏、搜索结果；确认按钮不触发整行播放 |
| 全来源 MV、成绩单、曲谱 | 菜单始终显示三项；按歌名、歌手、时长与版本标记匹配酷狗曲目 ID，不改变原曲目来源。无法唯一确认时提示而不任意选择 | 网易云、QQ、酷狗、酷我、咪咕、汽水、B站分别选择有/无同版歌曲 |
| 内置曲谱 | 参考 MD3Music 的 song_sheet_sheet.dart；优先官方 HTTPS jump_url，否则官方 XML 渲染页 + opern_id；应用内 WebView，支持重试/返回，不启动浏览器、不绕过访问限制 | 不同乐器谱目、网络中断、系统 WebView 被禁用、VIP/不可见谱面 |
| MV | 参考 MD3Music 的 mv_player_page.dart / video.rs；先查音频关联 MV，再查视频 ID 的清晰度与 hash，最后向官方 tracker 请求播放 URL；使用内置视频控件，离开释放，不重复播放音频 | 需已验证酷狗账号；验证多种清晰度、官方 HTTPS / 参考工程已知 HTTP 视频 CDN、权限拒绝、切后台、退出账号 |
| 云盘 | 参考 MD3Music rust/modules/user.rs 和 cloud_song_mapper.dart；酷狗账号加密列表、分批加载、刷新、去重、账号身份保护；网易云原有云盘保留；账号页分别控制显示（默认开启） | 云盘零首、跨页、切换/退出账号、关闭显示、网络失败 |
| 播放记录 | 已有网易云/QQ/汽水上报默认开启；酷狗新增实际收听记录上传与历史读取；B 站增加已授权观看历史读取。活跃期间各平台约每60秒开始一次拉取，不反复发送同一收听事件 | 实际播放、暂停拖动、不满阈值、换账号、关闭同步、前后台切换、断网恢复；QQ 当前仍使用账号排行与既有播放上报接口，不伪造最近记录 |
| 小米超级岛 | 默认开启（已明确关闭的旧值保留），独立页面，通知与通知渠道状态、授权跳转、原/译/罗马音、双区布局、封面、滚动、字数、取色/自定义、媒体控制、点击操作、分享、延时消失；参照 NeriPlayer 的 settings/layout/focus bridge | Android 13+ 授权拒绝/返回、HyperOS 通知白名单、中文英文表情、暂停、切曲、小屏/大岛 |
| ColorOS 锁屏岛 | 独立二级页、通知权限状态、系统设置入口、媒体会话歌词、翻译/罗马音控制，沿用原有 lyricInfo、逐字时间轴及负状态 | OPPO / OnePlus / realme 不同固件，正常锁屏、无歌词、权限关闭、蓝牙等 |
| 搜索 | 独立保存上次平台和全部平台范围，首页平台不改变；搜索热门、推荐、分页统一使用搜索平台 | 单平台、全平台，离开、返回、进程重启、首页切平台 |

## 必须说明的边界

- **未完成 Android Gradle 编译、Release APK、真机或真实账号端到端测试。** 本环境无 Android SDK、Gradle 9.6.0 本地缓存；尝试执行 `./gradlew :app:compileDebugKotlin --no-daemon` 时，在下载 Gradle 发行包阶段即遇到 `java.net.SocketException: Network is unreachable`，尚未进入 Kotlin 编译。因此交付命名为候选版，不承诺所有 OEM 或线上接口实际播放成功。
- 未移植 NeriPlayer 的 Root/Shizuku 特权配置写入、系统白名单更改、推送服务网络封锁及恢复机制。现有用户态系统岛方案不会越权改系统。需要系统固件支持；此部分不能视为与参考工程特权模式功能完全等同。
- MV 使用已登录酷狗账号及平台返回的观看地址，不生成权限或链接。云盘页面只读展示个人文件，不提供云盘上传、删除或云盘私有文件跨源播放。
- 60 秒为应用活跃（前台或播放期间）的同步启动间隔，Android 杀进程、Doze、账号网络错误时不保证精确后台调度。平台上报仍根据实际收听事件，不定时重复记账。原有严格授权、签名等限制不绕过。
- 现有第三方接口与系统通知格式未在线验证；应特别核验酷狗云盘加密响应、MV 视频地址解析及 OEM 适配。

## 构建（GitHub Actions）

1. 解压完整工程到仓库根目录，保留文件夹 `.github`、`gradle`、`scripts`、`tests`。
2. 提交并推送，Actions 的 **Build** 工作流会先执行回归测试，再安装工程锁定的 SDK/Gradle/NDK 构建。新增 `tests/check_build66_targeted.sh` 已加入。
3. 原签名配置仍要求原仓库的 `ANDROID_KEYSTORE_BASE64`、`ANDROID_KEYSTORE_PASSWORD`、`ANDROID_KEY_ALIAS`、`ANDROID_KEY_PASSWORD` 和 `ANDROID_SIGNING_CERT_SHA256`（变量）；不要提交私钥或密码到源码。
4. 成功后执行原 **Nailong Music Release** 工作流；手动运行产出 Artifact，推送未使用的 `v*` tag 触发 GitHub Release。先测试 APK，再发行，签名必须与已安装旧版相同才能覆盖更新。

本次 Git 提交描述：`feat: 优化歌曲快捷操作及酷狗扩展功能，完善云盘与历史同步、系统岛歌词和搜索平台记忆`

测试日志：`NLMUSIC_BUILD66_TEST_LOG.txt`，变更清单：`NLMUSIC_BUILD66_CHANGED_FILES.txt`。其中静态检查仅证实源码结构和接线，不等同于 Android 运行。
