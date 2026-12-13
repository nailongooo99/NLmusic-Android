# NLmusic Actions18 专项优化交付说明

**状态：完整工程源码候选；非已通过 Android 编译的发行版。**

应用名称 NLmusic，包名 `com.apple.android.music`，minSdk 33（Android 13），沿用原版本 3.4 / 7。保留 Glasmio 与 COUI 17 双样式、原有 R8 Full Release 配置、签名及 GitHub Actions 工作流。本次没有提升 versionCode，以免未经用户同意改变发行版本策略。

## 逐项交付状态

| 需求 | 实际改动 / 限制 |
|---|---|
| 1、1.1、1.2 | 新增 NativeProvider 接口、路由、ID 模型及可注册的兜底入口。保留网易云 Current 直连、QQ/酷狗/酷我/咪咕云端或自定义 JS、汽水既有账号授权及 SodaM 相关基础配置。**未实现并注册六平台完整 myMusic 原生取流 Provider，SodaM 独立取流亦未完成联调；不可把空注册入口当作已可使用的音源。** 酷狗区分文件 hash、audioId、albumAudioId；咪咕区分 songId、contentId、copyrightId、resourceType/formatType，保留原始格式元数据，不用歌曲 ID 冒充其他 ID。仅使用已授权音源及公开目录资料，不加入新的授权绕过逻辑。 |
| 3 | 移除音源优选指定说明。 |
| 4 | 可取得真实播放量时，歌单封面左下角展示数字，支持万/亿；保存字段、公开目录及备份兼容旧数据。没有返回播放量时不虚构数据。本地歌单没有平台播放量。 |
| 5 | 汽水听歌场景仅在首页目录平台为汽水时显示，以现有列表/宫格布局替代排行/热门歌单，当前场景标识。其他平台不展示此场景。 |
| 6、7、7.1 | 新用户刷歌默认经典歌词动画，保留已有明确设置。新增进度显示及时间，采用封面适配的控制颜色。 |
| 8 | 移除指定显示与兼容性说明。 |
| 9 | 新增随 APK 打包的汽水图标矢量资源，参考上传 myMusic 的授权图标，避免依赖远程图标。 |
| 10 | 新增允许播放试听片段开关，默认关闭。识别明确的试听标记及既有约 30/44 秒规则，跨平台查找匹配的完整版本；禁止继续播放已识别的试听。不保证未标记且时长未知的所有试听都能识别；真实服务未验收。 |
| 11 | 移除播放页音量滑块及其直接控制代码；保留播放器内部淡入淡出及系统音量机制。 |
| 12、12.1—12.4 | 多歌手选择、独立歌手页、歌手指标与资料、分页收藏、专辑导航。网易云/QQ 按参考资料增加目录接口，真实响应未联调。酷狗/酷我/咪咕/汽水完整资料与分页接口尚未移植，仅按现有搜索数据展示，明确区分已加载与全部，缺失指标不虚构。旧曲目缺少歌手 ID 时也可能只支持搜索模式。 |
| 13、13.1、13.2 | 独立专辑页、介绍、曲目、保存到我的歌单；网易云/QQ 资料与分页接口未联调；其他平台仅展示专辑 ID 匹配的搜索结果，不能保证整张专辑。 |
| 14 | 我的收藏和试听记录歌曲行使用 qq/wyy/kg/kw/mg/qs。 |
| 15 | 播放页歌手、专辑后加入当前实际解析播放的曲目平台名称。 |
| 16 | 调整共享 COUI 弹窗的尺寸计算，保留既有全局缩放、窗口宽度、折叠屏判断及伴随窗机制。**未完成全部二级页面真正的横屏双栏改造，也未验证所有品牌及折叠屏。** |
| 17 | 音乐库检查有界 worker 从 4 调为 8，保留共享结果和 WebView 音源锁，直连路径独立处理。实际速度取决于服务限流与设备；未做真实网络压力测试。 |
| README / 发布 | 已保留用户指定完整提示词、ChatGPT 辅助开发说明和原有 build/release workflow、R8 Full、签名脚本及 Gradle Wrapper。 |

## 实际测试

- 当前工作流的 17 个离线命令全部通过。
- 新增 ID、试听规则、播放量格式的纯 Kotlin 测试，在可用 Kotlin 编译器的环境执行通过；另一个执行环境初次因 PATH 无 kotlinc 失败，已在原始日志中保留并记录复测结果。
- 22 个修改或新增的 Kotlin 文件通过 PSI 语法检查，0 个语法错误。仅为语法解析，不代表 Android/Compose 类型检查。
- 新增的 Android JVM JUnit 测试已放在 app/src/test 下，现有 Build 工作流 `:app:testDebugUnitTest` 会执行；本环境尚未运行该 Gradle 测试。
- 执行 `bash ./gradlew --offline :app:assembleRelease --console=plain`，Wrapper 尝试下载 Gradle 9.6.0 后因 `java.net.UnknownHostException: services.gradle.org` 失败。无 Android SDK、无原发行私钥，未生成 APK；未完成 Android 完整编译、Lint、R8 运行及真机联机测试。
- 日志：`ACTIONS18_TEST_LOG.txt`。本交付不可直接认定为稳定发行版。
- Coda 上传的是 macOS Coda.app 构建产物，不是可直接移植的 Android 源码。

## GitHub Actions 构建与新手操作

1. 备份当前 Git 仓库。将本 ZIP 解压到临时目录，把项目根目录中的修改覆盖到已有 Git 仓库，保留原 `.git` 目录和已有仓库配置。不要将解压出来的另一个项目目录整体嵌套到仓库。
2. `git diff --stat` 查看修改，`git add .`，提交 `git commit -m "feat: 优化多平台音源适配与试听回退，新增歌手专辑详情、刷歌进度及音乐库并发检查"`，推送到测试分支。
3. GitHub → Actions → Build → 选择测试分支 → Run workflow。确认编译、单元测试、Lint 均通过后，再进行 Release。
4. 原有 Release 工作流名称为 `Nailong Music Release`。同一测试分支手动 Run workflow 后，成功的运行页 Artifacts 中下载 `nailong-music-signed-release`，解压取得 APK 和校验文件。分支手动运行不会创建正式 GitHub Release。
5. 原签名 Secrets：`ANDROID_KEYSTORE_BASE64`、`ANDROID_KEYSTORE_PASSWORD`、`ANDROID_KEY_ALIAS`、`ANDROID_KEY_PASSWORD`；原签名证书 SHA256 仓库变量：`ANDROID_SIGNING_CERT_SHA256`。保留现有配置，不提交密钥或账号 Cookie。已有合法可分发客户端凭据的用户才配置原有可选 `NLMUSIC_SODAM_PUBLIC_CLIENT_TOKEN`。
6. 确认真机验收、签名与升级兼容后，再决定是否提升 versionCode / versionName 并创建新的 `v*` tag。不要覆盖已存在的发行标签或盲目重用版本号。

## 真机验收建议

至少覆盖 Android 13、较新 Android 版本、ColorOS/HyperOS/One UI/原生 Android；竖屏、横屏、折叠屏展开/折叠，80%/100%/120% 界面缩放。对六平台分别测试有授权完整曲目、明确试听、失败回退、无网络、暂停恢复、快速切歌；检查歌单播放量、多人歌手、专辑分页、收藏后重启、8 个 worker 的限流与取消。所有新增联网功能均须在真实合法授权的环境下验证。

## Git 提交描述

`feat: 优化多平台音源适配与试听回退，新增歌手专辑详情、刷歌进度及音乐库并发检查`
