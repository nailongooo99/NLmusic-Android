# NLmusic 3.4 · Release32 交付及验收

## 范围

基线：NLmusic-3.4-Release31-source-candidate.zip。包名、最低系统、versionName 3.4、versionCode 7、原签名要求、其他功能与构建配置保持不变。此次是完整的项目源码候选，不是经验证的 APK。未指定新的内部版本号，因此保留原值；如发行渠道要求递增 versionCode，请在发行前按已有版本管理规则处理。

## 六项修改与真机验收

| 项目 | 本轮实现 | 真机验收 |
| --- | --- | --- |
| 每日网络用量 | 从原 UID 采样台账生成折线/柱状图，按日期查询，每页最多 31 天，点击日期查看接收/发送字节，保留原 Wi-Fi/移动网络统计 | 查询跨月、单天、空白日期和跨多年区间；切换样式和前后页；核对同一台账的总量 |
| 歌词搜索 | 网易云现有歌词搜索接口优先使用返回的真实片段，缺失时在可见结果内限流查询歌词；匹配片段窗口与关键词强调，取消过期查询，不编造文本 | 搜索含中英文歌词的关键词、滚动列表、快速换词、断网及无匹配；普通歌曲搜索保持原状 |
| 横屏沉浸 | 在现有实际横屏入口对控制栏与顶部栏启动 3 秒无交互计时；触摸恢复计时，隐藏后首击仅唤醒；弹窗、折叠分屏、TalkBack 等不强制隐藏 | 横屏静置、触屏、拖进度条、打开弹窗、前后台切换、旋转和无障碍模式 |
| CD 唱片架 | 从 CurrentMusicX 移植原生 Canvas 唱片几何、透明盒光照、滚动/抽取动画、索引尺与随机选片；适配本项目歌曲数据、封面缓存、Glasmio/COUI 控件及授权音源。独立试听支持片段/整首、单次、循环、下一首、随机切换，设置改为可直接点击的开关 | 两套主题、横竖屏、大列表、空列表、检索、选片、双击/播放、各试听开关、主播放器恢复、焦点丢失及弱网；对照参考项目实机截图 |
| 最高刷新率 | 未设置过刷新率时默认最高可用同分辨率模式；已保存的明确系统/手动选择不覆盖。动态检测折叠和外接屏，窗口生命周期内请求刷新率 | 新装与覆盖升级，60/90/120/144 Hz 设备，系统省电模式、分屏和折叠屏 |
| 边听边存 | JPEG 封面保存为 .NLmusicFengmian，MediaStore MIME 为 application/octet-stream，核验发布后的文件名和 MIME，失败回滚；解析时只在应用私有 cache 恢复临时 .jpg，限制文件大小与缩放采样，finally 删除。已索引旧 JPG 在再次归档时尝试迁移；音频、歌词与手动下载保持不变 | 新下载查看共享目录和系统相册、应用内正常显示；旧归档再次播放、删除权限受限、低存储、异常文件与进程重启 |

### 边界与未验证事项

- 每日图表使用已有的本机 UID 增量采样，未采样日显示空白，不捏造历史数据，不把 Wi-Fi/移动网络系统历史总量叠加进本地台账。采样跨日间隔不代表精确按日拆分的系统流量。
- 保留原平台能力：歌词搜索仍是原网易云歌词搜索入口，真实接口可能没有匹配片段或受限流/授权限制；无真实匹配时不显示虚构歌词。
- 唱片架渲染器采用参考源码的实际几何/光照逻辑，而外围主题、封面获取与播放引擎适配 NLmusic；未能实机比较，不承诺像素级完全一致。试听音源须符合现有授权与预览限制。无法获取副歌时使用明确标注的普通片段。
- Android 刷新率请求不等于系统强制刷新率；厂商电源管理、温控、面板模式等可限制实际刷新率。
- 自定义封面扩展名及非图片 MIME 用于降低标准 MediaStore/相册扫描风险，不能保证所有第三方相册不会按文件内容扫描。旧文件只在再次归档时迁移，不主动扫描或删除用户相册；旧记录删除失败时可能仍有旧封面。
- 参考包实际收到 myMusic-1.1.167、lx-music-mobile-master、Coda-main、CurrentMusicX-main、Glasmio-main、coui-coui17；未收到 Melox-main.zip，也未收到用户文字中另两份精确命名的 myMusic-main/Coda-0.1.6-beta3。针对性研究 CurrentMusicX 的搜索/唱片架/刷新率及现有主题组件；其他实际上传参考作辅助了解，不替换原架构。
- CurrentMusicX 参考包包含 GPL-3.0 LICENSE，已随源码保留许可文本和来源说明。用户声明获得授权；发布前应核对授权范围是否包括改编、源码及 APK 的分发，或遵守适用的上游许可要求。
- Android SDK 不存在，Gradle Wrapper 实际执行时下载 gradle-9.6.0-bin.zip 因 UnknownHostException（services.gradle.org）失败；不能将 Java/JS/Python 离线通过等同 Android 编译/运行通过。新增 Kotlin JUnit 用例已写入但本机尚未执行。

## 实际验证

- Build 工作流内可离线执行的全部 24 组命令通过。
- 新生产 Java 策略的 28 项断言通过：跨月及闰日分页、真实歌词匹配、Unicode 片段边界、副歌/普通片段时间限制、随机选片与封面扩展名。
- 新增静态源码接线检查通过；Release31 的旧横屏及唱片架断言按本轮要求更新。
- 具体原始命令输出见 RELEASE32_TEST_LOG.txt。
- 真机与 Android 编译未执行完成，需通过以下流程验收。

## GitHub 初次提交/发行步骤

1. 在已有本地仓库备份当前代码。解压本 ZIP，将项目根目录内的文件覆盖到仓库根目录（含 .github 隐藏目录，不覆盖或删除原 .git）。
2. 建议使用独立测试分支：
   ```bash
   git switch -c release32-test
   git add -A
   git commit -m "feat: 新增每日流量图表和歌词搜索片段，优化横屏沉浸、CD唱片架、高刷默认及边听边存封面"
   git push -u origin release32-test
   ```
3. 在 GitHub 仓库 Actions 页面查看 Build。该工作流已加入本轮回归脚本，并保留 Android assembleDebug、testDebugUnitTest、lintDebug 与 MaterialKolor/Glasmio 依赖验证。下载 Debug Artifact 进行真机验收；如失败先根据具体日志修复，不要跳过测试。
4. 验收成功后合并至发行分支。原 .github/workflows/release.yml 与 scripts/build_signed_release.sh 保留，R8 Full、资源压缩与签名校验继续生效。原签名密钥不得更换。仓库 Secrets 需沿用 ANDROID_KEYSTORE_BASE64、ANDROID_KEYSTORE_PASSWORD、ANDROID_KEY_ALIAS、ANDROID_KEY_PASSWORD，Variables 需沿用 ANDROID_SIGNING_CERT_SHA256；仅有授权的可公开分发凭据才可使用可选 NLMUSIC_SODAM_PUBLIC_CLIENT_TOKEN。
5. Actions 手动运行 Nailong Music Release（分支模式）构建签名 APK 并上传 Artifact，不直接创建正式 Release。验证成功后，用一个尚未占用的 v* 标签发行，例如：
   ```bash
   git tag v3.4-release32
   git push origin v3.4-release32
   ```
   标签触发的工作流先运行 Build，随后生成签名的 R8 Full Release APK、校验和并发布 GitHub Release。切勿把签名私钥、密码提交进 Git。

## Git 提交描述

feat: 新增每日流量图表和歌词搜索片段，优化横屏沉浸、CD唱片架、高刷默认及边听边存封面
