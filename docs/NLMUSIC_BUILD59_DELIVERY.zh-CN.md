# Build59 四项定向优化交付

## 基线及不变项
- 源包：NLmusic-7.3.5-Build58-Dex-Fix.zip；Build59 只作为交付候选标识，versionName 7.3.5、versionCode 8 保留。
- 包名 com.apple.android.music，minSdk 33（Android 13），原目标 SDK、Gradle Wrapper、NDK 及 R8 Full、资源压缩、发行签名流程保留。
- Glasmio 和 COUI-Kit 仍是唯一 UI 组件体系，未新增其他设计语言。仅编辑两份 COUI vendored slider 源码，原上游散列清单保留，单独文件固定经过本次修复的两个散列；没有重新接入被隔离的 Navigation3。
- 保留既有音乐库、播放、授权账号、云端接口、本地下载目录及用户数据（仅移除 Current 账户专属模块的孤立本地登录配置）。

## 一、我的下载
使用路径：我的 > 我的下载 > 批量操作。可单项切换选择、全选/取消全选、退出批量操作、确认删除。只对当时可见的歌曲＋音频 URI 快照进行操作，防止新音质副本继承被删除的选中状态。
- 仍通过 Android MediaStore/SAF 的既有 URI 权限删除，不遍历用户目录、不申请全部文件权限，不删除收藏、最近播放、播放列表或同歌其他音质副本。
- 确认后在 IO 串行执行；每项在主线程重新检查播放器持有 URI，当前使用的音频（即使暂停）跳过。单个文件失败不阻断其他文件。结果展示成功/跳过/失败数；失败和跳过项允许重试。
- 批量完成后只通知一次索引修订；并发下载若替换同键索引且 URI 不同，不移除新记录。边听边存页面不新增此操作。
- 删除为不可逆文件操作。Android 文件提供者权限/外置存储状态以设备实际结果为准；快速切歌并发生在文件提供者已经开始处理的极小时间窗口仍需设备级测试。建议用户删除前暂停/切换正在使用的文件。

## 二、Current 账号
删除账号设置及音源设置的 Current 服务器登录、双重验证界面、账号专属酷狗概念版解析及 Current 听歌状态上报。依据原 CurrentMusicAccess.resolveKugou 中 session ?: return null 的检查，该音源要求登录，故按要求移除，而不是改为绕过服务授权。仍保留原酷狗音乐平台自身账号和 LX/原授权音源路径、其他平台及无需该账号的 CurrentMusic 公共服务。
旧安装升级首次启动异步清理 nlmusic_current_access_v1 和 nlmusic.current.session.v1 AndroidKeyStore 条目，不向 Current 发任何请求，也不清理其他平台账号。未远程撤销服务器会话；旧服务器状态按服务端租约失效。历史已保存的合法本地下载不删除。

## 三、滑条
- Glasmio：把同一表面上相互竞争的 tap/drag 指针检测合为一个稳定的手势识别器；48dp 触控区域，先判定水平/垂直方向，竖向滚动不劫持；保持原 37dp 玻璃拇指、胶囊和材质。支持 RTL、边界、取消、辅助功能进度操作。
- COUI-Kit：仅在 AppSlider 使用 directManipulation。拖动期间不让取整后的业务值取消自己的手势，进度直接跟随固定坐标，松手同步提交，不因惯性滑动改写设置，抑制高频触感。兼容模式保留 COUI 原 Canvas 轨道但关闭聚光 shader；取消回调不再回落到旧 COUI Slider。普通原库使用方仍保留原默认惯性行为。
- 页面背景模糊度：数字和把手按帧更新，预览等指针短暂稳定（90ms）后更新，松手一次提交；取消恢复原值。液态玻璃通透性、桌面歌词、歌词动画数字设置的保存也改为局部草稿和释放提交。自适应音效保留实时预览、结束提交。检查过播放页自有 SeekBar：已采用单一手势、当前媒体身份校验、释放提交，因此不改动其播放进度算法。
- 不承诺所有厂商所有机型均达到某个帧率，GPU 驱动、系统触控过滤及手势导航政策不同，须实机检查。

## 四、预测性返回
参考 CurrentMusicX 的 SearchSheet/PlayerSheetTransition 和 CurrentMusicApp 处理方式：独立覆盖层优先、手势进度驱动、取消恢复、完成才改变路由。参考授权 Glasmio 的 SeekableTransitionState、COUI-Kit 的返回转场处理；无需新增 Navigation3 provider。
- Android 14+：Activity Compose PredictiveBackHandler 捕获系统事件；现有 AnimatedContent 实际预览父页面；左右边缘方向匹配；取消回退到原页面，正常完成才提交现有 backPage；快速重复返回时仍保留普通返回完成路径。
- Android 13（API33）：平台不提供同等应用内连续进度回调，保留正常返回。开关关闭使用 BackHandler；开关开启且位于真正首页时让系统处理返回桌面，系统是否展示原生动画取决于 OS、导航方式、厂商及系统设定。
- 搜索：Glasmio 直接驱动搜索和导航共享时钟，COUI 使用搜索层跟随进度；输入法优先关闭。播放器可取消返回，关闭时保持手势位置并由现有退场动画继续；仅歌词内部返回不揭露首页。选中模式、百科、弹窗等先处理当前覆盖层；关闭过程中阻止二次返回误弹底层。
- 不使用 CurrentMusicX 的 HiddenApiBypass 或 ApplicationInfo 隐藏方法；避免非公开 API 提权/厂商兼容风险。

## 参考来源（均为用户提供的授权包）
- Glasmio-main：GlassControls、GlasmioNavDisplay、GlasmioSearchTransition，保留原视觉及交互样式。
- COUI-Kit-main：Slider/CouiSliderMotion 与 BackTransitions，针对宿主受控设置进行直接跟手修补。
- CurrentMusicX 1.3.8 ci.377：CurrentMusicApp、PlayerSheetTransition、SearchSheet，参照取消恢复、覆盖层优先、公开回调方案。
- myMusic 1.1.184：ui/components/Selection.kt 与 LocalPlaylistScreen 的选择、退出、确认语义；不复用其其他 UI 语言。
- lx-music-mobile master：Mylist/MusicList/MultipleModeBar、List 的全选/取消全选、列表选择逻辑及现存 LX 回退链。

## 实际测试
详见 NLMUSIC_BUILD59_TEST_LOG.txt。新增 tests/check_build59_targeted.sh（10 条 Java 行为断言 + 22 项静态源码接线）已通过。现有 Build 工作流 SDK 安装前 21 个命名步骤全部通过（包括 Java/Node/Python 回归及模拟 Release 编排）。已有历史脚本 check_page_loading.py 在 Build58 原包与 Build59 均有相同 5 项旧断言失败，未修改无关代码。
真实 Gradle 构建未完成：下载 gradle-9.6.0-bin.zip 时 Network is unreachable，无法执行 Android 编译/Lint、Android JUnit、设备测试、R8 Release 构建、签名验证；未生成 APK。
新增 Build59InteractionTest.kt 在现有 Android 13–17 兼容工作流运行实际 Compose 触控注入、返回分发器测试，工作流在动画开启时重复运行该测试。它们尚未实际跑过，必须在 CI 检查。

## 真机验收清单
建议 Android 13 / 14 / 15+，两套 UI 主题、三键和手势导航；覆盖 Pixel、ColorOS/realme UI、HyperOS、OriginOS/Funtouch OS、One UI、MagicOS（按实际可用设备）。厂商真机不等于模拟器兼容认证。
1. 下载列表选 1 首、多首、全选与取消，旋转/返回退出；取消确认不删文件。删除本地可读副本；当前播放、暂停中的文件应跳过；复现 SAF 权限撤销、只读目录、空间/外部存储变化等失败；确保其他音质、收藏/歌单、边听边存不受影响。
2. 两处设置均没有 Current 登录或状态上报；升级旧版后无法调用该账号音源、原酷狗账号及其他可授权服务正常；通过网络日志验证不再请求私有 Current 账号接口（不要上传包含凭据的日志）。
3. 页面背景模糊度 0/100、快速来回及慢速拖动；滑条在 LazyColumn 内横向拖动和竖向滚动；按下取消、无障碍 SetProgress、RTL；另外检查歌词设置、透明度、字体大小、刷新率、均衡器及播放进度。
4. 首页、我的、设置细项、歌曲列表、关于/隐私、歌手/专辑、搜索有无 IME、全屏播放器及歌词/弹窗，左右边缘半滑取消与完成，连续快速返回；关闭预测开关验证三键回退。Android 13 验证可正常返回；Android 14+ 及厂商支持系统测试实际跟手。

## GitHub 提交流程（新手）
1. 先将现有仓库提交或备份，解压 Build59 ZIP 到单独目录，确认看到 app、glasmio-*、coui-kit、gradle、.github。不要把 ZIP 自身放进 Git 仓库。
2. 将完整源码内容同步到克隆的仓库根目录（含隐藏 .github），不要覆盖 .git、用户本地签名密钥或 local.properties。仅覆盖同名文件仍不足：必须删除以下已退出编译的四个旧文件：
   - app/src/main/java/com/apple/android/music/CurrentMusicAccess.kt
   - app/src/main/java/com/apple/android/music/CurrentMusicSettings.kt
   - app/src/main/java/com/apple/android/music/CurrentListeningPublisher.kt
   - app/src/main/java/com/apple/android/music/CurrentProtocol.kt
3. 运行 git status，核对 NLMUSIC_BUILD59_CHANGED_FILES.txt；不要提交签名密钥、密码、APK 或本地缓存。
4. 提交及推送：
   ```bash
   git add -A
   git commit -m "feat: 完善下载批量删除、移除Current账号专属音源并优化滑条与预测性返回"
   git push
   ```
5. GitHub > Actions > Build，确认全部为绿色（包括 Kotlin 编译、Dex marker、重复类、测试、Lint、消费者校验）。
6. 手动启动 Android 13–17 compatibility smoke 工作流，确认各 API 的真实运行与测试，再按真机清单验收。
7. 原 Release 工作流 .github/workflows/release.yml 和 scripts/build_signed_release.sh 完整保留：通过 GitHub Secrets 提供原 Android 签名密钥库/密码/别名，GitHub Variables 中使用原证书 SHA256。仅当 Release 签名、R8 及 APK 验证通过才可发行。分支手动执行 Release 先下载 Artifact 验证；已存在的 v7.3.5 标签不要覆盖，正式发行版本及标签需按仓库既有规则单独决定。
