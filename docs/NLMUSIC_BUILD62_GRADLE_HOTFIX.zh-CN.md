# NLmusic 7.3.5 · Build62 / Release #59

## 问题诊断
真实 GitHub Actions 日志：Gradle 9.6.0 已下载，但在 `:app:verifyMaterialKolorReleaseClasspath` 项目配置阶段找不到 `org.jetbrains.kotlin.plugin.compose` 2.4.21 的 marker。此前 Release #58 已经进入 R8，Release #59 中签名 `apk` 作业依赖已有 `verify` 作业；冷 Runner 解析失败并非已知版本编译冲突。仅从错误日志不能确定是临时网络故障、仓库响应还是缓存/marker 解析异常。官方 [Gradle Plugin Portal](https://plugins.gradle.org/plugin/org.jetbrains.kotlin.plugin.compose/2.4.21) 显示 2.4.21 已发布；[Maven 版本列表](https://mvnrepository.com/artifact/org.jetbrains.kotlin/compose-compiler-gradle-plugin/versions) 显示同版本实现发布到 Central。按照 [Gradle 官方插件解析规则](https://docs.gradle.org/current/userguide/plugins_intermediate.html#sec:plugin_resolution_rules)，针对同版本实际实现使用 useModule，避开单独的 marker 请求。在第二、三次尝试使用 [--refresh-dependencies](https://docs.gradle.org/current/userguide/dependency_caching.html) 刷新依赖元数据。若实现仓库也持续不可用仍会失败，不使用不受信任的镜像或替代版本。

## 改动清单（以 Build61 为基准）
- `settings.gradle.kts`：带版本的 Compose 插件请求直接使用 `org.jetbrains.kotlin:compose-compiler-gradle-plugin:$version`。Google 插件仓库不搜索 Kotlin 的两个精确 group，保留官方三个插件仓库及原 app 依赖仓库。
- `scripts/verify_consumer.py`：独立 Glasmio consumer 复用主项目的 pluginManagement，仍独立使用原 Maven 依赖仓库，不引入主项目模块。
- `.github/workflows/build.yml`、`.github/workflows/release.yml`：既有 Release classpath 预检改为调用公共重试脚本，Build 添加离线测试步骤。
- `scripts/verify_release_classpath.sh`（新增）：首次按原命令执行，Compose 插件解析错误后最多两次重试，分别等待 10 和 20 秒，再以 `--refresh-dependencies` 刷新。无关错误立即以实际状态码退出，最终失败不放行，日志直接输出，无签名密钥进入该步骤。
- `tests/check_gradle_plugin_resolution.py`（新增）：模拟成功、marker 和实现解析失败后恢复、持续失败、独立 classpath 校验失败、确定性配置错误；验证精确坐标、固定版本、旧 R8 兼容规则。
- `README.md`、`docs/NLMUSIC_BUILD62_GRADLE_HOTFIX.zh-CN.md`（后者新增）：修复说明。

没有修改 `build.gradle.kts` 的 Kotlin/AGP 版本、Gradle Wrapper、应用代码、签名脚本及 R8 规则、包名、minSdk、versionCode 或业务功能。

## GitHub Actions 继续操作
上传本包并提交后，从最新提交手动运行 Nailong Music Release（不要重跑旧 Run）。查看 `Verify MaterialKolor Release binary classpath`：尝试次数有明确日志，实际失败时不会进入签名构建。若依然解析失败，请发完整的新预检日志，包括最后一次报错及被报告的坐标和 HTTP/网络错误。原私钥保密和原有发行流程不变。

## 测试及边界
离线模拟 6 个预检行为、21 项 Java 逻辑测试、26 项源码检查、17 项模拟发行编排测试全部通过。已尝试实际运行预检；本环境 Gradle Wrapper 下载时网络不可达，未执行真实仓库依赖解析、Kotlin 编译、R8 或 APK 签名构建。

## 实际测试输出
```text
PASS retained compiler version, scoped official resolution, preflight hooks, previous R8 fix
PASS success attempts= 1 exit= 0
PASS marker attempts= 2 exit= 0
PASS module attempts= 3 exit= 0
PASS persistent attempts= 3 exit= 27
PASS unrelated attempts= 1 exit= 19
PASS deterministic attempts= 1 exit= 21
6 simulated preflight cases passed; actual Gradle resolution requires CI.
Picked up JAVA_TOOL_OPTIONS: -Djava.io.tmpdir=/workspace/scratch/7cada5604562/project/../tmp
Picked up JAVA_TOOL_OPTIONS: -Djava.io.tmpdir=/workspace/scratch/7cada5604562/project/../tmp
PASS verified alias keeps offset across resolved providers
PASS offset is read from canonical persisted key
PASS dangling alias does not hide direct setting
PASS bad typed key falls back to valid legacy integer
PASS explicit reset to zero is respected over old setting
PASS negative offsets bounded
PASS positive offsets bounded
PASS unrelated recording cannot inherit unverified offset
PASS unclaimed day requests basic benefit
PASS basic benefit only requests upgrade
PASS received upgraded day never repeats claim
PASS unknown receipt type does not claim twice
PASS server basic success permits upgrade
PASS already-received basic may upgrade
PASS verification challenge is not bypassed
PASS failed upgrade is not success
PASS already upgraded requires history recheck
PASS null receipt is not confirmed membership
PASS basic receipt alone is not upgraded
PASS unclaimed receipt type does not grant access
PASS provider history confirms upgrade record
PASS 21 Build60 executable host policy assertions
PASS offset writes are atomic and awaited
PASS offset write uses verified recording identity and rejects restore race
PASS dialog freezes target and prevents false success
PASS offset invalidates rendering and active media session
PASS QR app-private atomic cache and bounded response
PASS QR only replaces decoded success and uses no redirect
PASS QR reconnect, validated-route wake, nonvalidated regional fallback
PASS VIP uses first-party authenticated endpoint
PASS VIP histories before claim and after upgrade
PASS VIP session ownership checks and per-account completion
PASS VIP opt-in auto foreground and periodically recheck
PASS VIP does not assert a concept entitlement without live detail
PASS preview transition retains target through settle
PASS back disabled/changed owners do not commit stale gestures
PASS overlay priority and search retained until collapse
PASS push defaults exact and persisted
PASS push three reference SDK protocols and disabled state
PASS LyricInfo standard and ColorOS payloads
PASS document job generation guards and empty clears
PASS timestamped framework state actual speed
PASS UI settings placed in playback lyrics section and uses wrappers
PASS R8 Full mode and existing app identity remain
PASS SuperLyric runtime-only ServiceManager warning is scoped to one class
PASS SuperLyric SDK kept and synchronous hidden API failures contained
PASS release still minified and resource-shrunk with app rules
PASS predictive opt-in retained
PASS 26 Build60 source integration checks (not Android execution)
PASS valid_tag
PASS valid_manual_branch
PASS colon_uppercase_fingerprint
PASS missing_secret
PASS malformed_base64
PASS missing_fingerprint
PASS malformed_fingerprint
PASS wrong_original_certificate
PASS wrong_keystore_password
PASS wrong_alias
PASS gradle_failed
PASS missing_r8_mapping
PASS wrong_application_id
PASS wrong_tag
PASS apk_verification_failure
PASS wrong_apk_certificate
PASS extra_apk_signer
17 offline release orchestration cases passed (mocked Gradle/apksigner).
```

## 实际 Gradle 启动错误（节选）
```text
Release classpath preflight (attempt 1/3)
Downloading https://services.gradle.org/distributions/gradle-9.6.0-bin.zip

Exception in thread "main" java.net.SocketException: Network is unreachable
	at java.base/sun.nio.ch.Net.connect0(Native Method)
```
