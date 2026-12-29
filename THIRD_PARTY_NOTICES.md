# Third-party notices

Glasmio was extracted from the reusable UI implementation in [MeiloX](https://github.com/NEORUAA/MeiloX). Original Glasmio code is Copyright 2026 NEORUAA and licensed under Apache-2.0. Existing third-party notices in source files remain applicable to those files and portions.

| Project | Use | License |
| --- | --- | --- |
| [AndroidLiquidGlass](https://github.com/Kyant0/AndroidLiquidGlass), Kyant and contributors | Adapted refraction math, interaction utilities, and the `MagnifierContent` optics in `GlasmioMagnifier`, including notices retained in `GlassMorphRenderer`, `NavigationContactRefraction`, `DragGestureInspector`, and `IosMagnifier` | Apache-2.0 |
| [Backdrop / AndroidLiquidGlass](https://github.com/Kyant0/AndroidLiquidGlass), Kyant and contributors | Backdrop recording and optical effects | Apache-2.0 |
| [Capsule](https://github.com/Kyant0/Capsule), Kyant and contributors | Continuous rounded geometry | Apache-2.0 |
| [Shapes](https://github.com/Kyant0/Shapes), Kyant and contributors | Capsule outlines and shape utilities | Apache-2.0 |
| [AndroidX](https://android.googlesource.com/platform/frameworks/support), Google and contributors | Compose, Material, lifecycle, activity, vector fallback icons | Apache-2.0 |
| [Reorderable](https://github.com/Calvin-LL/Reorderable), Calvin Liang and contributors | Drag reordering | Apache-2.0 |
| [Miuix](https://github.com/compose-miuix-ui/miuix), Miuix contributors | Display-cutout safe-area repair, overscroll, and the Sample's Navigation3 transitions | Apache-2.0 |
| [COUI](https://github.com/suqi8/coui), compose-coui-ui contributors | Legacy ColorOS-style Android UI components retained during migration (`coui-ui`, `coui-preference`, `coui-icons`, `coui-blur` 2.1.0) | Apache-2.0 |
| [COUI-Kit](https://github.com/ItosEO/COUI-Kit), ItosEO and contributors | Vendored Android core from the supplied 17.0.2-alpha2 snapshot, under `coui-kit/`; selected ColorOS controls | MPL-2.0; third-party portions retain their original terms |

The COUI-Kit corresponding source is included in `coui-kit/src/`; see [MPL-2.0 license](coui-kit/LICENSE), [NOTICE](coui-kit/NOTICE), [trademark policy](coui-kit/TRADEMARKS.md) and source checksums. When distributing APKs, make the matching source available to recipients under the applicable terms. NLmusic is not affiliated with or endorsed by OPPO.

The Apache-2.0 license text is included in [licenses/Apache-2.0.txt](licenses/Apache-2.0.txt). Dependencies also retain the notices in their own distributions.

Apple's iOS and iPadOS 27 Figma library is a design reference. The Sample includes the original light and dark iPhone wallpapers exported from that library; those Apple assets remain subject to Apple's terms and are not covered by Glasmio's Apache-2.0 license. Their source nodes and checksums are recorded in [docs/design-reference.md](docs/design-reference.md). They are not included in the published library AARs.

Glasmio does not distribute rendered design screenshots as component artwork. SF Symbols names are accepted by the symbol resolver. Library artifacts contain no Apple fonts. The listening-mode artwork below is included in `glasmio-icons`. The Demo APK bundles host-supplied SF Pro, its SF Symbols glyphs, and real italic faces; these Apple assets remain subject to Apple's terms and are not covered by Glasmio's Apache-2.0 license. The font source files are excluded from Git and library artifacts. Debug builds accept optional local fonts, while Demo builds require both font inputs.

## Tapback artwork

The six `glasmio-ui/src/main/res/drawable-nodpi/glasmio_tapback_*.webp` resources
contain the original classic Tapback frames from the user-authorized local iOS 27.0
Simulator build `24A434`, `ChatKit.framework/Assets.car`. Heart, thumbs up, thumbs down,
HAHA (ENG), exclamation, and question sequences were decoded through CoreUI and
losslessly encoded at the native 60 FPS. Apple Inc. retains copyright; these images
are not covered by Glasmio's Apache-2.0 license. Extraction and pixel comparison
receipts are stored in `.local-research/ios/message-context/`.

## Listening-mode symbols

`glasmio-icons/src/main/res/drawable-nodpi/glasmio_adaptive_audio.png` is the
original `person.and.sparkles.fill` Regular glyph from the user-authorized local
iOS 27.0 Simulator, build `24A434`, extracted on 2026-10-27 from
`CoreGlyphsPrivate.bundle/Assets.car`. The private symbol has no verified SF Pro
code-point mapping, so the component uses this native image instead of a font
alias. Apple Inc. retains copyright; this artwork is not covered by Glasmio's
Apache-2.0 license.

The CoreSVG glyph was rendered into a transparent 96 × 96 PNG with an 80-pixel
visible height. The copied resource is byte-identical to HyperPods-X's
`listening_adaptive.png`; the component applies its foreground tint.

- Image SHA-256: `8286ad51be85a13c1799ab7ac6ce08378a39ec964ee2185025b43682fab4e1ed`
- Source catalog SHA-256: `86675131b87b74b3a236883700161fa6719bf7453213fe883a583890cfe12ec7`

The Demo's ordinary listening-mode symbols are copied from the same authorized
iOS 27.0 Simulator extraction, without re-encoding. They are original 96 × 96
CoreUI-decoded renditions from `HeadphoneConfigs.framework/Assets.car`, 32 pt @3x.
The Off image retains its gray ring; dark appearance inverts its grayscale.
Apple Inc. retains copyright in these images, separately from Glasmio's code.

| Resource in `glasmio-icons/src/main/res/drawable-nodpi/` | Original rendition | SHA-256 |
| --- | --- | --- |
| `glasmio_listening_off.png` | `Off` | `9e0134932b97c94d2513559833a88dbc1dd56590cc63afa9910354b25c1aaf17` |
| `glasmio_listening_transparency.png` | `Transparency` | `bfd7056034d5a69fd7fa4ad71575c3f390b083d1d7fc474766e60b5b04dcd0c7` |
| `glasmio_listening_anc.png` | `Noise Cancellation` | `29e3ef950298e0599d217b57d164b1452aaa3cc271ee076f815ce384c2e3d7c0` |

Source catalog SHA-256: `cfa5d2d79c5e6c16c3f96c1b997a91a51c16f79d624f26436059f3a31cce8b10`.\n\n## Markwon\n\nNative Markdown rendering: Markwon 4.6.2, Copyright its contributors. Apache License 2.0.\nSource: https://github.com/noties/Markwon\nLicense: https://github.com/noties/Markwon/blob/master/LICENSE\n

## Download module

- Pride-lee/lx-music-mobile (Apache-2.0): download workflow, quality IDs, filename and AWLRC conventions; native Kotlin adaptation. See `licenses/Apache-2.0.txt`.
- JThink / Paul Taylor, Raphael Slinckx and contributors: Jaudiotagger 3.0.1 (`net.jthink:jaudiotagger`), LGPL-2.1-or-later (LGPL-3.0 option), license in `licenses/LGPL-3.0.txt`. Unmodified library source: https://repo.maven.apache.org/maven2/net/jthink/jaudiotagger/3.0.1/jaudiotagger-3.0.1-sources.jar. Review LGPL obligations for distributing built APKs, including relinking/replacement of the library.

## SodaM / libresoda / myMusic — authorized verification integration

NLmusic's distributor confirms authorization to use the reference public client configuration and the security SDK. The six files in `app/src/main/assets/soda/security/` are copied byte-for-byte from the supplied myMusic archive. The original React license headers remain intact. The upstream HTML host's AGPL-3.0 terms and third-party SDK terms are not replaced by the original application's Apache-2.0 notice. For distribution of the combined application, comply with the applicable AGPL-3.0 source and notice obligations unless an alternative license is granted; see `licenses/AGPL-3.0.txt`. The existing original-file licenses are preserved.

Reference notice excerpt (upstream):
## SodaM / libresoda
- Upstream: https://github.com/sodahub-org/sodam and https://github.com/sodahub-org/libresoda
- License: GNU Affero General Public License v3.0
- Default signer service: myMusic ships with SodaM's public signer instance as its default (`SodaProvider.DEFAULT_SIGNER_URL` / `DEFAULT_SIGNER_TOKEN`, the same instance the SodaM desktop client uses by default), used with the author's permission. The setting can be pointed at a self-hosted instance or switched off in `设置 › 平台账号 › 汽水播放签名器`.
- QR login: the in-app Soda Music QR login bundles the security host page from libresoda's `tools/qishui-signer/security/` verbatim in `app/src/main/assets/soda/security/` (`security_host.html`, `sdk-glue.js`, `bdms.js`, `react.js`, `react-dom.js`, unmodified), plus `soda_verify.html`, an adaptation of libresoda's security host for the second-verification window (AGPL-3.0 derivative). `security_host.html` is libresoda's AGPL-3.0 code; `sdk-glue.js` and `bdms.js` are Soda Music's official web security SDK (obfuscated, redistributed as-is by libresoda); `react.js` / `react-dom.js` are React under MIT. They run inside WebViews given the `https://api.qishui.com/` origin (`data/native/SodaQrSigner.kt`); the passport request state machine in `data/native/SodaQrLogin.kt` is a Kotlin port of libresoda's `src/soda/qr_login.rs` (AGPL-3.0, derivative work).

## Release32 — CurrentMusicX reference

The record shelf renderer, geometry, lighting and pick animation, plus adapted shelf controls,
derive from the user-supplied `CurrentMusicX-main.zip` source. The supplied upstream LICENSE
is GPL-3.0 (see [license text](licenses/CurrentMusicX-GPL-3.0.txt)).
NLmusic's original root license is retained. The user states that the reference projects are
authorized; confirm that the separate authorization covers these adaptations and GitHub/APK
redistribution, or comply with applicable upstream license obligations before publication.

## Release33 — CurrentMusicX task and cloud reference
`NeteaseFeatures.kt`, the authenticated WEAPI transport extension in `NeteaseAccountSession.kt`,
and `NeteaseFeatureScreens.kt` adapt the protocol and data handling from CurrentMusicX
`data/netease/tasks/NeteaseTaskRepository.kt`, `NeteaseTaskAutomation.kt`,
`NeteaseTaskPreferences.kt`, `core/netease/NeteaseCloudSong.kt`, `NeteaseGateway.kt`,
`NeteaseTransport.kt`, and `data/library/NeteaseLibraryRepository.kt`.
Upstream: https://github.com/CurrenCortex/CurrentMusicX (as supplied in `CurrentMusicX-main.zip`).
The supplied GPL-3.0 license is retained in `licenses/CurrentMusicX-GPL-3.0.txt`.


## CurrentMusicX 1.3.8-ci.364 (Bilibili / adaptive audio)

本次依据用户提供的授权参考包移植 Bilibili 接口与音频 DSP、动态 EQ、虚拟低频、节拍识别和马达驱动。上游为 GPL-3.0，副本位于 `licenses/CurrentMusicX-GPL-3.0.txt`。上游 BiliWbi 注明其算法参考 Bilight (MIT)。发布前应确认授权范围及 GPL 衍生作品的整体分发义务；不能仅凭本次移植推定另有专有授权。原项目的 LICENSE 未擅自更改。

## Build60 lyric receiver interoperability

The optional Lyricon provider/model artifacts (io.github.proify.lyricon 0.1.70) and HChenX SuperLyricApi 4.0 are retained as external, version-pinned dependencies. The integration uses the APIs and protocol examples in the user-authorized md3Music 6.5.0 reference; no independent system service implementation is included. Upstream artifact license/notice terms apply to their distribution. The Kugou VIP workflow was adapted from the user-authorized kgka_Music_hl 4.0.0 and direct youth route mappings from md3Music. No proprietary reference UI artwork was imported.


### COUI 2.3.0 scroll physics port
The isolated `app/src/main/java/com/apple/android/music/coui23/` sources derive from the supplied compose-coui-ui 2.3.0 snapshot (Apache-2.0, compose-coui-ui contributors). Android adapter changes preserve copyright headers. See `licenses/Apache-2.0.txt`. The existing binary widget family and local COUI-Kit remain separate.
