# NLmusic 7.3.7 CI Hotfix 1

## GitHub Actions #85

- 失败命令：`bash tests/check_nlmusic_735_targeted.sh`
- 失败位置：`tests/check_nlmusic_735_targeted.py`，旧断言 `download verification` 要求文件局部变量 `fullRange`。
- 根因：7.3.7 将该校验提取为 `MediaTransferPolicy.completeResponse`，旧变量已移除；此次失败不是 Android 编译或下载运行时错误。
- 修复：断言真实调用的完整参数、响应读取前的拒绝路径、写入后字节数校验和媒体校验顺序。原先的 Bilibili 验证、旧地址拒绝和归档元数据检查仍保留。
- 后续发现：`tests/check_nlmusic_736.sh` 将版本写死为 7.3.6-1/7360。本次改为校验最低版本代码、真实构建版本与更新 URL 一致、原包名/minSdk/R8；7.3.7 专项脚本继续独立校验 7.3.7/7370 精确值。

## 修改范围

仅修改上述两个 CI 回归测试脚本并新增此文档；与上次交付的 NLmusic-7.3.7-Source.zip 比较，应用业务源码、资源、UI、Gradle、GitHub Actions、签名与版本配置均不变。未削弱校验、禁用测试或跳过 CI 步骤。

## 实际回归结果

已在本地按 build.yml 顺序完整执行 Android SDK 安装前 **36 个 run 步骤**，包括直接及 shell 脚本间接调用的 Java/JVM、Python、Node 测试和发布脚本检查，36/36 通过。使用 JDK 21 内置编译器模块作为本地 javac 入口，以及工作区临时目录（仅用于本地测试，不写入项目配置）。

```text
Running 36 workflow steps before Android SDK installation
PASS 01 (0.0s) python3 -S tests/check_7361_playback.py
PASS 02 (1.3s) bash tests/check_737_http.sh
PASS 03 (1.5s) python3 -S tests/check_build77_targeted.py
PASS 04 (0.0s) python3 -S tests/check_build76_targeted.py
PASS 05 (0.1s) python3 -S tests/check_build75_targeted.py
PASS 06 (1.6s) bash tests/check_desktop_lyric_wrap.sh
PASS 07 (0.1s) python3 -S tests/check_coui_kit_migration.py
PASS 08 (1.0s) bash tests/check_nlmusic_735_targeted.sh
PASS 09 (0.1s) python3 -S tests/check_nlmusic_735_17.py
PASS 10 (1.0s) bash tests/check_build59_targeted.sh
PASS 11 (1.0s) bash tests/check_build60_targeted.sh
PASS 12 (0.8s) bash tests/check_build65_targeted.sh
PASS 13 (0.9s) bash tests/check_build66_targeted.sh
PASS 14 (1.0s) bash tests/check_build67_targeted.sh
PASS 15 (0.0s) python3 -S tests/check_build68_targeted.py
PASS 16 (1.2s) bash tests/check_nlmusic_736.sh
PASS 17 (0.1s) python3 -S tests/check_build69_targeted.py
PASS 18 (0.9s) bash tests/check_build63_candidate.sh
PASS 19 (0.8s) node tests/check_user_api_bridge.js
PASS 20 (0.1s) python3 -S tests/check_bili_adaptive_integration.py
PASS 21 (1.3s) bash tests/check_release39_policies.sh
PASS 22 (0.1s) python3 -S tests/check_release37_requested_changes.py
PASS 23 (0.8s) bash tests/check_actions16_policies.sh
PASS 24 (1.2s) bash tests/check_actions17_policies.sh
PASS 25 (1.3s) bash tests/check_actions20_backup.sh
PASS 26 (1.3s) bash tests/check_actions22_targeted.sh
PASS 27 (0.9s) bash tests/check_actions24_targeted.sh
PASS 28 (0.8s) bash tests/check_actions25_targeted.sh
PASS 29 (1.1s) bash tests/check_immersive_player_unified.sh
PASS 30 (0.4s) python3 -S tests/check_gradle_plugin_resolution.py
PASS 31 (4.8s) python3 -S tests/check_github_release.py
PASS 32 (1.1s) bash tests/check_nlmusic_playback_clock.sh
PASS 33 (0.8s) bash tests/check_nlmusic_signer_policy.sh
PASS 34 (1.3s) bash tests/check_nlmusic_soda_sdk.sh
PASS 35 (1.2s) bash tests/check_release32_targeted.sh
PASS 36 (0.9s) bash tests/check_release33_targeted.sh
RESULT 36/36 steps passed; failed=[]
```

本次仍未执行 Android 编译、Gradle JVM 测试集、lint、R8 Release、安装及真机验证：环境未配置 SDK，Gradle 9.6.0 下载报 Network is unreachable。以上 36/36 不等于整个 GitHub Actions 构建成功。请提交后重新运行完整 Build。

Git 提交描述：fix(ci): 同步下载完整性与版本回归断言，保留 R8 和全部验证
