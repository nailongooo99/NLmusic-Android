# Build77 Hotfix1

用户提供的 GitHub Actions #81 日志显示 `assembleDebug` 成功，`testDebugUnitTest` 中 135 项有 4 项失败，全部属于 LibraryRefreshTest。日志未包含完整异常堆栈。源码检查定位到 `verifiedVersionMatch` 中 `getOrDefault(JSONObject())` 的参数会提前求值，且字段读取在保护范围之外；Android JVM 测试桩和损坏 JSON 都可能触发异常。

修复仅涉及可选 ISRC 元数据提取，保留真实 ISRC 冲突拒绝规则、歌曲名称/歌手/时长及版本标记验证。不删除、不跳过原有测试，增加缺失及损坏元数据回归用例。未修改 Gradle、R8、签名、UI 或其他播放逻辑。

本地已执行以下离线检查（非 Android 单元测试）：

- check_build77_targeted.py: exit 0
- check_build76_targeted.py: exit 0
- check_lx_playback_pipeline.py: exit 0
- check_release39_policies.sh: exit 0

本地没有 Android SDK/Kotlin 工具链，无法复跑 GitHub 的 135 项 JVM 单元测试，新增用例也需由 CI 执行。不能保证此次 Actions 或 Release 成功。原 Build77 未完成的功能范围保持不变。

Git 提交：fix: 修复跨平台歌曲匹配 ISRC 元数据异常导致的单元测试失败
