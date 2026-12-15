# NLmusic 3.4 — 哔哩哔哩与音频音效系统源码候选版

## 交付范围
- 基于上传的 NLmusic 3.4 Release34 源码，保留 applicationId `com.apple.android.music`、minSdk 33、原版本号、现有签名与发布工作流。
- 哔哩哔哩：新增平台、视频/BVID 搜索、公开及账号收藏夹读取、官方二维码登录、音频地址解析、播放请求 Referer、字幕语言选择、AI 字幕标识、逐视频语言偏好和无字幕提示；新增默认、排行、探索漫游入口。
- 音效：沿用 CurrentMusicX 1.3.8-ci.364 的 DSP 核心、十段均衡器、动态 EQ、音色方向、效果强度、响应速度、虚拟低频、节拍检测和马达驱动，并接入 NLmusic Media3 播放链。
- UI：通过项目已有 Glasmio/COUI 自适应组件接入，保留原厂商音效。没有引入第三种设计体系。
- R8 Full 保持开启；原 GitHub Actions 和签名脚本保留，并增加新功能静态回归检查及 Kotlin 单元测试。

## 实测与限制
本次为源码候选版，不是已经通过 Android 编译、真机试听或线上服务联调的正式发行版。
- 六个上游 DSP/检测/马达核心文件与参考包逐字节一致；处理器接入和设置持久化针对 NLmusic 适配。
- B 站账号凭据仅保留在进程内，重启需重新登录；收藏、推荐与字幕服务受账号权限、网络与上游接口变动影响。
- 漫游通过 NLmusic 原有分页及队列机制接入，不等同于已验证 CurrentMusicX 的全部连续补歌行为；全部功能完全一致尚未证明。
- 音频处理链关闭 Media3 float-output 路径以使 PCM 音效工作，需要进一步实测高采样率、位深、蓝牙、USB、厂商音效及各品牌马达行为。
- AI 字幕只选择平台实际返回的字幕轨道，不会自行生成不存在的字幕。
- 当前环境缺少 Android SDK 和可离线使用的 Gradle 发行包，无法编译、安装、执行 Kotlin 单元测试或验证 APK 签名及 R8 输出。
- 用户实际上传了 myMusic-1.1.167、Coda-main 等参考包，没有单独上传 Melox-main.zip。本次主要依据 CurrentMusicX 与已上传的 Glasmio/COUI。
- CurrentMusicX GPL-3.0 及相关第三方授权信息见 THIRD_PARTY_NOTICES.md。公开发行前请核对授权范围及 GPL 对衍生作品分发的要求。

## 检查记录

- PASS — `python3 -S tests/check_bili_adaptive_integration.py`
- PASS — `node tests/check_targeted_reliability.js`
- PASS — `node tests/check_user_api_bridge.js`
- PASS — `node tests/check_lx_bridge_refresh.js`
- PASS — `python3 -S tests/check_lx_playback_pipeline.py`
- PASS — `python3 -S tests/check_targeted_update.py`
- PASS — `python3 -S tests/check_runtime_diagnostics.py`
- PASS — `python3 -S tests/check_source_refactor.py`
- PASS — `python3 -S tests/check_immersive_player_integration.py`
- PASS — `python3 -S tests/check_github_release.py`
- FAIL — `python3 -S tests/check_playback_regressions.py`
- FAIL — `python3 -S tests/check_lyric_display_integration.py`
- FAIL — `python3 -S tests/check_player_settings_regressions.py`

以下三个旧回归脚本在原始上传源码上也失败，其中音量滑块断言仅调整为禁止写入系统媒体音量和恢复原滑块，允许马达驱动读取当前媒体音量；其余原有失败断言保持：
- FAIL — `python3 -S tests/check_playback_regressions.py`
- FAIL — `python3 -S tests/check_lyric_display_integration.py`
- FAIL — `python3 -S tests/check_player_settings_regressions.py`

Gradle 实际执行记录：

```
bash ./gradlew --offline :app:testDebugUnitTest :app:assembleRelease --console=plain
FAIL
Downloading https://services.gradle.org/distributions/gradle-9.6.0-bin.zip


Exception in thread "main" java.net.UnknownHostException: services.gradle.org
	at java.base/sun.nio.ch.NioSocketImpl.connect(NioSocketImpl.java:567)
	at java.base/java.net.SocksSocketImpl.connect(SocksSocketImpl.java:327)
	at java.base/java.net.Socket.connect(Socket.java:751)
	at java.base/sun.security.ssl.SSLSocketImpl.connect(SSLSocketImpl.java:304)
	at java.base/sun.net.NetworkClient.doConnect(NetworkClient.java:178)
	at java.base/sun.net.www.http.HttpClient.openServer(HttpClient.java:539)
	at java.base/sun.net.www.http.HttpClient.openServer(HttpClient.java:644)
	at java.base/sun.net.www.protocol.https.HttpsClient.<init>(HttpsClient.java:265)
	at java.base/sun.net.www.protocol.https.HttpsClient.New(HttpsClient.java:378)
	at java.base/sun.net.www.protocol.https.AbstractDelegateHttpsURLConnection.getNewHttpClient(AbstractDelegateHttpsURLConnection.java:196)
	at java.base/sun.net.www.protocol.http.HttpURLConnection.plainConnect0(HttpURLConnection.java:1260)
	at java.base/sun.net.www.protocol.http.HttpURLConnection.plainConnect(HttpURLConnection.java:1146)
	at java.base/sun.net.www.protocol.http.HttpURLConnection.connect(HttpURLConnection.java:1075)
	at java.base/sun.net.www.protocol.https.AbstractDelegateHttpsURLConnection.connect(AbstractDelegateHttpsURLConnection.java:181)
	at java.base/sun.net.www.protocol.http.HttpURLConnection.getInputStream0(HttpURLConnection.java:1707)
	at java.base/sun.net.www.protocol.http.HttpURLConnection.getInputStream(HttpURLConnection.java:1632)
	at java.base/sun.net.www.protocol.https.HttpsURLConnectionImpl.getInputStream(HttpsURLConnectionImpl.java:223)
	at org.gradle.wrapper.Download.downloadInternal(Download.java:87)
	at org.gradle.wrapper.Download.download(Download.java:67)
	at org.gradle.wrapper.Install$1.call(Install.java:68)
	at org.gradle.wrapper.Install$1.call(Install.java:48)
	at org.gradle.wrapper.ExclusiveFileAccessManager.access(ExclusiveFileAccessManager.java:69)
	at org.gradle.wrapper.Install.createDist(Install.java:48)
	at org.gradle.wrapper.WrapperExecutor.execute(WrapperExecutor.java:107)
	at org.gradle.wrapper.GradleWrapperMain.main(GradleWrapperMain.java:63)
```

## 发布验证

先将源码提交到测试分支，运行原 build.yml。检查 Kotlin 编译、单元测试、lint 及 Android 13+ 真机；全部通过后再通过现有 release.yml 与 scripts/build_signed_release.sh 发布签名 Release。不要替换原签名密钥。

建议 Git 提交信息：`feat: 接入哔哩哔哩音乐与字幕漫游播放，重构自适应音频音效系统`

旧音量滑块断言调整后，与原始源码相比，未发现新的失败标签；三个脚本整体仍未通过。
