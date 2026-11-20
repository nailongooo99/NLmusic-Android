# 奶龙音乐 1.0 · 2026-11-19 追加 12 项优化交付

> **交付内容是完整 Android Studio 源码项目，不是经过真机验证的 APK。** 本轮以用户上传的「奶龙音乐」压缩包为主体，对照上传的 Glasmio-main 与 LX Music Mobile 源码，只改明确要求的功能相关文件；Glasmio 原始组件、软件包名、版本号、最低系统版本和其它业务代码均保留。

## 逐条实现与相关文件

| # | 用户需求 | 具体修复 | 文件 |
| --- | --- | --- | --- |
| 1 | 公告不再出现阅读要求文字 | 仅渲染服务端 Markdown 内容及“确认”按钮；保留已有的哈希已读机制和离线失败提示 | `Announcement.kt` |
| 2 | 设置“查看官方公告”改为“公告” | 入口名称已更新 | `Screens.kt` |
| 3 | 公告入口移除说明 | 移除 Markdown 提示副标题，不改变入口点击事件 | `Screens.kt` |
| **4** | **歌词仅显示前段** | **删除单行最多 32 个时间戳和最多 20,000 行的截断逻辑；按片段剔除混杂的 JSON，不再丢弃整行歌词；原生解码器保留 `<数字,时长>` 时间标记；网易云 YRC、QQ QRC、酷狗 KRC、酷我 LRCX、咪咕 MRC 都尽可能同完整 LRC 合并补齐；修正重复时间戳与缓存版本；完整歌词页正文可换行、不截断。** | `LyricsData.kt`、`MusicDetailApi.kt`、`LyricRepository.kt`、`FullPlayer.kt` |
| 5 | 默认桌面歌词大小改 80 | 新安装默认值、旧用户未设置时读取默认值都是 80；用户已自定义的值不会被重置 | `MusicModels.kt` |
| 6 | 桌面歌词说明换文案 | 使用完全相同的“可将歌词拖动到喜欢的位置；锁定歌词后支持触摸穿透。” | `DesktopLyricsSettings.kt` |
| 7 | “完成”按钮固定右上角 | 通过 Glasmio 原有对话框的 `titleContent` 插槽放在右上角，不再要求滚动到底部 | `DesktopLyricsSettings.kt` |
| 8 | 存储空间管理入口去除说明 | 不展示“设备空间占比·20GB歌曲与图片缓存”，保留原本存储管理功能 | `Screens.kt` |
| 9 | 清空搜索历史二次确认 | 设置入口和搜索页垃圾桶均先显示取消/确认清空弹窗；只有点破坏性确认才删除 | `Screens.kt` |
| 10 | “我的”页打开液态玻璃时闪退 | 解除顶部“听歌统计”按钮嵌套额外 GlassSurface 光学采样的风险，让它复用 Glasmio 顶部玻璃材质；不替换界面设计语言。**尚未取得目标设备闪退堆栈，属于有针对性的风险修复，不能宣称所有 GPU 已验证。** | `MainActivity.kt` |
| 11 | 首页每页 9 个 | 音乐排行榜/热门歌单分别只在本页 LazyColumn 构建至多 9 个卡片，加入上一页/下一页；热门歌单翻至未缓存下一页时继续按原接口加载 | `Screens.kt`、`MainActivity.kt` |
| 12 | 歌单默认有效分类 | 平台变化时用它实际支持的第一个分类；网易云默认“最热”，其他平台沿用原有有效分类列表 | `MainActivity.kt` |

## 歌词为什么曾只显示前一部分？

同一条 LRC 数据可能**没有换行**，而是把很多 `[分:秒]歌词` 片段直接拼接。之前的解析循环只读取最初 32 个标签，且在某些情况下只要某一行混有 JSON 信息便会丢弃整行。另外，原代码曾用 `Html.fromHtml` 清洗歌词，导致酷狗/酷我 `<偏移,时长>` 逐字标记被当作 HTML 标签删除；即使从网络正确得到逐字歌词，客户端也会丢失时间信息。最后，逐字 YRC/QRC/MRC 不完整时，原逻辑**只在逐字歌词完全为空**才回退 LRC，因此后半首歌可能无法补全。

本轮修复了上述四个层面，并让播放器和桌面悬浮歌词统一走共享 `LyricRepository`；旧版歌词缓存因缓存键升级而不再误用。为避免误判，用户已经收藏的歌曲、缓存音频以及搜索历史不会因歌词缓存版本变更而被清除。

## 已执行的离线测试

在当前开发环境使用 Kotlin 编译器、Python 和 Node.js 运行下列检查（不依赖在线音乐接口）：

```bash
bash tests/check_lyrics_parser.sh
python3 tests/check_2026_11_19_twelve_fixes.py
python3 tests/check_2026_11_19_repair.py
python3 tests/check_2026_features.py
python3 tests/check_optimizations.py
python3 tests/check_playback_regressions.py
python3 tests/check_player_settings_regressions.py
python3 tests/verify_project.py
bash tests/check_playlist_links.sh
bash tests/check_catalog_kotlin.sh
bash tests/check_playback_retry.sh
node tests/check_qrc_decoder.js
node tests/check_user_api_bridge.js
```

歌词测试包含：LRC 180 个标签连续拼接、20,050 行歌词完整加载、后半段单句、混杂 JSON、相同时间戳、逐字 YRC/QRC/KRC/LRCX/MRC、翻译/罗马音、逐字/普通歌词补齐、长歌曲时间定位等。**离线测试通过，只能证明相关纯 Kotlin 逻辑和源码结构符合断言，并不等于 Android APK 编译、联网真实歌词下载、播放流及厂商 GPU 兼容性已经完成实测。**

本环境没有完整的 Android SDK/模拟器及 Gradle 依赖缓存，因此无法执行 `:app:assembleDebug`，也无法在实体三星/小米/华为/OPPO/vivo/荣耀/Pixel 设备上安装验证。发布前需要以下真实验收。

## Android Studio 构建：小白操作步骤

1. 解压交付 ZIP，**不要**从压缩包直接运行；记住解压后目录 `NailongMusic-v1.0` 的位置。
2. 安装 Android Studio，并安装 **JDK 21**。Android Studio 依次打开 `File > Open`，选择 `NailongMusic-v1.0` 根目录（它包含 `settings.gradle.kts`）。
3. `Settings > Languages & Frameworks > Android SDK` 中安装项目所要求的 **Android API 37 平台和 Build Tools**；首次 Gradle Sync 允许下载必要依赖。此项目沿用上游 `gradle/wrapper/gradle-wrapper.properties` 配置，不应随意更换版本。
4. 连接 Android 13 或更新系统的手机，开启开发者选项和 USB 调试，接受电脑的调试授权。
5. 在 Android Studio 菜单 `Build > Build Bundle(s) / APK(s) > Build APK(s)` 生成调试包；也可在项目终端执行 `./gradlew :app:assembleDebug`（Windows 为 `gradlew.bat :app:assembleDebug`）。
6. APK 正常情况下在 `app/build/outputs/apk/debug/app-debug.apk`。如果 Gradle Sync 报错，**复制第一处 `ERROR` 和对应栈信息**，不要把“源码已有”误认为构建成功。
7. 点击 Android Studio Run（绿色三角）安装到手机，运行前先做好收藏及搜索历史的备份。注意 Android 包名 `com.apple.android.music` 如果与系统里已安装的其它应用冲突，可能无法同时安装。

## 重点真机测试（至少一部 Android 13 和一部较新系统）

1. **完整歌词**：选中时长约 3～5 分钟且提供同步歌词的歌，检查开头、中间和**末尾 30 秒**，每个平台至少一首；切歌、拖动进度、暂停恢复后验证播放器歌词同步。逐字音源与普通 LRC 的文本需要正常衔接。
2. **桌面悬浮歌词**：在系统设置授权“在其他应用上层显示”后启用，分别测试大小默认 80、拖动位置、锁定后触摸穿透、旋转屏幕、分屏/小窗、切到后台、切歌、主副屏切换及系统收回悬浮窗权限时的行为。
3. **液态玻璃崩溃**：打开“液态玻璃折射”，反复进入“我的”并点击“听歌统计”，含列表快速滑动和横竖屏转换。如果依然闪退，请在 Android Studio Logcat 按 `FATAL EXCEPTION` / `NailongMusic` 搜索，提供首次异常堆栈及 GPU/Android 版本，这有助于精确定位，**不要在没有堆栈时宣称厂商问题已经根治**。
4. **首页分页**：多于 9 个榜单/歌单时，每页最多 9 个，切换来源重新回到第一页，按下一页不会展示空白/无限加载，滚动不会一次渲染所有卡片。
5. **歌单分类**：网易云应显示“最热”，其他平台只显示它实际支持的分类；歌单和榜单点击仍可加载详情。
6. **不可误删**：设置/搜索入口点清空时先出现确认框，点取消/系统返回不清除，点确认清空才删除。
7. **公告**：服务器的 `gonggao.md` 必须真实可访问且 Markdown 有内容；弹窗只展示内容、确认（失败重试和空内容提示按原有机制存在）。公告更新后，新哈希再次弹出。
8. **各品牌权限**：除悬浮窗之外，检查电池优化、后台启动、前台播放通知、车载蓝牙等；系统厂商可能提供各自专有权限或限制，项目不会尝试绕过系统限制。

**Git 提交建议（仅一句）：** `fix: 补全五平台歌词与桌面歌词，修复我的页玻璃风险并优化公告、确认及首页分页`

保留原始 README 中用户指定的全部固定提示词以及开源协议、上游项目说明。源码中的每个原有文件均被保留；未更换软件视觉设计体系或其他未指定功能。
