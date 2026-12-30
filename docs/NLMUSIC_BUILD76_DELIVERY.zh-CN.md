# NLmusic 7.3.6 Build76 定向交付与验收说明

基线：用户上传的 NLmusic-7.3.6-Build75-Actions73-Fix.zip。本轮内部交付编号 Build76，保留原 versionName 7.3.6、versionCode 9、包名 com.apple.android.music、minSdk 33、Release 签名与 R8 Full 配置。没有替换应用 UI 设计语言。

## 1. ColorOS 通知打断播放
- 基线在新建 ExoPlayer 时已根据 simultaneousPlayback 设置决定是否管理音频焦点。因此单凭用户描述，不能认定根因一定是音频焦点。
- 本轮在恢复播放及交叉淡化时统一应用焦点设置；旧的交叉淡化播放器与预加载播放器不持有焦点。
- 仅在 Media3 报告 AUDIO_FOCUS_LOSS、同播开关打开、音频模式正常时允许一次延迟恢复，设有命令代次、播放器身份、状态及十秒限频检查。不恢复明确的用户暂停、媒体服务停止、耳机断开、结束状态或通话模式。
- 系统或 OEM 可在应用外部降低音量、静音、限制服务，应用不能保证覆盖所有 ColorOS/Android 策略；不使用隐藏系统权限或强制修改其他应用设置。

## 2. 运行日志
复用原有全局运行日志开关（默认关闭）、脱敏、文件大小及条数限制。新增播放命令及 Media3 playWhenReady 原因、播放抑制、设备路由类型、播放器音量、欠载、音频输出错误、缓冲超时、服务生命周期、汽水接口状态与 H5 网页布局/错误日志。启动时及时读取已保存的开关，导出前强制写入待持久化的记录。不读取其他应用 Logcat，不记录 Cookie、签名、完整音频链接、网页正文或谱面内容。

复现前请开启设置中的「全局运行日志」。复现后导出 TXT，重点检查 playback.intent、playback.suppression、playback.route、playback.service、playback.underrun、playback.audio_sink。日志可以区分应用回调与服务问题，不能保证识别触发系统音频策略的第三方包名。

## 3. 汽水音乐仅扫码
参考 CurrentMusicX 的 QishuiMobileRepository.kt（fetchTrackMedia、parseCheckUpdateResponse、parseTrackMedia）与 QishuiMusicRepository.kt 的媒体源选择顺序。NLmusic 现有扫码是网页会话，不直接复用参考项目的客户端身份、设备参数、密钥或加密媒体处理。先保留已有同账号 track_v2 授权通道；在无额外签名授权且未收到明确拒绝时，可尝试同源 /luna/check-update，要求匹配歌曲 ID、服务端账号确认及可验证的完整明文授权。未伪造推荐场景，未解密受保护媒体，未扩大账号权限。解析支持嵌套 track/player_info，比较试听 VID，完整流清理旧试听标记。未取得线上合法账号会话，无法证明接口当前接受该请求形状或一定返回完整歌曲；真实试听权限保持不变。

## 4. 曲谱
参考 MD3Music song_sheet_sheet.dart 的 SheetRenderTarget、SheetRenderPage 及 CSS-module 选择器。使用官方 jump_url、原有官方 URL 兜底及应用内 WebView。只隐藏明确的顶部推广条，保留 song_info、doc-top-msg-bar、page_handle、bottom_select 及可能承载授权、购买或查看限制的其他控件。注入样式后连续两帧 resize；分别采样 1.5s、6s 的视口和可见 canvas/svg/img/iframe 数量，记录 HTTP、资源和 JS 错误。继续禁用不安全混合内容、文件访问及外部主框架导航。
由于上游官方 H5 资源、异步数据和权限状态均需实际联网验证，不能保证当前截图中的空白谱面已解决，也不能承诺与 MD3Music 完全像素级相同。未复制会隐藏潜在权限拦截控件的全部 CSS。原生外壳继续使用现有 Glasmio/COUI。

## 5. 测试与发布
- 本轮离线执行测试见 Build76_TEST_LOG.txt，包含 Java 策略用例、Node 执行实际曲谱脚本、源码契约、旧构建/授权/发行模拟回归。
- 旧 check_playback_regressions.py 的 8 项失败在未修改基线也存在，未在本轮越界修复。
- 当前环境未安装 Android SDK 或独立 Gradle，未完成 Kotlin Android 编译、Android Lint、Release APK/R8 验证及真机测试，不能把离线测试视为安装包可用保证。
- .github/workflows/build.yml 新增 Build76 检查；release.yml、原签名脚本和 R8 配置保留。提交后先在 GitHub Actions 运行 Build 工作流，通过后再按原发行方式运行 Release。若需要覆盖安装，必须使用原签名且检查版本号策略；本轮没有擅自修改版本号。

## 6. 真机验收步骤
1. ColorOS 17：开启同播和全局日志，播放本地及在线曲目，分别触发同花顺通知、其他应用通知、蓝牙切换和锁屏通知；验证声音、进度与日志。关闭同播后复测正常焦点机制；通话及手动暂停不得错误恢复。
2. 汽水：仅扫码登录，不连接额外签名授权，分别从搜索、歌单、收藏与推荐播放同一首账号确实有完整播放权限的曲目；测试完整时长、切歌、切换账号、受限曲目，检查 qishui.play 和 qishui.http 日志。
3. 曲谱：选钢琴/G 调示例及吉他、尤克里里曲谱，分别检查竖屏、横屏、五线谱/简谱切换、滚动和翻页。记录 sheet.layout、sheet.http、sheet.network、sheet.web；核对原始 MD3Music 真机页面与官方权限状态。
4. Android 13/14/15/16/17（可用设备）、不同厂商系统及耳机设备回归。

Git 提交描述：
`fix: 优化并发播放音频焦点与运行日志，完善汽水授权解析及曲谱渲染诊断`
