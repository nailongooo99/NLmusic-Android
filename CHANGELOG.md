# 7.3.7（本次源码候选）

- 修复 LX 并发队列、超时预算、系统默认网络和缓存失效。
- 完整媒体/试听分流、24 秒检测、逐字歌词继续搜索、音源优选按需检测。
- 下载完整性/音轨验证、实际音质证据、错误分类和构建/会话/HTTP 关联日志。
- 版本代码 7370；更新检测地址 7.3.7banbenhao.md。详见 docs/NLMUSIC_737_SOURCE_RECOVERY.zh-CN.md。

# 3.5

- Nailong 官方 HTTPS 请求直连，忽略 Android 系统代理；第三方平台网络继续使用系统路由。
- ColorOS 弹窗恢复 COUI 自定义标题槽位，统一内容留白与段间距。
- 播放器检测 29–30 秒及约 44 秒的受限试听，最多尝试三个其他平台，失败后保留原试听。
- 横竖屏导航增加“刷歌”，支持网易云每日推荐、已保存歌单、平台歌单及两种封面展示。
- 播放页歌手名可打开作品页；账号页面支持官方网页登录态的本机加密保存。
- 汽水登录会话仅做本地字段检查；私有业务签名仍未实现或验证，不会伪造签名。
- 新增与修改内容已做源码接线检查；Android/R8/APK 构建与真机验收情况见 `3.5_TEST_REPORT.md`。

---

## 3.4

- 版本检查地址改为 banbenhao.md，versionCode 7；保留包名、Android 13 最低要求和 Release R8 签名配置。
- 移除独立歌单导航页；横屏两套主题固定搜索入口。
- 歌词虚化可配置；新增自定义音源运行优先级和默认搜索范围，热门搜索默认关闭。
- 独立状态通知队列；我的三个分区收起/展开；本地文件编辑可添加到试听列表。
- 离线检查通过；Android 构建因 Gradle 下载网络阻塞尚未完成。

---

## 2026-11-23 · 开屏动画与二级启动恢复 v2

- 修复首次布局前径向渐变半径可能为零引发的启动绘制异常；校验目标尺寸，支持点击跳过与异常结束。
- 新旧安装均首次迁移至系统简洁开屏与普通材质；自定义动画、液态玻璃保留为设置中的手动可选项。
- 新增独立启动会话保护、兼容模式后再次崩溃的简易诊断界面；首帧延迟初始化播放器。
- 加固公告和更新首屏偏好读取、恢复最近播放的时机。参见 `docs/NAILONG_STARTUP_ANIMATION_CRASH_RECOVERY_V2.md`。
- 修复为源码补丁，完整 APK 构建与 Android 真机验证仍待执行。

# Changelog

## 0.1.3

- Reuse compiled glass programs across navigation, menu, and header transitions.
- Reduce detached backdrop work and stabilize adaptive toolbar, sidebar, and floating-search transitions.

## 0.1.2

- Add adaptive top tabs, native sidebar transitions, and fullscreen overlays above adaptive navigation.
- Improve sidebar materials, content sampling, and navigation glass rendering performance.

## 0.1.1

- Reduce active navigation tab rendering work by sharing scene and lens programs.
- Reuse tab programs and build atlas shader sources lazily.

## 0.1.0

Initial Android Compose framework extraction from MeiloX.

- Introduce Core, Glass, UI, Scaffold, Preference, and Icons modules with one-way dependencies.
- Add light/dark themes, host-configurable colors and typography, and continuous rounded shapes across the component system.
- Preserve backdrop sampling, liquid refraction, press highlights, shadows, navigation contact effects, and menu morph rendering.
- Provide buttons, switches, sliders, segmented controls, text/search fields, steppers, cards, lists, toolbars, navigation bars, menus, alerts, sheets, a color picker, and reorderable groups.
- Add collapsing large-title pages, lazy content, overscroll, pull-refresh rebound, insets, and generic anchor-based sheet state.
- Collapse large titles on a scroll breakpoint (56 dp enter, 24 dp exit) instead of mapping the scroll offset, and play the collapse with the navigation spring. `rememberGlasmioGridCollapseProgress` keeps its name but returns the animated breakpoint value; `rememberGlasmioHeaderScrollEdge` exposes the still-continuous top-bar material progress.
- Separate preference presentation from persistence and symbol rendering from application resources.
- Provide one root-level SF symbol font provider, a replaceable icon resolver, and a local debug font option for the sample.
- Add an independent interactive sample and documentation for component use, backdrop hosting, and migration.
- Unify standalone glass under the navigation renderer with Regular Small, Regular Medium, Regular Large, and Clear scene presets from Apple's Materials page.
- Preserve the original calibrated navigation defaults and complete outline, side-shadow, inner-shadow and shadow-lift layers; scene overrides remain opt-in.
- Add Home, Materials, Settings, and About tabs, reusable floating search, collapsing titles, progressive edge blur, root-tab fades, and Miuix detail-page transitions.
- Use solid catalog backgrounds and the original light/dark iOS 27 wallpaper in glass demonstrations.
- Match the reference text metrics, tracking, control label weights, and continuous corners.
- Add eleven semantic text styles, 34 emphasis/italic variants, and all twelve Dynamic Type categories.
- Match tall swipe actions, structural separators, reorder handles, Alert field spacing, and Stepper press clipping.
- Return plain Pop-up menus to their live text source, preserve corner tangents on tall menus, and retain four-sided shadows through opening and dismissal.
- Retain source-material shadows and interpolate backdrop frost and tint when glass menus return to their toolbar or button.
- Add compact and expanded text editing menus, real 16 dp selection handles, and a Clear cursor magnifier adapted from AndroidLiquidGlass, with safe-area placement and spring following.
- Match the caret loupe to UIKit's glass implementation: a 115 × 85 dp capsule at 1.25× lifted 75 dp above the finger, a 0.3 low-pass into a damping 0.7 / 0.2 s spring, a two-pass opening, a 0.23 s dismissal that collapses the sampled content towards 0.125×, acceleration-driven body deformation with UIKit's tanh soft clamp and live-bounds leading-edge drift, and a dormant line-break dismissal hook. `GlasmioMagnifier` exposes the timings as `GlasmioLoupeMotion`, `rememberGlasmioLoupeFollow` reuses the follower for other lenses, and `docs/ios-loupe-motion.zh-CN.md` records the recovered parameters. The follower keeps UIKit's model and presentation centres apart, and the deformation differentiates absolute velocity the way `prefersDirectionlessAcceleration` does, so a drag in either direction flattens the body and only the drift mirrors.
- Configure signed Maven artifacts, sources, API documentation, and automated Central publication.
- Apache-2.0 license with third-party notices included in every published module.

MeiloX remains responsible for music playback, product navigation, application settings, and player-specific rendering.

