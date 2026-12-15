# NLmusic 3.4 · Release30 源码候选版交付记录

基线：用户上传的 `NLmusic-3.4-Release29-source-candidate.zip`。
本次采用定向修改，沿用原项目 Glasmio/COUI 适配组件及资源，不替换设计语言。
应用名称、applicationId、minSdk、现有 versionName/versionCode、签名及 Release 构建流程均保留；Release30 是本次源码候选包标识，不是已经签名发布的 APK。

## 需求对照（代码层实现，尚未进行 Android 真机验收）

| 编号 | 修改范围 | 验收操作 |
|---|---|---|
| 1.1–1.2 | 设置首页去重复标题、独立图标分组 | 两种界面风格检查设置页布局 |
| 2 | 边听边存排序改用原歌单排序选择器 | 选择排序、离开再进入 |
| 3 | 刷歌歌词动画使用现有歌词动画实时效果预览 | 切换各种动画，观察预览 |
| 4–4.1 | 平行视窗删除重复导航，标题 NLmusic | 横屏、折叠屏两种模式 |
| 5 | 批量选择增加勾选/未选择视觉反馈 | 多选、全选、取消 |
| 6 | 完整歌词无触摸 3 秒隐藏状态栏与控件，触摸恢复 | 点按、拖动、弹窗、切换方向和返回 |
| 7 | 单曲歌词偏移默认收起，可展开 | 切歌后默认收起，修改并保存 |
| 8 | 播放开始启动共享音源检测，弹窗复用进度/结果 | 首次播放、快速切歌、失效音源 |
| 9 | 自动存储封面 JPEG 与 LRC，后续播放补缺 | 缺失资源、再次播放、离线读取 |
| 10 | 待播胶囊对齐播放条尺寸及切换体系 | 搜索、切换待播、立即播放 |
| 11 | 当前排序列表生成播放队列；分页追加时沿用排序 | 顺序播放及分页、多种排序 |
| 12 | 歌单独立键保存排序 | 不同平台、不同歌单、重启 |
| 13 | 原始歌曲与经过版本校验的跨平台录音共享歌词偏移；无可靠匹配不合并 | 同录音、现场版、伴奏版、未知时长 |
| 14 | 功能搜索记录目标行，定位并短暂高亮；部分条件项不可见时回退页面 | 普通设置、嵌套分组、条件显示项 |
| 15 | 统一设置索引，支持中文、拼音、首字母、同义词 | 边听边存/biantingbiancun/btbc/自动下载 |
| 16 | 自动保存任务持久化，串行等待与进程重启恢复 | 快速切歌、并发手动下载、杀进程后重启 |
| 17 | 关闭时取消等待和执行任务及活跃音频 HTTP 请求 | 下载中关闭、快速关闭/打开 |
| 18 | 下载前预留、未知长度实时检查、旧索引资源按时间清理 | 限额、空间不足、断网和中途调低容量 |
| 19 | 存储页面合并自动保存索引，包含音频和附属资源 | 容量显示、单独清理、保护正在处理的歌曲 |
| 20 | SAF 恢复向导，旧目录授权及单个备份文件导入 | 卸载重装、授权取消/拒绝/失效 |
| 21 | v5 可迁移个性化配置备份、旧版 v1–v4 兼容、原恢复日志及检查点 | 备份恢复、旧版导入、异常中断 |
| 22 | 保存备份启用/明确关闭/待授权/未配置状态；新安装先明确选择 | 旧目录无权、用户关闭后重启、重新授权 |

## 已执行验证
本地逐项执行原 build.yml 中可脱离 Android SDK 的 22 条离线检查命令，最终均返回 0。两项旧版备份源码断言因第 22 项策略变化更新了预期，同时保留授权、恢复、备份安全断言。具体命令与输出摘要见下方。

实际 Gradle 尝试：`bash gradlew :app:compileDebugKotlin --offline --no-daemon`。
结果：Gradle Wrapper 尝试下载 Gradle 9.6.0，当前环境对 services.gradle.org 无法解析（UnknownHostException），未进入 Kotlin/Android 编译阶段。
本环境亦无可用 Android SDK、模拟器或真机。未生成 APK、未运行 Android instrumentation、未执行签名/R8 实际构建，不能宣称这些通过。
新增 `Release30RegressionTest.kt`，覆盖排序与歌单键、v5 备份与敏感字段排除、旧备份兼容、拼音与同义词；待原 GitHub Actions / Android 设备执行。

## 重要边界
- 音源检测仍沿用原可播放性校验、平台权限和音源开关；结果依赖网络与服务，预检会增加少量网络请求。
- 附属歌词保存为普通 LRC，不等同于所有平台原始逐字歌词文件格式；无资源时保留音频，后续播放重试。
- 功能搜索对已挂载可见的设置行定位；动态项未出现、未授权、无历史记录或特定模式下不可见时不能保证精确定位，不自动更改开关。
- 跨平台录音识别依赖可用版本元数据和时长，不宣称音频指纹级精确识别；未知或冲突身份保守处理。
- 自动保存的下载队列是进程内工作器加磁盘任务状态；系统强制停止期间不会持续后台下载，重新打开应用后恢复等待任务。关闭时已完成的文件不删除。设备或文件提供者可能拒绝删除，索引保留异常供后续处理。
- 备份 v5 是用户数据与可移植偏好，不复制账号凭据、授权令牌、脚本、音频/缓存或设备专属权限。已丢失的历史启用/关闭意图无法从旧版数据反推；新安装默认不自动同步，明确授权与开启后才写入。
- 多品牌、系统进程限制、折叠屏、Android 13+ 的实际表现尚需实机测试；不要直接替换正式发行 APK。

## 构建
沿用 `.github/workflows/build.yml`、`release.yml`、`android-compatibility.yml` 及原签名脚本 `scripts/build_signed_release.sh`。
`gradle.properties` 中 `android.enableR8.fullMode=true`，Release 中 `isMinifyEnabled=true` 和 `isShrinkResources=true` 保持不变。
先让原 CI 完成 Debug 编译/单测/Lint 与设备测试，再按原有签名配置进行 Release。签名密钥必须沿用原发行证书，版本号/标签由项目维护者按原发行规则管理。

## 离线回归记录

- PASS `node tests/check_user_api_bridge.js`：PASS LX standard status-free init, song/quality mapping, signed HTTP+HTTPS URLs, POST callback and binary response
- PASS `node tests/check_lx_bridge_refresh.js`：PASS LX raw script, new script instance, callback this, cancel/duplicate response, HTTP status, syntax/rejection, oversized request fixtures
- PASS `node tests/check_targeted_reliability.js`：PASS normalized URL forms, signed query, invalid protocol, abort and stale callback
- PASS `python3 -S tests/check_lx_playback_pipeline.py`：PASS 22 offline LX playback pipeline checks; live licensed source still required.
- PASS `python3 -S tests/check_targeted_update.py`：18 targeted source-level assertions passed.
- PASS `python3 -S tests/check_runtime_diagnostics.py`：PASS 13 source-level runtime diagnostics assertions (not an Android compile).
- PASS `python3 -S tests/check_source_refactor.py`：PASS 15 source-level refactor assertions; Android compilation and live playback are still required.
- PASS `python3 -S tests/check_actions14_candidate.py`：PASS: Actions14 candidate source wiring checks (not Android compilation)
- PASS `node tests/check_song_recognition_wasm.js`：PASS reference WASM generates a deterministic fingerprint from 3 seconds of synthesized 8 kHz PCM
- PASS `python3 -S tests/check_actions15_candidate.py`：PASS source wiring + 14 pinned assets; not an Android compile or device run
- PASS `bash tests/check_actions16_policies.sh`：PASS gesture-independent material, book/tabletop pane geometry, clipped hinge
- PASS `bash tests/check_actions17_policies.sh`：PASS membership expiry, monotonic deadline, account/song/generation binding, hash/size/host validation, 120/144Hz budgets
- PASS `python3 -S tests/check_actions17_candidate.py`：PASS Actions17 source/data checks (not Android compilation or real-device measurements)
- PASS `bash tests/check_actions20_backup.sh`：PASS R8 full release
- PASS `bash tests/check_actions22_targeted.sh`：17 targeted wiring assertions (not Android runtime tests)
- PASS `bash tests/check_actions24_targeted.sh`：PASS 17 integration wiring checks (not Android runtime tests)
- PASS `bash tests/check_actions25_targeted.sh`：PASS 18 Actions25 integration checks (source assertions, not Android runtime tests)
- PASS `bash tests/check_immersive_player_unified.sh`：PASS 18 source integration checks (not Android compilation)
- PASS `python3 -S tests/check_github_release.py`：17 offline release orchestration cases passed (mocked Gradle/apksigner).
- PASS `bash tests/check_nlmusic_playback_clock.sh`：PASS: 48 Qishui diagnostic assertions
- PASS `bash tests/check_nlmusic_signer_policy.sh`：PASS 19 signer policy assertions (no network or real credentials)
- PASS `bash tests/check_nlmusic_soda_sdk.sh`：PASS 6 exact SDK asset hashes, all JS/HTML script syntax checks, 5 mocked challenge cases

## Git 提交说明

`fix: 优化设置与沉浸歌词交互，统一歌单排序和音乐身份，完善边听边存、功能搜索及备份恢复`
