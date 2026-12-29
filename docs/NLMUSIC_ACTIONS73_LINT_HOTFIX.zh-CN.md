# Actions #73 Lint 热修复

## 故障依据

- 用户提供的 Release #73 失败作业：https://github.com/nailongooo99/NLmusic-Android/actions/runs/52469323347/job/162316906024
- 运行页面公开注释显示四条错误：一条进程退出码 1、三条 Android Lint `SuspiciousIndentation`（前一表达式为 `if (axis == 0) axis ...`）。失败步骤为 `:app:assembleDebug :app:testDebugUnitTest :app:lintDebug`。
- 对比上一次交付包 Build75-Candidate 的 Screens.kt，Glasmio `MiniPlayer` 和 COUI `ColorOsMiniPlayer` 各有一处方向锁定使用不带大括号的嵌套 if；后者的 drag 赋值还多缩进了一层，造成控制流外观误导。两套播放器均重写为显式的块结构。完整 Actions 日志需要登录，未获取其中所有行号。
- 公开注释中的 Node.js 20 / setup-java v4 弃用提示是警告，并非此轮 Lint 失败原因。

## 修改范围

1. `app/src/main/java/com/apple/android/music/Screens.kt`：两套迷你播放器的 onDragStart、onDrag、onDragEnd、onDragCancel 分行，所有多语句控制流使用大括号；方向只判定一次，drag 每帧更新且不属于方向判定分支；上下滑/左右滑阈值、回弹、上一首/下一首和展开动作仍按原逻辑处理。未改变样式、音源、歌词、曲谱、语言和其他业务。
2. `tests/check_build75_targeted.py`：新增两套手势的源码契约，检查方向锁定的大括号、位移和消费事件在分支之后同级执行、阈值与释放处理。该脚本已接入原 CI。
3. README.md 加入本次热修复说明。本文件记录故障及验收边界。本轮离线检查原始结果：`docs/NLMUSIC_ACTIONS73_OFFLINE_TEST_LOG.txt`。

保留 Build75 原有所有模块、GitHub Actions 构建脚本、包名、versionName、versionCode、最低 API、签名、R8 Full Release 配置。不禁用 Lint，不新增 suppress，不修改 Lint 配置或工作流。

## 复验

本地环境依旧缺少 Android SDK 与完整的 Gradle 发行包，无法直接运行 Android Lint/编译/R8 构建。不把离线源码契约通过当成 Android Lint 已通过。请将本修复提交后，重新运行原 Release 工作流，确认 verify / build 的 `:app:lintDebug` 步骤通过，再验证签名 Release APK。建议测试两种主题的短横滑、长横滑、向上滑、取消手势及回弹，确认仍可连续响应。

Git 提交描述：`fix: 修复迷你播放器手势控制流缩进导致的 Android Lint 构建失败`

离线结果：31/31 个 SDK 安装之前的 CI 步骤本轮均成功退出（exit 0）。仍需真正的 Android Lint 验收。
