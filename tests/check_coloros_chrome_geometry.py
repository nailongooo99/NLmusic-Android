#!/usr/bin/env python3
"""COUI chrome geometry/source contract: offline, not an Android render test."""
from pathlib import Path
root = Path(__file__).resolve().parents[1]
ui = (root / "app/src/main/java/com/apple/android/music/ColorOsUi.kt").read_text()
main = (root / "app/src/main/java/com/apple/android/music/MainActivity.kt").read_text()
roles = (root / "app/src/main/java/com/apple/android/music/AppVisualRoles.kt").read_text()
assert "val reserved = (slot + gap) * shrink" in ui
assert "val playerBottom = 88.dp" in ui
assert "val descent = (p * 2f - 1f)" in ui
assert "val navWidth = width - reserved" in ui
assert "if (width >= 288.dp)" in ui
assert "if (!searchActive && (!colorOsStyle || landscape))" in main
assert "if (!colorOsStyle) AnimatedVisibility" in main
assert "COUITheme.textStyles" in roles
assert "colorOsIcon(systemName)" in roles
# Mirror the layout equations at every 1/100 of the scroll animation.
# This checks rectangular bounds, not native shader shadows or actual hit testing.
count = 0
for screen in (240, 280, 287, 288, 300, 320, 360, 393, 412, 600, 840):
    w = min(screen, 396)
    for i in range(101):
        p = i / 100 if w >= 288 else 0
        shrink = min(p * 2, 1)
        descent = max(0, p * 2 - 1)
        reserved = 68 * shrink
        nav_left, nav_right = reserved, w
        nav_top, nav_bottom = 32, 88
        # Coordinate system: y measured upward from the bottom (in dp).
        nav_low, nav_high = 16, 72
        player_w = w + (56 - w) * shrink
        player_h = 72 + (56 - 72) * shrink
        player_low = 88 - 72 * descent
        player_high = player_low + player_h
        assert 0 <= player_w <= w and 0 <= nav_left < nav_right <= w
        assert player_high <= 168 + 1e-6
        separated = player_w <= nav_left + 1e-6 or player_low >= nav_high - 1e-6
        assert separated, (screen, p, player_w, nav_left, player_low)
        count += 1
print(f"PASS {count} bottom-bar geometry samples (including narrow widths); native rendering not tested.")
