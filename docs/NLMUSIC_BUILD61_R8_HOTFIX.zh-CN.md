# NLmusic 7.3.5 · Build61 / Release #58 R8 构建热修复

## 问题与修改
用户报告 `:app:minifyReleaseWithR8` 失败：SuperLyricApi 4.0 的 `com.hchen.superlyricapi.internal.BinderHub.probe()` 引用了 `android.os.ServiceManager`（日志掩码 `***.os.ServiceManager`）。这是 Android 框架内部类，不属于公开 SDK API。保留原 SDK 和 Binder 数据模型的 keep 规则，仅添加：

```proguard
-dontwarn android.os.ServiceManager
```

没有添加假框架类、使用全局 `-ignorewarnings`、忽略整个 `android.os` 包、关闭 R8 Full、关闭资源压缩、改变 SDK/版本/包名/签名策略或修改任何 App Kotlin/Java 业务逻辑。已有 `ExternalLyricPublisher` 在同步调用 SDK 的边界捕获 Exception 和 LinkageError。规则不能解除设备隐藏 API 限制，也不能保证所有设备具备 SuperLyric 的接收端。默认的 LyricInfo 选择未改。

## 相对 Build60 修改范围
- `app/proguard-rules.pro`：唯一生产配置变更。
- `tests/check_build60_targeted.py`：添加三条构建配置/异常边界断言，沿用现有 GitHub Actions Build 回归步骤。
- `README.md`：新增 Build61 说明并保留固定提示词和旧版本记录。
- `docs/NLMUSIC_BUILD61_R8_HOTFIX.zh-CN.md`：本说明（新增）。

## 实际验证与局限
- 21 项离线 Java 逻辑断言通过。
- 26 项源码集成断言通过（包含新加 3 项）。
- 已尝试 `:app:minifyReleaseWithR8`；Gradle Wrapper 在下载 Gradle 9.6.0 时发生网络不可达，未进入 R8 阶段。没有生成已签名 APK，也没有实测设备的 SuperLyric 运行行为。
- 说明范围仅为用户实际提供的 Release #58 R8 缺失类错误，不能保证不存在其他后续构建或设备问题。

## 用户继续操作
将本源码压缩包与 Build60 对比覆盖，提交到 GitHub 后从最新提交手动运行 `Nailong Music Release` 工作流。不要仅重跑旧失败的 Run，因为旧 Run 对应原提交，不会自动使用修复后的文件。先确认分支的 `verify` 与 `apk` 都成功，再按原发行和签名策略推送未使用的新版本标签发布。原工作流、R8 Full 和原签名密钥不变。

Git 提交描述：`fix(build): 修复 SuperLyric ServiceManager 缺失类导致的 R8 Release 构建失败`

## 实际离线测试输出
```text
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
```
