# NLmusic 7.3.6 · Build75 定向修复交付与验收说明

## 修改范围

仅修改 Current QQ 授权功能及桌面歌词换行机制所需的 UI、偏好、渲染、相关测试和交付文档。
原包名 `com.apple.android.music`、minSdk 33、versionCode 9、versionName 7.3.6 不变。

### 1. Current QQ 授权连接

删除专用设置入口、令牌输入弹窗、内存会话管理及该会话专用音质映射；
移除从播放、收藏刷新和来源检查触发该连接的调用链，删除六套授权专用字符串。
原会话只在进程内保存，因此不需要额外清除磁盘凭据或执行数据迁移。
保留 QQ 原生账号、原有音源/缓存/下载机制、网易云 Current 服务及通用敏感请求头拦截。
历史交付文档和参考源码仅作为记录保留，不参与应用的 Current QQ 登录调用链。

### 2. 桌面歌词换行

入口：设置 → 播放设置 → 桌面歌词设置 → 歌词换行机制。
复用现有 `AppSegmentedControl`，自动适配 Glasmio 与 COUI；六套界面语言资源保持一致。
偏好 `desktopLyric.wrapMode` 支持 `jump`（默认）和 `continue`，未知值安全回退到 `jump`，
立即应用，应用重启和个性化备份/恢复时保持选择。

以 A、B、C、D、E 五句歌词为例（星号代表正在播放）：

| 当前句 | 跳跃（首句固定） | 延续（上下交替） |
| --- | --- | --- |
| A | A★ / B | A★ / B |
| B | B★ / C | C / B★ |
| C | C★ / D | C★ / D |
| D | D★ / E | E / D★ |
| E | E★ | E★ |

延续时唱到第二句 B，第一句提前更新为 C；唱到 C 时直接在第一句继续，
第二句提前更新为 D。单行或最大行数为 1 时不交替；最大行数 3–5 时
在主要两句之后补充后续歌词，实际行数受可用空间限制。
若最后一句位于下方且没有下一句，保留上一句在上方，避免末句跳位。

采用当前歌词绝对索引推导排列，不依赖前一帧，拖动进度、切歌、循环播放、
歌词偏移或实时切换模式时按当前时间重新计算。逐字高亮改用当前原文在整段
Spannable 中的实际字符起点/终点，普通逐句歌词也只对当前原文设置颜色。
原文与翻译分组排版；延续模式在窗口高度允许时优先保留上、下原文及翻译，
长句按真实字体和可用宽度测量并限制在可用行数，必要时省略。极窄/极矮窗口或
大字号时，第二个歌词组不一定等于第二个物理文本行。延续模式不对整块文字进行
逐句淡出，避免提前展示的下一句闪烁；跳跃的原动画逻辑不变。
原桌面歌词窗口权限、拖动、锁定穿透、颜色、字体、对齐及播放时钟机制不变。

## 参考与边界

检查了 Glasmio 的 Preference 组件、COUI 2.3.0 的 SegmentButton、myMusic 的
FloatingLyricsRules、CurrentMusicX 的 KaraokeText/MonetSweepInk、
LX Music 的 LyricPlayer、kgka Music 和 md3Music 的原生悬浮歌词服务，
以及 NeriPlayer 歌词相关源码入口；本次不迁移整套参考工程、不改变现有主题实现，
也不接入新的第三方依赖。原始源码中的历史参考文件保持不变。

## 本地验证

- JDK 21 编译并执行 `DesktopLyricWrapPolicy` 的独立 Java 测试：52,520 个组合通过。
- 额外验证明确的 A/B/C/D/E 排列、首尾、无歌词、非法配置、1 行与 3–5 行。
- 源码接线检查：UI、即时保存、读取、备份、当前原文区间、翻译隔离、六语言资源；
  Current QQ 专用实现、设置入口、字符串及调用链不存在。
- 保留原签名和 R8 Full；Build 工作流增加专用回归，Release 继续依赖 Build 验证。
- 本地环境无 Android SDK、Gradle 依赖缓存及真实设备，不能声称 Android Kotlin
  编译、Lint、APK 构建、签名、R8 产物和厂商固件运行验证通过。

### Build 工作流安装 Android SDK 前的全部检查

- PASS：Build75 source and localization contracts (Current QQ removal)（退出码 0）
- PASS：Desktop lyric jump and continue regression（退出码 0）
- PASS：COUI-Kit source integrity and migration checks（退出码 0）
- PASS：NLmusic 7.3.5 targeted regression tests（退出码 0）
- PASS：NLmusic 7.3.5 independent 17-item source regression（退出码 0）
- PASS：NLmusic Build59 download, account, slider and predictive-back regressions（退出码 0）
- PASS：NLmusic Build60 lyric offset, QR, VIP, back and lyric push regressions（退出码 0）
- PASS：Build65 media entrance, OEM lyrics, menus and brush regressions（退出码 0）
- PASS：Build66 song actions, cloud sync, account history, system islands and search memory（退出码 0）
- PASS：Build67 metadata, MV, SMS and player docking regressions（退出码 0）
- PASS：Build68 sheet, MV, account notices, locale and LAN source contracts（退出码 0）
- PASS：NLmusic 7.3.6 timestamped PCM and localized resource checks（退出码 0）
- PASS：Build69 sheet, localization, LAN, MV and color contracts（退出码 0）
- PASS：Build63 playback reporting, lyric and scene contracts（退出码 0）
- PASS：LX JavaScript bridge regression tests（退出码 0）
- PASS：Bilibili and adaptive audio integration checks（退出码 0）
- PASS：Release39 audio representation, health and integration policies（退出码 0）
- PASS：Release37 account, player and library integration checks（退出码 0）
- PASS：NLmusic live material and fold pane policy tests（退出码 0）
- PASS：NLmusic original effects, icon and performance regression tests（退出码 0）
- PASS：NLmusic global backup version and recovery regression tests（退出码 0）
- PASS：Actions22 playback, login crypto and targeted source checks（退出码 0）
- PASS：Actions24 account, playback and UI policy regression checks（退出码 0）
- PASS：Actions25 recovery, download confirmation and list snapshot regression checks（退出码 0）
- PASS：Unified immersive player interaction and integration tests（退出码 0）
- PASS：Gradle Compose plugin resolution retry regression tests（退出码 0）
- PASS：Offline release orchestration regression tests（退出码 0）
- PASS：NLmusic playback and QR trace regression tests（退出码 0）
- PASS：NLmusic signer policy regression tests（退出码 0）
- PASS：NLmusic authorized Soda SDK regression tests（退出码 0）
- PASS：Release32 daily traffic, lyric search, shelf and cover policies（退出码 0）
- PASS：Release33 weekly traffic, NetEase account features and landscape edge layout（退出码 0）

## GitHub 与真机验收

1. 解压完整项目至仓库根目录（包括隐藏的 `.github` 目录），确认 Git 将删除三份 Current QQ 文件。
2. `git add -A`，检查 `git status`，提交并推送至现有分支。
3. 在 Actions 运行 Build；它会运行上述回归及原 Android 编译、单测、Lint 等完整流程。
4. Build 通过后，使用原有 Nailong Music Release 工作流与原签名 Secrets 构建。
   分支手动运行只上传 Artifact；推送未使用的 `v*` 标签才创建 Release。
5. Android 13 及以上真机验证：新装/覆盖升级、QQ 设置入口消失、原 QQ 与网易云 Current
   其他路线、跳跃默认、延续 A→B→C→D、前后拖动进度、暂停恢复、单曲循环和切歌、
   逐字/逐句/双语/超长/无歌词、单行与最大行数 1–5、横竖屏和窄窗口、大字号、
   两种主题、重启和备份恢复、悬浮窗授权和锁定穿透。
   小米/HyperOS、OPPO/ColorOS、vivo/OriginOS、三星/One UI 等厂商应分别测试。
   若系统禁止悬浮窗、后台运行或在特定界面绘制，仍受系统权限和厂商策略限制。

Git 提交描述：`fix: 移除 Current QQ 授权连接并新增桌面歌词跳跃与延续换行机制`
