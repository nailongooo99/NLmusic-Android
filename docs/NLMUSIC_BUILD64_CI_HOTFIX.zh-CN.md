# Build64 CI 定向修复与验证记录

## 根因与范围

GitHub Actions #64 的失败发生在 Android SDK 安装及 Gradle 编译前的源码回归检查（`bash tests/check_nlmusic_735_targeted.sh`），不是 Kotlin 或 R8 编译错误。Build63 将桌面歌词时间轴的直接减法迁移至统一函数，旧的源码字符串断言未随之更新。

本次修改 `tests/check_nlmusic_735_targeted.py`，检查歌曲及播放队列身份、偏移代数与缓存读取、统一时钟函数调用、歌词索引和桌面组件时钟，并增加共享时间轴的参数范围和正负偏移约定检查。没有删除旧检查所覆盖的桌面歌词路径，没有跳过失败检查，未改动 Android 业务代码和构建流程。

## 测试环境与结果

在本地执行既有 Build 工作流中安装 Android SDK 之前的 24 个 shell 检查步骤，全部退出码为 0。Java 编译器通过 JDK 的 jdk.compiler 模块入口调用（本地没有独立 javac 命令），并将 Java 临时目录设置为可写工作区（本地没有可用的默认 /tmp）；没有改动项目脚本以适应这些环境差异。源码断言不是设备功能测试；当前环境缺少 Android SDK 和可用 Gradle 发行包，未执行 Gradle/Kotlin 编译、Lint、Android 单元测试、R8、APK 签名及真机验证。Build63 已披露的功能边界不变。

| 步骤 | 工作流检查 | 退出码 |
|---:|---|---:|
| 1 | COUI-Kit source integrity and migration checks | 0 |
| 2 | NLmusic 7.3.5 targeted regression tests | 0 |
| 3 | NLmusic 7.3.5 independent 17-item source regression | 0 |
| 4 | NLmusic Build59 download, account, slider and predictive-back regressions | 0 |
| 5 | NLmusic Build60 lyric offset, QR, VIP, back and lyric push regressions | 0 |
| 6 | Build63 playback reporting, lyric and scene contracts | 0 |
| 7 | LX JavaScript bridge regression tests | 0 |
| 8 | Bilibili and adaptive audio integration checks | 0 |
| 9 | Release39 audio representation, health and integration policies | 0 |
| 10 | Release37 account, player and library integration checks | 0 |
| 11 | NLmusic live material and fold pane policy tests | 0 |
| 12 | NLmusic original effects, icon and performance regression tests | 0 |
| 13 | NLmusic global backup version and recovery regression tests | 0 |
| 14 | Actions22 playback, login crypto and targeted source checks | 0 |
| 15 | Actions24 account, playback and UI policy regression checks | 0 |
| 16 | Actions25 recovery, download confirmation and list snapshot regression checks | 0 |
| 17 | Unified immersive player interaction and integration tests | 0 |
| 18 | Gradle Compose plugin resolution retry regression tests | 0 |
| 19 | Offline release orchestration regression tests | 0 |
| 20 | NLmusic playback and QR trace regression tests | 0 |
| 21 | NLmusic signer policy regression tests | 0 |
| 22 | NLmusic authorized Soda SDK regression tests | 0 |
| 23 | Release32 daily traffic, lyric search, shelf and cover policies | 0 |
| 24 | Release33 weekly traffic, NetEase account features and landscape edge layout | 0 |

## 用户报告的失败步骤：修复后输出

```text
== NLmusic 7.3.5 targeted regression tests ==
bash tests/check_nlmusic_735_targeted.sh

PASS update deferral counter: 3 skips, fourth blocked, corrupt bounds
PASS system mix overlap, resampling and cleanup
PASS source wiring: deferral persistence
PASS source wiring: lyric offset main
PASS source wiring: lyric offset brush
PASS source wiring: lyric offset desktop
PASS source wiring: lyric offset shared clock
PASS source wiring: predictive cancel
PASS source wiring: recognition modes
PASS source wiring: capture cleanup
PASS source wiring: membership details
PASS source wiring: sleep boundary
PASS source wiring: artist split
PASS source wiring: archive extension
PASS source wiring: download verification
PASS source wiring: timestamps
PASS source wiring: avatar picker
PASS source wiring: transparent controls
PASS source wiring: scale reset
PASS MV removal, passive brush, manifest XML, R8 and minSdk

Exit: 0
```

## GitHub 提交

如果仓库已经是 Build63，最小修复只需要替换 `tests/check_nlmusic_735_targeted.py` 并推送新提交；README 与本文件为配套说明。不要重跑原提交来验证新代码。新提交触发的 Build 工作流仍须完成 Android 编译和 Release 检查。

Git 提交描述：`fix(ci): 更新桌面歌词时间轴回归断言并验证构建前检查`
