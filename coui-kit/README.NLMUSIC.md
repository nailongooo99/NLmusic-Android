# NLmusic local COUI-Kit integration

Source: user-provided COUI-Kit-main.zip, CHANGELOG version 17.0.2-alpha2 (2026-12-16).
Core Android source/resources from `coui/src/main` are included under MPL-2.0.
See LICENSE, NOTICE, TRADEMARKS.md and ICON_SOURCES.md. Original license notices remain.
The local modifications are limited to:
- `CouiEffectLocals.kt` and `CouiSpotlight.kt`: host-controlled shader opt-out.
- `Slider.kt`: host cancellation listener, so preference changes do not commit an unintended value.
The host bridge preserves older APIs for not-yet-migrated controls and diagnostics.
This is a private source dependency, not a publication under the Glasmio Maven group.
