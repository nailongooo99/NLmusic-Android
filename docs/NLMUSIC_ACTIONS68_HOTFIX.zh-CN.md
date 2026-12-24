# Actions #68 — Build66 定向编译修复

## 原因与修复

用户提供的 GitHub Actions 日志显示 `:app:compileDebugKotlin` 在
`MainActivity.kt:874:49` 报错 `Unresolved reference 'qishuiProfileId'`。
上一版调整账号同步逻辑时遗漏了 Build65 已存在的本地变量声明。
本次在汽水音乐同步的 LaunchedEffect 之前恢复原声明：

```kotlin
val qishuiProfileId = accountSummaries.firstOrNull { it.provider == MusicAccountProvider.QISHUI }
    ?.neteaseProfile?.id
```

不替换为常量，不修改账号同步条件、UI、接口、版本、签名或构建工作流。
原有 Build66 针对性回归脚本补充声明来源与使用顺序检查；原 CI 已执行该脚本。

## 验证

- 已执行 Build 工作流 SDK 安装前的 37 项检查，37/37 通过。
- 新增检查的负向测试：修复前源码缺失声明，检查失败；修复后检查通过。
- 尝试 `./gradlew :app:compileDebugKotlin --no-daemon`，但当前环境无法连接 Gradle 分发站点下载 Gradle 9.6.0（Network is unreachable）。尚未在本地完成 Android 编译或 R8 Release 构建。
- 真机、账号接口及第三方厂商固件验收边界与上一版相同。
- 测试记录参见 `NLMUSIC_ACTIONS68_TEST_LOG.txt`。

## Git 提交描述

`fix(ci): 恢复汽水音乐账号同步标识声明，修复 Actions68 Kotlin 编译错误`
